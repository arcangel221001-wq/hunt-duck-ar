package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.math.abs

/** Lo que entra y sale de la app (.trazo, imágenes y PSD), con el motor de verdad. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ArchivosTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val m by lazy { AppModel(app, MesaGpu()) }
    private val opener by lazy { Opener(app, m) }
    private val tmp = File(System.getProperty("java.io.tmpdir"), "archivos-${System.nanoTime()}").also { it.mkdirs() }

    @After fun close() { m.settle(); m.close(); m.rt.join(5000); tmp.deleteRecursively() }

    private fun canvas() { m.waitFor("el lienzo") { m.screen == Screen.CANVAS && m.busy == null }; m.rt.setSurface(fakeSurface(), 400, 300); m.waitFor("el dibujo") { m.doc != null }; m.settle() }
    private fun newDrawing(w: Int, h: Int, name: String = "Prueba") { m.newDrawing(w, h, 72f, 0xFFFFFF, name); canvas() }
    private fun rect(x0: Int, y0: Int, x1: Int, y1: Int, rgb: Int) {
        m.act { e -> e.selectRect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), SelMode.REPLACE); e.fillLayer(rgb); e.selectNone() }
        m.settle()
    }
    private fun bytes(b: java.nio.ByteBuffer) = ByteArray(b.limit()).also { b.position(0); b.get(it); b.position(0) }
    private fun export(): ByteArray { val o = ByteArrayOutputStream(); m.store.io.submit { m.store.exportTrazo { o } }.get(); return o.toByteArray() }
    private fun file(name: String, b: ByteArray) = File(tmp, name).also { it.writeBytes(b) }
    private fun import(b: ByteArray) { m.importDoc("Abriendo…") { m.store.importTrazo(b.inputStream()) }; m.waitFor("terminar") { m.busy == null }; m.settle() }

    /** Todo lo de un dibujo que se puede comparar: sus datos y los píxeles de sus capas. */
    private class All(val doc: List<Any?>, val layers: List<List<Any?>>, val px: List<List<Byte>>)
    /** Un JSON siempre escrito igual (las claves en orden, sin lo que está apagado). */
    private fun text(s: String?): String {
        fun t(v: Any?): String = when (v) {
            is JSONObject -> v.keys().asSequence().sorted().filter { !(it == "em" && v.get(it) == false) }.joinToString(",", "{", "}") { "$it:${t(v.get(it))}" }
            is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { t(v.get(it)) }
            else -> v.toString()
        }
        return if (s == null) "{}" else t(JSONObject(s))
    }
    private fun all() = m.rt.get { e ->
        val d = e.doc
        All(listOf(d.name, d.w, d.h, d.dpi, d.paper, d.paperOn, d.cur),
            d.layers.map { listOf(it.name, it.opacity, it.visible, it.blend, it.lockAlpha, it.clip, it.locked, it.mask != null, it.mask != null && it.maskOn, text(it.extra), text(it.source)) },
            d.layers.flatMap { listOfNotNull(bytes(it.tex.read()).toList(), it.mask?.let { m -> bytes(m.read()).toList() }) })
    }

    /** Un dibujo con de todo. */
    private fun sample() {
        newDrawing(70, 50, "Con «de todo» \"y\" 🎨")
        rect(0, 0, 40, 50, 0x336699)
        m.act { it.addLayer() }; rect(10, 10, 60, 30, 0xCC2200)
        m.act { e ->
            val l = e.doc.curLayer
            e.setProps(l.id) { it.name = "Máscara\\ y \u00e1cento"; it.opacity = .4f; it.blend = Blend.MULTIPLY }
            // el motor de esta versión no crea máscaras: se pone una como las que llegan de la versión completa
            e.appendLayer(LoadedLayer("De la completa", .75f, false, Blend.of("screen"), true, true, l.tex.read(),
                Images.solid(70, 50).also { b -> for (i in 0 until 70 * 20) b.putInt(i * 4, 0xFF404040.toInt()) }, false,
                """{"fx":[{"t":"sombra","x":4}],"em":true,"raro":{"a":[1,2]}}""", true, """{"text":{"t":"Hola","size":24}}"""))
            e.finishDoc(1)
            e.setPaper(0xFFEEDD, false); e.setDpi(300f)
        }
        m.settle()
    }

    private fun same(a: All, b: All) {
        assertEquals(a.doc, b.doc); assertEquals(a.layers.joinToString("\n"), b.layers.joinToString("\n"))
        assertEquals(a.px.size, b.px.size)
        for (i in a.px.indices) {
            var worst = 0
            for (k in a.px[i].indices) worst = maxOf(worst, abs((a.px[i][k].toInt() and 255) - (b.px[i][k].toInt() and 255)))
            // el PNG guarda los colores sin premultiplicar: puede cambiar por redondeo
            assertTrue("imagen $i: $worst", worst <= 1)
        }
    }

    // ---------- .trazo ----------

    @Test fun unProyectoVaYVuelveIgual() {
        sample()
        val a = all()
        val b = export()
        import(b); canvas()
        same(a, all())
        assertNull(m.dialog); assertNull(m.toast)
        // y del disco también
        val id = m.rt.get { it.doc.id }
        m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        m.openDrawing(id); canvas()
        same(a, all())
        assertEquals("quedan los dos", 2, m.store.list().size)
        assertTrue("no quedan archivos sueltos", m.store.importDir.listFiles().orEmpty().isEmpty() && app.cacheDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun elTrazoTieneLoQueEsperaLaVersionCompleta() {
        sample()
        val j = JSONObject(String(export()))
        assertEquals("trazo", j.getString("app")); assertEquals(2, j.getInt("v"))
        assertEquals("#ffeedd", j.getString("paper")); assertFalse(j.getBoolean("paperOn")); assertEquals(300.0, j.getDouble("dpi"), 0.0)
        assertEquals(1, j.getInt("cur")); assertEquals(70, j.getInt("w")); assertEquals(50, j.getInt("h"))
        assertTrue(j.getLong("created") > 0 && j.getLong("updated") > 0)
        val l = j.getJSONArray("layers")
        assertEquals(3, l.length())
        for (i in 0 until 3) for (k in listOf("id", "name", "a", "op", "vis", "blend", "lock", "clip", "em", "text", "fx", "d3", "mask", "png"))
            assertTrue("falta $k en la capa $i", l.getJSONObject(i).has(k))
        val c = l.getJSONObject(2)
        assertEquals("Hola", c.getJSONObject("text").getString("t")); assertEquals("sombra", c.getJSONArray("fx").getJSONObject(0).getString("t"))
        assertTrue(c.getBoolean("em")); assertEquals(2, c.getJSONObject("raro").getJSONArray("a").length())
        assertFalse(c.getJSONObject("mask").getBoolean("on")); assertTrue(c.getJSONObject("mask").getString("png").startsWith("data:image/png;base64,"))
        assertTrue(l.getJSONObject(0).isNull("mask")); assertTrue(l.getJSONObject(0).isNull("text"))
    }

    /** Pintar sobre un texto lo vuelve imagen (como en la versión completa); los estilos y lo que no se conoce quedan. */
    @Test fun pintarSobreUnTextoSoloQuitaElTexto() {
        sample()
        m.act { e -> e.selectLayer(2); e.setProps(e.doc.layers[2].id) { it.locked = false; it.lockAlpha = false; it.visible = true } }
        m.act { it.fillLayer(0x00FF00) }; m.settle()
        val c = JSONObject(String(export())).getJSONArray("layers").getJSONObject(2)
        assertTrue(c.isNull("text")); assertFalse(c.isNull("fx")); assertTrue(c.has("raro"))
        m.undo(); m.settle()
        assertFalse("al deshacer, vuelve a ser texto", JSONObject(String(export())).getJSONArray("layers").getJSONObject(2).isNull("text"))
    }

    private fun png(w: Int, h: Int, paint: (Canvas, Paint) -> Unit): String {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); paint(Canvas(bm), Paint())
        val o = ByteArrayOutputStream(); bm.compress(Bitmap.CompressFormat.PNG, 100, o)
        return "data:image/png;base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP)
    }
    private fun doc(w: Int, h: Int, vararg layers: JSONObject) = JSONObject().put("app", "trazo").put("v", 2).put("name", "Ajeno").put("w", w).put("h", h)
        .put("dpi", 150).put("paper", "#ffffff").put("paperOn", true).put("cur", 0).put("layers", JSONArray(layers.toList()))

    /** Más grande que lo que se puede abrir: se achica entero, sin deformarlo, con sus máscaras. */
    @Test fun unProyectoMasGrandeSeAchicaEntero() {
        val half = png(6000, 1500) { c, p -> p.color = Color.BLACK; c.drawRect(0f, 0f, 3000f, 1500f, p) }
        val mask = png(6000, 1500) { c, p -> c.drawColor(Color.WHITE); p.color = Color.BLACK; c.drawRect(0f, 0f, 1500f, 1500f, p) }
        import(doc(6000, 1500, JSONObject().put("name", "A").put("png", half).put("mask", JSONObject().put("on", true).put("png", mask))
            .put("text", JSONObject().put("t", "Hola")).put("fx", JSONArray())).toString().toByteArray()); canvas()
        m.rt.get { e ->
            assertEquals(4096 to 1024, e.doc.w to e.doc.h)
            val l = e.doc.layers[0]
            val px = l.tex.read(); val mp = l.mask!!.read()
            fun a(x: Int) = px.get((512 * 4096 + x) * 4 + 3).toInt() and 255
            fun k(x: Int) = mp.get((512 * 4096 + x) * 4).toInt() and 255
            assertEquals(255, a(2000)); assertEquals(0, a(2100)); assertEquals(0, k(1000)); assertEquals(255, k(1050))
            assertNull("las medidas del texto ya no valen", l.source); assertNotNull(l.extra)
        }
    }

    @Test fun unaImagenDanadaNoImpideAbrirLoDemas() {
        val good = png(40, 30) { c, _ -> c.drawColor(Color.BLACK) }
        import(doc(40, 30, JSONObject().put("name", "Buena").put("png", good), JSONObject().put("name", "Rota").put("png", "data:image/png;base64,AAAA"),
            JSONObject().put("name", "Sin imagen")).toString().toByteArray()); canvas()
        assertEquals(listOf("Buena", "Rota", "Sin imagen"), m.doc!!.layers.map { it.name })
        assertEquals("notice", m.dialog)
        assertTrue(m.notice!!.text, "«Rota», «Sin imagen»" in m.notice!!.text)
    }

    @Test fun unProyectoQueNoSePuedeAbrirNoTocaElDibujo() {
        newDrawing(40, 30); rect(0, 0, 40, 30, 0x123456)
        val id = m.rt.get { it.doc.id }
        val whole = export()
        for (bad in listOf("hola".toByteArray(), "[]".toByteArray(), ByteArray(0), """{"app":"otra","layers":[]}""".toByteArray(), """{"app":"trazo"}""".toByteArray(),
            whole.copyOf(whole.size * 2 / 3), whole.copyOf(whole.size - 1))) {
            m.toast = null
            import(bad)
            m.waitFor("volver") { m.doc?.id == id }; canvas()
            assertEquals("Ese archivo no es un proyecto de Trazo válido", m.toast)
            assertEquals(0x123456, m.rt.get { e -> val p = e.readLayer(e.doc.layers[0]); ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) })
        }
        assertEquals(1, m.store.list().size)
        assertTrue(m.store.importDir.listFiles().orEmpty().isEmpty())
    }

    @Test fun unProyectoSinCapas() {
        import(doc(40, 30).toString().toByteArray()); canvas()
        assertEquals("una capa vacía para empezar", 1, m.doc!!.layers.size)
    }

    // ---------- exportar ----------

    /** Si el lugar elegido falla (se acabó el espacio, se cayó la nube), no quedan archivos sueltos y se sabe. */
    @Test fun exportarAUnLugarQueFalla() {
        newDrawing(40, 30); rect(0, 0, 40, 30, 0x123456)
        val broken = object : OutputStream() { override fun write(b: Int) = throw IOException("a propósito") }
        for (f in listOf<() -> Unit>({ m.store.exportTrazo { broken } }, { m.store.exportPsd { broken } }, { m.store.exportTrazo { throw IOException("a propósito") } })) {
            val e = runCatching { m.store.io.submit(f).get() }.exceptionOrNull()?.cause
            assertEquals("a propósito", e?.message)
        }
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun seExportaLoQueSeVe() {
        newDrawing(64, 48); rect(0, 0, 20, 20, 0x808080)
        m.selectTool("transform"); m.settle()
        val q = m.studio.xfQuad!!
        m.studio.setQuad(FloatArray(8) { q[it] + if (it % 2 == 0) 30f else 10f }); m.settle()
        // lo que hacen los botones de exportar: primero se aplica lo que está a medias
        m.finish()
        val bm = m.store.io.submit<Bitmap> { m.store.renderImage(false) }.get()
        assertEquals(Color.WHITE, bm.getPixel(5, 5)); assertEquals(0xFF808080.toInt(), bm.getPixel(40, 20))
        assertEquals(64 to 48, bm.width to bm.height)
    }

    @Test fun jpgSobreBlancoYPngTransparente() {
        newDrawing(64, 48); rect(0, 0, 20, 20, 0x808080)
        m.act { it.setPaper(0xFFFFFF, false) }; m.settle()
        fun render(jpg: Boolean) = m.store.io.submit<Bitmap> { m.store.renderImage(jpg) }.get()
        assertEquals(0, render(false).getPixel(40, 40)); assertEquals(Color.WHITE, render(true).getPixel(40, 40))
        val f = m.store.io.submit<File> { m.store.imageForShare("Con / barra") }.get()
        assertEquals("Con _ barra.png", f.name)
        val back = BitmapFactory.decodeFile(f.path)
        assertEquals(64, back.width); assertEquals(0, Color.alpha(back.getPixel(40, 40))); assertEquals(255, Color.alpha(back.getPixel(5, 5)))
    }

    @Test fun unPsdEntero() {
        sample()
        val o = ByteArrayOutputStream()
        m.store.io.submit { m.store.exportPsd { o } }.get()
        val b = o.toByteArray()
        val d = DataInputStream(b.inputStream())
        assertEquals("8BPS", String(ByteArray(4).also(d::readFully))); assertEquals(1, d.readShort().toInt()); d.skipBytes(6)
        d.readShort(); assertEquals(50, d.readInt()); assertEquals(70, d.readInt()); assertEquals(8, d.readShort().toInt()); assertEquals(3, d.readShort().toInt())
        d.skipBytes(d.readInt()); d.skipBytes(d.readInt())
        val section = d.readInt(); assertTrue(section > 0); d.readInt()
        // sin papel: las 3 capas (en negativo: el canal extra es la transparencia)
        assertEquals(3, abs(d.readShort().toInt()))
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    /** Si la lista de capas cambia a la mitad, no se escribe un archivo con partes de dos momentos. */
    @Test fun siCambiaMientrasSeExportaSePara() {
        newDrawing(40, 30); rect(0, 0, 40, 30, 0x123456); m.act { it.addLayer() }; m.settle()
        val f = File(tmp, "x.trazo")
        val real = m.store
        var n = 0
        val e = runCatching {
            real.io.submit {
                real.exportTrazo { object : FileOutputStream(f) { init { n++ } } }
            }.get()
        }.exceptionOrNull()
        assertNull(e); assertEquals(1, n)
        // la hoja se arma y antes de leer la segunda capa se borra una
        val threads = java.util.concurrent.Executors.newSingleThreadExecutor()
        val r = threads.submit<Throwable?> {
            runCatching { for (i in 0 until 200) { m.rt.post { it.addLayer() }; m.rt.post { it.undo() } } }.exceptionOrNull()
        }
        val out = ByteArrayOutputStream()
        val x = runCatching { real.io.submit { real.exportTrazo { out } }.get() }.exceptionOrNull()?.cause
        r.get(); threads.shutdown()
        if (x == null) assertTrue(JSONObject(String(out.toByteArray())).getJSONArray("layers").length() in 2..3)
        else assertEquals("El dibujo cambió mientras se exportaba: vuelve a intentarlo", x.message)
    }

    // ---------- imágenes ----------

    private fun image(name: String, w: Int, h: Int, jpg: Boolean = false, paint: (Canvas, Paint) -> Unit): File {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(bm); if (jpg) c.drawColor(Color.WHITE); paint(c, Paint())
        return File(tmp, name).also { f -> FileOutputStream(f).use { bm.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 95, it) } }
    }
    private fun alpha(l: Int, x: Int, y: Int) = m.rt.get { e -> e.readLayer(e.doc.layers[l]).get((y * e.doc.w + x) * 4 + 3).toInt() and 255 }
    private fun gray(l: Int, x: Int, y: Int) = m.rt.get { e -> e.readLayer(e.doc.layers[l]).get((y * e.doc.w + x) * 4 + 1).toInt() and 255 }

    @Test fun unaImagenComoDibujoNuevo() {
        opener.image(Uri.fromFile(image("Mi foto.png", 30, 20) { c, _ -> c.drawColor(Color.BLACK) }), false)
        canvas()
        assertEquals(30 to 20, m.doc!!.w to m.doc!!.h); assertEquals("Imagen", m.doc!!.layers.single().name)
        assertEquals(255, alpha(0, 15, 10))
        // muy grande: se achica sin deformarla
        opener.image(Uri.fromFile(image("grande.png", 5000, 1000) { c, p -> p.color = Color.BLACK; c.drawRect(0f, 0f, 2500f, 1000f, p) }), false)
        m.waitFor("la otra") { (m.doc?.w ?: 0) > 30 || m.toast != null }; canvas()
        assertEquals(4096 to 819, m.doc!!.w to m.doc!!.h); assertEquals(255, alpha(0, 2000, 400)); assertEquals(0, alpha(0, 2100, 400))
    }

    /** Las fotos de la cámara guardan de qué lado está arriba. */
    @Test fun unaFotoDeCostadoQuedaDerecha() {
        val f = image("foto.jpg", 40, 20, jpg = true) { c, p -> p.color = Color.BLACK; c.drawRect(0f, 0f, 20f, 20f, p) }
        ExifInterface(f.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        opener.image(Uri.fromFile(f), false); canvas()
        assertEquals(20 to 40, m.doc!!.w to m.doc!!.h)
        assertTrue("arriba, lo negro: ${gray(0, 10, 5)}", gray(0, 10, 5) < 30); assertTrue(gray(0, 10, 35) > 225)
    }

    @Test fun unaImagenComoCapaQuedaListaParaMover() {
        newDrawing(100, 60); rect(0, 0, 100, 60, 0x445566)
        // con algo seleccionado: la imagen se mueve entera igual
        m.act { it.selectRect(0f, 0f, 20f, 20f, SelMode.REPLACE) }; m.settle()
        opener.image(Uri.fromFile(image("grande.png", 400, 400) { c, _ -> c.drawColor(Color.BLACK) }), true)
        m.waitFor("transformar") { m.studio.xfQuad != null }
        assertEquals(listOf("Capa 1", "Imagen"), m.doc!!.layers.map { it.name })
        assertEquals("transform", m.tool)
        val q = m.studio.xfQuad!!
        assertEquals("encajada, sin deformar", listOf(20f, 0f, 80f, 0f, 80f, 60f, 20f, 60f), q.toList())
        m.selectTool("paint"); m.settle()
        assertEquals(255, alpha(1, 50, 30)); assertEquals(0, alpha(1, 10, 30))
        m.undo(); m.settle(); assertEquals("un solo paso", 1, m.doc!!.layers.size)
        // una chica no se agranda
        opener.image(Uri.fromFile(image("chica.png", 10, 10) { c, _ -> c.drawColor(Color.BLACK) }), true)
        m.waitFor("transformar") { m.studio.xfQuad != null }
        assertEquals(listOf(45f, 25f, 55f, 25f, 55f, 35f, 45f, 35f), m.studio.xfQuad!!.toList())
    }

    @Test fun loQueNoEsUnaImagen() {
        newDrawing(40, 30); rect(0, 0, 40, 30, 0x123456)
        opener.image(Uri.fromFile(file("x.png", "no soy una imagen".toByteArray())), true)
        m.waitFor("el aviso") { m.toast != null }
        assertEquals("No se pudo abrir esa imagen", m.toast); assertNull(m.busy); assertEquals("paint", m.tool); assertEquals(1, m.doc!!.layers.size)
        m.toast = null
        opener.image(Uri.fromFile(File(tmp, "no existe.png")), false)
        m.waitFor("el aviso") { m.toast != null && m.busy == null }
        assertEquals("No se pudo abrir esa imagen", m.toast)
        m.waitFor("de vuelta en el dibujo") { m.doc?.layers?.size == 1 }
        assertEquals(Screen.CANVAS, m.screen)
    }

    @Test fun elTextoQuedaComoCapa() {
        newDrawing(100, 60)
        m.place("Colocando el texto…", "No se pudo colocar el texto") {
            m.store.placeBitmap(Bitmap.createBitmap(100, 60, Bitmap.Config.ARGB_8888).also { Canvas(it).drawRect(40f, 20f, 60f, 40f, Paint()) }, "Hola")
        }
        m.waitFor("transformar") { m.studio.xfQuad != null }
        assertEquals("Hola", m.doc!!.layers.last().name); assertEquals(listOf(40f, 20f, 60f, 20f, 60f, 40f, 40f, 40f), m.studio.xfQuad!!.toList())
        assertEquals("es la activa", 1, m.doc!!.cur)
    }

    // ---------- por lo que es ----------

    @Test fun cadaArchivoSeAbrePorLoQueEs() {
        sample(); val b = export()
        opener.any(Uri.fromFile(file("proyecto.trazo", b)), From.GALLERY)
        m.waitFor("el proyecto") { m.store.list().size == 1 && m.busy == null && m.screen == Screen.CANVAS }; canvas()
        assertEquals("Con «de todo» \"y\" 🎨", m.doc!!.name)
        // con otra extensión (algunas apps la cambian) también
        opener.any(Uri.fromFile(file("proyecto.json", b)), From.OUTSIDE); m.settle(); canvas()
        assertEquals("Con «de todo» \"y\" 🎨", m.doc!!.name)
        val i = image("cosa", 12, 34) { c, _ -> c.drawColor(Color.BLACK) }
        opener.any(Uri.fromFile(i), From.OUTSIDE); m.waitFor("la imagen") { m.doc?.w == 12 }
        m.dialog = null
        opener.any(Uri.fromFile(i), From.BRUSHES); m.waitFor("el aviso") { m.dialog == "notice" }
        assertEquals("Es una imagen", m.notice!!.title)
        m.dialog = null
        opener.any(Uri.fromFile(File(tmp, "nada")), From.GALLERY); m.waitFor("el aviso") { m.dialog == "notice" }
        assertEquals("No se pudo abrir el archivo", m.notice!!.title); assertNull(m.busy)
    }
}
