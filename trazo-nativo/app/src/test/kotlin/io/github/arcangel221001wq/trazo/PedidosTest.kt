package io.github.arcangel221001wq.trazo

import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.gl.Gpu
import io.github.arcangel221001wq.trazo.gl.Shown
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Cuándo se guarda, qué se pregunta y qué se recupera: las reglas de [Documents] para no perder nada. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PedidosTest {
    private val app get() = RuntimeEnvironment.getApplication()

    /** Un disco que se llena ([full]) o que tarda ([slow]: espera a que se abra). */
    private class TestDisk : Disk() {
        @Volatile var full = false
        @Volatile var slow: CountDownLatch? = null
        @Volatile var writes = 0
        override fun output(f: File): FileOutputStream {
            slow?.await(20, TimeUnit.SECONDS)
            if (full) throw IOException("open failed: ENOSPC (No space left on device)")
            writes++
            return super.output(f)
        }
    }
    private val disk = TestDisk()
    private var gpu = MesaGpu()
    private val models = ArrayList<AppModel>()
    private fun model(g: Gpu = gpu) = AppModel(app, g, disk).also { models.add(it) }
    private val m by lazy { model() }

    @After fun close() { disk.slow?.countDown(); disk.full = false; for (x in models) { x.settle(); x.close(); x.rt.join(5000) } }

    private fun AppModel.canvas() { waitFor("el lienzo") { screen == Screen.CANVAS && busy == null }; rt.setSurface(fakeSurface(), 400, 300); waitFor("el dibujo") { doc != null }; settle() }
    private fun AppModel.start(name: String = "Prueba") { newDrawing(64, 48, 72f, 0xFFFFFF, name); canvas(); later(3000); assertTrue(saved) }
    private fun AppModel.fill(rgb: Int) { act { it.fillLayer(rgb) }; settle() }
    private fun AppModel.color() = rt.get { e -> val p = e.readLayer(e.doc.layers[0]); if (p.get(3).toInt() == 0) -1 else ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) }
    private fun AppModel.id() = rt.get { it.doc.id }
    /** El color guardado en el disco (se abre con otro modelo). */
    private fun onDisk(id: String): Int { val o = model(MesaGpu()); o.openDrawing(id); o.canvas(); return o.color() }

    @Test fun seGuardaSoloUnRatoDespues() {
        m.newDrawing(64, 48, 72f, 0xFFFFFF, "Prueba"); m.canvas()
        m.later(1000)
        assertEquals("uno nuevo queda en la galería enseguida", 1, m.store.list().size)
        m.later(3000); assertTrue(m.saved)
        m.fill(0xFF0000)
        assertFalse(m.saved)
        m.later(1000); assertFalse("todavía no", m.saved)
        m.fill(0x00FF00)
        m.later(2000); assertFalse("cada cambio espera de nuevo", m.saved)
        m.later(700); assertTrue(m.saved)
        assertEquals(0x00FF00, onDisk(m.id()))
        // mover la vista también se guarda (se abre como se dejó), sin volver a escribir las capas
        val files = File(m.store.root, m.id()).list()!!.filter { it.endsWith(".bin") }
        m.engine { it.view.zoomAt(100f, 100f, 2f); it.viewChanged() }; m.settle(); val z = m.viewZoom; m.later(3000); assertTrue(m.saved)
        assertEquals(files, File(m.store.root, m.id()).list()!!.filter { it.endsWith(".bin") })
        val o = model(MesaGpu()); o.openDrawing(m.id()); o.canvas(); assertEquals(z, o.viewZoom, .001f)
    }

    /** Aunque se dibuje sin parar, algo queda guardado cada minuto; y nunca en medio de un trazo. */
    @Test fun dibujarSinPararTambienGuarda() {
        m.start()
        for (i in 0 until 29) { m.fill(0x010101 * (i + 1)); m.later(2000) }
        assertFalse(m.saved)
        m.penDown = true
        m.fill(0xABCDEF); m.later(2000); m.fill(0xABCDEE)
        val w = disk.writes
        m.later(5000); assertEquals("con el lápiz apoyado se espera", w, disk.writes)
        m.penDown = false
        m.later(300); assertTrue(m.saved)
        assertEquals(0xABCDEE, onDisk(m.id()))
    }

    @Test fun siSeCambiaMientrasSeGuardaSeGuardaOtraVez() {
        m.start()
        m.fill(0xFF0000)
        val gate = CountDownLatch(1); disk.slow = gate
        m.saveNow()
        // el disco está ocupado; se sigue pintando
        m.act { it.fillLayer(0x0000FF) }
        m.rt.get { }; org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        gate.countDown(); disk.slow = null
        m.settle(); m.settle()
        assertFalse("lo último todavía no está", m.saved)
        m.later(3000); assertTrue(m.saved)
        assertEquals(0x0000FF, onDisk(m.id()))
    }

    @Test fun noSeSaleSinGuardarSinPreguntar() {
        m.start(); m.fill(0xFF0000); m.later(3000); val id = m.id()
        m.fill(0x0000FF)
        disk.full = true
        m.goHome(); m.waitFor("la pregunta") { m.dialog == "unsaved" }
        assertEquals(Screen.CANVAS, m.screen)
        // «Quedarme»: se sigue dibujando, y se vuelve a intentar solo
        m.dialog = null
        assertEquals(0x0000FF, m.color())
        disk.full = false
        m.later(21_000); assertTrue(m.saved)
        assertEquals(0x0000FF, onDisk(id))
        // «Salir sin guardar»: queda lo último que sí se guardó
        m.fill(0x00FF00); disk.full = true
        m.goHome(); m.waitFor("la pregunta") { m.dialog == "unsaved" }
        m.leaveAnyway(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        assertNull(m.dialog); assertNull(m.doc); assertTrue(m.saved)
        disk.full = false
        m.later(60_000)
        assertEquals(0x0000FF, onDisk(id))
    }

    /** Lo mismo cuando se iba a abrir otro dibujo: después de decidir, se abre. */
    @Test fun salirSinGuardarSigueConLoQueSeIbaAHacer() {
        m.start("Uno"); val one = m.id()
        m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        m.start("Dos"); m.fill(0xFF0000)
        disk.full = true
        m.openDrawing(one); m.waitFor("la pregunta") { m.dialog == "unsaved" }
        assertNull("nada tapa la pregunta", m.busy)
        disk.full = false
        m.leaveAnyway(); m.waitFor("el otro") { m.doc?.name == "Uno" }
        assertEquals(Screen.CANVAS, m.screen)
    }

    @Test fun elAvisoDeQueNoSeGuardaSaleUnaVez() {
        m.start(); disk.full = true
        m.fill(0xFF0000); m.later(2600)
        assertEquals("No queda espacio en la tableta. Libera un poco y vuelve a intentarlo.", m.toast)
        m.later(5000); assertNull(m.toast)
        m.later(20_000); assertNull("no se repite en cada intento", m.toast); assertFalse(m.saved)
        disk.full = false
        m.later(21_000); assertTrue(m.saved)
        disk.full = true; m.fill(0x00FF00); m.later(2600)
        assertNotNull("si vuelve a pasar, se avisa otra vez", m.toast)
    }

    // ---------- la GPU y el sistema ----------

    @Test fun siAndroidReiniciaLaGpuSeRecuperaLoGuardado() {
        m.start(); m.fill(0xFF0000); m.later(3000)
        val id = m.id()
        var n = 0
        gpu.shows = { if (n++ == 0) Shown.LOST else Shown.OK }
        m.rt.post { it.redraw() }
        m.waitFor("recuperar") { n > 1 && m.busy == null && m.doc != null }; m.settle()
        assertEquals(id, m.id()); assertEquals(0xFF0000, m.color()); assertEquals(Screen.CANVAS, m.screen)
        assertEquals("La tableta reinició la GPU. Se recuperó lo último guardado.", m.toast)
        // el motor nuevo tiene los pinceles, el color y la herramienta
        m.setColor(0x123456); m.settle()
        assertEquals(0x123456, m.rt.get { it.color }); assertEquals(m.brushId(), m.rt.get { it.tool })
        m.fill(0x00FF00); m.later(3000); assertTrue(m.saved)
        assertEquals(0x00FF00, onDisk(id))
    }

    /** Se pierde mientras se está guardando para salir: el dibujo queda como en el último guardado y se puede volver a abrir. */
    @Test fun siSeReiniciaAlSalirNoQuedaNadaColgado() {
        m.start(); m.fill(0xFF0000); m.later(3000)
        val id = m.id()
        val gate = CountDownLatch(1); disk.slow = gate
        m.fill(0x00FF00)
        m.goHome(); m.rt.get { }
        gpu.shows = { gpu.shows = { Shown.OK }; Shown.LOST }
        m.rt.post { it.redraw() }
        Thread.sleep(100)
        gate.countDown(); disk.slow = null
        m.waitFor("terminar") { m.screen == Screen.GALLERY || m.dialog == "unsaved" }
        if (m.dialog == "unsaved") { m.leaveAnyway(); m.waitFor("la galería") { m.screen == Screen.GALLERY } }
        assertNull(m.busy)
        m.openDrawing(id); m.canvas()
        assertTrue(m.color() in listOf(0xFF0000, 0x00FF00))
    }

    @Test fun alVolverSigueElDibujoQueEstabaAbierto() {
        m.start(); m.fill(0xFF0000); val id = m.id()
        m.onStop(); m.settle()
        assertTrue(m.saved)
        // Android cierra la app; la nueva recibe el id
        val b = model(MesaGpu())
        b.docs.restore(id); b.canvas()
        assertEquals(id, b.id()); assertEquals(0xFF0000, b.color())
        assertEquals("salió bien: no queda marcado", "", b.pref("volver", ""))
    }

    /** Si la app se cierra justo al volver a abrir ese dibujo, la próxima vez empieza en la galería (no se cierra para siempre). */
    @Test fun unDibujoQueCierraLaAppNoLaBloquea() {
        m.start(); val id = m.id(); m.onStop(); m.settle()
        val b = model(MesaGpu()); b.docs.restore(id)
        // (se cerró antes de terminar: queda la marca)
        b.setPref("volver", id)
        val c = model(MesaGpu()); c.docs.restore(id); c.settle(); c.settle()
        assertEquals(Screen.GALLERY, c.screen)
        val d = model(MesaGpu()); d.docs.restore(id); d.canvas()
        assertEquals("y a la siguiente se intenta otra vez", id, d.id())
    }

    /** Cerrar la app y volver enseguida: lo que faltaba guardar se guarda antes de que la nueva mire el disco. */
    @Test fun cerrarYVolverEnseguida() {
        m.start(); m.fill(0xFF0000); m.later(3000); val id = m.id()
        val gate = CountDownLatch(1); disk.slow = gate
        m.fill(0x00FF00); m.onStop()
        val closing = m.close()
        val b = AppModel(app, MesaGpu(), disk, closing).also { models.add(it) }
        b.openDrawing(id)
        Thread.sleep(100); assertNotEquals("espera", Screen.CANVAS, b.screen)
        gate.countDown(); disk.slow = null
        b.canvas()
        assertEquals(0x00FF00, b.color())
    }

    // ---------- la galería ----------

    @Test fun duplicarRenombrarYBorrar() {
        m.start("Uno"); m.fill(0xFF0000); val id = m.id()
        m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY && m.gallery.size == 1 }
        m.duplicateDrawings(listOf(id)); m.waitFor("la copia") { m.gallery.size == 2 }
        val copy = m.gallery.first { it.id != id }
        assertEquals("Uno copia", copy.name)
        m.renameDrawing(copy.id, "Dos"); m.waitFor("el nombre") { m.gallery.any { it.name == "Dos" } }
        assertEquals(0xFF0000, onDisk(copy.id))
        m.deleteDrawings(listOf(id, "no existe")); m.waitFor("borrar") { m.gallery.size == 1 }
        assertEquals("Dos", m.gallery.single().name)
        assertEquals(0xFF0000, onDisk(copy.id))
    }

    /** Borrar uno que no se pudo renombrar, uno con el id vacío…: nunca se toca otra cosa. */
    @Test fun unIdRaroNoBorraNada() {
        m.start(); m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        for (bad in listOf("", ".", "..", "../drawings", "a/b")) {
            m.toast = null
            m.deleteDrawings(listOf(bad)); m.waitFor("el aviso") { m.toast != null }
        }
        assertEquals(1, m.store.list().size)
    }

    @Test fun unDibujoMasGrandeQueLoQueDaLaGpuNoSeAbreMal() {
        m.start(); val id = m.id(); m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        val f = File(File(m.store.root, id), "doc.json")
        // una tableta con texturas de hasta 2048 px
        val small = MesaGpu { g -> object : GL by g { override fun getInteger(name: Int) = if (name == GL.MAX_TEXTURE_SIZE) 2048 else g.getInteger(name) } }
        val b = model(small)
        b.settle(); assertEquals(2048, b.maxSide)
        f.writeText(f.readText().replace("\"w\":64", "\"w\":3000"))
        b.openDrawing(id); b.waitFor("el aviso") { b.toast != null && b.busy == null }
        assertEquals("Ese dibujo mide 3000 × 48 px, y la GPU de esta tableta llega a 2048 px por lado", b.toast)
        assertEquals(Screen.GALLERY, b.screen)
    }

    @Test fun unDocJsonRotoSeAvisa() {
        m.start("Uno"); val one = m.id(); m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        m.start("Dos"); m.fill(0xFF0000)
        File(File(m.store.root, one), "doc.json").writeText("{\"w\":")
        m.openDrawing(one); m.waitFor("el aviso") { m.toast != null && m.busy == null }
        assertEquals("Los datos de ese dibujo están dañados: no se pudo abrir", m.toast)
        m.waitFor("de vuelta") { m.doc?.name == "Dos" }; m.settle()
        assertEquals(0xFF0000, m.color())
    }

    /** Se apagó la tableta justo al reemplazar doc.json: vale el que quedó al lado. */
    @Test fun unReemplazoAMediasSeEntiende() {
        m.start("Uno"); m.fill(0xFF0000); m.later(3000); val id = m.id(); m.goHome(); m.waitFor("la galería") { m.screen == Screen.GALLERY }
        val d = File(m.store.root, id)
        assertTrue(File(d, "doc.json").renameTo(File(d, "doc.json.tmp")))
        assertEquals(1, m.store.list().size)
        m.openDrawing(id); m.canvas(); assertEquals(0xFF0000, m.color())
        m.fill(0x00FF00); m.later(3000)
        assertEquals(setOf("doc.json", "thumb.png"), d.list()!!.filter { !it.endsWith(".bin") }.toSet())
    }
}
