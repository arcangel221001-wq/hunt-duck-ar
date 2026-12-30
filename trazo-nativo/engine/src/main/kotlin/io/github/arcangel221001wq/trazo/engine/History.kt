package io.github.arcangel221001wq.trazo.engine

/** Lo que necesita un paso del historial para deshacerse o rehacerse. */
class EditCtx(val doc: Doc, val g: Gfx)

/**
 * Un paso del historial. Los píxeles de antes se guardan en la GPU (copias de la zona que cambió): deshacer no espera a la
 * CPU. En todo lo que recibe [applied], dice si el paso está hecho (o deshecho).
 *
 * [undo] y [redo] hacen todo o nada: si falta memoria a la mitad, el dibujo queda como estaba. Un paso guarda lo que no está
 * en el documento y lo intercambia con lo que está, sin suponer que las texturas son las mismas de cuando se hizo.
 */
abstract class Edit(val label: String) {
    abstract fun undo(c: EditCtx)
    abstract fun redo(c: EditCtx)
    /** Memoria de la GPU que existe solo por este paso (lo que se liberaría al olvidarlo). */
    open fun bytes(applied: Boolean): Long = 0
    /** El paso sale del historial: suelta lo que guardaba. */
    open fun discard(applied: Boolean) {}
    /** Zona del documento que cambia (null = todo; vacía = nada). */
    open val area: IRect? get() = null
    /** Capas a las que les cambia el contenido (para sus miniaturas). */
    open val touched: List<Layer> get() = emptyList()
    /** El cuadro de la animación en que se hizo (0: no era una animación). */
    var frame = 0
        internal set
    /** Cambia algo que está solo en su cuadro: para deshacerlo o rehacerlo, ese cuadro tiene que ser el que se ve. */
    open val framed: Boolean get() = touched.any { it.animated }
}

/**
 * Píxeles de una zona de una capa: deshacer y rehacer intercambian lo guardado con lo actual. Se crea con la capa ya cambiada;
 * [data] es la zona como era antes.
 */
class PixelEdit(label: String, val layer: Layer, val rect: IRect, private var data: Tex) : Edit(label) {
    /** El texto o 3D del que salían los píxeles de antes (los nuevos ya no salen de ahí). */
    private var source = layer.source
    private var version = layer.version

    init { layer.source = null; layer.touch() }

    override fun undo(c: EditCtx) = swap(c.g)
    override fun redo(c: EditCtx) = swap(c.g)

    private fun swap(g: Gfx) {
        val t = layer.tex
        if (rect == t.full) { layer.tex = data; data = t } else {
            val now = g.tex(rect.w, rect.h)
            g.blit(t, rect, now, 0, 0)
            g.blit(data, data.full, t, rect.x0, rect.y0)
            data.release()
            data = now
        }
        val s = layer.source; layer.source = source; source = s
        // vuelven a ser exactamente los de antes: no hay que guardarlos otra vez
        val v = layer.version; layer.back(version); version = v
    }

    override fun bytes(applied: Boolean) = data.bytes
    override fun discard(applied: Boolean) = data.release()
    override val area get() = rect
    override val touched get() = listOf(layer)
}

/** Una capa nueva (o pegada, duplicada…) en la posición [index]. */
class AddLayerEdit(label: String, val layer: Layer, private val index: Int, private val prevCur: Int) : Edit(label) {
    override fun undo(c: EditCtx) {
        c.doc.layers.remove(layer)
        c.doc.cur = prevCur.coerceIn(0, c.doc.layers.size - 1)
    }
    override fun redo(c: EditCtx) {
        c.doc.layers.add(index.coerceIn(0, c.doc.layers.size), layer)
        c.doc.cur = c.doc.layers.indexOf(layer)
    }
    override fun bytes(applied: Boolean) = if (applied) 0L else layer.bytes
    override fun discard(applied: Boolean) { if (!applied) layer.release() }
    override val touched get() = listOf(layer)
}

/** Borrar una capa: la textura sigue viva mientras el paso esté en el historial. */
class DeleteLayerEdit(label: String, val layer: Layer, private val index: Int, private val curAfter: Int) : Edit(label) {
    override fun undo(c: EditCtx) {
        c.doc.layers.add(index.coerceIn(0, c.doc.layers.size), layer)
        c.doc.cur = c.doc.layers.indexOf(layer)
    }
    override fun redo(c: EditCtx) {
        c.doc.layers.remove(layer)
        c.doc.cur = curAfter.coerceIn(0, c.doc.layers.size - 1)
    }
    override fun bytes(applied: Boolean) = if (applied) layer.bytes else 0L
    override fun discard(applied: Boolean) { if (applied) layer.release() }
    override val touched get() = listOf(layer)
}

/** Propiedades de una capa (nombre, opacidad, visible, modo, bloqueo, recorte, máscara activa). */
data class LayerProps(val name: String, val opacity: Float, val visible: Boolean, val blend: Blend,
                      val lockAlpha: Boolean, val clip: Boolean, val maskOn: Boolean, val locked: Boolean = false) {
    fun applyTo(l: Layer) {
        l.name = name; l.opacity = opacity; l.visible = visible; l.blend = blend
        l.lockAlpha = lockAlpha; l.clip = clip; l.maskOn = maskOn; l.locked = locked
    }

    /** Qué cambió entre estas propiedades y [b] (para el historial). */
    fun labelTo(b: LayerProps) = when {
        opacity != b.opacity -> "Opacidad de capa"
        visible != b.visible -> if (b.visible) "Mostrar capa" else "Ocultar capa"
        blend != b.blend -> "Modo de fusión"
        lockAlpha != b.lockAlpha -> "Bloquear transparencia"
        clip != b.clip -> "Máscara de recorte"
        locked != b.locked -> if (b.locked) "Bloquear capa" else "Desbloquear capa"
        name != b.name -> "Cambiar nombre"
        else -> "Propiedades de capa"
    }

    companion object {
        fun of(l: Layer) = LayerProps(l.name, l.opacity, l.visible, l.blend, l.lockAlpha, l.clip, l.maskOn, l.locked)
    }
}

