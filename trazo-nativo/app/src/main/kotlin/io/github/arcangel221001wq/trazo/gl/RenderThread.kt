package io.github.arcangel221001wq.trazo.gl

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PerformanceHintManager
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import android.view.Choreographer
import android.view.Surface
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.EngineListener
import io.github.arcangel221001wq.trazo.FrameMeter
import io.github.arcangel221001wq.trazo.Perf
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * El hilo de dibujo: tiene el contexto de OpenGL y el motor. Todo lo que toca el motor se le manda con [post] y se
 * ejecuta al comienzo del cuadro siguiente (sincronizado con la pantalla por Choreographer), justo antes de dibujar:
 * así el lápiz se ve con la menor espera posible.
 */
class RenderThread(private val listener: EngineListener, private val onReady: (Engine) -> Unit, private val onFail: (String) -> Unit = {}) :
    HandlerThread("trazo-gl", Process.THREAD_PRIORITY_URGENT_DISPLAY), Choreographer.FrameCallback {

    /** getLooper() espera a que el hilo arranque: se puede mandar trabajo desde el primer momento, sin carreras. */
    private val handler by lazy { Handler(looper) }
    // null hasta que existan (las constantes EGL_NO_* solo se leen en el hilo, cuando ya hay EGL)
    private var display: EGLDisplay? = null
    private var context: EGLContext? = null
    private var config: EGLConfig? = null
    private var pbuffer: EGLSurface? = null
    private var window: EGLSurface? = null
    private fun hasWindow() = window != null && window != EGL14.EGL_NO_SURFACE
    private var sw = 0
    private var sh = 0
    var engine: Engine? = null
        private set
    private val queue = ConcurrentLinkedQueue<(Engine) -> Unit>()
    private val requested = AtomicBoolean(false)
    private var scheduled = false
    @Volatile var failed: String? = null
        private set

    // ---------- aceleración por hardware ----------
    /** Para pedir la sesión de rendimiento (Android 12+). */
    @Volatile var ctx: Context? = null
    private var surface: Surface? = null
    private var tid = 0
    /** Modo de aceleración por hardware (ver [setBoost]). */
    @Volatile var boost = false
        private set
    private var hz = 60f
    private var wantHz = 0f
    /** La superficie a la que ya se le pidió una frecuencia (con el modo apagado no se le pide nada). */
    private var votedOn: Surface? = null
    private var hint: HintLike? = null
    /** Avisa si la sesión de rendimiento quedó andando (true) o el sistema no la da (false). En este hilo. */
    @Volatile var onBoost: ((Boolean) -> Unit)? = null
    /** Medidas de los cuadros cada medio segundo (para el indicador). null: no se mide. En este hilo. */
    @Volatile var onPerf: ((Perf) -> Unit)? = null
    private val meter = FrameMeter()

    override fun onLooperPrepared() {
        tid = Process.myTid()
        try {
            initEgl()
            val e = Engine(AndroidGL(), listener)
            e.asyncReads = boost
            engine = e
            Log.i("Trazo", "GPU: ${e.g.renderer} · máscara ${e.g.maskFmt} · textura máx. ${e.g.maxTex}")
            onReady(e)
        } catch (t: Throwable) {
            Log.e("Trazo", "No se pudo iniciar OpenGL", t)
            failed = t.message ?: t.toString()
            onFail(failed!!)
        }
    }

    private fun initEgl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != null && display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay" }
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "eglInitialize" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE)
        val cfgs = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(display, attrs, 0, cfgs, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        config = cfgs[0]
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(context != null && context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        pbuffer = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)) { "eglMakeCurrent" }
    }

    /** Ejecuta [fn] en el hilo de dibujo, en el cuadro siguiente. */
    fun post(fn: (Engine) -> Unit) { if (failed != null) return; queue.add(fn); requestFrame() }

    /** Ejecuta ya (sin esperar al cuadro): para guardar y leer píxeles. */
    fun run(fn: (Engine) -> Unit) { handler.post { engine?.let { e -> drain(e); fn(e); if (e.needsFrame) requestFrame() } } }

    fun requestFrame() {
        // sin OpenGL no hay nada que dibujar: no se piden cuadros (ni se junta trabajo)
        if (failed != null) return
        if (requested.compareAndSet(false, true)) handler.post { schedule() }
    }

    private fun schedule() {
        if (!scheduled) { scheduled = true; Choreographer.getInstance().postFrameCallback(this) }
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        requested.set(false)
        val e = engine ?: return
        val t0 = System.nanoTime()
        drain(e)
        // sin ventana (en la galería) solo se hace el trabajo pendiente: no se piden más cuadros, así no se gasta
        // batería; cuando vuelve la ventana, setSurface dibuja enseguida
        if (!hasWindow() || sw <= 0) return
        try {
            e.frame(sw, sh)
            if (!EGL14.eglSwapBuffers(display, window)) Log.w("Trazo", "eglSwapBuffers ${EGL14.eglGetError()}")
        } catch (t: Throwable) {
            Log.e("Trazo", "cuadro", t)
        }
        val work = System.nanoTime() - t0
        // al sistema: cuánto tardó este cuadro (sube el ritmo del procesador antes de que se pierda uno)
        hint?.report(work)
        onPerf?.let { f -> meter.frame(frameTimeNanos, work)?.let(f) }
        if (e.needsFrame) requestFrame()
        else {
            if (e.thumbsPending) scheduleThumbs(e)
            // el borde de la selección se mueve (hormigas): unos 15 cuadros por segundo, sin gastar de más
            if (e.animating) { handler.removeCallbacks(antsRun); handler.postDelayed(antsRun, 66) }
        }
    }

    private val antsRun = Runnable { engine?.let { if (it.animating) { it.redraw(); requestFrame() } } }

    /** Las miniaturas se hacen fuera de los cuadros: no hace falta volver a dibujar la pantalla para eso. */
    private val thumbRun = Runnable {
        val e = engine ?: return@Runnable
        try { e.thumbs() } catch (t: Throwable) { Log.e("Trazo", "miniaturas", t) }
        if (e.needsFrame) requestFrame() else if (e.thumbsPending) scheduleThumbs(e)
    }

    private fun scheduleThumbs(e: Engine) {
        handler.removeCallbacks(thumbRun)
        // las que vienen de la GPU se miran seguido (la copia tarda unos milisegundos)
        handler.postDelayed(thumbRun, if (e.thumbsInFlight) 12L else 120L)
    }

    /**
     * Modo de aceleración por hardware: el procesador sigue el ritmo de la pantalla (sesión de rendimiento de
     * Android 12+) y las miniaturas se leen de la GPU sin esperarla.
     */
    fun setBoost(on: Boolean) {
        boost = on
        handler.post { engine?.asyncReads = on; updateHint() }
    }

    /** La frecuencia de la pantalla (cuadros por segundo): el tiempo que tiene cada cuadro. */
    fun setRefresh(rate: Float) { handler.post { if (rate > 1f && rate != hz) { hz = rate; updateHint() } } }

    /** Cuántos cuadros por segundo pedirle a la superficie del lienzo (0: lo que elija el sistema). */
    fun setFrameRate(rate: Float) { handler.post { wantHz = rate; applyFrameRate() } }

    private fun updateHint() {
        val c = ctx
        if (boost && Build.VERSION.SDK_INT >= 31 && c != null && tid != 0 && engine != null) {
            val target = (1_000_000_000.0 / hz.coerceIn(24f, 240f)).toLong()
            val h = hint
            if (h != null) h.target(target)
            else {
                hint = runCatching { HintSession.create(c, tid, target) }.getOrNull()
                onBoost?.invoke(hint != null)
            }
        } else {
            hint?.close(); hint = null
            if (boost) onBoost?.invoke(false)
        }
    }

    private fun applyFrameRate() {
        val s = surface ?: return
        if (Build.VERSION.SDK_INT < 30 || !s.isValid) return
        // nunca se le pidió nada a esta superficie: no hay nada que quitar
        if (wantHz <= 0f && votedOn !== s) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) s.setFrameRate(wantHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
            else s.setFrameRate(wantHz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }.onFailure { Log.w("Trazo", "setFrameRate", it) }
        votedOn = if (wantHz > 0f) s else null
    }

    private fun drain(e: Engine) {
        while (true) {
            val f = queue.poll() ?: break
            try { f(e) } catch (t: Throwable) { Log.e("Trazo", "orden", t) }
        }
    }

    /** La ventana está lista (o cambió de tamaño). */
    fun setSurface(s: Surface, w: Int, h: Int) {
        val done = CountDownLatch(1)
        handler.post {
            try {
                if (!hasWindow()) {
                    window = EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0)
                }
                if (hasWindow()) EGL14.eglMakeCurrent(display, window, window, context)
                sw = w; sh = h
                surface = s
                applyFrameRate()
                engine?.let { if (it.view.setScreen(w, h)) it.viewChanged() else it.redraw() }
            } finally { done.countDown() }
            requested.set(false); scheduled = false
            doFrame(System.nanoTime())
        }
        done.await(2, TimeUnit.SECONDS)
    }

    /** La ventana se va: hay que soltarla antes de volver (el contexto sigue vivo con el pbuffer). */
    fun dropSurface() {
        val done = CountDownLatch(1)
        handler.post {
            if (hasWindow()) {
                EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context)
                EGL14.eglDestroySurface(display, window)
                window = null
            }
            surface = null
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun shutdown() {
        handler.post {
            hint?.close(); hint = null
            engine?.release(); engine = null
            if (display != null && display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (hasWindow()) EGL14.eglDestroySurface(display, window)
                if (pbuffer != null) EGL14.eglDestroySurface(display, pbuffer)
                if (context != null) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
            quitSafely()
        }
    }
}

/** Lo que usa el hilo de dibujo de la sesión de rendimiento (así la clase de Android 12 solo se carga si existe). */
private interface HintLike {
    fun report(ns: Long)
    fun target(ns: Long)
    fun close()
}

/**
 * Sesión de rendimiento de Android 12+ (ADPF): el sistema sabe cuánto tiempo tiene cada cuadro del hilo de dibujo y
 * cuánto tardó, y sube (o baja) el ritmo del procesador a tiempo, antes de que se pierda un cuadro.
 */
@RequiresApi(31)
private class HintSession private constructor(private val s: PerformanceHintManager.Session) : HintLike {
    override fun report(ns: Long) { if (ns > 0) runCatching { s.reportActualWorkDuration(ns) } }
    override fun target(ns: Long) { runCatching { s.updateTargetWorkDuration(ns) } }
    override fun close() { runCatching { s.close() } }
    companion object {
        fun create(c: Context, tid: Int, target: Long): HintLike? =
            c.getSystemService(PerformanceHintManager::class.java)?.createHintSession(intArrayOf(tid), target)?.let { HintSession(it) }
    }
}
