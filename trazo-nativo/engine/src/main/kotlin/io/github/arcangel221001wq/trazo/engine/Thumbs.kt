package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.max

/** Miniatura de una capa ([id]) o de todo el documento ([id] = −1): RGBA premultiplicado, fila 0 arriba. */
class Thumb(val id: Int, val version: Long, val w: Int, val h: Int, val px: ByteBuffer)

private const val DOC = -1
private const val LAYER_SIDE = 96
private const val DOC_SIDE = 256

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

    /** Tiempo que no salta si cambia la hora de la tableta. */
    private fun now() = System.nanoTime() / 1_000_000L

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

/** [src] reducida hasta que su lado mayor mida [side], para leerla con [f]. */
internal inline fun <T> Engine.small(src: Tex, side: Int, f: (Tex) -> T): T {
    val k = side.toFloat() / max(src.w, src.h)
    val t = g.resized(src, max(1, (src.w * k).toInt()), max(1, (src.h * k).toInt()))
    // soltarla después de readAsync() está bien: OpenGL la mantiene hasta que termine la copia
    try { return f(t) } finally { t.release() }
}

/** Miniatura del documento con papel (para la galería): su lado mayor mide [side] px. */
fun Engine.docThumb(side: Int): Thumb {
    flushComposite()
    return small(comp.comp!!, side) { Thumb(DOC, hist.serial, it.w, it.h, it.read()) }
}

/** Como [docThumb], sin esperar a la GPU: [PendingRead.take] da los píxeles cuando estén. */
fun Engine.docThumbRead(side: Int): PendingRead {
    flushComposite()
    return small(comp.comp!!, side) { it.readAsync() }
}
