package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * El dedo (difuminar): recoge lo que hay bajo la punta y lo va arrastrando, estampa por estampa, sobre una copia de la capa
 * ([live]). La copia se hace por mosaicos, a medida que el dedo llega a ellos: en un lienzo grande no se nota.
 */
internal class Smudge(private val g: Gfx) {
    private var layer: Tex? = null
    private var live: Tex? = null
    private var style: StrokeStyle? = null
    /** Con la transparencia bloqueada, el dedo mueve el color y deja el alfa como está. */
    private var lock = false

    /** Lo que había bajo la punta y lo que arrastra el dedo (se usa la esquina de [size] × [size]). */
    private var under: Tex? = null
    private var carry: Tex? = null
    private var size = 0
    /** El dedo ya recogió algo (empezando fuera del lienzo, todavía no). */
    private var loaded = false

    /** Mosaicos de [live] que ya tienen la capa. */
    private var cols = 0
    private var ready = BooleanArray(0)

    fun begin(from: Tex, to: Tex, s: StrokeStyle, lockAlpha: Boolean, x: Float, y: Float, r: Float) {
        if (under == null) under = g.tex(MAX, MAX)
        if (carry == null) carry = g.tex(MAX, MAX)
        layer = from; live = to; style = s; lock = lockAlpha
        cols = (from.w + TILE - 1) / TILE
        ready = BooleanArray(cols * ((from.h + TILE - 1) / TILE))
        val b = box(x, y, r)
        size = b.w
        pickUp(b)
    }

    /** El cuadro que ocupa la punta. */
    private fun box(x: Float, y: Float, r: Float): IRect {
        val m = ceil(r).toInt() + 1
        val x0 = floor(x).toInt() - m; val y0 = floor(y).toInt() - m
        val n = min(MAX, 2 * m + 1)
        return IRect(x0, y0, x0 + n, y0 + n)
    }

    /** Pone la capa en los mosaicos de [live] que tocan [r] y todavía no la tienen. */
    fun cover(r: IRect) {
        val from = layer ?: return
        for (ty in r.y0 / TILE..(r.y1 - 1) / TILE) for (tx in r.x0 / TILE..(r.x1 - 1) / TILE) {
            val i = ty * cols + tx
            if (ready[i]) continue
            ready[i] = true
            g.copyRect(from, live!!, IRect(tx * TILE, ty * TILE, (tx + 1) * TILE, (ty + 1) * TILE).clip(from.w, from.h))
        }
    }

    /** El dedo recoge lo que hay en [b] (ajustado al tamaño de lo que arrastra). */
    private fun pickUp(b: IRect) {
        val from = live!!; val c = carry!!
        val r = b.clip(from.w, from.h)
        loaded = !r.empty
        if (r.empty) return
        if (r == b) {
            cover(r)
            g.blitTo(from, c, r.x0, r.y0, r.x1, r.y1, 0, 0, size, size, if (b.w == size) GL.NEAREST else GL.LINEAR)
            return
        }
        // se sale del lienzo: por fuera se repiten sus últimos píxeles (así muestrea la textura). Si no, desde el borde entraría
        // transparencia
        cover(r.grow(1).clip(from.w, from.h))
        c.target(); g.noBlend()
        val p = g.copy.use()
        g.sampler(p, "u_tex", 0, from); p.f("u_op", 1f)
        p.m("u_m", Affine.pxToClip(c.w, c.h) * Affine.scale(size.toFloat()))
        p.m("u_t", Affine.scale(1f / from.w, 1f / from.h) * Affine.unitTo(b))
        g.quad.draw()
    }

    /** Una estampa de un [DabBuffer], desde el número [o]. */
    fun dab(data: FloatArray, o: Int) {
        val s = style ?: return
        val x = data[o]; val y = data[o + 1]; val r = data[o + 2]
        val a = min(1f, data[o + 3] * s.settings.opacity)
        val to = live!!; val u = under!!
        val b = box(x, y, r)
        val c = b.clip(to.w, to.h)
        if (a <= 0f || c.empty) return
        if (!loaded) pickUp(b)
        cover(c)
        // no se puede leer y escribir la misma textura a la vez: primero se copia lo que hay debajo
        g.blit(to, c, u, c.x0 - b.x0, c.y0 - b.y0)
        to.target(); g.noBlend()
        val p = g.smudge.use()
        g.sampler(p, "u_base", 0, u)
        g.sampler(p, "u_carry", 1, carry)
        g.selection(p, 2, s.sel)
        p.f("u_alpha", a); p.f("u_r", r); p.f("u_hard", s.settings.hardness); p.i("u_lock", if (lock) 1 else 0)
        val unit = Affine.unitTo(c)
        val inBox = Affine.translate(-b.x0.toFloat(), -b.y0.toFloat()) * unit
        p.m("u_m", Affine.pxToClip(to.w, to.h) * unit)
        p.m("u_t", Affine.scale(1f / MAX) * inBox)
        p.m("u_c", Affine.scale(size.toFloat() / b.w / MAX) * inBox)
        p.m("u_q", Affine.translate(-x, -y) * unit)
        p.m("u_s", Affine.scale(1f / to.w, 1f / to.h) * unit)
        g.quad.draw()
        pickUp(b)
    }

    fun end() { layer = null; live = null; style = null }

    fun release() { end(); under?.release(); carry?.release(); under = null; carry = null }

    private companion object {
        const val TILE = 128
        /** Lado de lo que arrastra el dedo: cabe el pincel más grande (500 px). */
        const val MAX = 1030
    }
}
