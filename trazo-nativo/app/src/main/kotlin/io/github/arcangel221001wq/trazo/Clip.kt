package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.arcangel221001wq.trazo.engine.*
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * El video que se está por insertar: qué parte, a cuántos cuadros por segundo y cómo queda en el lienzo. Va en el dibujo abierto, [doc], o
 * (null) en uno nuevo con su forma. Lo que se lee del video va en su propio hilo.
 */
class Clip internal constructor(private val m: AppModel, private val video: Video, val name: String, private val doc: DocInfo?) {
    val into = doc != null
    /** El color que queda alrededor, si no lo cubre todo. */
    val paper = doc?.paper ?: 0
    /** La animación donde va. null: el dibujo todavía no es una. */
    val anim: Anim? = doc?.anim
    val w = video.w; val h = video.h; val ms = video.ms

    // ---------- qué parte ----------

    var fps by mutableIntStateOf(anim?.fps ?: Anim.FPS)
        private set
    /** Cuántos cuadros hay lugar para llenar. */
    private val room = if (anim == null) Anim.MAX_FRAMES else anim.frames.drop(anim.at).sumOf { it.hold } + Anim.MAX_FRAMES - anim.frames.size
    private val tick get() = 1000f / fps
    /** Lo menos y lo más que puede durar la parte que se usa. */
    private val least get() = min(ceil(tick).toLong(), ms)
    private val most get() = (room * tick).toLong().coerceIn(least, ms)
    /** Desde y hasta dónde se usa (ms). */
    var from by mutableLongStateOf(0L)
        private set
    var to by mutableLongStateOf(min(most, FIRST))
        private set
    val frames get() = ((to - from) / tick).roundToInt().coerceIn(1, room)
    /** No entra todo el video. */
    val cut get() = to - from >= most && most < ms

    /** Mueve el comienzo, el final o la parte entera. Si no entra o queda vacía, la otra punta la sigue. */
    fun start(t: Long) { from = t.coerceIn(0, ms - least); to = to.coerceIn(from + least, min(ms, from + most)); look(from) }
    fun end(t: Long) { to = t.coerceIn(least, ms); from = from.coerceIn(max(0, to - most), to - least); look(to - least) }
    fun slide(t: Long) { val n = to - from; from = t.coerceIn(0, ms - n); to = from + n; look(from) }
    fun speed(n: Int) { fps = n; end(to) ; look(from) }

    // ---------- cómo queda ----------

    /** Llena el lienzo, y lo que sobra no se ve; si no, entra entero. */
    var fill by mutableStateOf(false)
    /** Tiene la forma del lienzo: llenarlo o entrar entero es lo mismo. */
    val fits = doc == null || abs(w * doc.h - h * doc.w) <= max(w * doc.h, h * doc.w) / 100

    /** A qué tamaño se guardan las imágenes y dónde van, en un lienzo de [cw] × [ch]. */
    internal class Plan(val cw: Int, val ch: Int, val iw: Int, val ih: Int, val place: Place)

    internal fun plan(): Plan {
        fun even(v: Float) = max(2, (v / 2).roundToInt() * 2)
        val grow = SIDE / max(w, h).toFloat()
        val cw = doc?.w ?: even(w * grow); val ch = doc?.h ?: even(h * grow)
        val kx = cw / w.toFloat(); val ky = ch / h.toFloat()
        val k = if (fill || doc == null) max(kx, ky) else min(kx, ky)
        // lo que hace falta para que se vean bien en el lienzo, y nunca más grandes que el video
        val s = min(1f, min(k, grow))
        val iw = max(1, (w * s).roundToInt()); val ih = max(1, (h * s).roundToInt())
        val place = if (fill && doc != null) {
            val sw = min(iw.toFloat(), iw * cw / (w * k)); val sh = min(ih.toFloat(), ih * ch / (h * k))
            Place(0f, 0f, cw.toFloat(), ch.toFloat(), (iw - sw) / 2, (ih - sh) / 2, sw, sh)
        } else {
            val pw = if (doc == null) cw else min(cw, max(1, (w * k).roundToInt())); val ph = if (doc == null) ch else min(ch, max(1, (h * k).roundToInt()))
            Place.of(((cw - pw) / 2).toFloat(), ((ch - ph) / 2).toFloat(), pw.toFloat(), ph.toFloat(), iw, ih)
        }
        return Plan(cw, ch, iw, ih, place)
    }
    /** Lo que mide el dibujo nuevo. */
    val size get() = plan().let { it.cw to it.ch }
    /** Más o menos cuánto va a ocupar en la tableta. */
    val bytes get() = plan().let { (it.iw * it.ih * .16f).toLong() * frames }

    // ---------- mirarlo ----------

    /** El video de principio a fin, en unas pocas imágenes. */
    val strip = mutableStateMapOf<Int, ImageBitmap>()
    /** Lo que se ve donde se está eligiendo. */
    var shown by mutableStateOf<ImageBitmap?>(null)
        private set
    /** La tableta no pudo mostrarlo. */
    var blind by mutableStateOf(false)
        private set

