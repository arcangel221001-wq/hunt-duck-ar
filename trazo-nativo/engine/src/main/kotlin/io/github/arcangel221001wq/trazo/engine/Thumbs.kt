package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.max

/** Miniatura de una capa ([id]) o de todo el documento ([id] = −1): RGBA premultiplicado, fila 0 arriba. */
class Thumb(val id: Int, val version: Long, val w: Int, val h: Int, val px: ByteBuffer)

private const val DOC = -1
private const val LAYER_SIDE = 96
private const val DOC_SIDE = 256
private const val FRAME_SIDE = 160

/** Tiempo (ms) que no salta si cambia la hora de la tableta. */
private fun now() = System.nanoTime() / 1_000_000L

/**
 * Las miniaturas que faltan hacer para la interfaz. Esperan un momento después de cada cambio (si se sigue dibujando, se hace una
 * sola al final) y salen de a dos por cuadro.
 */
internal class ThumbQueue(private val e: Engine) {
    /** Cuáles y desde cuándo (ms de [now]). */
    private val due = LinkedHashMap<Int, Long>()
    /** Las que vienen en camino desde la GPU. */
    private class Reading(val id: Int, val version: Long, val read: PendingRead)
    private val reading = ArrayList<Reading>()

    val pending get() = due.isNotEmpty() || reading.isNotEmpty()
    val inFlight get() = reading.isNotEmpty()

    fun add(id: Int, delay: Long) {
        due[id] = now() + delay
        if (id != DOC) due[DOC] = now() + delay + 400L
    }

    fun clear() { due.clear(); reading.forEach { it.read.release() }; reading.clear() }

    /** Entrega las que ya llegaron y hace las que tocan. */
    fun step(async: Boolean) {
        val out = e.listener ?: return
        val r = reading.iterator()
        while (r.hasNext()) {
            val t = r.next()
            if (!t.read.ready()) continue
            r.remove()
            t.read.take()?.let { out.onThumb(Thumb(t.id, t.version, t.read.w, t.read.h, it)) }
        }
        if (due.isEmpty() || e.stroking) return
        val now = now()
        for (id in due.filterValues { it <= now }.keys.take(2)) {
            due.remove(id)
            val l = if (id == DOC) null else e.doc.layer(id) ?: continue
            if (async) reading.add(Reading(id, l?.version ?: e.hist.serial, if (l == null) e.docThumbRead(DOC_SIDE) else e.small(l.tex, LAYER_SIDE) { it.readAsync() }))
            else out.onThumb(if (l == null) e.docThumb(DOC_SIDE) else e.small(l.tex, LAYER_SIDE) { Thumb(id, l.version, it.w, it.h, it.read()) })
        }
    }
}

/**
 * Las miniaturas de los cuadros de la animación que la interfaz tiene a la vista. Se hacen de a una, cuando no se está dibujando, y solo
 * las que cambiaron; las que hay que traer del disco se piden antes, para no frenar el lienzo.
 */
internal class FrameThumbs(private val e: Engine) {
    /** Los que se ven, y cómo es la miniatura que la interfaz tiene de cada uno (ver [Engine.frameKey]). */
    private var want: List<Int> = emptyList()
    private val had = HashMap<Int, Long>()
    private var due = NEVER
    /** Veces que se esperó al disco. */
    private var waited = 0

    val pending get() = due != NEVER
    /** Hay una para hacer ya. */
    val busy get() = pending && now() >= due

    fun show(ids: List<Int>, have: Map<Int, Long>) {
        want = ids
        had.clear(); had.putAll(have)
        changed(0L)
    }

    /** Puede haber cambiado alguna. */
    fun changed(delay: Long) { if (want.isNotEmpty() && e.animated) due = now() + delay }
    fun clear() { want = emptyList(); had.clear(); due = NEVER }

    fun step() {
        val out = e.listener ?: return
        if (!busy || e.stroking || e.playing) return
        val a = e.doc.anim
        val todo = if (a == null) emptyList() else want.filter { a.indexOf(it) >= 0 }.map { it to e.frameKey(it) }.filter { (id, k) -> had[id] != k }
        if (todo.isEmpty()) { due = NEVER; waited = 0; return }
        fun far(id: Int) = e.doc.layers.mapNotNull { l -> l.cels?.get(id)?.takeIf { !e.cels.near(it) }?.box }
        var one = todo.firstOrNull { (id, _) -> far(id).isEmpty() }
        if (one == null) {
            e.boxes.expect(todo.take(6).flatMap { far(it.first) })
            if (waited++ < 40) return
            one = todo[0]
        }
        waited = 0
        val (id, k) = one
        // si no se puede (falta memoria), no se insiste con ese
        had[id] = k
        e.g.scope {
            val t = tex(e.doc.w, e.doc.h)
            e.paintFrame(id, t, e.doc.paperOn)
            out.onFrameThumb(e.small(t, FRAME_SIDE) { Thumb(id, k, it.w, it.h, it.read()) })
        }
    }

    private companion object { const val NEVER = Long.MAX_VALUE }
}

/** [src] reducida hasta que su lado mayor mida [side], para leerla con [f]. */
internal inline fun <T> Engine.small(src: Tex, side: Int, f: (Tex) -> T): T {
    val k = side.toFloat() / max(src.w, src.h)
    val t = g.resized(src, max(1, (src.w * k).toInt()), max(1, (src.h * k).toInt()))
    // soltarla después de readAsync() está bien: OpenGL la mantiene hasta que termine la copia
    try { return f(t) } finally { t.release() }
}

/** Miniatura del documento con papel (para la galería): su lado mayor mide [side] px. */
fun Engine.docThumb(side: Int): Thumb = plain { t -> small(t, side) { Thumb(DOC, hist.serial, it.w, it.h, it.read()) } }

/** Como [docThumb], sin esperar a la GPU: [PendingRead.take] da los píxeles cuando estén. */
fun Engine.docThumbRead(side: Int): PendingRead = plain { t -> small(t, side) { it.readAsync() } }
