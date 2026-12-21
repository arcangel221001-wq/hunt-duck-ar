package io.github.arcangel221001wq.trazo.engine

/** Lo que necesita un paso del historial para deshacerse o rehacerse. */
class EditCtx(val doc: Doc, val g: Gfx)

/**
 * Un paso del historial. Los píxeles de antes se guardan en la GPU (copias de la zona que cambió): deshacer no
 * espera a la CPU. [discard] se llama cuando el paso sale del historial; [applied] dice si estaba hecho o deshecho.
 */
abstract class Edit(val label: String) {
    abstract fun undo(c: EditCtx)
    abstract fun redo(c: EditCtx)
    open val bytes: Long get() = 0
    open fun discard(applied: Boolean) {}
    /** Zona del documento que cambia (null = todo). */
    open val area: IRect? get() = null
    /** Cambia las capas (lista o propiedades), no solo píxeles. */
    open val meta: Boolean get() = false
}

/** Píxeles de una zona de una capa: deshacer y rehacer intercambian lo guardado con lo actual. */
class PixelEdit(label: String, val layer: Layer, val rect: IRect, private var data: Tex) : Edit(label) {
    override fun undo(c: EditCtx) = swap(c)
    override fun redo(c: EditCtx) = swap(c)
    private fun swap(c: EditCtx) {
        val cur = Tex(c.g.gl, rect.w, rect.h)
        c.g.blit(layer.tex, rect, cur, 0, 0)
        c.g.blit(data, IRect(0, 0, rect.w, rect.h), layer.tex, rect.x0, rect.y0)
        data.release()
        data = cur
        layer.touch()
    }
    override val bytes get() = data.bytes
    override fun discard(applied: Boolean) = data.release()
    override val area get() = rect
}

/** Una capa nueva (o pegada, duplicada…) en la posición [index]. */
class AddLayerEdit(label: String, val layer: Layer, val index: Int, private val prevCur: Int) : Edit(label) {
    override fun undo(c: EditCtx) {
        c.doc.layers.remove(layer)
        c.doc.cur = prevCur.coerceIn(0, c.doc.layers.size - 1)
    }
    override fun redo(c: EditCtx) {
        c.doc.layers.add(index.coerceIn(0, c.doc.layers.size), layer)
        c.doc.cur = c.doc.layers.indexOf(layer)
    }
    override fun discard(applied: Boolean) { if (!applied) { layer.tex.release(); layer.mask?.release() } }
    override val meta get() = true
}

/** Borrar una capa: la textura sigue viva mientras el paso esté en el historial. */
class DeleteLayerEdit(label: String, val layer: Layer, val index: Int, private val prevCur: Int) : Edit(label) {
    override fun undo(c: EditCtx) {
        c.doc.layers.add(index.coerceIn(0, c.doc.layers.size), layer)
        c.doc.cur = prevCur.coerceIn(0, c.doc.layers.size - 1)
    }
    override fun redo(c: EditCtx) {
        c.doc.layers.remove(layer)
        c.doc.cur = c.doc.cur.coerceIn(0, c.doc.layers.size - 1)
    }
    override val bytes get() = layer.tex.bytes + (layer.mask?.bytes ?: 0)
    override fun discard(applied: Boolean) { if (applied) { layer.tex.release(); layer.mask?.release() } }
    override val meta get() = true
}

/** Propiedades de una capa (nombre, opacidad, visible, modo, bloqueo, recorte, máscara activa). */
data class LayerProps(val name: String, val opacity: Float, val visible: Boolean, val blend: Blend,
                      val lockAlpha: Boolean, val clip: Boolean, val maskOn: Boolean, val locked: Boolean = false) {
    fun applyTo(l: Layer) {
        l.name = name; l.opacity = opacity; l.visible = visible; l.blend = blend
        l.lockAlpha = lockAlpha; l.clip = clip; l.maskOn = maskOn; l.locked = locked
    }
    companion object {
        fun of(l: Layer) = LayerProps(l.name, l.opacity, l.visible, l.blend, l.lockAlpha, l.clip, l.maskOn, l.locked)
    }
}

class PropsEdit(label: String, val layer: Layer, val before: LayerProps, var after: LayerProps) : Edit(label) {
    override fun undo(c: EditCtx) = before.applyTo(layer)
    override fun redo(c: EditCtx) = after.applyTo(layer)
    override val meta get() = true
}

