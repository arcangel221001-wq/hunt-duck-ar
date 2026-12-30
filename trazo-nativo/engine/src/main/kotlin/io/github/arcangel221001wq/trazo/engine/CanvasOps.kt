package io.github.arcangel221001wq.trazo.engine

// ---------- voltear ----------

/** Voltear el lienzo entero (no la vista): todas las capas, sus máscaras y la selección. */
fun Engine.flipCanvas(horizontal: Boolean) {
    settle()
    val steps = ArrayList<() -> Edit>()
    steps.add { perform(FlipEdit(this, horizontal)) }
    sel.saved?.let { s ->
        steps.add {
            val t = g.tex(doc.w, doc.h, TexFmt.R8)
            g.flip(s.tex, t, horizontal)
            val a = s.area
            val area = if (horizontal) IRect(doc.w - a.x1, a.y0, doc.w - a.x0, a.y1) else IRect(a.x0, doc.h - a.y1, a.x1, doc.h - a.y0)
            perform(SelEdit("", sel, s, SelMask(t, area)))
        }
    }
    record(together(if (horizontal) "Voltear lienzo horizontalmente" else "Voltear lienzo verticalmente", steps), 100L)
}

/** Voltear las capas: deshacerlo es voltearlas otra vez. */
private class FlipEdit(private val e: Engine, private val horizontal: Boolean) : Edit("") {
    /** Los textos y las escenas 3D de la versión completa ya no corresponden a los píxeles volteados. */
    private var sources: List<Pair<Layer, String?>> = emptyList()
    /** Lo de los demás cuadros: se cambia dónde va, sin tocar las imágenes. */
    private val others = Others(e.doc.framed().placed { it.flipped(horizontal, e.doc.w, e.doc.h) })

    override fun redo(c: EditCtx) {
        flip(c)
        others.swap()
        sources = c.doc.layers.map { it to it.source }
        c.doc.layers.forEach { it.source = null }
    }
    override fun undo(c: EditCtx) {
        flip(c)
        others.swap()
        sources.forEach { (l, s) -> l.source = s }
    }

    /** Con una textura de más alcanza: cada capa queda en la que dejó libre la anterior. */
    private fun flip(c: EditCtx) {
        var spare = c.g.tex(c.doc.w, c.doc.h)
        fun flipped(t: Tex): Tex { c.g.flip(t, spare, horizontal); return spare.also { spare = t } }
        for (l in c.doc.layers) {
            l.tex = flipped(l.tex); l.touch()
            l.mask?.let { l.mask = flipped(it) }
        }
        spare.release()
        e.pxCache = null
    }

    override val touched get() = e.doc.layers.toList()
}

/** Lo que tienen las capas animadas en cada cuadro. */
private fun Doc.framed(): Map<Layer, Map<Int, Cel>> = layers.filter { it.animated }.associateWith { it.cels!! }

/** Lo mismo antes o después de un paso: guarda lo que no está puesto y lo intercambia con lo que está. */
private class Others(private var cels: Map<Layer, Map<Int, Cel>>) {
    fun swap() { val now = cels.mapValues { it.key.cels!! }; for ((l, m) in cels) l.cels = m; cels = now }
}

private fun Gfx.flip(src: Tex, dst: Tex, horizontal: Boolean) {
    val w = src.w; val h = src.h
    if (horizontal) blitTo(src, dst, 0, 0, w, h, w, 0, 0, h, GL.NEAREST) else blitTo(src, dst, 0, 0, w, h, 0, h, w, 0, GL.NEAREST)
}

// ---------- tamaño del lienzo ----------

/**
 * Recortar o ampliar el lienzo a [nw0] × [nh0]. Sin [scale], el lienzo de antes queda con su esquina en ([ox], [oy]) del nuevo
 * (lo de afuera se recorta); con [scale], el dibujo se estira al tamaño nuevo (remuestrear).
 */
fun Engine.resizeCanvas(nw0: Int, nh0: Int, ox: Int, oy: Int, scale: Boolean) {
    settle()
    val nw = nw0.coerceIn(1, maxSide); val nh = nh0.coerceIn(1, maxSide)
    if (nw == doc.w && nh == doc.h && (scale || (ox == 0 && oy == 0))) return
    val sheets = g.scope {
        fun make(src: Tex, mask: Boolean): Tex {
            if (scale) return own(g.resized(src, nw, nh))
            val t = tex(nw, nh, src.fmt)
            // lo que se agrega queda transparente; en una máscara, en cambio, queda a la vista
            val v = if (mask) 1f else 0f
            t.clear(null, v, v, v, v)
            val r = IRect(ox, oy, ox + src.w, oy + src.h).clip(nw, nh)
            g.blit(src, IRect(r.x0 - ox, r.y0 - oy, r.x1 - ox, r.y1 - oy), t, r.x0, r.y0)
            return t
        }
        val all = doc.layers.map { l -> CanvasEdit.Sheet(l, make(l.tex, false), l.mask?.let { make(it, true) }) }
        all.forEach { keep(it.tex); it.mask?.let(::keep) }
        all
    }
    val kx = nw.toFloat() / doc.w; val ky = nh.toFloat() / doc.h
    val others = doc.framed().placed { if (scale) it.scaled(kx, ky) else it.moved(ox, oy, nw, nh) }
    val steps = ArrayList<() -> Edit>()
    sel.saved?.let { s -> steps.add { perform(SelEdit("", sel, s, null)) } }
    steps.add { perform(CanvasEdit(this, nw, nh, sheets, others)) }
    record(together("Recortar y redimensionar", steps), 100L)
}

/** Cambio del tamaño del lienzo: guarda las capas del otro tamaño ([w] × [h]) y las intercambia con las que están puestas. */
private class CanvasEdit(private val e: Engine, private var w: Int, private var h: Int, private val sheets: List<Sheet>,
                         others: Map<Layer, Map<Int, Cel>>) : Edit("") {
    class Sheet(val layer: Layer, var tex: Tex, var mask: Tex?) { var source: String? = null }
    private val others = Others(others)

    override fun undo(c: EditCtx) = swap(c.doc)
    override fun redo(c: EditCtx) = swap(c.doc)

    private fun swap(d: Doc) {
        val ow = d.w; val oh = d.h
        e.resizeDoc(w, h) {
            for (s in sheets) {
                val l = s.layer
                val t = l.tex; l.tex = s.tex; s.tex = t; l.touch()
                val m = l.mask; l.mask = s.mask; s.mask = m
                val o = l.source; l.source = s.source; s.source = o
            }
            others.swap()
        }
        w = ow; h = oh
    }

    override fun bytes(applied: Boolean) = sheets.sumOf { it.tex.bytes + (it.mask?.bytes ?: 0L) }
    override fun discard(applied: Boolean) = sheets.forEach { it.tex.release(); it.mask?.release() }
    override val touched get() = sheets.map { it.layer }
}
