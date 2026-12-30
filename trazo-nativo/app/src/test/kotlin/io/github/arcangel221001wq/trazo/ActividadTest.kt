package io.github.arcangel221001wq.trazo

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.webkit.MimeTypeMap
import android.webkit.WebSettings
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.StageBox
import io.github.arcangel221001wq.trazo.ui.Th
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowWebSettings
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.time.Duration

/** La actividad con el motor de verdad: los selectores, el paso de una versión a la otra y lo que hace Android por su cuenta. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class ActividadTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val models = ArrayList<AppModel>()

    @After fun close() {
        idle()
        MainActivity.Holder.model = null; MainActivity.Holder.closing = null
        for (x in models) { x.settle(); x.close(); x.rt.join(5000) }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    /** Un modelo con OpenGL de verdad para la próxima actividad. */
    private fun model() = AppModel(app, MesaGpu()).also { models.add(it); MainActivity.Holder.model = it }
    private fun start(i: Intent? = null): ActivityController<MainActivity> =
        (if (i == null) Robolectric.buildActivity(MainActivity::class.java) else Robolectric.buildActivity(MainActivity::class.java, i)).setup()

    private fun AppModel.canvas() { waitFor("el lienzo") { screen == Screen.CANVAS && busy == null }; rt.setSurface(fakeSurface(), 400, 300); waitFor("el dibujo") { doc != null }; settle() }
    private fun AppModel.start(name: String) { newDrawing(80, 60, 72f, 0xFFFFFF, name); canvas() }
    private fun AppModel.colors(): List<Int> = rt.get { e -> e.doc.layers.map { l -> val p = e.readLayer(l); val i = (30 * 80 + 40) * 4; if (p.get(i + 3).toInt() == 0) -1 else ((p.get(i).toInt() and 255) shl 16) or ((p.get(i + 1).toInt() and 255) shl 8) or (p.get(i + 2).toInt() and 255) } }

    private fun image(name: String, w: Int = 20, h: Int = 20) = File(app.filesDir, name).also { f ->
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas(bm).drawColor(Color.GRAY)
        FileOutputStream(f).use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /** Contesta lo último que se pidió a otra app. */
    private fun answer(a: MainActivity, uri: Uri?) {
        val r = shadowOf(a).nextStartedActivityForResult
        a.activityResultRegistry.dispatchResult(r.requestCode, if (uri != null) Activity.RESULT_OK else Activity.RESULT_CANCELED, uri?.let { Intent().setData(it) })
        idle()
    }

    // ---------- los selectores ----------

    @Test fun unaImagenComoCapaDesdeElSelector() {
        val m = model(); val a = start().get(); m.start("Prueba")
        a.openImage(true); answer(a, null)
        assertEquals("cancelar no hace nada", 1, m.doc!!.layers.size); assertNull(m.busy)
        a.openImage(true); answer(a, Uri.fromFile(image("foto.png")))
        m.waitFor("la capa") { m.doc?.layers?.size == 2 }
        a.openImage(false); answer(a, Uri.fromFile(image("otra.png", 33, 44)))
        m.waitFor("el dibujo nuevo") { m.doc?.w == 33 }
        assertEquals(2, m.store.list().size + if (m.saved) 0 else 1)
    }

    /** Un video, desde el selector: en el dibujo abierto o en uno nuevo, como se pidió, aunque Android cierre la app mientras tanto. */
    @Test fun unVideoDesdeElSelector() {
        val m = model(); val c = start(); val a = c.get(); m.start("Prueba")
        m.film.opener = { PaintedVideo() }
        a.openVideo(true); assertEquals(listOf("video/*"), shadowOf(a).peekNextStartedActivityForResult().intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList())
        answer(a, null); m.settle(); assertNull(m.film.clip); assertNull(m.busy)
        a.openVideo(false); answer(a, Uri.fromFile(image("paseo.mp4"))); m.waitFor("el video") { m.film.clip != null }
        assertFalse(m.film.clip!!.into); assertEquals("video", m.dialog); m.film.choose(false)
        a.openVideo(true); val code = shadowOf(a).nextStartedActivityForResult.requestCode
        val state = Bundle(); c.pause().stop().saveInstanceState(state); m.settle()
        MainActivity.Holder.model = null
        val b = model(); b.film.opener = { PaintedVideo() }
        val d = Robolectric.buildActivity(MainActivity::class.java).create(state)
        b.docs.restore(state.getString("dibujo")!!)
        d.start().restoreInstanceState(state)
        d.get().activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.fromFile(image("paseo.mp4"))))
        d.resume(); b.canvas()
        b.waitFor("el video") { b.film.clip != null }; assertTrue("en el dibujo que estaba abierto", b.film.clip!!.into)
        b.film.choose(true); b.waitFor("la animación") { b.busy == null && b.film.anim != null }
        assertEquals("Prueba", b.doc!!.name); assertEquals(listOf("Video", "Capa 1"), b.doc!!.layers.map { it.name })
    }

    /** Una animación queda en la carpeta de lo que es, o pasa a otra app. Si no se puede, un aviso dice qué hacer. */
    @Test fun exportarUnaAnimacion() {
        val media = Robolectric.setupContentProvider(TwoVersionsTest.Media::class.java, "media")
        val m = model(); val a = start().get(); m.start("Mi baile")
        m.film.begin(AnimStart.ACTIVE); m.film.add(); m.waitFor("la animación") { m.film.anim?.frames?.size == 2 }
        var full = false
        m.store.video = { f, w, h, _ -> object : FilmFile {
            override fun add(px: ByteBuffer, ticks: Int) { if (full) throw Problem("No hay lugar."); f.appendText("$w×$h ") }
            override fun finish() {}
            override fun close() {}
        } }
        fun export(k: FilmKind, share: Boolean) { a.exportFilm(FilmWay(k, 80, 60, true, 2), share); assertEquals("Exportando la animación…", m.busy); m.waitFor("que termine") { m.busy == null }; assertNull(m.busyStop) }
        for ((k, said) in listOf(FilmKind.VIDEO to "Video guardado en Películas › Trazo", FilmKind.GIF to "GIF guardado en Imágenes › Trazo", FilmKind.FRAMES to "Cuadros guardados en Descargas › Trazo")) { export(k, false); assertEquals(said, m.toast) }
        assertEquals(listOf("Mi baile.mp4", "Mi baile.gif", "Mi baile.zip"), media.names)
        assertEquals("los dos cuadros, dos veces", "80×60 80×60 80×60 80×60 ", File(app.cacheDir, "media-1").readText())
        assertEquals("GIF89a", File(app.cacheDir, "media-2").readBytes().decodeToString(0, 6))
        export(FilmKind.VIDEO, true)
        @Suppress("DEPRECATION") val send = shadowOf(a).nextStartedActivity.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND to "video/mp4", send.action to send.type)
        full = true; export(FilmKind.VIDEO, false)
        assertEquals("No se pudo exportar la animación" to "No hay lugar.", m.notice?.title to m.notice?.text); assertEquals(3, media.names.size)
    }

    /** «Compartir» un video con Trazo: un dibujo nuevo, que se llama como el video. «Atrás» deja de leerlo. */
    @Test fun unVideoDeOtraApp() {
        val m = model(); val c = start(); m.start("Prueba")
        val here = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1)
        m.film.opener = { PaintedVideo { if (it == 4) { here.countDown(); go.await(8, java.util.concurrent.TimeUnit.SECONDS) } } }
        File(app.cacheDir, "share").mkdirs(); val f = image("paseo.mp4").copyTo(File(app.cacheDir, "share/Mi paseo.mp4"), true)
        forgetSharedFolders()
        c.newIntent(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", f)))
        m.waitFor("el video") { m.film.clip != null }
        assertEquals("Mi paseo", m.film.clip!!.name); assertFalse(m.film.clip!!.into)
        m.film.choose(true)
        val t0 = System.currentTimeMillis()
        // (de a una tarea: el anillo que gira mientras se espera no termina nunca)
        while (here.count > 0) { assertTrue("no empezó a leer", System.currentTimeMillis() - t0 < 8000); shadowOf(Looper.getMainLooper()).runOneTask() }
        c.get().onBackPressedDispatcher.onBackPressed(); assertEquals("Cancelando…", m.busy); go.countDown()
        m.waitFor("el dibujo de antes") { m.busy == null && m.doc != null }
        assertEquals("Prueba", m.doc!!.name); assertNull(m.film.anim); assertEquals(1, m.store.list().size + if (m.saved) 0 else 1)
    }

    /** Con un tipo que este Android no usa para «.psd», un segundo PSD con el mismo nombre quedaría «Prueba.psd (1)», sin su terminación. */
    @Test fun losArchivosConservanSuTerminacion() {
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("psd", "image/x-photoshop")
        val m = model(); val a = start().get(); m.start("Prueba")
        fun asked(run: () -> Unit) = run { run(); shadowOf(a).nextStartedActivityForResult.intent.let { it.type to it.getStringExtra(Intent.EXTRA_TITLE) } }
        assertEquals("image/x-photoshop" to "Prueba.psd", asked { a.exportPsd() })
        // el que Android no conoce, con el tipo general
        assertEquals("application/octet-stream" to "Prueba.trazo", asked { a.saveProject() })
    }

    /** Mientras se elige la imagen (o se saca la foto), Android cierra la app: al volver, va al mismo dibujo, como capa. */
    @Test fun siAndroidCierraLaAppMientrasSeEligeNoSePierde() {
        val m = model(); val c = start(); m.start("Prueba")
        m.act { it.fillLayer(0x336699) }; m.settle()
        c.get().openImage(true)
        val code = shadowOf(c.get()).nextStartedActivityForResult.requestCode
        val state = Bundle()
        c.pause().stop().saveInstanceState(state); m.settle(); assertTrue(m.saved)
        // la app nueva, sin nada en la memoria
        MainActivity.Holder.model = null
        val b = AppModel(app, MesaGpu()).also { models.add(it) }
        // (el modelo lo crea la actividad: se le cambia la GPU por una que ande)
        MainActivity.Holder.model = b
        val c2 = Robolectric.buildActivity(MainActivity::class.java).create(state)
        b.docs.restore(state.getString("dibujo")!!)
        c2.start().restoreInstanceState(state)
        c2.get().activityResultRegistry.dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.fromFile(image("foto.png"))))
        c2.resume()
        b.canvas()
        b.waitFor("la capa") { b.doc?.layers?.size == 2 }
        assertEquals("Prueba", b.doc!!.name); assertEquals(0x336699, b.colors()[0]); assertEquals("Imagen", b.doc!!.layers[1].name)
        assertEquals(1, b.store.list().size)
    }

    /** Desde la galería, la foto es un dibujo nuevo; con un dibujo abierto, una capa. */
    @Test fun laFotoDeLaCamara() {
        forgetSharedFolders()
        val m = model(); val a = start().get()
        fun shoot() {
            a.takePhoto()
            val r = shadowOf(a).nextStartedActivityForResult
            @Suppress("DEPRECATION") val out = r.intent.getParcelableExtra<Uri>(android.provider.MediaStore.EXTRA_OUTPUT)!!
            assertTrue("$out", out.path!!.contains("foto-"))
            // la cámara escribe ahí
            val f = File(File(app.cacheDir, "camera"), out.lastPathSegment!!)
            image("x.png", 30, 10).copyTo(f, true)
            shadowOf(app.contentResolver).registerInputStream(out, f.inputStream())
            a.activityResultRegistry.dispatchResult(r.requestCode, Activity.RESULT_OK, null); idle()
        }
        shoot(); m.canvas()
        m.waitFor("el dibujo") { m.doc != null }
        assertEquals("Foto", m.doc!!.name); assertEquals(30 to 10, m.doc!!.w to m.doc!!.h)
        val n = m.doc!!.layers.size
        shoot(); m.waitFor("la capa") { m.doc?.layers?.size == n + 1 }
        // al salir de la app queda guardado: un solo dibujo, con la segunda foto adentro
        m.onStop(); m.settle(); assertEquals(listOf("Foto"), m.store.list().map { it.name })
    }

    // ---------- otra app ----------

    /** Al volver desde «recientes», Android repite el pedido con que se abrió la app: no se importa otra vez. */
    @Test fun volverDesdeRecientesNoImportaOtraVez() {
        val uri = Uri.fromFile(image("foto.png", 33, 44))
        val m = model(); start(Intent(Intent.ACTION_VIEW, uri)); m.canvas()
        assertEquals(33, m.doc!!.w)
        val b = model()
        start(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        repeat(4) { b.settle() }
        assertEquals(Screen.GALLERY, b.screen); assertNull(b.doc)
    }

    @Test fun algoQueMandaOtraAppMientrasSeDibuja() {
        val m = model(); val c = start(); m.start("Prueba"); m.act { it.fillLayer(0x336699) }; m.settle()
        c.newIntent(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, Uri.fromFile(image("foto.png", 33, 44))))
        m.waitFor("la imagen") { m.doc?.w == 33 }
        // lo que se estaba dibujando quedó guardado
        val d = m.store.list().first { it.name == "Prueba" }
        m.openDrawing(d.id); m.waitFor("el de antes") { m.doc?.name == "Prueba" }; m.settle()
        assertEquals(listOf(0x336699), m.colors())
        // un pedido sin archivo no hace nada
        c.newIntent(Intent(Intent.ACTION_SEND)); c.newIntent(Intent(Intent.ACTION_VIEW)); m.settle()
        assertEquals("Prueba", m.doc!!.name); assertNull(m.busy)
    }

    // ---------- de una versión a la otra ----------

    @Test fun elDibujoPasaALaCompletaConLoQueEstabaAMedias() {
        val m = model(); val a = start().get(); m.start("Con / raro")
        m.act { it.fillLayer(0x808080) }; m.settle()
        m.studio.adjustStart(AdjKind.INVERT); m.settle()
        a.openFull(true)
        m.waitFor("la completa") { a.isFull }
        assertEquals(Screen.GALLERY, m.screen); assertNull(m.busy); assertNull(m.doc)
        val web = a.studio!!.web!!; val sw = shadowOf(web)
        sw.webViewClient.onPageFinished(web, FullStudio.START)
        val js = sw.lastEvaluatedJavascript.replace("\\/", "/")
        assertTrue(js, js.startsWith("window.trazoRecibir&&trazoRecibir(") && js.endsWith(",\"Con _ raro.trazo\")"))
        val url = Uri.parse(js.substringAfter("trazoRecibir(\"").substringBefore('"'))
        val j = JSONObject(String(a.studio!!.serve(url)!!.data.use { it.readBytes() }))
        assertEquals("Con / raro", j.getString("name")); assertEquals(1, j.getJSONArray("layers").length())
        // al leerlo, la página avisa y la copia se borra
        a.studio!!.let { (shadowOf(it.web!!).getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge).soltar(url.toString()) }
        assertEquals(404, a.studio!!.serve(url)!!.statusCode)
        // y de vuelta, como lo entrega la página si allá cambió: es el mismo dibujo
        val f = File(File(app.cacheDir, "web/abc").also { it.mkdirs() }, "vuelta.trazo").also {
            it.writeText(j.put("name", "De vuelta").put("passes", j.getString("passes") + ",completa1").toString())
        }
        a.showTablet(f); m.canvas()
        assertFalse(a.isFull); assertEquals("De vuelta", m.doc!!.name); assertEquals(listOf(0x7F7F7F), m.colors())
        assertFalse(f.exists()); assertFalse(f.parentFile!!.exists())
        m.onStop(); m.settle(); assertEquals(listOf("De vuelta"), m.store.list().map { it.name })
    }

    /** Con una WebView sin actualizar, a la página le faltan cosas del navegador y quedaría rota: se dice qué pasa y se sigue aquí. */
    @Test fun unaWebViewMuyVieja() {
        val before = WebSettings.getDefaultUserAgent(app)
        fun agent(v: String) = ShadowWebSettings.setDefaultUserAgent("Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/$v Safari/537.36")
        try {
            agent("74.0.3729.185")
            assertEquals(74, FullStudio.chrome(app))
            val m = model(); val a = start().get(); m.start("Con cambios")
            m.act { it.fillLayer(0x336699) }; m.settle()
            a.openFull(true); m.settle()
            assertEquals("notice", m.dialog); assertFalse(a.isFull); assertNull(a.studio); assertNull(m.busy)
            assertTrue(m.notice!!.text, "88 o más nuevo" in m.notice!!.text && "tiene el 74" in m.notice!!.text)
            // el dibujo sigue abierto, como estaba
            assertEquals(Screen.CANVAS, m.screen); assertEquals("Con cambios", m.doc!!.name); assertEquals(listOf(0x336699), m.colors())
            // actualizada, abre
            m.dialog = null; agent("88.0.4324.93")
            a.openFull(false); m.waitFor("la completa") { a.isFull }; assertNull(m.dialog)
        } finally { ShadowWebSettings.setDefaultUserAgent(before) }
    }

    /** La app se cerró en la versión completa, y ahora esa no se puede abrir: arranca en la versión tablet, con el aviso. */
    @Test fun abrirLaAppConUnaWebViewMuyVieja() {
        val before = WebSettings.getDefaultUserAgent(app)
        try {
            ShadowWebSettings.setDefaultUserAgent("Mozilla/5.0 (Linux; Android 10; K; wv) Chrome/83.0.4103.106 Safari/537.36")
            val m = model(); m.setPref("modo", "completa")
            val a = start().get(); idle()
            assertFalse(a.isFull); assertEquals("tablet", m.pref("modo", "completa")); assertEquals(Screen.GALLERY, m.screen); assertEquals("notice", m.dialog)
        } finally { ShadowWebSettings.setDefaultUserAgent(before) }
    }

    // ---------- la página que se cierra ----------

    private class Host : FullStudio.Host {
        val said = ArrayList<String>(); var tablet = 0
        override fun webImmersive(on: Boolean) {}
        override fun showTablet(project: File?) { tablet++ }
        override fun pickForWeb(mimes: Array<String>, multiple: Boolean, done: (Array<Uri>?) -> Unit) = done(null)
        override fun openOutside(uri: Uri) {}
        override fun say(msg: String) { said += msg }
    }
    private val prefs get() = app.getSharedPreferences("trazo", Context.MODE_PRIVATE)
    private fun FullStudio.crash() { val w = web!!; assertTrue(shadowOf(w).webViewClient.onRenderProcessGone(w, null)) }
    private fun FullStudio.url() = shadowOf(web!!).lastLoadedUrl

    /** Si la página se cierra cada vez que vuelve al dibujo, no se insiste sin parar: primero el inicio, y después la versión tablet. */
    @Test fun unaPaginaQueSeCierraSinParar() {
        prefs.edit().putBoolean("web.enEditor", true).commit()
        val h = Host(); val st = FullStudio(ContextWrapper(app), h); st.show()
        assertEquals(FullStudio.START + "?reanudar=1", st.url())
        st.crash(); assertEquals("se intenta otra vez", FullStudio.START + "?reanudar=1", st.url())
        st.crash(); assertEquals("después, el inicio", FullStudio.START, st.url())
        assertEquals("No se pudo volver a abrir el dibujo: quizás no alcanza la memoria. Sigue guardado en el inicio.", h.said.last())
        assertEquals(0, h.tablet)
        st.crash()
        assertEquals("y si ni el inicio dura, la versión tablet", 1, h.tablet); assertNull(st.web)
        // al volver se empieza de nuevo
        st.show(); assertEquals(FullStudio.START + "?reanudar=1", st.url())
        // si dura un rato, la cuenta vuelve a cero
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(21))
        assertEquals(0, prefs.getInt("web.intentos", -1))
        st.crash(); assertEquals(FullStudio.START + "?reanudar=1", st.url())
        st.destroy()
    }

    /** Aunque se cierre la app entera junto con la página, la cuenta sigue. */
    @Test fun unaPaginaQueSeLlevaLaApp() {
        prefs.edit().putBoolean("web.enEditor", true).commit()
        FullStudio(ContextWrapper(app), Host()); FullStudio(ContextWrapper(app), Host())
        val h = Host(); val st = FullStudio(ContextWrapper(app), h)
        assertEquals(FullStudio.START, st.url()); assertEquals(1, h.said.size)
        st.pause(); assertEquals("salir bien de la app cuenta como que anduvo", 0, prefs.getInt("web.intentos", -1))
    }

    /** «Atrás» cierra lo que esté abierto, de a uno; recién cuando no queda nada sale del dibujo. */
    @Test fun atrasCierraLoQueEsteAbierto() {
        val m = model(); val a = start().get(); m.start("Prueba")
        m.act { it.fillLayer(0x336699) }; m.settle()
        fun back() { a.onBackPressedDispatcher.onBackPressed(); idle(); m.settle() }
        m.selectTool("transform"); m.waitFor("transformar") { m.studio.xfQuad != null }
        m.studio.flipX(); m.studio.pop = "layers"; idle()
        back(); assertNull("el panel", m.studio.pop); assertEquals("transform", m.tool)
        back(); assertEquals("la herramienta, como «Listo»", "paint", m.tool); assertNull(m.studio.xfQuad); assertEquals("se puede deshacer", "Transformar", m.rt.get { it.info().undoLabel })
        assertEquals(Screen.CANVAS, m.screen)
        back(); m.waitFor("la galería") { m.screen == Screen.GALLERY && m.saved }
    }

    /** «Atrás» detiene la animación antes de salir del dibujo; y al esconder la app o si falta memoria, se suelta lo que no hace falta. */
    @Test fun atrasDetieneLaAnimacion() {
        val m = model(); val c = start(); val a = c.get(); m.start("Prueba")
        m.act { e -> e.animate(AnimStart.ACTIVE); for (i in 1..4) { e.addFrame(); e.fillLayer(0x111111 * i) } }; m.settle()
        fun play() { m.film.play(); m.waitFor("que se reproduzca") { m.film.playing?.ready == 1f } }
        play(); a.onBackPressedDispatcher.onBackPressed(); m.settle()
        assertNull(m.film.playing); assertEquals(Screen.CANVAS, m.screen)
        play()
        @Suppress("DEPRECATION") a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL); m.settle()
        assertNotNull("sigue, con menos memoria", m.film.playing)
        c.pause().stop(); m.settle(); assertNull(m.film.playing); m.later(3000); assertTrue(m.saved)
        c.start().resume(); a.onBackPressedDispatcher.onBackPressed()
        m.waitFor("la galería") { m.screen == Screen.GALLERY }
    }

    /** La hora y la batería se leen: oscuras sobre la interfaz clara, y claras sobre la oscura y sobre la versión completa. */
    @Test fun laHoraSeLeeSobreLaInterfazClara() {
        val m = model(); val a = start().get(); m.settle(); idle()
        fun dark() = WindowCompat.getInsetsController(a.window, a.window.decorView).let { listOf(it.isAppearanceLightStatusBars, it.isAppearanceLightNavigationBars).distinct().single() }
        try {
            assertFalse(dark())
            Th.light = true; idle(); assertTrue(dark())
            a.openFull(false); m.waitFor("la completa") { a.isFull }; idle(); assertFalse("la completa es siempre oscura", dark())
            a.showTablet(null); idle(); assertTrue(dark())
        } finally { Th.light = false }
        idle(); assertFalse(dark())
    }

    /** Pasar de una versión a la otra no cambia el color con el que se dibuja ni la pantalla completa. */
    @Test fun elColorYLaPantallaCompletaSonLosMismos() {
        val m = model(); val a = start().get(); m.settle()
        fun page() = shadowOf(a.studio!!.web!!)
        fun loaded() = page().webViewClient.onPageFinished(a.studio!!.web!!, FullStudio.START)
        fun js() = page().lastEvaluatedJavascript
        m.setColor(0x3366CC); m.fullscreen = true
        a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        assertTrue(a.studio!!.immersive); assertNull("todavía está cargando", js())
        loaded(); assertEquals("window.trazoEntrar&&trazoEntrar('#3366cc',true,'')", js())
        // si la página se cierra sola y se vuelve a abrir, ya recuerda su color
        a.studio!!.crash(); loaded(); assertEquals("window.trazoEntrar&&trazoEntrar('',true,'')", js())
        // el botón de la página, y volver con otro color
        val b = page().getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge
        b.setImmersive(false); idle(); assertFalse(m.fullscreen); assertFalse(a.studio!!.immersive)
        b.color("#AA2233"); b.color("rojo"); b.color(null); b.modo("tablet"); idle()
        assertFalse(a.isFull); assertEquals(0xAA2233, m.color); assertEquals(0xAA2233, m.rt.get { it.color })
        // y otra vez allá, con la página ya abierta
        m.setColor(0x000F0F); m.fullscreen = true; a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        assertEquals("window.trazoEntrar&&trazoEntrar('#000f0f',true,'')", js())
    }

    /** Lo que hace el botón del lápiz se elige una vez para las dos versiones. */
    @Test fun elBotonDelLapizHaceLoMismoEnLasDos() {
        val m = model(); val a = start().get(); m.settle()
        a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        val page = shadowOf(a.studio!!.web!!); page.webViewClient.onPageFinished(a.studio!!.web!!, FullStudio.START)
        fun js() = page.lastEvaluatedJavascript
        // nunca se eligió: la página cuenta lo que tenía
        assertNull(m.penButtonChosen); assertTrue(js(), js().endsWith(",'')"))
        // elegir lo mismo que hacía sin elegirlo también es elegir
        m.choosePenButton("pick"); assertEquals("pick", m.penButtonChosen)
        val b = page.getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge
        b.boton("smudge"); idle(); assertEquals("smudge", m.penButton)
        for (x in listOf("otra", "", null)) { b.boton(x); idle(); assertEquals("smudge", m.penButton) }
        // y lo que se elige en la versión tablet le llega al volver a ella
        b.modo("tablet"); idle(); m.choosePenButton("undo"); a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        assertTrue(js(), js().endsWith(",'undo')"))
        // se recuerda, también el menú radial, que es solo de ella
        b.boton("radial"); idle(); m.settle()
        val n = model(); assertEquals("radial" to "radial", n.penButton to n.penButtonChosen); assertEquals("color", PenActions.of(n.penButton).id)
    }

    /** El lápiz a la versión completa: sin el botón, que el navegador se guardaría, y con la tecla Meta. En el aire, la app se lo cuenta. */
    @Test fun elBotonDelLapizEnLaVersionCompleta() {
        val m = model(); val a = start().get(); m.settle()
        a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        val web = a.studio!!.web!!; val page = shadowOf(web); val got = ArrayList<List<Any>>(); val win = a.window.decorView
        fun note(e: MotionEvent) = got.add(listOf(e.action, e.buttonState, e.metaState and KeyEvent.META_META_ON != 0, e.x))
        // (el navegador de estas pruebas es de mentira y no toma su lugar solo: debajo de las barras del sistema)
        web.left = 30; web.top = 40; web.right = a.studio!!.root.width; web.bottom = a.studio!!.root.height
        web.setOnTouchListener { _, e -> note(e) }; web.setOnHoverListener { _, e -> note(e) }; web.setOnGenericMotionListener { _, e -> note(e) }
        val s = MotionEvent.BUTTON_STYLUS_PRIMARY
        fun air(action: Int, x: Float, t: Long, b: Int) { win.dispatchGenericMotionEvent(penEvent(action, Tip(x, 300f, t), b)); idle() }
        air(MotionEvent.ACTION_HOVER_ENTER, 200f, 0, 0); air(MotionEvent.ACTION_HOVER_MOVE, 210f, 10, s)
        assertNull("la página todavía no cargó", page.lastEvaluatedJavascript)
        air(MotionEvent.ACTION_HOVER_MOVE, 215f, 100, 0)
        page.webViewClient.onPageFinished(web, FullStudio.START)
        val at = IntArray(2).also(web::getLocationInWindow); assertEquals(listOf(30, 40), at.toList())
        air(MotionEvent.ACTION_HOVER_MOVE, 220f, 200, s)
        assertEquals("window.trazoLapiz&&trazoLapiz(true,false,${220f - at[0]},${300f - at[1]})", page.lastEvaluatedJavascript)
        air(MotionEvent.ACTION_BUTTON_RELEASE, 221f, 300, 0)
        assertEquals("window.trazoLapiz&&trazoLapiz(false,true,${221f - at[0]},${300f - at[1]})", page.lastEvaluatedJavascript)
        assertEquals("nada en el aire le parece un clic", setOf(0 to false), got.map { it[1] to it[2] }.toSet())
        assertFalse(MotionEvent.ACTION_BUTTON_RELEASE in got.map { it[0] })
        air(MotionEvent.ACTION_HOVER_EXIT, 221f, 310, 0); got.clear()
        // los números de Samsung, por donde los mande cada Android
        win.dispatchGenericMotionEvent(penEvent(211, Tip(230f, 300f, 400), s)); win.dispatchTouchEvent(penEvent(213, Tip(240f, 300f, 410), s, down = 400)); win.dispatchGenericMotionEvent(penEvent(212, Tip(240f, 300f, 420), 0, down = 400))
        assertEquals(listOf(listOf(0, 0, true, 230f - at[0]), listOf(2, 0, true, 240f - at[0]), listOf(1, 0, true, 240f - at[0])), got)
        // un trazo sin el botón llega como siempre
        got.clear(); win.dispatchTouchEvent(penEvent(MotionEvent.ACTION_DOWN, Tip(230f, 300f, 600))); assertEquals(listOf<Any>(0, 0, false, 230f - at[0]), got.single())
    }

    /** De la tableta al lienzo, en la versión tablet: con los números de Samsung y sin tocar la pantalla. */
    @Test fun elBotonDelLapizEnLaVersionTablet() {
        val m = model(); val a = start().get(); m.start("Prueba"); idle()
        val win = a.window.decorView; val x = win.width / 2f; val y = win.height / 2f; val s = MotionEvent.BUTTON_STYLUS_PRIMARY
        m.choosePenButton("swap"); m.setColor(0xFF0000); m.setBg(0x0000FF); idle()
        var t = 1000L
        fun colors() = m.color to m.bgColor
        fun air(b: Int) { t += 100; win.dispatchGenericMotionEvent(penEvent(MotionEvent.ACTION_HOVER_MOVE, Tip(x, y, t), b)); idle() }
        fun touch() { for (n in listOf(211, 212)) { t += 10; win.dispatchGenericMotionEvent(penEvent(n, Tip(x, y, t), s, down = t)); idle() }; m.settle() }
        touch(); assertEquals("al tocar", 0x0000FF to 0xFF0000, colors())
        air(0); air(s); assertEquals("en el aire, todavía no", 0x0000FF to 0xFF0000, colors()); air(0); assertEquals("al soltarlo", 0xFF0000 to 0x0000FF, colors())
        air(s); touch(); air(0); assertEquals("si toca, una sola vez", 0x0000FF to 0xFF0000, colors())
        // la rueda se abre en la punta (se cierra antes de que se dibuje: se anima sin parar, y el reloj de la prueba no terminaría nunca)
        m.choosePenButton("color"); air(s); assertNull(m.wheelAt); t += 100; StageBox.x = 24f; StageBox.y = 48f
        win.dispatchGenericMotionEvent(penEvent(MotionEvent.ACTION_HOVER_MOVE, Tip(x, y, t), 0))
        val at = m.wheelAt; val want = x - StageBox.x to y - StageBox.y; m.wheelAt = null; idle()
        assertEquals(want, at)
    }

    /** Al abrir la app en la versión completa, la página sigue con el último color que se usó en ella. */
    @Test fun alAbrirEnLaCompletaNoLeCambiaElColor() {
        val m = model(); m.setPref("modo", "completa"); m.setColor(0x3366CC); m.fullscreen = true
        val a = start().get(); m.waitFor("la completa") { a.isFull }; idle()
        val w = a.studio!!.web!!; shadowOf(w).webViewClient.onPageFinished(w, FullStudio.START)
        assertEquals("window.trazoEntrar&&trazoEntrar('',true,'')", shadowOf(w).lastEvaluatedJavascript)
    }

    /** Quien solo tenía en pantalla completa la versión completa la sigue teniendo, ahora en las dos. */
    @Test fun laPantallaCompletaDeAntesSeConserva() {
        prefs.edit().putBoolean("web.imm", true).commit(); assertTrue(model().fullscreen)
        prefs.edit().putBoolean("full", false).commit(); assertFalse("manda la que se eligió", model().fullscreen)
    }

    /** En pantalla completa, lo que el sistema abre encima (la cortina de avisos, un menú suyo) hace volver las barras: la página no se mueve. */
    @Test fun loQueAbreElSistemaNoMueveLaPagina() {
        val m = model(); val c = start().windowFocusChanged(true); val a = c.get(); m.settle()
        a.openFull(false); m.waitFor("la completa") { a.isFull }; idle()
        val root = a.studio!!.root
        fun bars(px: Int, keys: Int = 0): Pair<Int, Int> {
            val i = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px, 0, 0)).setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keys)).build()
            root.dispatchApplyWindowInsets(i.toWindowInsets()!!); idle()
            return root.paddingTop to root.paddingBottom
        }
        assertEquals("con las barras a la vista, se aparta de ellas", 48 to 0, bars(48))
        (shadowOf(a.studio!!.web!!).getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge).setImmersive(true); idle()
        assertEquals(0 to 0, bars(0))
        c.windowFocusChanged(false); idle(); assertEquals("con algo encima", 0 to 0, bars(48))
        c.windowFocusChanged(true); idle(); assertEquals("el teclado sí la achica", 0 to 700, bars(0, 700))
    }

    /** En segundo plano, Android cierra la página para tener memoria: no se vuelve a abrir hasta que se vuelve. */
    @Test fun siSeCierraEnSegundoPlanoSeAbreAlVolver() {
        val h = Host(); val st = FullStudio(ContextWrapper(app), h); st.show()
        st.pause(); st.crash()
        assertNull(st.web); assertTrue(h.said.isEmpty())
        st.resume(); assertNotNull(st.web); assertTrue("sin avisos: no pasó nada raro", h.said.isEmpty())
        // lo mismo mientras se usa la versión tablet
        st.hide(); st.crash(); assertNull(st.web); st.resume(); assertNull("todavía no se ve", st.web); st.show(); assertNotNull(st.web)
    }

    @Test fun unaEntregaCortadaNoDejaArchivos() {
        val st = FullStudio(ContextWrapper(app), Host()); st.show()
        val b = st.Bridge()
        val id = b.begin("a.png", "image/png", "save"); assertTrue(b.chunk(id, "AAAA"))
        assertFalse("un pedazo roto la corta", b.chunk(id, "A")); assertFalse(b.chunk(id, "AAAA")); assertTrue(b.end(id).startsWith("error"))
        val id2 = b.begin("b.png", "image/png", "save"); b.chunk(id2, "AAAA"); st.crash()
        assertTrue(b.end(id2).startsWith("error"))
        assertTrue(File(app.cacheDir, "web").walkTopDown().none { it.isFile })
        val long = FullStudio.safeName("ñ".repeat(300) + ".trazo")
        assertTrue(long, long.toByteArray().size in 190..200 && long.endsWith(".trazo")); assertEquals("archivo", FullStudio.safeName(".."))
        assertEquals("", ShadowToast.getTextOfLatestToast().orEmpty())
    }
}
