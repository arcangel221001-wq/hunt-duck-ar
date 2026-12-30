package io.github.arcangel221001wq.trazo.engine

/**
 * Junta las capas en una textura del tamaño del documento, solo en el rectángulo que cambió.
 * Mientras se edita, la capa activa se reemplaza por su versión en vivo (la capa con el trazo o el efecto encima).
 * Igual que la versión completa: una capa con recorte se ve solo donde la capa base tiene color, y se mezcla con su propio
 * modo y opacidad sobre todo lo de abajo.
 */
class Compositor(private val g: Gfx) {
    /** El dibujo como se ve en pantalla (con papel), con mipmaps para verlo de lejos. */
    var comp: Tex? = null
        private set
    /** Para los modos de mezcla que leen lo de abajo: se dibuja aquí y se copia. */
    private var scratch: Tex? = null
    var w = 0
        private set
    var h = 0
        private set

    fun ensure(nw: Int, nh: Int) {
        if (nw == w && nh == h && comp != null) return
        release()
        comp = g.tex(nw, nh, mips = true).also { it.clear() }
        w = nw; h = nh
    }

    /**
     * Recompone [r0]. [target]: dónde (si no, la textura de pantalla); [paper]: incluir el color del papel; [ghost]: el papel
     * cebolla; [only]: solo estas capas (las otras siguen recortando). [img]: lo que tiene cada capa (null: nada).
     */
    fun recomposite(doc: Doc, r0: IRect, target: Tex? = null, paper: Boolean = doc.paperOn, ghost: Ghost? = null,
                    only: ((Layer) -> Boolean)? = null, img: (Layer) -> Tex?) {
        val dst = target ?: comp ?: return
        val r = r0.clip(doc.w, doc.h)
        if (r.empty) return
        if (paper) dst.clear(r, doc.paperR, doc.paperG, doc.paperB, 1f) else dst.clear(r)
        var base: Layer? = null
        for (l in doc.layers) {
            if (l === ghost?.under) over(ghost.tex, dst, r)
            val b = if (l.clip) base else null
            if (b == null) base = l
            if (!l.visible || l.opacity <= 0f || (b != null && !b.visible) || (only != null && !only(l))) continue
            val src = img(l) ?: continue
            // si la base no tiene nada, lo que recorta no se ve
            val cut = if (b == null) null else img(b) ?: continue
            drawLayer(dst, src, l.shownMask, cut, b?.shownMask, l.blend, l.opacity, r)
        }
        dst.mipsDirty = true
    }

    /** Dibuja [src] tal cual sobre [dst]. */
    private fun over(src: Tex, dst: Tex, r: IRect) {
        dst.target(); g.blendNormal()
        val p = g.copy.use()
        g.sampler(p, "u_tex", 0, src); p.f("u_op", 1f)
        g.docPass(p, r, dst.w, dst.h)
        g.noBlend()
    }

    /** Mezcla una capa (con su máscara y la base que la recorta, con la suya) sobre [dst] en [r]. */
    fun drawLayer(dst: Tex, src: Tex, mask: Tex?, base: Tex?, bmask: Tex?, mode: Blend, op: Float, r: IRect) {
        val direct = mode == Blend.NORMAL
        val out = if (direct) dst else scratchFor(dst)
        out.target()
        if (direct) g.blendNormal() else g.noBlend()
        val p = g.layer.use()
        g.sampler(p, "u_src", 0, src)
        g.sampler(p, "u_mask", 1, mask); p.i("u_hasMask", if (mask != null) 1 else 0)
        g.sampler(p, "u_base", 2, base); p.i("u_hasBase", if (base != null) 1 else 0)
        g.sampler(p, "u_bmask", 3, bmask); p.i("u_hasBMask", if (bmask != null) 1 else 0)
        g.sampler(p, "u_dst", 4, if (direct) null else dst)
        p.f("u_op", op)
        p.i("u_mode", mode.code)
        g.docPass(p, r, dst.w, dst.h)
        if (direct) g.noBlend() else g.copyRect(out, dst, r)
    }

    private fun scratchFor(dst: Tex): Tex {
        scratch?.let { if (it.w == dst.w && it.h == dst.h) return it else it.release() }
        scratch = null
        return g.tex(dst.w, dst.h).also { scratch = it }
    }

    fun release() {
        comp?.release(); scratch?.release()
        comp = null; scratch = null; w = 0; h = 0
    }
}
