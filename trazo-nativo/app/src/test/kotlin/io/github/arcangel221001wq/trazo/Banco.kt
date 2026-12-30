package io.github.arcangel221001wq.trazo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.core.content.FileProvider
import io.github.arcangel221001wq.trazo.engine.GL
import io.github.arcangel221001wq.trazo.engine.LwjglGL
import io.github.arcangel221001wq.trazo.engine.MesaContext
import io.github.arcangel221001wq.trazo.engine.StrictGL
import io.github.arcangel221001wq.trazo.gl.Gpu
import io.github.arcangel221001wq.trazo.gl.Shown
import io.github.arcangel221001wq.trazo.ui.Actions
import org.junit.Assert.assertTrue
import org.junit.runners.model.FrameworkMethod
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.internal.bytecode.InstrumentationConfiguration
import java.io.File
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

/** Lo que la interfaz le pide a la actividad (archivos, cámara, la otra versión): en las pruebas no pasa nada, o lo que cada una anote. */
open class NoActions : Actions {
    override fun openImage(asLayer: Boolean) {}
    override fun openProject() {}
    override fun saveProject() {}
    override fun shareImage() {}
    override fun exportImage(jpg: Boolean) {}
    override fun applyFullscreen(on: Boolean) {}
    override fun exportPsd() {}
    override fun takePhoto() {}
    override fun importTip(brushId: String, invert: Boolean) {}
    override fun importBrush() {}
    override fun shareBrush(id: String) {}
}

/**
 * Un video pintado, de [sfps] cuadros por segundo: el cuadro n es todo del color de [paint], con la franja de arriba (un cuarto) blanca y la
 * de la izquierda negra, para saber si quedó derecho y qué parte se ve. [gate] se llama antes de entregar cada uno.
 */
class PaintedVideo(override val w: Int = 640, override val h: Int = 360, override val ms: Long = 5000, private val sfps: Int = 24,
                   private val gate: (Int) -> Unit = {}) : Video {
    @Volatile var closed = false
        private set
    val peeks = AtomicInteger()
    private fun index(us: Long) = (us * sfps / 1_000_000).toInt()
    private fun picture(n: Int, w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).run {
            drawColor(paint(n) or (255 shl 24))
            drawRect(0f, 0f, w * 1f, h / 4f, Paint().apply { color = Color.WHITE }); drawRect(0f, 0f, w / 8f, h * 1f, Paint().apply { color = Color.BLACK })
        }
    }
    override fun peek(at: Long, side: Int, exact: Boolean): Bitmap? {
        check(!closed); peeks.incrementAndGet()
        val k = side / maxOf(w, h).toFloat()
        return picture(index(at * 1000), maxOf(1, (w * k).toInt()), maxOf(1, (h * k).toInt()))
    }
    override fun read(at: LongArray, w: Int, h: Int, each: (Int, Bitmap?) -> Boolean) {
        check(!closed)
        var last = -1
        for ((i, t) in at.withIndex()) {
            check(t in 0..ms * 1000) { "se pidió $t en un video de $ms ms" }
            gate(i)
            val n = index(t)
            if (!each(i, if (n == last) null else picture(n, w, h))) return
            last = n
        }
    }
    override fun close() { closed = true }

    companion object {
        /** Los colores están lejos unos de otros: el JPEG los corre un poco. */
        fun paint(n: Int) = ((n % 5 + 1) * 48 shl 16) or ((n / 5 % 5 + 1) * 48 shl 8) or ((n / 25 % 5 + 1) * 48)
        /** Qué cuadro es el del color [rgb]. */
        fun which(rgb: Int): Int {
            fun digit(shift: Int) = (((rgb shr shift and 255) + 24) / 48 - 1).coerceIn(0, 4)
            return digit(16) + 5 * digit(8) + 25 * digit(0)
        }
    }
}

/** Dónde está la punta del lápiz en la ventana, cuándo, y con qué presión. */
class Tip(val x: Float, val y: Float, val t: Long, val p: Float = .5f)

