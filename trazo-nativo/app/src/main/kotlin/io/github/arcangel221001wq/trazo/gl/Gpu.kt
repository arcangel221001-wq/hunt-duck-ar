package io.github.arcangel221001wq.trazo.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import io.github.arcangel221001wq.trazo.engine.GL

/**
 * De dónde salen OpenGL y el momento de cada cuadro: en la tableta, de EGL y de la pantalla ([EglGpu]); en las pruebas, de un
 * OpenGL por software sin pantalla. Todo se llama desde el hilo de dibujo.
 */
interface Gpu {
    /** Crea el contexto y lo deja puesto en este hilo. Lanza una excepción si no se puede. */
    fun start(): GL
    /** Suelta la ventana y el contexto. */
    fun stop()

    /** Desde ahora se dibuja en [s], que mide [w] × [h] px. false: esa superficie no sirve (p. ej., ya se fue). */
    fun attach(s: Surface, w: Int, h: Int): Boolean
    /** Suelta la ventana; el contexto sigue puesto. */
    fun detach()

    /** Muestra lo dibujado. */
    fun present(): Shown

    /** Llama a [f] cuando empiece el próximo cuadro de la pantalla, con su hora en nanosegundos. */
    fun nextFrame(f: (Long) -> Unit)
}

/** Qué pasó al mostrar un cuadro. */
enum class Shown {
    OK,
    /** La ventana ya no sirve: hay que esperar otra. */
    NO_WINDOW,
    /** Android reinició la GPU: se perdió el contexto con todo lo que tenía. */
    LOST,
}

/** OpenGL ES 3.0 de la tableta. */
class EglGpu : Gpu {
    // null hasta que existan: las constantes EGL_NO_* solo se leen en el hilo de dibujo, cuando ya hay EGL
    private var display: EGLDisplay? = null
    private var config: EGLConfig? = null
    private var context: EGLContext? = null
    /** Un píxel, para que el contexto siga puesto cuando no hay ventana. */
    private var idle: EGLSurface? = null
    private var window: EGLSurface? = null
    private var windowOf: Surface? = null

    override fun start(): GL {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(d != null && d != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay" }
        display = d
        val v = IntArray(2)
        check(EGL14.eglInitialize(d, v, 0, v, 1)) { "eglInitialize" }
        val attrs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_NONE)
        val found = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(d, attrs, 0, found, 0, 1, n, 0) && n[0] > 0) { "eglChooseConfig" }
        config = found[0]
        val c = EGL14.eglCreateContext(d, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(c != null && c != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
        context = c
        idle = EGL14.eglCreatePbufferSurface(d, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        check(use(idle)) { "eglMakeCurrent" }
        return AndroidGL()
    }

    private fun use(s: EGLSurface?) = s != null && s != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, s, s, context)

    override fun attach(s: Surface, w: Int, h: Int): Boolean {
        // la misma ventana con otro tamaño: EGL la ajusta sola
        if (window != null && windowOf === s) return use(window) || drop()
        detach()
        // con una superficie que ya se soltó, Android no contesta con un error: lanza una excepción
        val made = try { EGL14.eglCreateWindowSurface(display, config, s, intArrayOf(EGL14.EGL_NONE), 0) } catch (e: RuntimeException) {
            Log.w("Trazo", "eglCreateWindowSurface", e); null
        }
        if (made == null || made == EGL14.EGL_NO_SURFACE) return false
        window = made; windowOf = s
        return use(made) || drop()
    }

    /** La ventana no sirve: la suelta. Siempre es false. */
    private fun drop(): Boolean { Log.w("Trazo", "eglMakeCurrent ${EGL14.eglGetError()}"); detach(); return false }

    override fun detach() {
        val w = window ?: return
        use(idle)
        EGL14.eglDestroySurface(display, w)
        window = null; windowOf = null
    }

    override fun present(): Shown {
        val w = window ?: return Shown.NO_WINDOW
        if (EGL14.eglSwapBuffers(display, w)) return Shown.OK
        val error = EGL14.eglGetError()
        Log.w("Trazo", "eglSwapBuffers 0x${Integer.toHexString(error)}")
        if (error == EGL14.EGL_CONTEXT_LOST) return Shown.LOST
        detach()
        return Shown.NO_WINDOW
    }

    private var onFrame: ((Long) -> Unit)? = null
    private val callback = Choreographer.FrameCallback { t -> onFrame?.invoke(t) }
    override fun nextFrame(f: (Long) -> Unit) { onFrame = f; Choreographer.getInstance().postFrameCallback(callback) }

    override fun stop() {
        val d = display ?: return
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        window?.let { EGL14.eglDestroySurface(d, it) }
        idle?.let { EGL14.eglDestroySurface(d, it) }
        context?.let { EGL14.eglDestroyContext(d, it) }
        EGL14.eglTerminate(d)
        window = null; windowOf = null; idle = null; context = null; config = null; display = null
    }
}
