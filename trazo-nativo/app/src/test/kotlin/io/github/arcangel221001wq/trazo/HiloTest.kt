package io.github.arcangel221001wq.trazo

import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.GL
import io.github.arcangel221001wq.trazo.gl.Gpu
import io.github.arcangel221001wq.trazo.gl.RenderThread
import io.github.arcangel221001wq.trazo.gl.Shown
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** El hilo de dibujo: ninguna falla de una orden, de un cuadro, de la ventana o de la GPU cierra la app ni la deja colgada. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HiloTest {
    private class Host : RenderThread.Host {
        val errors: MutableList<Throwable> = Collections.synchronizedList(ArrayList())
        val engines = AtomicInteger()
        val lost = AtomicInteger()
        @Volatile var why: String? = null
        override fun onEngine(e: Engine) { engines.incrementAndGet(); e.newDoc(64, 64) }
        override fun onEngineFailed(why: String) { this.why = why }
        override fun onEngineError(t: Throwable) { errors.add(t) }
        override fun onGpuLost() { lost.incrementAndGet() }
        override fun onBoost(on: Boolean) {}
    }

    private val host = Host()
    private val gpu = MesaGpu()
    private val threads = ArrayList<RenderThread>()

    private fun thread(g: Gpu = gpu) = RenderThread(RuntimeEnvironment.getApplication(), g, host).also { threads.add(it); it.start() }

    @After fun close() { threads.forEach { it.shutdown(); it.join(5000) } }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        while (!ok()) { assertTrue("esperando: $what", System.currentTimeMillis() - t0 < 20_000); Thread.sleep(2) }
    }

    /** Cuántos cuadros se dibujan en un rato (sin que nadie los pida). */
    private fun framesIn(ms: Long): Int { val a = gpu.frames.get(); Thread.sleep(ms); return gpu.frames.get() - a }

    @Test fun unaOrdenQueFallaNoSeLlevaLasDemas() {
        val rt = thread()
        rt.setSurface(fakeSurface(), 200, 100)
        val seen = AtomicInteger()
        rt.post { throw IllegalStateException("a propósito") }
        rt.post { seen.incrementAndGet() }
        waitFor("la orden siguiente") { seen.get() == 1 }
        assertEquals(1, host.errors.size)
        // y se puede seguir pintando
        assertTrue(rt.get { it.ready })
        waitFor("un cuadro") { gpu.frames.get() > 0 }
    }

    @Test fun loQueSePideDevuelveSuErrorAQuienLoPidio() {
        val rt = thread()
        val e = runCatching { rt.get<Int> { throw IllegalStateException("a propósito") } }.exceptionOrNull()
        assertEquals("a propósito", e?.message)
        assertTrue("ese error es de quien lo pidió", host.errors.isEmpty())
        // lo que se pide va después de lo que se mandó antes
        val order = Collections.synchronizedList(ArrayList<Int>())
        rt.post { order.add(1) }; rt.post { order.add(2) }
        assertEquals(3, rt.get { order.add(3); order.size })
        assertEquals(listOf(1, 2, 3), order.toList())
    }

    @Test fun siNoContestaNoSeQuedaEsperando() {
        val rt = thread()
        rt.get { }
        val ran = AtomicInteger()
        rt.post { Thread.sleep(600) }
        Thread.sleep(50)
        val e = runCatching { rt.get(100) { ran.incrementAndGet() } }.exceptionOrNull()
        assertTrue("$e", e is java.util.concurrent.TimeoutException)
        rt.get { }
        assertEquals("lo que ya no espera nadie no se hace", 0, ran.get())
    }

    @Test fun sinOpenGLNadaSeCuelga() {
        val rt = thread(object : Gpu by gpu { override fun start(): GL = throw IllegalStateException("sin GPU") })
        waitFor("el aviso") { host.why != null }
        assertEquals("sin GPU", host.why); assertEquals("sin GPU", rt.failed)
        val t0 = System.currentTimeMillis()
        assertEquals("sin GPU", runCatching { rt.get { } }.exceptionOrNull()?.message)
        rt.post { }
        rt.setSurface(fakeSurface(), 10, 10); rt.setBoost(true); rt.dropSurface()
        assertTrue("contesta enseguida", System.currentTimeMillis() - t0 < 2000)
    }

    @Test fun unCuadroQueFallaSiempreNoGastaBateria() {
        val rt = thread()
        rt.setSurface(fakeSurface(), 200, 100)
        rt.get { }
        waitFor("un cuadro") { gpu.frames.get() > 0 }
        val tries = AtomicInteger()
        rt.get { e -> e.overlay = { tries.incrementAndGet(); throw IllegalStateException("cuadro") } }
        rt.post { it.redraw() }
        waitFor("la falla") { tries.get() >= 2 }
        Thread.sleep(150)
        assertTrue("no insiste sin parar: ${tries.get()}", tries.get() <= 3)
        assertEquals("avisa una vez", 1, host.errors.size)
        // cuando deja de fallar, se vuelve a dibujar
        rt.get { it.overlay = null }
        val before = gpu.frames.get()
        rt.post { it.redraw() }
        waitFor("cuadros otra vez") { gpu.frames.get() > before }
    }

    @Test fun siAndroidReiniciaLaGpuSeEmpiezaDeNuevo() {
        val rt = thread()
        rt.setSurface(fakeSurface(), 200, 100)
        waitFor("un cuadro") { gpu.frames.get() > 0 }
        val n = AtomicInteger()
        gpu.shows = { if (n.getAndIncrement() == 0) Shown.LOST else Shown.OK }
        rt.post { it.redraw() }
        waitFor("el aviso") { host.lost.get() == 1 }
        assertEquals(2, gpu.starts.get()); assertEquals(2, host.engines.get())
        assertNull(rt.failed)
        waitFor("cuadros con el motor nuevo") { n.get() >= 2 }
        assertTrue(gpu.window)
        assertEquals(64, rt.get { it.doc.w })
    }

    @Test fun unaVentanaQueNoSirveNoSePruebaSinParar() {
        val rt = thread()
        rt.setSurface(fakeSurface(), 200, 100)
        waitFor("un cuadro") { gpu.frames.get() > 0 }
        gpu.shows = { Shown.NO_WINDOW }
        rt.post { it.redraw() }
        Thread.sleep(200)
        val a = gpu.attaches.get()
        assertTrue("$a", a in 2..6)
        assertEquals("sin ventana no hay cuadros", 0, framesIn(80))
        // vuelve la ventana
        gpu.shows = { Shown.OK }
        val before = gpu.frames.get()
        rt.setSurface(fakeSurface(), 200, 100)
        waitFor("cuadros") { gpu.frames.get() > before }
    }

    @Test fun sinVentanaNoSeDibujaPeroSiSeTrabaja() {
        val rt = thread()
        rt.setSurface(fakeSurface(), 200, 100)
        waitFor("un cuadro") { gpu.frames.get() > 0 }
        rt.dropSurface()
        assertFalse(gpu.window)
        val seen = AtomicInteger()
        val before = gpu.frames.get()
        rt.post { it.redraw(); seen.incrementAndGet() }
        waitFor("la orden") { seen.get() == 1 }
        Thread.sleep(50)
        assertEquals(before, gpu.frames.get())
        // «dibuja ya» contesta siempre, haya ventana o no
        val done = AtomicInteger()
        rt.drawNow { done.incrementAndGet() }
        waitFor("contesta") { done.get() == 1 }
        rt.setSurface(fakeSurface(), 300, 100)
        waitFor("un cuadro al volver") { gpu.frames.get() > before }
    }
}