class PropsEdit(label: String, val layer: Layer, private val before: LayerProps, private val after: LayerProps) : Edit(label) {
    override fun undo(c: EditCtx) = before.applyTo(layer)
    override fun redo(c: EditCtx) = after.applyTo(layer)
}

/** Mover una capa de [from] a [to] en la lista. */
class MoveLayerEdit(label: String, val layer: Layer, private val from: Int, private val to: Int) : Edit(label) {
    override fun undo(c: EditCtx) = move(c.doc, from)
    override fun redo(c: EditCtx) = move(c.doc, to)
    private fun move(d: Doc, i: Int) {
        d.layers.remove(layer)
        d.layers.add(i.coerceIn(0, d.layers.size), layer)
        d.cur = d.layers.indexOf(layer)
    }
}

/** Varios pasos como uno solo (p. ej. combinar capas = píxeles de la de abajo + borrar la de arriba). */
class CompoundEdit(label: String, private val parts: List<Edit>) : Edit(label) {
    override fun undo(c: EditCtx) = run(parts.reversed(), { it.undo(c) }, { it.redo(c) })
    override fun redo(c: EditCtx) = run(parts, { it.redo(c) }, { it.undo(c) })

    /** Si uno falla (p. ej. por memoria), se devuelven los que ya se habían hecho. */
    private inline fun run(order: List<Edit>, step: (Edit) -> Unit, back: (Edit) -> Unit) {
        var n = 0
        try { for (e in order) { step(e); n++ } } catch (x: RuntimeException) {
            for (i in n - 1 downTo 0) back(order[i])
            throw x
        }
    }

    override fun bytes(applied: Boolean) = parts.sumOf { it.bytes(applied) }
    override fun discard(applied: Boolean) = parts.forEach { it.discard(applied) }
    override val area: IRect?
        get() {
            var r = IRect.EMPTY
            for (e in parts) r = (e.area ?: return null).union(r)
            return r
        }
    override val touched get() = parts.flatMap { it.touched }.distinct()
    override val framed get() = parts.any { it.framed }
}

/** Cambiar la máscara de una capa por [other] (null: quitarla). Guarda la que no está puesta. */
class MaskEdit(label: String, val layer: Layer, private var other: Tex?) : Edit(label) {
    override fun undo(c: EditCtx) = swap()
    override fun redo(c: EditCtx) = swap()
    private fun swap() { val m = layer.mask; layer.mask = other; other = m }
    override fun bytes(applied: Boolean) = other?.bytes ?: 0L
    override fun discard(applied: Boolean) { other?.release() }
}

/** Papel del documento: color y si se ve. */
class PaperEdit(private val before: Pair<Int, Boolean>, private val after: Pair<Int, Boolean>) : Edit("Papel") {
    override fun undo(c: EditCtx) { c.doc.paper = before.first; c.doc.paperOn = before.second }
    override fun redo(c: EditCtx) { c.doc.paper = after.first; c.doc.paperOn = after.second }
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
    /** El paso que se desharía, y el que se reharía. */
    internal val last get() = done.lastOrNull()
    internal val next get() = undone.lastOrNull()
    val size get() = done.size
    val bytes get() = done.sumOf { it.bytes(true) } + undone.sumOf { it.bytes(false) }

    fun push(e: Edit) {
        dropRedo()
        done.add(e)
        serial++
        while (done.size > 1 && (done.size > maxSteps || bytes > budget)) done.removeAt(0).discard(true)
    }

    /** Deshace el último paso y lo devuelve (null si no hay). Si no se puede, p. ej. sin memoria, queda todo como estaba. */
    fun undo(c: EditCtx): Edit? = move(done, undone) { it.undo(c) }
    fun redo(c: EditCtx): Edit? = move(undone, done) { it.redo(c) }

    private inline fun move(from: ArrayList<Edit>, to: ArrayList<Edit>, step: (Edit) -> Unit): Edit? {
        if (from.isEmpty()) return null
        // fuera de las listas mientras se trabaja con él: [free] no lo puede soltar si hace falta memoria a la mitad
        val e = from.removeAt(from.size - 1)
        try { step(e) } catch (x: RuntimeException) { from.add(e); throw x }
        to.add(e)
        serial++
        return e
    }

    private fun dropRedo() { undone.forEach { it.discard(false) }; undone.clear() }

    /**
     * Suelta memoria de la GPU olvidando pasos: primero lo que se podría rehacer y después la mitad más vieja de lo que se
     * podría deshacer (nunca el último). false si no había nada que soltar.
     */
    fun free(): Boolean {
        if (undone.isNotEmpty()) { dropRedo(); return true }
        if (done.size < 2) return false
        repeat(done.size / 2) { done.removeAt(0).discard(true) }
        return true
    }

    fun clear() {
        for (x in done) x.discard(true)
        for (x in undone) x.discard(false)
        done.clear(); undone.clear(); serial++
    }
}