    private val thread = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, LinkedBlockingQueue()) { r -> Thread(r, "trazo-video") }
    private val wanted = AtomicLong(-1)

    /** Muestra lo que hay en el momento [t]. Mientras se arrastra, lo que no se alcanzó a leer se salta. */
    private fun look(t: Long) {
        if (wanted.getAndSet(t) >= 0 || thread.isShutdown) return
        thread.execute {
            val at = wanted.getAndSet(-1)
            val b = (video.peek(at, LOOK, true) ?: video.peek(at, LOOK, false))?.asImageBitmap()
            // si ni el primero se puede mirar, tampoco se va a poder insertar
            m.main.post { if (b != null) shown = b else if (shown == null) m.film.unread(this); blind = b == null }
        }
    }

    init {
        look(0)
        for (i in 0 until STRIP) thread.execute { video.peek((ms * (i + .5) / STRIP).toLong(), 200, false)?.asImageBitmap()?.let { b -> m.main.post { strip[i] = b } } }
    }

    /** Ya no hace falta. */
    fun close() {
        if (thread.isShutdown) return
        thread.queue.clear()
        thread.execute { video.close() }
        thread.shutdown()
    }

    // ---------- insertarlo ----------

    /** Lee la parte elegida y la pone en el dibujo. Puede tardar: se ve cuánto falta, y se puede cancelar. */
    fun insert() {
        val p = plan()
        val step = 1_000_000.0 / fps
        // un poco después de que empieza cada tiempo: justo al empezar, un redondeo daría el cuadro de al lado
        val at = LongArray(frames) { from * 1000 + ((it + .25) * step).toLong() }
        val work = Work(m, READING)
        fun shots(s: Store): List<Box> {
            if (s.cels.free < bytes * 5 / 4 + SPARE) throw Problem("No hay lugar en la tableta para ese video: hacen falta unos ${max(1, bytes / 1_000_000)} MB. Libera espacio o elige una parte más corta.")
            return read(s, at, p, work).also { work.last() }
        }
        fun ended() { close(); work.last() }
        val done = "Listo: el video está debajo, en su propia capa. Dibuja encima, cuadro por cuadro."
        if (into) {
            m.shapes.commit()
            // lo que ya se dibujó queda guardado antes de empezar algo largo
            m.saveNow()
            m.onDisk({ try { m.store.addVideo(shots(m.store), p.place, fps, p.cw, p.ch) } finally { ended() } }) { r ->
                m.busy = null
                val x = r.exceptionOrNull()
                if (x == null) m.say(done) else if (x !is Stopped) m.tell("No se pudo insertar el video", explain(x, "Algo falló al leerlo. Prueba otra vez, o con una parte más corta."))
            }
        } else m.importDoc(READING) {
            try { m.store.newFromVideo(name, shots(m.store), p.place, fps, p.cw, p.ch) } finally { ended() }
            m.main.post { m.say(done) }
            emptyList()
        }
    }

    /** Lee lo que se ve en los momentos [at] y lo guarda en archivos: uno por cuadro, o el mismo si el video no cambió. */
    private fun read(s: Store, at: LongArray, p: Plan, work: Work): List<Box> {
        val pool = Executors.newFixedThreadPool(2)
        val made = ArrayList<Future<Box>>()
        fun <T> Future<T>.wait(): T = try { get() } catch (x: ExecutionException) { throw x.cause ?: x }
        try {
            thread.submit { video.read(at, p.iw, p.ih) { i, b ->
                // si el disco va más lento que el video, se lo espera
                if (b != null) { made.getOrNull(made.size - 4)?.wait(); made.add(pool.submit(Callable { s.cels.photo(b) })) } else made.add(made.last())
                work.at((i + 1f) / at.size)
            } }.wait()
            if (work.stopped) throw Stopped()
            if (made.size < at.size) throw Problem("El video está dañado: no se pudo leer completo. Prueba con un tramo más corto o con otro video.")
            return made.map { it.wait() }
        } catch (t: Throwable) {
            // lo que se alcanzó a guardar no hace falta
            for (f in made.distinct()) runCatching { s.cels.drop(f.get()) }
            throw t
        } finally { pool.shutdown() }
    }

    companion object {
        /** Cuántas imágenes tiene la tira. */
        const val STRIP = 10
        /** Lo que se elige de entrada en un video largo (ms). */
        private const val FIRST = 20_000L
        /** El lado más largo de un dibujo que nace de un video, y lo más que miden sus imágenes. */
        private const val SIDE = 1920
        private const val LOOK = 900
        /** Lo que tiene que quedar libre en la tableta después de insertarlo. */
        private const val SPARE = 60_000_000L
        private const val READING = "Leyendo el video…"
    }
}

/** Pone en el dibujo abierto (de [w] × [h], lo que medía al empezar a leer) un video ya leído. */
internal fun Store.addVideo(shots: List<Box>, place: Place, fps: Int, w: Int, h: Int) = rt.get { e ->
    if (!e.ready || e.doc.w != w || e.doc.h != h) throw Problem("El dibujo cambió mientras se leía el video. Vuelve a insertarlo.")
    e.addVideo("Video", shots, place, fps)
}

/** Un dibujo nuevo con un video ya leído: abajo, en su capa, y encima una vacía para dibujar. */
internal fun Store.newFromVideo(name: String, shots: List<Box>, place: Place, fps: Int, w: Int, h: Int) = loading {
    rt.get { e ->
        e.beginDoc(w, h, 72f, 0xFFFFFF, true, name.take(60), newId())
        e.loadFrames(shots.map { 1 }, 0, fps, Loop.REPEAT)
        val same = HashMap<Box, Cel>()
        e.appendLayer(LoadedLayer("Video", 1f, true, Blend.NORMAL, false, false, null, locked = true, video = true,
            cels = shots.withIndex().associate { (i, b) -> i to same.getOrPut(b) { Cel(b, place) } }))
        e.appendLayer(LoadedLayer("Capa 1", 1f, true, Blend.NORMAL, false, false, null, cels = emptyMap()))
        e.finishDoc(1)
    }
}
