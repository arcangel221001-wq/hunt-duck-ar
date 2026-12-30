package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.util.Base64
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.abs

/** Guardar y abrir animaciones, en la galería y en un .trazo, con el motor de verdad. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CuadrosTest {
    private val app get() = RuntimeEnvironment.getApplication()
    /** Un disco que falla cuando se le pide. */
    private class BadDisk : Disk() {
        @Volatile var full: (File) -> Boolean = { false }
        val made = ArrayList<String>()
        override fun output(f: File): FileOutputStream {
            if (full(f)) throw IOException("write failed: ENOSPC (No space left on device)")
            synchronized(made) { made.add(f.name) }
            return super.output(f)
        }
    }
    private val disk = BadDisk()
    private val m by lazy { AppModel(app, MesaGpu(), disk) }

    @After fun close() { disk.full = { false }; m.settle(); m.close(); m.rt.join(5000) }

    private fun canvas(m: AppModel = this.m) { m.waitFor("el lienzo") { m.screen == Screen.CANVAS && m.busy == null }; m.rt.setSurface(fakeSurface(), 400, 300); m.waitFor("el dibujo") { m.doc != null }; m.settle() }
    private fun open(id: String) { m.openDrawing(id); canvas() }
    private fun leave() { m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY && m.busy == null }; m.settle() }
    private fun rect(e: Engine, x0: Int, y0: Int, x1: Int, y1: Int, rgb: Int) { e.selectRect(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), SelMode.REPLACE); e.fillLayer(rgb); e.selectNone() }
    private fun bytes(b: ByteBuffer) = ByteArray(b.capacity()).also { val d = b.duplicate(); d.rewind(); d.get(it) }
    private val id get() = m.rt.get { it.doc.id }
    private fun dir(id: String = this.id) = File(m.store.root, id)
    private fun save() { m.saveNow(); m.settle() }
    private fun json(id: String = this.id) = JSONObject(File(dir(id), "doc.json").readText())
    private fun export(): ByteArray { val o = ByteArrayOutputStream(); m.store.io.submit { m.store.exportTrazo { o } }.get(); return o.toByteArray() }
    private fun import(b: ByteArray) { m.importDoc("Abriendo…") { m.store.importTrazo(b.inputStream()) }; m.waitFor("terminar") { m.busy == null }; m.settle() }

    /** Una animación con de todo: un fondo fijo, un video de seis cuadros, una capa que cambia y otra con texto en algunos. */
    private fun movie() {
        m.newDrawing(70, 50, 72f, 0xFFFFFF, "Animación"); canvas()
        m.act { e ->
            rect(e, 0, 30, 70, 50, 0x336699)
            val shots = List(6) { i -> video(i) }
            e.addVideo("Video", shots, Place.of(5f, 2.5f, 60f, 45f, 40, 30), 24)
            for (i in 0 until 6) { e.showFrame(i); if (i != 2) rect(e, 8 * i, 4 * i, 8 * i + 20, 4 * i + 13, 0x201008 * (i + 1)) }
            e.holdFrame(1, 3); e.setSpeed(15, Loop.BOUNCE)
            e.addLayer()
            e.setProps(e.doc.curLayer.id) { it.name = "Letras"; it.opacity = .5f; it.blend = Blend.MULTIPLY }
            for (i in listOf(1, 4)) { e.showFrame(i); rect(e, 30, 10, 60, 40, 0x00AA00) }
            e.showFrame(3)
        }
        m.settle()
    }

    /** Un cuadro de un video: un JPG, como los que saca de verdad. */
    private fun video(i: Int): Box {
        val bm = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        bm.eraseColor(0xFF000000.toInt() or (0x202020 * (i + 1)))
        val f = m.store.cels.fresh("jpg")
        f.outputStream().use { bm.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return m.store.cels.adopt(f, 40, 30)
    }

    /** Cómo se ve cada cuadro y lo que tiene cada capa en cada uno, sin tocar lo que se está viendo. */
    private class All(val doc: List<Any?>, val layers: List<List<Any?>>, val frames: List<ByteArray>, val px: List<List<ByteArray>>)
    private fun all() = m.rt.get { e ->
        val d = e.doc; val a = d.anim!!
        All(listOf(d.name, d.w, d.h, d.paper, d.cur, a.at, a.fps, a.loop, a.frames.map { it.hold }),
            d.layers.map { l -> listOf(l.name, l.opacity, l.visible, l.blend, l.locked, l.animated, l.video, if (l.animated) null else l.source, l.extra?.takeIf { it != """{"em":false}""" },
                e.celsOf(l)?.let { c -> a.frames.map { f -> c[f.id]?.let { it.place to it.source } } }) },
            a.frames.indices.map { bytes(e.readFrame(it, d.w, d.h)) },
            d.layers.map { l -> e.celsOf(l)?.let { c -> a.frames.map { f -> bytes(e.readCel(c[f.id])) } } ?: listOf(bytes(l.tex.read())) })
    }
    private fun same(a: All, b: All) {
        assertEquals(a.doc, b.doc)
        for (i in a.layers.indices) for (k in a.layers[i].indices) assertEquals("capa $i, $k", a.layers[i][k], b.layers[i][k])
        for (i in a.px.indices) for (k in a.px[i].indices) assertArrayEquals("capa $i, cuadro $k", a.px[i][k], b.px[i][k])
        for (i in a.frames.indices) assertArrayEquals("cuadro $i", a.frames[i], b.frames[i])
    }

    // ---------- la galería ----------

    @Test fun unaAnimacionSeGuardaYSeAbreIgual() {
        movie()
        val a = all()
        leave()
        val d = m.gallery.single()
        assertEquals(6, d.frames)
        // una imagen por contenido: 6 del video, 5 de una capa y 2 de la otra, más el fondo
        assertEquals(13, dir(d.id).listFiles()!!.count { it.name.startsWith("C") }); assertEquals(1, dir(d.id).listFiles()!!.count { it.name.endsWith(".bin") })
        assertEquals(6, dir(d.id).listFiles()!!.count { it.name.endsWith(".jpg") })
        open(d.id)
        same(a, all())
        assertNull(m.dialog); assertNull(m.toast)
        // pasar por todos los cuadros da lo mismo
        for (i in 0..5) { m.act { it.showFrame(i) }; m.settle(); assertArrayEquals("cuadro $i", a.frames[i], m.rt.get { e -> bytes(e.readComposite(true)) }) }
    }

    @Test fun alGuardarOtraVezSoloSeEscribeLoQueCambio() {
        movie(); save()
        val before = dir().listFiles()!!.map { it.name }.toSet()
        synchronized(disk.made) { disk.made.clear() }
        // pasar de cuadro no es un cambio de ninguna imagen
        m.act { it.showFrame(0); it.showFrame(5) }; m.settle(); save()
        assertEquals(before, dir().listFiles()!!.map { it.name }.toSet())
        assertEquals("solo doc.json y la miniatura", listOf("doc.json.tmp", "thumb.png.tmp"), synchronized(disk.made) { disk.made.toList() })
        assertEquals(5, json().getInt("frame"))
        // un trazo en un cuadro: una sola imagen nueva
        val named = names(); val a = all()
        m.act { e -> e.selectLayer(2); e.fillLayer(0xFF0000) }; m.settle(); save()
        assertEquals(1, (names() - named).size); assertEquals(1, (named - names()).size)
        // un cuadro que se elimina sigue en el disco mientras se pueda deshacer
        m.undo(); m.act { it.selectLayer(3) }; m.settle(); save()
        val whole = names()
        m.act { it.deleteFrame(1) }; m.settle(); save()
        assertEquals(10, names().size); assertTrue(whole.all { File(dir(), it).exists() })
        m.undo(); m.settle(); save()
        assertEquals(whole, names())
        same(a, all())
        m.act { it.deleteFrame(1) }; m.settle()
        // al salir no queda nada de más
        val id = id
        leave()
        assertEquals("queda una por contenido", 10, names(id).size)
        assertEquals(names(id) + "doc.json" + "thumb.png" + before.single { it.endsWith(".bin") }, dir(id).listFiles()!!.map { it.name }.toSet())
    }

    /** Las imágenes de cuadros que nombra doc.json. */
    private fun names(id: String = this.id): Set<String> {
        val out = HashSet<String>(); val l = json(id).getJSONArray("layers")
        for (i in 0 until l.length()) l.getJSONObject(i).optJSONArray("cels")?.let { c -> for (k in 0 until c.length()) out.add(c.getJSONObject(k).getString("file")) }
        return out
    }

    @Test fun loQueSePuedeDeshacerSigueDespuesDeGuardar() {
        movie()
        val a = all()
        m.act { it.deleteFrame(4); it.deleteFrame(0) }; m.settle(); save()
        m.act { e -> e.selectLayer(1); e.setProps(e.doc.curLayer.id) { it.locked = false }; e.deleteLayer() }; m.settle(); save()
        assertEquals(4, json().getJSONObject("anim").getJSONArray("frames").length())
        // memoria: la GPU ya no tiene nada de eso
        m.rt.get { it.trimMemory() }
        System.gc()
        repeat(4) { m.undo() }; m.act { it.selectLayer(3) }; m.settle()
        same(a, all())
        save()
        val id = id
        leave(); open(id)
        same(a, all())
    }

    @Test fun elMismoContenidoSeGuardaUnaSolaVez() {
        m.newDrawing(70, 50, 72f, 0xFFFFFF, "Fijo"); canvas()
        m.act { e -> rect(e, 5, 5, 40, 40, 0xAA5500); e.animate(AnimStart.OVER); repeat(9) { e.addFrame() }; e.setAnimated(e.doc.layers[0].id, true) }
        m.settle(); save()
        assertEquals(1, names().size)
        assertEquals(10, json().getJSONArray("layers").getJSONObject(0).getJSONArray("cels").getJSONObject(0).getJSONArray("f").length())
        val id = id; val a = all()
        leave(); open(id)
        same(a, all())
        // y sigue siendo uno solo
        m.rt.get { e -> val c = e.celsOf(e.doc.layers[0])!!.values.toList(); assertEquals(10, c.size); for (x in c) assertSame(c[0], x) }
    }

    @Test fun duplicarUnaAnimacion() {
        movie()
        val a = all(); val id = id
        leave()
        m.duplicateDrawings(listOf(id)); m.settle()
        val copy = m.gallery.single { it.id != id }
        assertEquals(6, copy.frames)
        m.deleteDrawings(listOf(id)); m.settle()
        open(copy.id)
        val b = all()
        assertEquals("Animación copia", b.doc[0])
        for (i in 0..5) assertArrayEquals(a.frames[i], b.frames[i])
    }

    // ---------- cuando algo falla ----------

    @Test fun sinEspacioNoSePierdeNada() {
        movie(); save()
        val saved = json().toString(); val id = id
        disk.full = { it.name.startsWith("C") }
        m.act { e -> e.selectLayer(2); rect(e, 0, 0, 30, 30, 0xFF0000); e.showFrame(0); rect(e, 0, 0, 30, 30, 0x00FF00); e.showFrame(1) }; m.settle()
        val a = all()
        var err: Throwable? = null
        m.saveNow { err = it }; m.settle()
        assertNotNull(err); assertTrue(m.toast!!, m.toast!!.contains("espacio"))
        assertEquals("lo guardado sigue como estaba", saved, json().toString())
        // lo que no se pudo escribir sigue en la memoria
        m.rt.get { it.trimMemory() }
        same(a, all())
        disk.full = { false }
        m.saveNow { err = it }; m.settle()
        assertNull(err)
        leave(); open(id)
        same(a, all())
    }

    @Test fun siSeCierraDeGolpeQuedaLoUltimoGuardado() {
        movie(); save()
        val a = all(); val id = id
        m.act { e -> e.selectLayer(2); e.showFrame(0); rect(e, 0, 0, 30, 30, 0x00FF00); e.showFrame(1); e.addFrame() }; m.settle()
        val loose = File(app.filesDir, "cuadros").walk().filter { it.isFile }.toList()
        assertTrue(loose.isNotEmpty())
        // otra vez que se abre la app: lo que quedó suelto se borra
        val other = File(app.filesDir, "cuadros/otra-1").also { it.mkdirs(); File(it, "C1-1.png").writeText("x") }
        val n = AppModel(app, MesaGpu())
        try {
            n.settle()
            assertFalse(other.exists()); assertTrue("lo de la app que sigue abierta no se toca", loose.all { it.exists() })
            n.openDrawing(id); canvas(n)
            n.rt.get { e -> for (i in 0..5) assertArrayEquals("cuadro $i", a.frames[i], bytes(e.readFrame(i, 70, 50))) }
        } finally { n.settle(); n.close(); n.rt.join(5000) }
    }

    @Test fun unCuadroDanadoNoImpideAbrirLosDemas() {
        movie()
        val a = all(); val id = id
        leave()
        val l = json(id).getJSONArray("layers")
        val ink = l.getJSONObject(2).getJSONArray("cels"); val text = l.getJSONObject(3).getJSONArray("cels")
        File(dir(id), ink.getJSONObject(0).getString("file")).delete()
        val broken = File(dir(id), text.getJSONObject(1).getString("file")).also { it.writeText("esto no es una imagen") }
        open(id)
        assertEquals("notice", m.dialog); assertTrue(m.notice!!.text, m.notice!!.text.contains("«Capa 2»"))
        m.act { it.showFrame(4) }; m.settle()
        assertTrue(m.toast.orEmpty(), m.toast.orEmpty().contains("cuadro"))
        for (i in listOf(1, 2, 3, 5)) assertArrayEquals("cuadro $i", a.frames[i], m.rt.get { e -> bytes(e.readFrame(i, 70, 50)) })
        // el dañado no se borra ni se cambia por uno vacío
        save(); assertTrue(broken.exists()); assertTrue(broken.name in names())
    }

    @Test fun seDibujaMientrasSeGuarda() {
        movie()
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        val t = Thread { var i = 0; while (!stop.get()) { val k = i++; m.rt.post { e -> if (e.ready && e.animated) { e.showFrame(k % 6); if (k % 3 == 0 && e.doc.curLayer.animated) rect(e, k % 40, 3, k % 40 + 9, 20, 0x111111 * (k % 15)) } }; Thread.sleep(4) } }
        t.start()
        var err: Throwable? = null
        repeat(12) { m.saveNow { if (it != null) err = it }; m.settle() }
        stop.set(true); t.join(); m.settle()
        assertNull(err?.stackTraceToString(), err)
        val a = all(); val id = id
        leave(); open(id)
        same(a, all())
    }

    // ---------- .trazo ----------

    @Test fun unProyectoAnimadoVaYVuelveIgual() {
        movie()
        // con el lienzo volteado y estirado: los lugares también viajan
        m.act { e -> e.flipCanvas(true); e.resizeCanvas(105, 75, 0, 0, true); e.resizeCanvas(90, 75, -9, 0, false) }; m.settle()
        val a = all()
        val b = export()
        import(b); canvas()
        same(a, all())
        assertNull(m.dialog); assertNull(m.toast)
        val id = id
        leave(); open(id); same(a, all())
        assertTrue(app.cacheDir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test fun unaVersionSinAnimacionVeElCuadroQueSeVeia() {
        movie()
        val a = all()
        val j = JSONObject(String(export()))
        val n = j.getJSONObject("anim")
        assertEquals(15, n.getInt("fps")); assertEquals("bounce", n.getString("loop")); assertEquals(3, n.getInt("cur"))
        assertEquals(listOf(1, 3, 1, 1, 1, 1), List(6) { n.getJSONArray("frames").getJSONObject(it).getInt("hold") })
        val l = j.getJSONArray("layers")
        assertFalse(l.getJSONObject(0).has("track")); assertTrue(l.getJSONObject(1).getBoolean("video"))
        val tracks = (1..3).map { l.getJSONObject(it).getInt("track") }
        assertEquals(3, tracks.toSet().size)
        // la imagen de cada capa es la del cuadro que se veía, y «cels» tiene lo de los demás
        val c = j.getJSONArray("cels")
        assertEquals(5 + 4 + 2, c.length())
        for (i in 0 until c.length()) c.getJSONObject(i).let { o ->
            assertTrue(o.getInt("t") in tracks); assertNotEquals(3, o.getJSONArray("f").getInt(0))
            assertTrue(o.getString("png").startsWith(if (o.getInt("t") == tracks[0]) "data:image/jpeg;base64," else "data:image/png;base64,"))
        }
        for (k in listOf("anim", "cels")) j.remove(k)
        import(j.toString().toByteArray()); canvas()
        m.rt.get { e ->
            assertNull(e.doc.anim); assertTrue(e.doc.layers.none { it.animated || it.video })
            assertArrayEquals(a.frames[3], bytes(e.readComposite(true)))
        }
    }

    @Test fun loRaroDeUnProyectoAnimadoNoLoRompe() {
        movie()
        val a = all()
        val j = JSONObject(String(export()))
        val c = j.getJSONArray("cels"); val t = j.getJSONArray("layers").getJSONObject(2).getInt("track")
        fun of(f: Int) = (0 until c.length()).mapNotNull { c.optJSONObject(it) }.first { it.getInt("t") == t && it.getJSONArray("f").getInt(0) == f }
        of(0).put("png", "data:image/png;base64,%%%no%%%")
        of(1).put("w", -5)
        of(4).put("sx", 9999)
        c.put(7).put(JSONObject.NULL).put(JSONObject().put("t", 999).put("f", JSONArray(listOf(1))).put("png", of(5).getString("png")).put("x", 0).put("y", 0))
        c.put(JSONObject().put("t", t).put("f", 400).put("png", of(5).getString("png")))
        import(j.toString().toByteArray()); canvas()
        assertEquals("notice", m.dialog); assertTrue(m.notice!!.text, m.notice!!.text.contains("«Capa 2»"))
        val b = all()
        assertEquals(a.doc, b.doc)
        for (i in listOf(2, 3, 5)) assertArrayEquals("cuadro $i", a.frames[i], b.frames[i])
        for (i in listOf(0, 1, 4)) assertTrue(b.px[2][i].all { it.toInt() == 0 })
        // cualquier cosa en «anim»
        for (x in listOf<Any>("hola", 5, JSONArray(), JSONObject(), JSONObject().put("frames", JSONArray()), JSONObject().put("frames", JSONArray(listOf(1, 2))).put("cur", 88).put("fps", -4).put("loop", 3))) {
            j.put("anim", x)
            import(j.toString().toByteArray()); canvas()
            m.rt.get { e -> e.doc.anim?.let { assertEquals(2, it.frames.size); assertEquals(1, it.fps); assertEquals(1, it.at) }; assertArrayEquals(a.px[0][0], bytes(e.doc.layers[0].tex.read())) }
        }
    }

    @Test fun lasImagenesDeOtroProgramaTambienValen() {
        // un PNG como los del navegador (sin premultiplicar), más chico que el lienzo y estirado
        m.newDrawing(70, 50, 72f, 0xFFFFFF, "Otro"); canvas()
        m.act { e -> e.animate(); e.addFrame() }; m.settle()
        val j = JSONObject(String(export()))
        val bm = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888); bm.eraseColor(0x80FF0000.toInt())
        val png = ByteArrayOutputStream().also { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val t = j.getJSONArray("layers").getJSONObject(0).getInt("track")
        j.put("cels", JSONArray().put(JSONObject().put("t", t).put("f", JSONArray(listOf(0))).put("x", 10).put("y", 5).put("w", 40).put("h", 40)
            .put("text", JSONObject().put("t", "Hola")).put("png", "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP))))
        import(j.toString().toByteArray()); canvas()
        m.rt.get { e ->
            val c = e.celsOf(e.doc.layers[0])!!.values.single()
            assertEquals("Hola", JSONObject(c.source!!).getJSONObject("text").getString("t"))
            val px = e.readCel(c)
            fun at(x: Int, y: Int) = List(4) { px.get((y * 70 + x) * 4 + it).toInt() and 255 }
            assertTrue(abs(at(30, 25)[3] - 128) <= 1 && abs(at(30, 25)[0] - 128) <= 1); assertEquals(0, at(5, 25)[3]); assertEquals(0, at(55, 25)[3])
        }
    }

    /** Pasa a la otra versión y vuelve: ver otro cuadro no es un cambio. */
    @Test fun lasMarcasNoDependenDelCuadroQueSeVe() {
        movie()
        val r = m.store.io.submit<Store.Ready> { m.store.mark() }.get()
        assertNotNull(r.pass)
        m.act { it.showFrame(0) }; m.settle()
        assertTrue(m.store.io.submit<Boolean> { m.store.still(r) }.get())
        assertTrue(m.store.io.submit<Boolean> { m.store.mark().same }.get())
        val f = File(app.cacheDir, "pasa.trazo")
        m.store.io.submit { m.store.writeTrazo(f, m.store.mark()) }.get()
        val a = all(); val id = id
        // vuelve igual: se abre el de aquí
        leave()
        assertFalse(m.store.io.submit<Store.Entry> { m.store.arrive(f) }.get().fresh)
        m.store.io.submit { m.store.close() }.get()
        // vuelve con un cambio: es el mismo dibujo, con lo nuevo
        val j = JSONObject(f.readText())
        j.put("passes", j.getString("passes") + ",marcanueva1"); j.getJSONObject("anim").put("fps", 8)
        f.writeText(j.toString())
        m.docs.arrive(f); canvas(); save()
        assertEquals(id, this.id)
        val b = all()
        assertEquals(8, b.doc[6])
        for (i in 0..5) assertArrayEquals("cuadro $i", a.frames[i], b.frames[i])
        assertEquals(6, json().getJSONObject("anim").getJSONArray("frames").length()); assertEquals(13, names().size)
    }

    /** Más grande que lo que se puede abrir: los cuadros se achican igual que las capas. */
    @Test fun unProyectoAnimadoMasGrandeQueLaGpuSeAchicaEntero() {
        fun png(w: Int, h: Int): String {
            val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bm.eraseColor(0xFF00FF00.toInt())
            return "data:image/png;base64," + Base64.encodeToString(ByteArrayOutputStream().also { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), Base64.NO_WRAP)
        }
        val j = JSONObject().put("app", "trazo").put("v", 2).put("w", 6000).put("h", 300)
            .put("anim", JSONObject().put("frames", JSONArray(listOf(JSONObject(), JSONObject()))).put("cur", 0))
            .put("layers", JSONArray().put(JSONObject().put("name", "A").put("track", 7).put("png", png(6000, 300))))
            .put("cels", JSONArray().put(JSONObject().put("t", 7).put("f", JSONArray(listOf(1))).put("x", 3000).put("y", 60).put("w", 600).put("h", 120).put("png", png(300, 60))))
        import(j.toString().toByteArray()); canvas()
        m.rt.get { e ->
            assertEquals(4096 to 205, e.doc.w to e.doc.h)
            val px = e.readCel(e.celsOf(e.doc.layers[0])!![e.doc.anim!!.frames[1].id])
            fun a(x: Int, y: Int) = px.get((y * 4096 + x) * 4 + 3).toInt() and 255
            // 3000..3600 × 60..180, por 4096 / 6000
            assertEquals(255, a(2052, 80)); assertEquals(0, a(2044, 80)); assertEquals(255, a(2453, 80)); assertEquals(0, a(2462, 80))
            assertEquals(0, a(2200, 38)); assertEquals(255, a(2200, 44)); assertEquals(255, a(2200, 119)); assertEquals(0, a(2200, 126))
        }
    }
}