/**
 * Lo que manda la tableta cuando se usa el lápiz: la [action] (de Android, o uno de los números de Samsung), dónde está ahora la punta y
 * las muestras intermedias ([past]). [window]: dónde está la ventana en la pantalla.
 */
fun penEvent(action: Int, at: Tip, buttons: Int = 0, past: List<Tip> = emptyList(), tool: Int = MotionEvent.TOOL_TYPE_STYLUS, down: Long = at.t,
             window: Pair<Float, Float> = 0f to 0f, meta: Int = 0): MotionEvent {
    val source = when (tool) { MotionEvent.TOOL_TYPE_MOUSE -> InputDevice.SOURCE_MOUSE; MotionEvent.TOOL_TYPE_FINGER -> InputDevice.SOURCE_TOUCHSCREEN; else -> InputDevice.SOURCE_STYLUS }
    fun at(q: Tip) = arrayOf(MotionEvent.PointerCoords().also { it.x = q.x + window.first; it.y = q.y + window.second; it.pressure = q.p })
    val all = past + at
    val props = arrayOf(MotionEvent.PointerProperties().also { it.id = 0; it.toolType = tool })
    val e = MotionEvent.obtain(down, all[0].t, action, 1, props, at(all[0]), meta, buttons, 1f, 1f, 7, 0, source, 0)
    for (q in all.drop(1)) e.addBatch(q.t, at(q), meta)
    e.offsetLocation(-window.first, -window.second)
    return e
}

/** Una superficie cualquiera (la GPU de las pruebas no dibuja en ella). */
fun fakeSurface(): Surface = object : Surface(SurfaceTexture(false)) { override fun isValid() = true }

/** Espera (hasta 40 s, por si el equipo está ocupado) a que [ok] se cumpla, mientras trabajan el disco, el hilo de dibujo y el principal. */
fun AppModel.waitFor(what: String, ok: () -> Boolean) {
    val t0 = System.currentTimeMillis()
    while (!ok()) {
        assertTrue("esperando: $what", System.currentTimeMillis() - t0 < 40_000)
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

/**
 * FileProvider recuerda las carpetas de la app mientras viva el proceso. En la tableta no cambian; aquí cada prueba tiene las suyas, y con
 * las de otra no se podría compartir nada.
 */
fun forgetSharedFolders() {
    val f = FileProvider::class.java.getDeclaredField("sCache"); f.isAccessible = true
    (f.get(null) as MutableMap<*, *>).clear()
}

/** Las ventanas abiertas (la actividad, diálogos y menús), en orden. */
fun windows(): List<View> {
    val wmg = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
    val f = wmg.javaClass.getDeclaredField("mViews"); f.isAccessible = true
    @Suppress("UNCHECKED_CAST") return ArrayList(f.get(wmg) as List<View>).filter { it.isShown && it.width > 0 }
}

/** Cómo se ve la app: la actividad y, encima, cada ventana (diálogo o menú) en su lugar. Se llama en el hilo principal. */
fun Activity.picture(): Bitmap {
    val main = window.decorView
    val bm = Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
    val c = Canvas(bm)
    main.draw(c)
    for (v in windows()) {
        if (v === main) continue
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: continue
        if ((lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) c.drawColor(Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
        val hg = lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK; val vg = lp.gravity and Gravity.VERTICAL_GRAVITY_MASK
        val x = (if (hg == Gravity.CENTER_HORIZONTAL) (main.width - v.width) / 2 else 0) + lp.x
        val y = (if (vg == Gravity.CENTER_VERTICAL) (main.height - v.height) / 2 else 0) + lp.y
        c.save(); c.translate(x.toFloat(), y.toFloat()); v.draw(c); c.restore()
    }
    return bm
}

fun Bitmap.savePng(to: File) = to.outputStream().use { check(compress(Bitmap.CompressFormat.PNG, 100, it)) }

/** Pasa [ms] del reloj de la app (guardado automático, avisos que se van…). */
fun AppModel.later(ms: Long) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); settle() }
