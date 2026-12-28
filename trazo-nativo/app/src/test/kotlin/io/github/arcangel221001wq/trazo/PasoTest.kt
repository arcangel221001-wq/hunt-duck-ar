package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import android.util.Base64
import android.webkit.ValueCallback
import android.webkit.WebView
import io.github.arcangel221001wq.trazo.engine.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Random

/**
 * El mismo dibujo en la versión tablet y en la completa: ir y volver con el botón del lienzo no deja copias ni pierde nada. De la
 * página se ocupa la prueba: contesta lo que la app le pregunta y manda los dibujos como ella. (El otro lado está probado en
 * ../trazo-rueda-color/pruebas/casos4.js.)
 */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi", shadows = [PasoTest.Page::class])
class PasoTest {
    /** La página: contesta si tiene abierto el dibujo por el que le preguntan ([here]; null: no contesta). */
    @Implements(WebView::class)
    class Page : ShadowWebView() {
        @Implementation
        override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) {
            super.evaluateJavascript(script, callback)
            if ("trazoSeguir(" !in script) return
            asked += script.replace("\\/", "/"); here?.let { callback!!.onReceiveValue("$it") }
        }
        companion object { var here: Boolean? = false; val asked = ArrayList<String>() }
    }
    private val app get() = RuntimeEnvironment.getApplication()
    /** Un disco que se puede llenar. */
    private class SmallDisk : Disk() {
        @Volatile var full = false
        override fun output(f: File) = if (!full) super.output(f) else object : FileOutputStream(f) {
            override fun write(b: ByteArray, off: Int, len: Int) { throw IOException("write failed: ENOSPC (No space left on device)") }
        }
    }
    private val disk = SmallDisk()
    private lateinit var m: AppModel
    private lateinit var c: ActivityController<MainActivity>
    private val a get() = c.get()

    @Before fun launch() {
        Page.here = false; Page.asked.clear()
        m = AppModel(app, MesaGpu(), disk).also { MainActivity.Holder.model = it }
        c = Robolectric.buildActivity(MainActivity::class.java).setup()
    }
    @After fun close() {
        idle(); MainActivity.Holder.model = null; MainActivity.Holder.closing = null
        m.settle(); m.close(); m.rt.join(5000)
    }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    // ---------- la versión tablet ----------

    private fun canvas() {
        m.waitFor("el lienzo") { m.screen == Screen.CANVAS && m.busy == null }; m.rt.setSurface(fakeSurface(), 400, 300)
        m.waitFor("el dibujo") { m.doc != null }; m.settle()
    }
    private fun start(name: String, rgb: Int) { m.newDrawing(80, 60, 72f, 0xFFFFFF, name); canvas(); fill(rgb) }
    private fun fill(rgb: Int) { m.act { it.fillLayer(rgb) }; m.settle() }
    private fun open(id: String) { m.openDrawing(id); canvas(); assertEquals(id, id()) }
    private fun home() { m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY && m.busy == null } }
    private fun id() = m.rt.get { it.doc.id }
    /** El color de la capa de abajo. */
    private fun color() = m.rt.get { e -> e.readLayer(e.doc.layers[0]).let { p -> ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) } }
    private fun gallery() = m.store.io.submit<List<DrawingMeta>> { m.store.list() }.get()
    private fun saved(id: String) = JSONObject(File(File(m.store.root, id), "doc.json").readText())

    // ---------- la página ----------

    private val web get() = a.studio!!.web!!
    private val bridge get() = shadowOf(web).getJavascriptInterface("TrazoAndroid") as FullStudio.Bridge
    private var loaded: WebView? = null
    private var last = ""
    /** Cuántas veces la app le preguntó a la página si tiene abierto el dibujo. */
    private val asked get() = Page.asked.size

    /** Pasa a la completa. Devuelve lo que le llega a la página, o null si la app solo la mostró. [here]: ver [Page]. */
    private fun jump(here: Boolean? = false): JSONObject? { Page.here = here; a.openFull(true); return arrived() }

    private fun arrived(): JSONObject? {
        m.waitFor("la completa") { a.isFull }
        assertEquals(Screen.GALLERY, m.screen); assertNull(m.busy); assertNull(m.doc)
        if (loaded !== web) { loaded = web; shadowOf(web).webViewClient.onPageFinished(web, FullStudio.START) }
        val js = shadowOf(web).lastEvaluatedJavascript.replace("\\/", "/")
        val url = js.substringAfter("trazoRecibir(\"", "").substringBefore('"')
        if (url.isEmpty() || url == last) return null
        last = url
        return JSONObject(String(a.studio!!.serve(Uri.parse(url))!!.data.use { it.readBytes() })).also { bridge.soltar(url) }
    }

    private fun JSONObject.passes() = Pass.of(getString("passes"))!!
    /** La página pinta de [rgb] la capa de abajo de lo que le llegó y le pone su marca. */
    private fun JSONObject.painted(rgb: Int, mark: String): JSONObject {
        val bm = Bitmap.createBitmap(getInt("w"), getInt("h"), Bitmap.Config.ARGB_8888).also { it.eraseColor(rgb or Color.BLACK) }
        val png = ByteArrayOutputStream().also { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val o = JSONObject(toString())
        o.getJSONArray("layers").getJSONObject(0).put("png", "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP))
        return o.put("passes", getString("passes") + "," + mark)
    }
    /** La página manda [j] a la versión tablet. */
    private fun send(j: JSONObject) {
        val b = bridge; val n = b.begin("a.trazo", "application/json", "tablet")
        assertTrue(b.chunk(n, Base64.encodeToString(j.toString().toByteArray(), Base64.NO_WRAP))); assertEquals("ok", b.end(n))
        idle(); canvas(); assertFalse(a.isFull)
    }

    // ---------- ir y volver ----------

    @Test fun irYVolverEsSiempreElMismoDibujo() {
        start("Gato", 0x102030); val id = id()
        var marks = 0
        for (i in 1..4) {
            val j = jump()!!
            assertEquals("Gato", j.getString("name")); assertEquals(id, j.passes().id); assertEquals(++marks, j.passes().marks.size)
            send(j.painted(0x001100 * i, "completa$i")); marks++
            assertEquals(id, id()); assertEquals(0x001100 * i, color()); assertNull(m.dialog)
            // lo que se hace después de volver también pasa
            fill(0x000011 * i)
        }
        home()
        assertEquals("no quedan copias", listOf(id to "Gato"), gallery().map { it.id to it.name })
        open(id); assertEquals(0x000044, color())
        assertEquals("nunca le preguntó: siempre había cambiado", 0, asked)
        assertTrue("no quedan archivos por ahí", listOf("llevar", "web").all { d -> File(app.cacheDir, d).walkTopDown().none { it.isFile } })
    }

    @Test fun sinCambiosNoSeMandaOtraVez() {
        start("Gato", 0x102030); val id = id()
        val p = jump()!!.passes()
        // la página tampoco lo cambió: la app vuelve al que ya tiene
        assertTrue(bridge.volver(id, p.last)); idle(); canvas()
        assertEquals(id, id()); assertEquals(0x102030, color())
        // y al ir, si la página lo tiene abierto, solo se muestra
        assertNull(jump(here = true)); assertEquals(1, asked)
        assertTrue(Page.asked.last(), Page.asked.last().endsWith("trazoSeguir(\"$id\",\"${p.last}\"))"))
        // si ya no lo tiene abierto, va otra vez, con la misma marca
        assertTrue(bridge.volver(id, p.last)); idle(); canvas()
        assertEquals(p.toString(), jump(here = false)!!.passes().toString()); assertEquals(2, asked)
        // si no contesta, también (y no se queda esperando)
        assertTrue(bridge.volver(id, p.last)); idle(); canvas()
        assertEquals(p.toString(), jump(here = null)!!.passes().toString()); assertEquals(3, asked)
        // mover la vista o elegir otra capa no es un cambio; pintar, sí
        assertTrue(bridge.volver(id, p.last)); idle(); canvas()
        m.rt.get { e -> e.view.restore(View.Saved(2f, .5f, 1f, 20f, 20f, false), e.doc.w, e.doc.h); e.viewChanged() }; m.settle()
        assertNull(jump(here = true)); assertEquals(4, asked)
        assertTrue(bridge.volver(id, p.last)); idle(); canvas(); fill(0x445566)
        val q = jump()!!.passes()
        assertEquals(p.marks, q.marks.dropLast(1)); assertEquals(4, asked)
        assertEquals(1, gallery().size)
        // lo que no está aquí, o está con otra marca, hay que pasarlo
        for ((i, k) in listOf(id to "otramarca", "otrodibujo" to p.last, null to p.last, id to null, "../$id" to p.last)) assertFalse("$i $k", bridge.volver(i, k))
        m.docs.delete(listOf(id)); m.settle(); assertFalse(bridge.volver(id, p.last))
    }

    /** Al volver con cambios se sigue en el mismo lugar del lienzo. */
    @Test fun laVistaQuedaDondeEstaba() {
        start("Gato", 0x102030); val v = View.Saved(3f, .5f, -1f, 12f, 9f, false)
        m.rt.get { e -> e.view.restore(v, e.doc.w, e.doc.h); e.viewChanged() }; m.settle()
        val j = jump()!!
        send(j.painted(0x00FF00, "completa1"))
        val now = m.rt.get { it.view.saved() }
        assertEquals(listOf(v.s, v.r, v.f, v.fitted), listOf(now.s, now.r, now.f, now.fitted)); assertEquals(v.cx, now.cx, .01f); assertEquals(v.cy, now.cy, .01f)
        // si allá cambió de tamaño, se ve entero
        val wide = jump()!!.painted(0x00FF00, "completa2").put("w", 90)
        send(wide); assertEquals(90, m.doc!!.w); assertTrue(m.rt.get { it.view.saved() }.fitted)
    }

    // ---------- los dos cambiaron ----------

    @Test fun siCambioEnLosDosLadosQuedanLosDos() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!
        // se vuelve a la tablet sin el dibujo, y se sigue en el de aquí
        bridge.modo("tablet"); idle(); assertFalse(a.isFull)
        open(id); fill(0xFF0000); home()
        a.openFull(false); assertNull(arrived())
        send(j.painted(0x00FF00, "completa1"))
        assertEquals(id, id()); assertEquals(0x00FF00, color())
        assertEquals("Quedaron dos dibujos", m.notice!!.title); assertTrue(m.notice!!.text, "«Casa (tablet)»" in m.notice!!.text); assertEquals("notice", m.dialog)
        m.dialog = null; home()
        assertEquals(setOf("Casa", "Casa (tablet)"), gallery().map { it.name }.toSet())
        // el que quedó aparte tiene lo de aquí, y ya es otro dibujo
        val other = gallery().first { it.name == "Casa (tablet)" }.id
        assertFalse(saved(other).has("passes")); assertFalse(saved(other).has("passSum"))
        open(other); assertEquals(0xFF0000, color())
        val q = jump()!!.passes(); assertEquals(other, q.id); assertEquals(1, q.marks.size)
        // y si vuelve a pasar lo mismo, el nombre no crece
        bridge.modo("tablet"); idle(); open(other); fill(0x0000FF); home()
        a.openFull(false); arrived()
        send(j.painted(0x00FFFF, "completa9").put("name", "Casa (tablet)").put("passes", "$q,completa9"))
        home(); assertEquals(listOf("Casa", "Casa (tablet)", "Casa (tablet)"), gallery().map { it.name }.sorted())
    }

    @Test fun siElDeAquiSiguioDesdeElQueLlegaSeAbreElDeAqui() {
        start("Casa", 0x102030); val id = id()
        val back = jump()!!.painted(0x00FF00, "completa1")
        send(back); fill(0xFF0000); home()
        a.openFull(false); arrived()
        // la página no lo cambió: el de aquí tiene eso y más
        send(back); assertEquals(id, id()); assertEquals(0xFF0000, color()); assertNull(m.dialog)
        home(); assertEquals(1, gallery().size)
    }

    @Test fun siAquiSeBorroVuelveAEstar() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!
        m.docs.delete(listOf(id)); m.settle(); assertEquals(0, gallery().size)
        send(j.painted(0x00FF00, "completa1"))
        assertEquals(id, id()); home(); assertEquals(listOf(id), gallery().map { it.id })
    }

    /** Uno que no se pudo leer entero (o que hubo que achicar) no puede reemplazar al bueno. */
    @Test fun unoDanadoQuedaAparte() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!.painted(0x00FF00, "completa1")
        val bad = JSONObject(j.toString()); val l = bad.getJSONArray("layers").getJSONObject(0)
        bad.getJSONArray("layers").put(JSONObject(l.toString()).put("name", "Rota").put("png", l.getString("png").take(60)))
        send(bad)
        assertNotEquals(id, id()); assertTrue(m.notice!!.text, "«Rota»" in m.notice!!.text); m.dialog = null
        home(); assertEquals(2, gallery().size); assertFalse(saved(gallery().first { it.id != id }.id).has("passes"))
        open(id); assertEquals(0x102030, color())
        // una máscara dañada, igual
        a.openFull(false); arrived()
        val mask = JSONObject(j.toString()); mask.getJSONArray("layers").getJSONObject(0).put("mask", JSONObject().put("on", true).put("png", "data:image/png;base64,AAAA"))
        send(mask); assertNotEquals(id, id()); m.dialog = null; home(); assertEquals(3, gallery().size)
        // y algo que no es un dibujo no abre nada
        a.openFull(false); arrived()
        val f = File(File(app.cacheDir, "web/x").also { it.mkdirs() }, "a.trazo").also { it.writeText("hola") }
        a.showTablet(f); m.waitFor("el aviso") { m.toast != null }
        assertEquals("Ese archivo no es un proyecto de Trazo válido", m.toast); assertEquals(Screen.GALLERY, m.screen); assertNull(m.busy)
        assertFalse(f.exists()); assertEquals(3, gallery().size)
    }

    // ---------- cuándo se guarda ----------

    /** El que llega reemplaza al de aquí recién cuando queda guardado entero: si algo falla en el medio, sigue el de antes. */
    @Test fun elDeAntesSigueHastaQueSeGuardaElQueLlega() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!; val before = saved(id).toString(); val files = File(m.store.root, id).list()!!.toSet()
        disk.full = true
        send(j.painted(0x00FF00, "completa1")); m.later(1500)
        assertFalse(m.saved); assertEquals(before, saved(id).toString())
        assertTrue("los píxeles de antes siguen ahí", File(m.store.root, id).list()!!.toSet().containsAll(files))
        disk.full = false; m.later(21_000)
        assertTrue(m.saved); assertEquals(2, Pass.of(saved(id).getString("passes"))!!.marks.size)
        home(); open(id); assertEquals(0x00FF00, color())
    }

    /** Al llegar un dibujo que aquí no estaba, lo primero que se hace en él también se guarda solo. */
    @Test fun loPrimeroQueSeHaceAlLlegarSeGuarda() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!; m.docs.delete(listOf(id)); m.settle()
        send(j.painted(0x00FF00, "completa1")); m.later(1500)
        assertTrue(m.saved); assertEquals(id, m.doc!!.id)
        val sum = saved(id).getString("passSum")
        fill(0xFF0000); assertFalse("sabe que hay algo sin guardar", m.saved)
        m.later(3000); assertTrue(m.saved)
        assertEquals(sum, saved(id).getString("passSum")); assertNotEquals(sum, contentSum(saved(id)))
    }

    @Test fun siSeDibujaAntesDelPrimerGuardado() {
        start("Casa", 0x102030)
        send(jump()!!.painted(0x00FF00, "completa1"))
        // (todavía no se guardó)
        fill(0xFF0000)
        val j = jump()!!
        assertEquals("ya no es lo que llegó: lleva otra marca", 3, j.passes().marks.size); assertEquals(0, asked)
        // si no se dibuja nada, es el mismo
        send(j.painted(0x0000FF, "completa2")); assertNull(jump(here = true)); assertEquals(1, asked)
    }

    @Test fun cambiarleElNombreEsUnCambioYLaCopiaEsOtroDibujo() {
        start("Casa", 0x102030); val id = id()
        val p = jump()!!.passes()
        m.docs.rename(id, "Casa azul"); m.docs.duplicate(listOf(id)); m.settle()
        val copy = gallery().first { it.name == "Casa azul copia" }.id
        assertFalse(saved(copy).has("passes")); assertFalse(saved(copy).has("passSum"))
        bridge.modo("tablet"); idle(); open(id)
        val j = jump()!!; assertEquals("Casa azul", j.getString("name")); assertEquals(p.marks, j.passes().marks.dropLast(1)); assertEquals(0, asked)
        bridge.modo("tablet"); idle(); open(copy)
        val q = jump()!!.passes(); assertEquals(copy, q.id); assertEquals(1, q.marks.size)
    }

    // ---------- lo que puede salir mal ----------

    @Test fun siNoSePuedePasarElDibujoSigueAbierto() {
        start("Casa", 0x102030); m.saveNow(); m.settle()
        fill(0xFF0000); disk.full = true
        a.openFull(true); m.waitFor("el aviso") { m.toast != null }
        assertEquals("No queda espacio en la tableta. Libera un poco y vuelve a intentarlo.", m.toast)
        assertFalse(a.isFull); assertNull(m.busy); assertEquals(Screen.CANVAS, m.screen); assertEquals(0xFF0000, color())
        disk.full = false
        assertEquals("Casa", jump()!!.getString("name"))
    }

    /** El archivo lleva las capas como son: lo que estuviera a medias se aplica antes de marcarlo. */
    @Test fun loQueEstaAMediasPasaAplicado() {
        start("Casa", 0x102030)
        m.studio.adjustStart(AdjKind.INVERT); m.settle()
        val f = File(app.cacheDir, "paso.trazo")
        val r = m.store.io.submit<Store.Ready> { m.store.mark().also { m.store.writeTrazo(f, it) } }.get()
        var png = ""; TrazoFile.layers(f) { png = it.getString("png") }
        val px = Images.pixels(TrazoFile.decodeDataUrl(png, 80, 60)!!, 80, 60)
        assertEquals("al revés", listOf(0xEF, 0xDF, 0xCF, 255), List(4) { px.get(it).toInt() and 255 }); assertEquals(0xEFDFCF, color())
        assertTrue(m.store.still(r)); assertEquals(r.pass.toString(), TrazoFile.head(f)!!.getString("passes"))
        // si cambia mientras se escribe, no pasa a medias
        fill(0xFF0000); assertFalse(m.store.still(r))
        val e = m.store.io.submit<Throwable?> { runCatching { m.store.writeTrazo(f, r) }.exceptionOrNull() }.get()
        assertEquals("El dibujo cambió mientras se pasaba: vuelve a intentarlo", e!!.message)
    }

    /** Mientras pasa, ni «atrás» ni tocar el botón otra vez cambian nada. */
    @Test fun mientrasPasaNadaLoInterrumpe() {
        start("Casa", 0x102030)
        a.openFull(true); assertNotNull(m.busy)
        a.openFull(true); a.openFull(false)
        a.onBackPressedDispatcher.onBackPressed()
        assertNotNull(m.busy); assertEquals(Screen.CANVAS, m.screen)
        assertNotNull(arrived()); assertTrue(a.isFull); assertNull(m.toast)
        assertEquals("pasó una sola vez", 1, Pass.of(saved(gallery().single().id).getString("passes"))!!.marks.size)
        // mientras se sale a la galería, el botón tampoco hace nada
        bridge.modo("tablet"); idle(); open(gallery().single().id); fill(0xFF0000)
        m.goHome(); a.openFull(true)
        m.waitFor("la galería") { m.screen == Screen.GALLERY }; m.settle()
        assertFalse(a.isFull); assertNull(m.toast); assertNull(m.busy)
    }

    /** Lo que se guarda o se abre a mano no lleva marcas: es un dibujo cualquiera. */
    @Test fun loQueSeExportaYSeImportaNoLlevaMarcas() {
        start("Casa", 0x102030); val id = id()
        val j = jump()!!
        bridge.modo("tablet"); idle(); open(id)
        val f = File(app.cacheDir, "fuera.trazo")
        m.store.io.submit { m.store.exportTrazo { f.outputStream() } }.get()
        assertNull(TrazoFile.head(f)!!.opt("passes"))
        f.writeText(j.painted(0x00FF00, "completa1").toString())
        m.importDoc("Abriendo…") { m.store.importTrazo(f.inputStream()) }; m.settle(); canvas()
        assertNotEquals(id, id()); assertEquals(0x00FF00, color())
        home(); assertEquals(2, gallery().size); assertEquals(1, gallery().count { saved(it.id).has("passes") })
    }

    // ---------- las piezas ----------

    @Test fun lasMarcas() {
        val p = Pass.first("m1abc2def", "marca0")!!
        assertEquals("m1abc2def:marca0", p.toString()); assertEquals("marca0", p.last)
        assertEquals("m1abc2def:marca0,marca1", p.next("marca1").toString())
        var long = p; for (i in 1..50) long = long.next("marca$i")
        assertEquals("se recuerdan las últimas", (21..50).map { "marca$it" }, long.marks)
        assertEquals(long.toString(), Pass.of(long.toString()).toString())
        for (bad in listOf(null, "", "m1abc2def", "m1abc2def:", ":marca0", "m1abc2def:marca0,", "m1abc2def:marca 0", "../../doc:marca0", "M1ABC2DEF:marca0", "corto:marca0", "m1abc2def:a"))
            assertNull("$bad", Pass.of(bad))
        assertNull("un id que la página no aceptaría", Pass.first("De antes", "marca0"))
    }

    @Test fun queCuentaComoUnCambio() {
        fun doc(f: JSONObject.() -> Unit = {}) = JSONObject("""{"name":"A","w":80,"op":0.5,"cur":0,"updated":1,"view":{"s":1},"passes":"x","passSum":"y",
            "layers":[{"id":1,"name":"Fondo","op":1,"file":"L1-a.bin","mask":{"on":true,"file":"M1-a.bin"},"extra":"{\"id\":4}"},{"id":2,"name":"Tinta","op":1.0,"file":"L2-a.bin"}]}""").apply(f)
        fun JSONObject.layer(i: Int) = getJSONArray("layers").getJSONObject(i)
        val a = contentSum(doc()); assertEquals(32, a.length)
        assertEquals("lo que no se dibuja", a, contentSum(doc { put("cur", 1); put("updated", 99); put("view", JSONObject().put("s", 3)); put("passes", "z"); remove("passSum"); layer(0).put("id", 7) }))
        assertEquals("leído del disco", a, contentSum(JSONObject(doc().toString())))
        val changes = listOf<JSONObject.() -> Unit>({ put("name", "B") }, { put("w", 81) }, { layer(0).put("op", .9) }, { layer(1).put("file", "L2-b.bin") },
            { layer(0).getJSONObject("mask").put("on", false) }, { layer(0).getJSONObject("mask").put("file", "M1-b.bin") }, { layer(0).put("extra", "{\"id\":5}") }, { layer(1).put("clip", true) },
            { put("layers", JSONArray(listOf(layer(1), layer(0)))) }, { getJSONArray("layers").remove(1) })
        val sums = changes.map { contentSum(doc(it)) }
        assertEquals("cada cambio da otro", changes.size + 1, (sums + a).toSet().size)
    }

    /** Un dibujo puede ir y volver muchas veces: ni los píxeles casi transparentes se corren. */
    @Test fun losPixelesNoCambianAlPasar() {
        val w = 256; val h = 256; val r = Random(5)
        val px = Images.buffer(w, h)
        // todas las opacidades, con todos los colores que caben en cada una (premultiplicados)
        for (y in 0 until h) for (x in 0 until w) { repeat(3) { px.put(r.nextInt(y + 1).toByte()) }; px.put(y.toByte()) }
        px.position(0); val first = ByteArray(w * h * 4).also { px.get(it); px.position(0) }
        var now = px
        repeat(3) {
            val o = ByteArrayOutputStream(); TrazoFile.writePngDataUrl(o, now, w, h)
            now = Images.pixels(TrazoFile.decodeDataUrl(o.toString("US-ASCII"), w, h)!!, w, h)
        }
        assertArrayEquals(first, ByteArray(w * h * 4).also { now.get(it) })
    }
}
