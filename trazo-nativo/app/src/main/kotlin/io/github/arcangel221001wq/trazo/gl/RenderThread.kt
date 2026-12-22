package io.github.arcangel221001wq.trazo.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.EngineListener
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

    override fun onLooperPrepared() {
        try {
            initEgl()
            val e = Engine(AndroidGL(), listener)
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
        if (e.needsFrame) requestFrame()
        else {
            if (e.thumbsPending) handler.postDelayed({ requestFrame() }, 120)
            // el borde de la selección se mueve (hormigas): unos 15 cuadros por segundo, sin gastar de más
            if (e.animating) { handler.removeCallbacks(antsRun); handler.postDelayed(antsRun, 66) }
        }
    }

    private val antsRun = Runnable { engine?.let { if (it.animating) { it.redraw(); requestFrame() } } }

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
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
    }

    fun shutdown() {
        handler.post {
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
