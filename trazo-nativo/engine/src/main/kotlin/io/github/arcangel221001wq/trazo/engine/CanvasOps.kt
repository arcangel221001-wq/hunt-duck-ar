package io.github.arcangel221001wq.trazo.engine

/** Guías de dibujo que se ven sobre el lienzo: 0 ninguna, 1 cuadrícula, 2 isométrica. [step] en px del documento. */
data class Guide(val kind: Int = 0, val step: Float = 100f, val rgb: Int = 0x3B85FF, val opacity: Float = .45f)

/** Voltear el lienzo: deshacer es voltear otra vez. */
class FlipEdit(private val e: Engine, private val horizontal: Boolean) :
    Edit(if (horizontal) "Voltear lienzo horizontalmente" else "Voltear lienzo verticalmente") {
    override fun undo(c: EditCtx) = e.flipAll(horizontal)
    override fun redo(c: EditCtx) = e.flipAll(horizontal)
    override val meta get() = true
}

/** Cambio del tamaño del lienzo: las texturas de antes y de después de cada capa. */
class CanvasEdit(
    private val e: Engine, private val ow: Int, private val oh: Int, private val nw: Int, private val nh: Int,
    private val layers: List<Layer>, private val olds: List<Tex>, private val news: List<Tex>,
    private val oldMasks: List<Tex?>, private val newMasks: List<Tex?>,
) : Edit("Recortar y redimensionar") {
    override fun undo(c: EditCtx) {
        layers.forEachIndexed { i, l -> l.tex = olds[i]; l.mask = oldMasks[i]; l.touch() }
        e.docResized(ow, oh)
    }
    override fun redo(c: EditCtx) {
        layers.forEachIndexed { i, l -> l.tex = news[i]; l.mask = newMasks[i]; l.touch() }
        e.docResized(nw, nh)
    }
    override val bytes get() = olds.sumOf { it.bytes } + news.sumOf { it.bytes }
    override fun discard(applied: Boolean) {
        if (applied) { olds.forEach { it.release() }; oldMasks.forEach { it?.release() } }
        else { news.forEach { it.release() }; newMasks.forEach { it?.release() } }
    }
    override val meta get() = true
}

/** Voltea todas las capas (y sus máscaras) y la selección. */
internal fun Engine.flipAll(horizontal: Boolean) {
    val w = doc.w; val h = doc.h
    val tmps = HashMap<TexFmt, Tex>()
    fun flip(t: Tex) {
        val tmp = tmps.getOrPut(t.fmt) { Tex(gl, w, h, t.fmt) }
        gl.bindFramebuffer(GL.READ_FRAMEBUFFER, t.fbo())
        gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, tmp.fbo())
        if (horizontal) gl.blitFramebuffer(0, 0, w, h, w, 0, 0, h, GL.COLOR_BUFFER_BIT, GL.NEAREST)
        else gl.blitFramebuffer(0, 0, w, h, 0, h, w, 0, GL.COLOR_BUFFER_BIT, GL.NEAREST)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        g.copyRect(tmp, t, IRect(0, 0, w, h))
    }
    for (l in doc.layers) { flip(l.tex); l.mask?.let { flip(it) }; l.touch() }
    sel.mask?.let { flip(it); sel.version++ }
    tmps.values.forEach { it.release() }
    pxCacheClear()
    doc.layers.forEach { queueThumb(it.id, 100L) }
    invalidate(); publish()
}

/** Voltear el lienzo entero (no la vista): todas las capas. */
fun Engine.flipCanvas(horizontal: Boolean) {
    commitProps()
    if (stroke.active) strokeEnd()
    flipAll(horizontal)
    hist.push(FlipEdit(this, horizontal))
    publish()
}

/**
 * Recortar o ampliar el lienzo a [nw] × [nh]. Sin [scale], el lienzo de antes queda con su esquina en ([ox], [oy]) del nuevo
 * (lo de afuera se recorta); con [scale], el dibujo se estira al tamaño nuevo (remuestrear).
 */
fun Engine.resizeCanvas(nw0: Int, nh0: Int, ox: Int, oy: Int, scale: Boolean) {
    commitProps()
    if (stroke.active) strokeEnd()
    val nw = nw0.coerceIn(1, maxSide); val nh = nh0.coerceIn(1, maxSide)
    val ow = doc.w; val oh = doc.h
    if (nw == ow && nh == oh && ox == 0 && oy == 0) return
    fun make(src: Tex): Tex {
        val t = Tex(gl, nw, nh, src.fmt)
        t.clear()
        gl.bindFramebuffer(GL.READ_FRAMEBUFFER, src.fbo())
        gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, t.fbo())
        if (scale) gl.blitFramebuffer(0, 0, ow, oh, 0, 0, nw, nh, GL.COLOR_BUFFER_BIT, GL.LINEAR)
        else {
            val sx0 = maxOf(0, -ox); val sy0 = maxOf(0, -oy)
            val sx1 = minOf(ow, nw - ox); val sy1 = minOf(oh, nh - oy)
            if (sx1 > sx0 && sy1 > sy0)
                gl.blitFramebuffer(sx0, sy0, sx1, sy1, sx0 + ox, sy0 + oy, sx1 + ox, sy1 + oy, GL.COLOR_BUFFER_BIT, GL.NEAREST)
        }
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        return t
    }
    val ls = doc.layers.toList()
    val olds = ls.map { it.tex }
    val oldMasks = ls.map { it.mask }
    val news = ls.map { make(it.tex) }
    val newMasks = ls.map { l -> l.mask?.let { make(it) } }
    val parts = ArrayList<Edit>()
    if (sel.mask != null) { parts.add(SelEdit("", sel, sel.mask, null)); sel.mask = null; sel.version++ }
    ls.forEachIndexed { i, l -> l.tex = news[i]; l.mask = newMasks[i]; l.touch() }
    parts.add(CanvasEdit(this, ow, oh, nw, nh, ls, olds, news, oldMasks, newMasks))
    docResized(nw, nh)
    hist.push(CompoundEdit("Recortar y redimensionar", parts))
    publish()
}
