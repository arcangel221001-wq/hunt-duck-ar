package io.github.arcangel221001wq.trazo

import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Surface
import io.github.arcangel221001wq.trazo.engine.GL
import io.github.arcangel221001wq.trazo.engine.LwjglGL
import io.github.arcangel221001wq.trazo.engine.MesaContext
import io.github.arcangel221001wq.trazo.engine.StrictGL
import io.github.arcangel221001wq.trazo.gl.Gpu
import io.github.arcangel221001wq.trazo.gl.Shown
import org.junit.Assert.assertTrue
import org.junit.runners.model.FrameworkMethod
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.internal.bytecode.InstrumentationConfiguration
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

/** Robolectric con OpenGL de verdad: la biblioteca nativa de LWJGL se carga una sola vez, fuera de su cargador de clases. */
class MesaRunner(c: Class<*>) : RobolectricTestRunner(c) {
    override fun createClassLoaderConfig(method: FrameworkMethod): InstrumentationConfiguration =
        InstrumentationConfiguration.Builder(super.createClassLoaderConfig(method)).doNotAcquirePackage("org.lwjgl.").build()
}

/**
 * La GPU de las pruebas: OpenGL ES por software (Mesa) en el hilo de dibujo de la app, con el control estricto de las pruebas del
 * motor. [wrap] permite poner otro control encima (p. ej. MemGL, para que falte memoria).
 */
class MesaGpu(private val wrap: (GL) -> GL = { it }) : Gpu {
    private var context: MesaContext? = null
    /** Qué contesta al mostrar un cuadro (para probar las fallas de la ventana y de la GPU). */
    @Volatile var shows: () -> Shown = { Shown.OK }
    @Volatile var window = false
        private set
    val starts = AtomicInteger()
    val frames = AtomicInteger()
    val attaches = AtomicInteger()
    private val handler by lazy { Handler(Looper.myLooper()!!) }

    override fun start(): GL {
        starts.incrementAndGet()
        context = MesaContext()
        return wrap(StrictGL(LwjglGL()))
    }
    override fun stop() { window = false; context?.close(); context = null }
    override fun attach(s: Surface, w: Int, h: Int): Boolean { attaches.incrementAndGet(); context!!.screen(w, h); window = true; return true }
    override fun detach() { window = false }
    override fun present(): Shown { frames.incrementAndGet(); return shows() }
    override fun nextFrame(f: (Long) -> Unit) { handler.post { f(System.nanoTime()) } }
}

/** Una superficie cualquiera (la GPU de las pruebas no dibuja en ella). */
fun fakeSurface(): Surface = object : Surface(SurfaceTexture(false)) { override fun isValid() = true }

/** Espera (hasta 10 s) a que [ok] se cumpla, mientras trabajan el disco, el hilo de dibujo y el hilo principal. */
fun AppModel.waitFor(what: String, ok: () -> Boolean) {
    val t0 = System.currentTimeMillis()
    while (!ok()) {
        assertTrue("esperando: $what", System.currentTimeMillis() - t0 < 10_000)
        settle()
    }
}

/** Deja que termine lo que ya se mandó al disco, al motor (hasta que no le quede nada que dibujar) y al hilo principal. */
fun AppModel.settle() {
    store.io.submit {}.get()
    // sin ventana no se dibuja: no se espera para siempre
    if (rt.failed == null) for (i in 0 until 40) if (!(runCatching { rt.get { it.needsFrame } }.getOrNull() ?: break)) break
    shadowOf(Looper.getMainLooper()).idle()
}

/** Pasa [ms] del reloj de la app (guardado automático, avisos que se van…). */
fun AppModel.later(ms: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); settle() }
