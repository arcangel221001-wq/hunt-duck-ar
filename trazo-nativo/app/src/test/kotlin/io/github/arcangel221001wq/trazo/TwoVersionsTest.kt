package io.github.arcangel221001wq.trazo

import android.app.Activity
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Una app, dos versiones: la versión tablet (la nativa) y la versión completa (la de la web, en una WebView), el paso
 * de una a otra, lo que se pasan (el dibujo como .trazo, archivos de otras apps) y el .trazo leído y escrito por partes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class TwoVersionsTest {
    @After fun clean() { MainActivity.Holder.model = null }

    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // ---------- el formato .trazo, por partes ----------

    /** Un patrón distinto por capa: opaco, con la primera fila y columna transparentes. */
    private fun pattern(w: Int, h: Int, seed: Int): ByteBuffer {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 1 until h) for (x in 1 until w)
            bm.setPixel(x, y, android.graphics.Color.argb(255, (x * 7 + seed * 40) and 255, (y * 5 + seed * 13) and 255, (x + y + seed) and 255))
        return Images.pixels(bm, w, h).also { bm.recycle() }
    }

    private fun pixels(bm: Bitmap): ByteArray = bytes(Images.pixels(bm, bm.width, bm.height))

    private fun bytes(b: ByteBuffer): ByteArray { val a = ByteArray(b.capacity()); b.position(0); b.get(a); b.position(0); return a }

    private fun head(w: Int, h: Int, name: String = "Prueba") = JSONObject().put("v", 2).put("name", name).put("w", w).put("h", h)
        .put("dpi", 300.0).put("paper", "#fafafa").put("paperOn", true).put("cur", 1).put("app", "trazo")

    @Test fun trazoPorPartesIdaYVuelta() {
        val w = 40; val h = 30
        val layers = listOf(
            TrazoFile.Layer(JSONObject().put("name", "Fondo").put("op", 1.0).put("vis", true).put("blend", "normal"), pattern(w, h, 1), null),
            TrazoFile.Layer(JSONObject().put("name", "Tinta \"1\" «ñ»").put("op", .5).put("vis", false).put("blend", "multiply")
                .put("mask", JSONObject().put("on", false)), pattern(w, h, 2), pattern(w, h, 3)),
            TrazoFile.Layer(JSONObject().put("name", "Texto").put("text", JSONObject().put("s", "hola { \"no\": [ }")), pattern(w, h, 4), null),
        )
        val f = File(app.cacheDir, "prueba.trazo")
        // la cuarta ya no está: se salta
        TrazoFile.write(f.outputStream(), head(w, h, "Prueba «ñ»"), layers.size + 1, w, h) { i -> layers.getOrNull(i) }

        val back = TrazoFile.head(f)!!
        assertEquals("Prueba «ñ»", back.getString("name"))
        assertEquals(w, back.getInt("w")); assertEquals(300.0, back.getDouble("dpi"), 0.0); assertEquals("trazo", back.getString("app"))
        val read = ArrayList<JSONObject>()
        TrazoFile.read(f) { read += it }
        assertEquals(3, read.size)
        assertEquals("Tinta \"1\" «ñ»", read[1].getString("name")); assertEquals("multiply", read[1].getString("blend"))
        assertFalse(read[1].getJSONObject("mask").getBoolean("on"))
        assertTrue(read[0].isNull("mask"))
        assertEquals("hola { \"no\": [ }", read[2].getJSONObject("text").getString("s"))
        for ((i, l) in layers.withIndex()) {
            val bm = TrazoFile.decodeDataUrl(read[i].getString("png"), w, h)!!
            assertEquals(w, bm.width); assertArrayEquals("capa $i", bytes(l.px), pixels(bm))
        }
        assertArrayEquals("máscara", bytes(layers[1].mask!!), pixels(TrazoFile.decodeDataUrl(read[1].getJSONObject("mask").getString("png"), w, h)!!))
        // y es JSON común y corriente, de una vez (como lo lee la versión completa)
        val all = JSONObject(f.readText())
        assertEquals(3, all.getJSONArray("layers").length())
        assertTrue(all.getJSONArray("layers").getJSONObject(0).getString("png").startsWith("data:image/png;base64,iVBOR"))
        // la copia que lee la versión completa en su prueba (../trazo-rueda-color, e2e)
        File("build/cruce").mkdirs(); f.copyTo(File("build/cruce/nativo.trazo"), true)
    }

    @Test fun muchasCapasSinTope() {
        val n = 420
        val f = File(app.cacheDir, "capas.trazo")
        TrazoFile.write(f.outputStream(), head(8, 8), n, 8, 8) { i -> TrazoFile.Layer(JSONObject().put("name", "Capa $i"), pattern(8, 8, i), null) }
        var count = 0; var last = ""
        TrazoFile.read(f) { count++; last = it.getString("name") }
        assertEquals(n, count); assertEquals("Capa ${n - 1}", last)
    }

    @Test fun noEsUnTrazo() {
        fun file(t: String) = File(app.cacheDir, "x.json").also { it.writeText(t) }
        assertNull(TrazoFile.head(file("""{"app":"otra","layers":[]}""")))
        assertNull(TrazoFile.head(file("""{"app":"trazo","name":"sin capas"}""")))
        assertNotNull(TrazoFile.head(file("""{"name":"x","layers":[],"app":"trazo","extra":{"a":[1,2]}}""")))
        // una imagen grande se achica al leerla (al menos del tamaño del lienzo)
        val big = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val o = java.io.ByteArrayOutputStream(); big.compress(Bitmap.CompressFormat.PNG, 100, o)
        val url = "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP)
        val bm = TrazoFile.decodeDataUrl(url, 100, 70)!!
        assertEquals(100, bm.width); assertEquals(75, bm.height)
        assertNull(TrazoFile.decodeDataUrl("blob:algo", 10, 10))
        assertNull(TrazoFile.decodeDataUrl("data:image/png,crudo", 10, 10))
    }

    /** Un .trazo que guardó la versión completa (su «Guardar proyecto»): se abre igual en la versión tablet. */
    @Test fun proyectoDeLaVersionCompleta() {
        val f = listOf(File("src/test/resources/trazo/completa.trazo"), File("app/src/test/resources/trazo/completa.trazo")).first { it.exists() }
        val h = TrazoFile.head(f)!!
        assertEquals("De la completa", h.getString("name"))
        val w = h.getInt("w"); val hh = h.getInt("h")
        val read = ArrayList<JSONObject>()
        TrazoFile.read(f) { read += it }
        assertEquals(listOf("Fondo", "Rojo"), read.map { it.getString("name") })
        val red = TrazoFile.decodeDataUrl(read[1].getString("png"), w, hh)!!
        assertEquals(0xFFFF0000.toInt(), red.getPixel(w / 2, hh / 2))
        assertEquals(0, red.getPixel(1, 1))
        val mask = TrazoFile.decodeDataUrl(read[1].getJSONObject("mask").getString("png"), w, hh)!!
        assertEquals(0xFFFFFFFF.toInt(), mask.getPixel(1, 1))
    }

    // ---------- la versión completa: la página y su puente ----------

    private class FakeHost : FullStudio.Host {
        var tablet: File? = null; var tabletCalls = 0; var imm: Boolean? = null
        val said = ArrayList<String>(); var mimes: Array<String>? = null; var outside: Uri? = null
        override fun webImmersive(on: Boolean) { imm = on }
        override fun showTablet(project: File?) { tabletCalls++; tablet = project }
        override fun pickForWeb(mimes: Array<String>, multiple: Boolean, done: (Array<Uri>?) -> Unit) { this.mimes = mimes; done(null) }
        override fun openOutside(uri: Uri) { outside = uri }
        override fun say(msg: String) { said += msg }
    }

    private fun studio(): Triple<FullStudio, FakeHost, Context> {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val h = FakeHost()
        return Triple(FullStudio(ctx, h), h, ctx)
    }

    private fun FullStudio.bridge() = shadowOf(web!!).getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge

    private fun body(r: android.webkit.WebResourceResponse?) = r!!.data.use { it.readBytes() }

    @Test fun laPaginaVieneEnLaApp() {
        val (st, _, _) = studio()
        assertEquals(FullStudio.START, shadowOf(st.web!!).lastLoadedUrl)
        val page = st.serve(Uri.parse(FullStudio.START))!!
        assertEquals(200, page.statusCode); assertEquals("text/html", page.mimeType)
        val html = String(body(page), Charsets.UTF_8)
        assertTrue("es la de Trazo", html.contains("TrazoAndroid") && html.contains("trazoRecibir"))
        // las letras de los textos vienen con ella: todas las que pide la hoja de estilos, y con su tipo
        assertTrue("la página las pide", html.contains("fonts/fonts.css"))
        val css = st.serve(Uri.parse(FullStudio.BASE + "web/fonts/fonts.css"))!!
        assertEquals(200, css.statusCode); assertEquals("text/css", css.mimeType)
        val faces = Regex("url\\(([^)]+)\\)").findAll(String(body(css))).map { it.groupValues[1] }.toSet()
        assertEquals(26, faces.size)
        for (f in faces) {
            val r = st.serve(Uri.parse(FullStudio.BASE + "web/fonts/" + f))!!
            assertEquals(f, 200, r.statusCode); assertEquals("font/woff2", r.mimeType)
            assertEquals(f, "wOF2", String(body(r), 0, 4, Charsets.ISO_8859_1))
        }
        for (bad in listOf("web/fonts/no-hay.woff2", "web/fonts/../index.html", "web/fonts/licencias/anton.txt", "web/fonts/%2e%2e/index.css"))
            assertEquals(bad, 404, st.serve(Uri.parse(FullStudio.BASE + bad))!!.statusCode)
        // otras direcciones: nada (sin conexión), ni otros archivos de la app
        assertNull(st.serve(Uri.parse("https://ejemplo.com/web/index.html")))
        assertNull(st.serve(Uri.parse("http://appassets.androidplatform.net/web/index.html")))
        assertEquals(404, st.serve(Uri.parse(FullStudio.BASE + "web/otra.js"))!!.statusCode)
        File(app.filesDir.parentFile, "shared_prefs").mkdirs()
        for (bad in listOf("llevar/../shared_prefs/trazo.xml", "llevar/%2e%2e/%2e%2e/files/x", "llevar/", "llevar/no/hay.trazo"))
            assertEquals(bad, 404, st.serve(Uri.parse(FullStudio.BASE + bad))!!.statusCode)
    }

    @Test fun pasarUnArchivoALaPagina() {
        val (st, _, _) = studio()
        val src = File(app.cacheDir, "llevar").also { it.mkdirs() }.let { File(it, "tmp.bin") }
        val data = ByteArray(300_000) { (it * 31 + 7).toByte() }
        src.writeBytes(data)
        st.receive(src, "Mi dibujo: «uno».trazo")
        val sw = shadowOf(st.web!!)
        // todavía cargando: espera a que la página esté lista
        assertNull(sw.lastEvaluatedJavascript)
        sw.webViewClient.onPageFinished(st.web!!, FullStudio.START)
        // (las «/» van como «\/», que en JavaScript es lo mismo)
        val js = sw.lastEvaluatedJavascript.replace("\\/", "/")
        assertTrue(js, js.startsWith("window.trazoRecibir&&trazoRecibir(\"https://appassets.androidplatform.net/llevar/") &&
            js.endsWith(",\"Mi dibujo: «uno».trazo\")"))
        val url = js.substringAfter("trazoRecibir(\"").substringBefore('"')
        val r = st.serve(Uri.parse(url))!!
        assertEquals(200, r.statusCode); assertEquals("300000", r.responseHeaders["Content-Length"])
        assertArrayEquals(data, body(r))
        assertFalse("se movió, no se copió", src.exists())
        // ya lo leyó: se borra
        st.bridge().soltar(url)
        assertEquals(404, st.serve(Uri.parse(url))!!.statusCode)
        // y lo que llega con la página ya lista va directo
        val s2 = File(File(app.cacheDir, "llevar"), "otro.bin").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        st.receive(s2, "pinceles.abr")
        assertTrue(sw.lastEvaluatedJavascript.endsWith(",\"pinceles.abr\")"))
    }

    @Test fun elDibujoPasaALaVersionTablet() {
        val (st, host, _) = studio()
        val b = st.bridge()
        val f = File(app.cacheDir, "d.trazo")
        TrazoFile.write(f.outputStream(), head(20, 10), 2, 20, 10) { i -> TrazoFile.Layer(JSONObject().put("name", "C$i"), pattern(20, 10, i), null) }
        val all = f.readBytes()
        // la página lo manda por partes, cada una en base64
        val id = b.begin("Mi dibujo.trazo", "application/json", "tablet")
        assertTrue(id.isNotEmpty())
        var o = 0
        while (o < all.size) { val n = minOf(777, all.size - o); assertTrue(b.chunk(id, Base64.encodeToString(all, o, n, Base64.NO_WRAP))); o += n }
        assertEquals("ok", b.end(id))
        idle()
        assertEquals(1, host.tabletCalls)
        val got = host.tablet!!
        assertEquals("Mi dibujo.trazo", got.name); assertArrayEquals(all, got.readBytes())
        // lo que no se terminó de mandar no queda
        val id2 = b.begin("x.trazo", "application/json", "tablet")
        assertTrue(b.chunk(id2, Base64.encodeToString(byteArrayOf(1, 2), Base64.NO_WRAP)))
        b.abort(id2)
        assertFalse(b.chunk(id2, "AAAA")); assertEquals("error", b.end(id2)); assertEquals(1, host.tabletCalls)
        // «Tablet» en el inicio de la página: vuelve sin llevar nada
        b.modo("tablet"); idle()
        assertEquals(2, host.tabletCalls); assertNull(host.tablet)
        b.modo("otra"); idle(); assertEquals(2, host.tabletCalls)
    }

    @Test fun guardarYCompartirDesdeLaPagina() {
        forgetSharedFolders()
        Robolectric.setupContentProvider(Media::class.java, "media")
        val (st, _, ctx) = studio()
        val b = st.bridge()
        fun send(fn: String, type: String, mode: String): String {
            val id = b.begin(fn, type, mode); assertTrue(b.chunk(id, Base64.encodeToString(ByteArray(5000) { 9 }, Base64.NO_WRAP))); return b.end(id)
        }
        assertEquals("Se guardó en Imágenes › Trazo: dibujo.png", send("dibujo.png", "image/png", "save"))
        assertEquals("Se guardó en Descargas › Trazo: dibujo.trazo", send("dibujo.trazo", "application/json", "save"))
        // el nombre pierde las carpetas; sin tipo, va a Descargas
        assertEquals("Se guardó en Descargas › Trazo: mala.psd", send("../carpeta/mala.psd", "", "save"))
        assertEquals("ok", send("dibujo.png", "image/png", "share"))
        idle()
        val chooser = shadowOf(ctx as Activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val share = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, share.action); assertEquals("image/png", share.type)
        val uri = share.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(app.packageName + ".files", uri.authority)
        assertEquals(app.packageManager.getPackageInfo(app.packageName, 0).versionName, b.version())
    }

    /** El almacén de archivos de Android, con su manera de elegir el nombre (la de «FileUtils.splitFileName»). */
    class Media : ContentProvider() {
        val names = ArrayList<String>()
        override fun onCreate() = true
        override fun insert(uri: Uri, v: ContentValues?): Uri {
            val type = v!!.getAsString(MediaStore.MediaColumns.MIME_TYPE); val wanted = v.getAsString(MediaStore.MediaColumns.DISPLAY_NAME)
            val map = MimeTypeMap.getSingleton(); val any = "application/octet-stream"
            val ext = wanted.substringAfterLast('.')
            val own = if (type == any) null else map.getExtensionFromMimeType(type)
            // si la terminación no es la de ese tipo, agrega la del tipo
            val name = if (type == (map.getMimeTypeFromExtension(ext) ?: any) || ext == own || own == null) wanted else "$wanted.$own"
            var free = name; var n = 1
            while (free in names) free = name.substringBeforeLast('.') + " (${n++})." + name.substringAfterLast('.')
            names += free
            return Uri.withAppendedPath(uri, "${names.size}")
        }
        override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor =
            MatrixCursor(arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)).also { it.addRow(arrayOf(names[uri.lastPathSegment!!.toInt() - 1])) }
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 1
        override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
        override fun getType(uri: Uri): String? = null
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(File(context!!.cacheDir, "media-" + uri.lastPathSegment), ParcelFileDescriptor.parseMode("rwt"))
    }

    /** Un .trazo tiene que quedar como .trazo, y el aviso, decir el nombre con el que quedó. */
    @Test fun elNombreConElQueQueda() {
        val media = Robolectric.setupContentProvider(Media::class.java, "media")
        shadowOf(MimeTypeMap.getSingleton()).run { addExtensionMimeTypeMapping("json", "application/json"); addExtensionMimeTypeMapping("png", "image/png") }
        val b = studio().first.bridge()
        fun save(fn: String, type: String): String {
            val id = b.begin(fn, type, "save"); assertTrue(b.chunk(id, Base64.encodeToString(ByteArray(500) { 9 }, Base64.NO_WRAP))); return b.end(id)
        }
        assertEquals("Se guardó en Descargas › Trazo: dibujo.trazo", save("dibujo.trazo", "application/json"))
        assertEquals("Se guardó en Descargas › Trazo: dibujo (1).trazo", save("dibujo.trazo", "application/json"))
        assertEquals("Se guardó en Descargas › Trazo: modelo.glb", save("modelo.glb", "model/gltf-binary"))
        assertEquals("Se guardó en Descargas › Trazo: paleta.json", save("paleta.json", "application/json"))
        assertEquals("Se guardó en Imágenes › Trazo: dibujo.png", save("dibujo.png", "image/png"))
        assertEquals(listOf("dibujo.trazo", "dibujo (1).trazo", "modelo.glb", "paleta.json", "dibujo.png"), media.names)
    }

    @Test fun pantallaCompletaYSelectorDeArchivos() {
        val (st, host, _) = studio()
        st.bridge().setImmersive(true); idle()
        assertEquals(true, host.imm); assertTrue(st.immersive)
        st.bridge().setEditor(true)
        assertTrue(app.getSharedPreferences("trazo", Context.MODE_PRIVATE).getBoolean("web.enEditor", false))
        // los .abr y .trazo no tienen tipo conocido: se pide cualquier archivo
        assertArrayEquals(arrayOf("*/*"), FullStudio.mimesFor(listOf(".abr", ".zip")))
        assertArrayEquals(arrayOf("*/*"), FullStudio.mimesFor(listOf(".trazo")))
        assertArrayEquals(arrayOf("*/*"), FullStudio.mimesFor(emptyList()))
        assertArrayEquals(arrayOf("image/*"), FullStudio.mimesFor(listOf("image/*")))
        assertArrayEquals(arrayOf("image/png", "image/jpeg"), FullStudio.mimesFor(listOf(".png", " .JPG", "image/png")))
        assertEquals("b c .png", FullStudio.safeName("../../a/b:c?.png"))
        assertEquals("archivo", FullStudio.safeName("///"))
    }

    @Test fun laPaginaSeCierraYVuelve() {
        val (st, host, _) = studio()
        val old = st.web!!
        val client = shadowOf(old).webViewClient
        app.getSharedPreferences("trazo", Context.MODE_PRIVATE).edit().putBoolean("web.enEditor", true).commit()
        assertTrue(client.onRenderProcessGone(old, null))
        assertTrue(shadowOf(old).wasDestroyCalled())
        val now = st.web!!
        assertTrue(now !== old)
        // vuelve directo al dibujo (lo último guardado)
        assertEquals(FullStudio.START + "?reanudar=1", shadowOf(now).lastLoadedUrl)
        assertEquals(listOf("El lienzo se reinició. Se recuperó lo último guardado."), host.said)
        // enlaces: fuera de la app
        val req = object : android.webkit.WebResourceRequest {
            override fun getUrl() = Uri.parse("https://ejemplo.com/ayuda")
            override fun isForMainFrame() = true
            override fun isRedirect() = false
            override fun hasGesture() = true
            override fun getMethod() = "GET"
            override fun getRequestHeaders() = emptyMap<String, String>()
        }
        assertTrue(shadowOf(now).webViewClient.shouldOverrideUrlLoading(now, req))
        assertEquals("https://ejemplo.com/ayuda", host.outside.toString())
    }

    // ---------- las dos versiones en la app ----------

    private fun content(a: Activity) = a.findViewById<ViewGroup>(android.R.id.content)

    @Test fun alternarEntreVersiones() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = c.get()
        val m = MainActivity.Holder.model!!
        assertFalse(a.isFull); assertNull("la completa no se abre si no se usa", a.studio)
        a.openFull(false); idle()
        assertTrue(a.isFull)
        val st = a.studio!!; val web = st.web!!
        assertEquals(FullStudio.START, shadowOf(web).lastLoadedUrl)
        assertEquals("completa", m.pref("modo", "tablet"))
        assertEquals(View.GONE, content(a).getChildAt(0).visibility)
        assertEquals(View.VISIBLE, st.root.visibility)
        // los avisos se ven encima de la página
        a.say("hola"); assertEquals("hola", ShadowToast.getTextOfLatestToast())
        // «Tablet» en el inicio de la página
        st.bridge().modo("tablet"); idle()
        assertFalse(a.isFull)
        assertEquals("tablet", m.pref("modo", "completa"))
        assertEquals(View.VISIBLE, content(a).getChildAt(0).visibility)
        assertTrue("se guardó y se pausó", shadowOf(web).wasOnPauseCalled() && shadowOf(web).lastEvaluatedJavascript == "window.trazoFlush&&trazoFlush()")
        // otra vez: la misma página, donde estaba
        a.openFull(false); idle()
        assertTrue(a.isFull && a.studio!!.web === web)

        // al volver a abrir la app, abre la última que se usó
        c.pause().stop().destroy()
        assertTrue(shadowOf(web).wasDestroyCalled())
        MainActivity.Holder.model = null
        val a2 = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(a2.isFull)
        assertEquals(View.GONE, content(a2).getChildAt(0).visibility)
    }

    @Test fun atrasEnLaVersionCompleta() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.openFull(false); idle()
        val sw = shadowOf(a.studio!!.web!!)
        // la página cierra lo que tenga abierto
        a.onBackPressedDispatcher.onBackPressed()
        assertEquals("!!(window.trazoBack&&trazoBack())", sw.lastEvaluatedJavascript)
        sw.lastEvaluatedJavascriptCallback.onReceiveValue("true")
        assertFalse(shadowOf(a).isTaskMovedToBack)
        // en su inicio: la app pasa a segundo plano (no se cierra)
        a.onBackPressedDispatcher.onBackPressed()
        sw.lastEvaluatedJavascriptCallback.onReceiveValue("false")
        assertTrue(shadowOf(a).isTaskMovedToBack)
        assertFalse(a.isFinishing)
    }

    @Test fun archivosDeOtraAppEnLaVersionCompleta() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = c.get(); val m = MainActivity.Holder.model!!
        a.openFull(false); idle()
        val sw = shadowOf(a.studio!!.web!!)
        sw.webViewClient.onPageFinished(a.studio!!.web!!, FullStudio.START)
        val abr = listOf(File("../engine/src/test/resources/abr/v6-2.abr"), File("engine/src/test/resources/abr/v6-2.abr")).first { it.exists() }
        val f = abr.copyTo(File(app.filesDir, "Mis_tintas.abr"), true)
        c.newIntent(Intent(Intent.ACTION_VIEW, Uri.fromFile(f)))
        val t0 = System.currentTimeMillis()
        while (sw.lastEvaluatedJavascript?.contains("trazoRecibir") != true && System.currentTimeMillis() - t0 < 20_000) { m.store.io.submit {}.get(); idle() }
        val js = sw.lastEvaluatedJavascript.replace("\\/", "/")
        assertTrue(js, js.endsWith(",\"Mis_tintas.abr\")"))
        val url = js.substringAfter("trazoRecibir(\"").substringBefore('"')
        assertArrayEquals(abr.readBytes(), body(a.studio!!.serve(Uri.parse(url))))
        assertTrue("sigue en la completa, sin tocar la biblioteca", a.isFull && m.brushLib.list.isEmpty())

        // un pincel de Trazo es de la versión tablet: pasa a ella y lo agrega
        val tp = File(app.filesDir, "Lápiz mío.trazopincel")
        m.brushLib.export(null, "Lápiz mío", io.github.arcangel221001wq.trazo.engine.BrushKind.PAINT, m.brush[m.paintId]!!, tp)
        c.newIntent(Intent(Intent.ACTION_VIEW, Uri.fromFile(tp)))
        val t1 = System.currentTimeMillis()
        while (m.brushLib.list.isEmpty() && System.currentTimeMillis() - t1 < 20_000) { m.store.io.submit {}.get(); idle() }
        assertFalse(a.isFull)
        assertTrue(m.brushLib.list.map { it.name }.toString(), m.brushLib.list.any { it.name.startsWith("Lápiz mío") })

        // y un video, también: se reconoce por lo que trae, aunque llegue sin su terminación
        a.openFull(false); val t2 = System.currentTimeMillis()
        while (!a.isFull && System.currentTimeMillis() - t2 < 20_000) { m.store.io.submit {}.get(); idle() }
        m.film.opener = { PaintedVideo() }
        c.newIntent(Intent(Intent.ACTION_VIEW, Uri.fromFile(File(app.filesDir, "msf_1234").also { it.writeBytes("\u0000\u0000\u0000\u0018ftypmp42".toByteArray() + ByteArray(40)) })))
        while (m.film.clip == null && System.currentTimeMillis() - t2 < 20_000) { m.store.io.submit {}.get(); idle() }
        assertFalse(a.isFull); assertFalse(m.film.clip!!.into); m.film.choose(false)
    }
}
