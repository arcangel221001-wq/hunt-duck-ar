package io.github.arcangel221001wq.trazo.gl

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Surface
import io.github.arcangel221001wq.trazo.FrameMeter
import io.github.arcangel221001wq.trazo.Perf
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.EngineListener
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/**
 * El hilo de dibujo: tiene el contexto de OpenGL y el motor. Las órdenes que se le mandan con [post] se ejecutan al comienzo del
 * cuadro siguiente (sincronizado con la pantalla), justo antes de dibujar: así el lápiz se ve con la menor espera posible.
 *
 * Ningún error de una orden cierra la app ni deja el motor a medias: lo que estaba en curso se descarta y [Host.onEngineError] lo
 * cuenta.
 */
class RenderThread(private val ctx: Context, private val gpu: Gpu, private val host: Host) :
    HandlerThread("trazo-gl", Process.THREAD_PRIORITY_URGENT_DISPLAY) {

    /** A quién se le avisa. Todo llega en este hilo. */
    interface Host : EngineListener {
        /** Hay un motor nuevo, sin ningún documento: al arrancar, o después de [onGpuLost]. */
        fun onEngine(e: Engine)
        /** No hay OpenGL: no se puede dibujar. */
        fun onEngineFailed(why: String)
        /** Una orden o un cuadro falló. */
        fun onEngineError(t: Throwable)
        /** Android reinició la GPU: el documento abierto se perdió de su memoria (el motor nuevo ya está listo). */
        fun onGpuLost()
        /** La sesión de rendimiento quedó andando (true) o el sistema no la da (false). */
        fun onBoost(on: Boolean)
    }

    /** getLooper() espera a que el hilo arranque: se puede mandar trabajo desde el primer momento, sin carreras. */
    private val handler by lazy { Handler(looper) }
    private class Order(val run: (Engine) -> Unit, val lost: (() -> Unit)?)
    private val queue = ConcurrentLinkedQueue<Order>()
    private val requested = AtomicBoolean(false)
    private var scheduled = false

    private var engine: Engine? = null
    /** Por qué no hay OpenGL (null si todo está bien). */
    @Volatile var failed: String? = null
        private set

    private var surface: Surface? = null
    /** Se está dibujando en [surface], que mide [sw] × [sh]. */
    private var attached = false
    private var sw = 0
    private var sh = 0
    /** Veces seguidas que falló un cuadro, y que la ventana no sirvió. */
    private var badFrames = 0
    private var badWindows = 0

    /** Modo de aceleración por hardware (ver [setBoost]). */
    @Volatile var boost = false
        private set
    private val booster by lazy { Boost(ctx, Process.myTid()) }
    /** Medidas de los cuadros cada medio segundo (para el indicador). null: no se mide. En este hilo. */
    @Volatile var onPerf: ((Perf) -> Unit)? = null
    private val meter = FrameMeter()

    // ---------- arrancar y cerrar ----------

    override fun onLooperPrepared() = boot()

    private fun boot() {
        try {
            val e = Engine(gpu.start(), host)
            e.asyncReads = boost
            Log.i("Trazo", "GPU: ${e.g.renderer} · máscara ${e.g.maskFmt} · textura máx. ${e.g.maxTex}")
            engine = e
            host.onEngine(e)
        } catch (t: Throwable) {
            Log.e("Trazo", "No se pudo iniciar OpenGL", t)
            engine = null
            val why = t.message ?: t.toString()
            failed = why
            forget()
            host.onEngineFailed(why)
        }
    }

    /** Se perdió el contexto: todo lo que estaba en la GPU ya no existe (no hay nada que soltar). Se empieza con un motor nuevo. */
    private fun reboot() {
        Log.w("Trazo", "Se perdió el contexto de OpenGL")
        engine = null
        attached = false
        forget()
        runCatching { gpu.stop() }
        boot()
        if (failed != null) return
        surface?.let { attached = gpu.attach(it, sw, sh) }
        host.onGpuLost()
        requestFrame()
    }

    fun shutdown() {
        handler.post {
            booster.close()
            runCatching { engine?.release() }
            engine = null
            runCatching { gpu.stop() }
            quitSafely()
        }
    }

    // ---------- órdenes ----------

    /**
     * Ejecuta [fn] en el hilo de dibujo, en el cuadro siguiente. Si no llega a terminar (no hay OpenGL, la GPU se reinició antes o
     * falló), se llama a [lost] en el hilo que sea: así quien espera una respuesta sabe que no va a llegar.
     */
    fun post(lost: (() -> Unit)? = null, fn: (Engine) -> Unit) {
        if (failed != null) { lost?.invoke(); return }
        queue.add(Order(fn, lost))
        // pudo fallar justo en el medio
        if (failed != null) forget() else requestFrame()
    }

    /** Las órdenes que esperaban ya no se van a ejecutar. */
    private fun forget() { while (true) (queue.poll() ?: return).lost?.invoke() }

    /**
     * Ejecuta [fn] en el hilo de dibujo ya (sin esperar al cuadro, y después de lo que se mandó antes) y espera su resultado. Es
     * para el hilo del disco, que guarda y abre. Lanza lo que lance [fn]; o una excepción si no hay motor o si no contesta en
     * [timeoutMs] (entonces, si [fn] no había empezado, ya no se ejecuta).
     */
    fun <T> get(timeoutMs: Long = 30_000, fn: (Engine) -> T): T {
        val task = FutureTask {
            val e = engine ?: throw IllegalStateException(failed ?: "El motor no está listo")
            drain(e)
            try { fn(e) } catch (t: Throwable) { runCatching { e.g.recover() }; throw t }
            finally { if (e.needsFrame) requestFrame() }
        }
        check(handler.post(task)) { "El hilo de dibujo ya se cerró" }
        try { return task.get(timeoutMs, TimeUnit.MILLISECONDS) }
        catch (e: TimeoutException) { task.cancel(false); throw e }
        catch (e: ExecutionException) { throw e.cause ?: e }
    }

    private fun drain(e: Engine) {
        while (true) {
            val o = queue.poll() ?: return
            try { o.run(e) } catch (t: Throwable) { o.lost?.invoke(); fail(e, t) }
        }
    }

    private fun fail(e: Engine, t: Throwable) {
        Log.e("Trazo", "motor", t)
        runCatching { e.recover() }
        host.onEngineError(t)
    }

    // ---------- cuadros ----------

    fun requestFrame() {
        // sin OpenGL no hay nada que dibujar: no se piden cuadros
        if (failed != null) return
        if (requested.compareAndSet(false, true)) handler.post { if (!scheduled) { scheduled = true; gpu.nextFrame(onFrame) } }
    }

    private val onFrame = { timeNs: Long ->
        scheduled = false
        requested.set(false)
        tick(timeNs)
    }

    private fun tick(timeNs: Long) {
        val e = engine ?: return
        val t0 = System.nanoTime()
        drain(e)
        // sin ventana (en la galería) solo se hace el trabajo pendiente: no se piden más cuadros, así no se gasta batería; cuando
        // vuelve la ventana, setSurface dibuja enseguida
        if (!attached || !draw(e)) return
        val work = System.nanoTime() - t0
        booster.report(work)
        onPerf?.let { f -> meter.frame(timeNs, work)?.let(f) }
        next(e)
    }

    /** Dibuja y muestra un cuadro. false si no se pudo. */
    private fun draw(e: Engine): Boolean {
        try { e.frame(sw, sh) } catch (t: Throwable) {
            // se intenta otra vez, ya sin lo que estaba a medias; si vuelve a fallar no se insiste cuadro tras cuadro: se espera a
            // que haya algo nuevo que dibujar
            if (badFrames++ == 0) { fail(e, t); requestFrame() } else { Log.e("Trazo", "cuadro", t); runCatching { e.g.recover() } }
            return false
        }
        badFrames = 0
        when (gpu.present()) {
            Shown.OK -> { badWindows = 0; return true }
            Shown.LOST -> reboot()
            Shown.NO_WINDOW -> {
                attached = false
                val s = surface
                if (s != null && s.isValid && badWindows++ < 3) { attached = gpu.attach(s, sw, sh); if (attached) { e.redraw(); requestFrame() } }
            }
        }
        return false
    }

    /** Qué sigue después de un cuadro: otro, las miniaturas o esperar. */
    private fun next(e: Engine) {
        if (e.needsFrame) { requestFrame(); return }
        if (e.thumbsPending) later(e)
        // lo que se mueve solo (la animación que se reproduce, el borde de la selección): se dibuja cuando le toca, sin gastar de más
        val ms = e.nextIn
        // un poco antes: el cuadro sale con la pantalla siguiente
        if (ms >= 0) { handler.removeCallbacks(again); handler.postDelayed(again, max(0L, ms - 8L)) }
    }

    private val again = Runnable { engine?.let { if (it.nextIn >= 0) { it.redraw(); requestFrame() } } }

    /** Las miniaturas se hacen fuera de los cuadros: no hace falta volver a dibujar la pantalla para eso. */
    private val thumbs = Runnable {
        val e = engine ?: return@Runnable
        try { e.thumbs() } catch (t: Throwable) { Log.e("Trazo", "miniaturas", t); runCatching { e.g.recover() } }
        if (e.needsFrame) requestFrame() else if (e.thumbsPending) later(e)
    }

    private fun later(e: Engine) {
        handler.removeCallbacks(thumbs)
        // las que vienen de la GPU se miran seguido (la copia tarda unos milisegundos)
        handler.postDelayed(thumbs, if (e.thumbsInFlight) 12L else 120L)
    }

    // ---------- la ventana ----------

    /** La ventana está lista (o cambió de tamaño). */
    fun setSurface(s: Surface, w: Int, h: Int) {
        handler.post {
            surface = s; sw = w; sh = h
            badWindows = 0
            if (engine == null) return@post
            attached = w > 0 && h > 0 && gpu.attach(s, w, h)
            if (!attached) return@post
            booster.surface(s)
            engine?.redraw()
            tick(System.nanoTime())
        }
    }

    /** Dibuja un cuadro ya, y después llama a [done] (en este hilo): Android espera a que el lienzo esté pintado para mostrarlo. */
    fun drawNow(done: () -> Unit) {
        val sent = handler.post { try { engine?.redraw(); tick(System.nanoTime()) } finally { done() } }
        if (!sent) done()
    }

    /** La ventana se va: hay que soltarla antes de volver (el contexto sigue vivo). */
    fun dropSurface() {
        val done = CountDownLatch(1)
        val sent = handler.post {
            try { surface = null; attached = false; booster.surface(null); gpu.detach() } finally { done.countDown() }
        }
        if (sent) done.await(2, TimeUnit.SECONDS)
    }

    // ---------- aceleración por hardware ----------

    /**
     * Modo de aceleración por hardware: el procesador sigue el ritmo de la pantalla (sesión de rendimiento de Android 12+) y las
     * miniaturas se leen de la GPU sin esperarla.
     */
    fun setBoost(on: Boolean) {
        boost = on
        handler.post {
            engine?.asyncReads = on
            val running = if (on && engine == null) false else booster.set(on)
            running?.let(host::onBoost)
        }
    }

    /** La frecuencia de la pantalla (cuadros por segundo): el tiempo que tiene cada cuadro. */
    fun setRefresh(rate: Float) { handler.post { booster.refresh(rate) } }

    /** Cuántos cuadros por segundo pedirle a la superficie del lienzo (0: lo que elija el sistema). */
    fun setFrameRate(rate: Float) { handler.post { booster.frameRate(rate) } }
}