/** Mover una capa de [from] a [to] en la lista. */
class MoveLayerEdit(label: String, val layer: Layer, val from: Int, val to: Int) : Edit(label) {
    override fun undo(c: EditCtx) { c.doc.layers.remove(layer); c.doc.layers.add(from, layer); c.doc.cur = from }
    override fun redo(c: EditCtx) { c.doc.layers.remove(layer); c.doc.layers.add(to, layer); c.doc.cur = to }
    override val meta get() = true
}

/** Capa activa: no se guarda sola en el historial, pero algunos pasos compuestos la cambian. */
class CurEdit(private val before: Int, private val after: Int) : Edit("") {
    override fun undo(c: EditCtx) { c.doc.cur = before.coerceIn(0, c.doc.layers.size - 1) }
    override fun redo(c: EditCtx) { c.doc.cur = after.coerceIn(0, c.doc.layers.size - 1) }
    override val meta get() = true
}

/** Varios pasos como uno solo (p. ej. combinar capas = píxeles de la de abajo + borrar la de arriba). */
class CompoundEdit(label: String, val parts: List<Edit>) : Edit(label) {
    override fun undo(c: EditCtx) { for (i in parts.indices.reversed()) parts[i].undo(c) }
    override fun redo(c: EditCtx) { for (e in parts) e.redo(c) }
    override val bytes get() = parts.sumOf { it.bytes }
    override fun discard(applied: Boolean) = parts.forEach { it.discard(applied) }
    override val area: IRect?
        get() {
            var r: IRect? = null
            for (e in parts) { val a = e.area ?: return null; r = a.union(r) }
            return r
        }
    override val meta get() = parts.any { it.meta }
}

/** Poner o quitar la máscara de una capa. */
class MaskEdit(label: String, val layer: Layer, private val before: Tex?, private val after: Tex?) : Edit(label) {
    override fun undo(c: EditCtx) { layer.mask = before }
    override fun redo(c: EditCtx) { layer.mask = after }
    override val bytes get() = (before?.bytes ?: 0)
    override fun discard(applied: Boolean) { if (applied) before?.release() else after?.release() }
    override val meta get() = true
}

/** Papel del documento (color y si se ve). */
class PaperEdit(private val before: Pair<Int, Boolean>, private val after: Pair<Int, Boolean>) : Edit("Papel") {
    override fun undo(c: EditCtx) { c.doc.paper = before.first; c.doc.paperOn = before.second }
    override fun redo(c: EditCtx) { c.doc.paper = after.first; c.doc.paperOn = after.second }
    override val meta get() = true
}

/**
 * Historial con un límite de pasos y de memoria (las copias viven en la GPU). Al pasarse, se olvidan los más viejos.
 */
class History(var budget: Long = 320L shl 20, var maxSteps: Int = 100) {
    private val done = ArrayList<Edit>()
    private val undone = ArrayList<Edit>()
    /** Cuenta los cambios (para saber si hay algo sin guardar). */
    var serial = 0L
        private set

    val canUndo get() = done.isNotEmpty()
    val canRedo get() = undone.isNotEmpty()
    val undoLabel get() = done.lastOrNull()?.label
    val redoLabel get() = undone.lastOrNull()?.label
    val size get() = done.size

    fun push(e: Edit) {
        for (x in undone) x.discard(false)
        undone.clear()
        done.add(e)
        serial++
        prune()
    }

    fun undo(c: EditCtx): Edit? {
        val e = done.removeLastOrNull() ?: return null
        e.undo(c); undone.add(e); serial++
        return e
    }

    fun redo(c: EditCtx): Edit? {
        val e = undone.removeLastOrNull() ?: return null
        e.redo(c); done.add(e); serial++
        return e
    }

    val bytes get() = done.sumOf { it.bytes } + undone.sumOf { it.bytes }

    private fun prune() {
        while (done.size > 1 && (done.size > maxSteps || bytes > budget)) done.removeAt(0).discard(true)
    }

    fun clear() {
        for (x in done) x.discard(true)
        for (x in undone) x.discard(false)
        done.clear(); undone.clear(); serial++
    }
}
