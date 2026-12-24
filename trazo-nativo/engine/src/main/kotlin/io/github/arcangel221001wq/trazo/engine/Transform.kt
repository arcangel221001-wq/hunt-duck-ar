package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Transformar: lo que hay en la capa (o lo seleccionado) se separa y flota; se deforma con sus 4 esquinas (mover, escalar,
 * girar, reflejar o distorsionar en perspectiva) y se ve en vivo. Al aplicar, entra a la capa en un solo paso, y la selección
 * se mueve con él.
 */
class Transformer internal constructor(private val e: Engine) : LiveEdit {
    private val g = e.g
    override var layer: Layer? = null
        private set
    override var shown: Tex? = null
        private set
    /** La capa sin lo que flota (null: flota todo). */
    private var rest: Tex? = null
    /** Lo que flota y su parte de la selección, con un borde transparente de 1 px y mipmaps (para achicarlo sin dientes). */
    private var floating: Tex? = null
    private var floatingSel: Tex? = null
    /** Dónde estaba lo que flota (px del documento). */
    private var home = IRect.EMPTY
    /** Esquinas actuales: arriba-izq, arriba-der, abajo-der, abajo-izq (x, y en px del documento). */
    private val quad = FloatArray(8)
    private var smooth = true
    /** Dónde se dibujó la última vez. */
    private var drawn = IRect.EMPTY
    private val h = FloatArray(9)

    /** Las esquinas de lo que flota, o null si no hay nada que transformar. */
    internal fun begin(): FloatArray? {
        val l = e.doc.curLayer
        if (!e.editable(l)) return null
        val s = e.sel.saved
        val found = g.scope {
            val cut = if (s == null) l.tex else tex(l.tex.w, l.tex.h).also { it.clear(); e.drawSelected(l.tex, it, s.area) }
            val b = g.boundsOf(cut, Channel.ALPHA) ?: return@scope false
            val f = lift(cut, b)
            val fs = s?.let { lift(it.tex, b) }
            val r = s?.let { cloneOf(l.tex).also { t -> e.drawSelected(l.tex, t, s.area, inverse = true) } }
            val live = tex(l.tex.w, l.tex.h)
            home = b
            floating = keep(f); floatingSel = fs?.let(::keep); rest = r?.let(::keep); shown = keep(live)
            true
        }
        if (!found) { e.toast("No hay nada que transformar en esta capa"); return null }
        layer = l
        for (i in 0 until 4) {
            quad[i * 2] = (if (i == 0 || i == 3) home.x0 else home.x1).toFloat()
            quad[i * 2 + 1] = (if (i < 2) home.y0 else home.y1).toFloat()
        }
        drawn = e.doc.full
        render()
        return quad.copyOf()
    }

    private fun TexScope.lift(src: Tex, b: IRect): Tex {
        val t = tex(b.w + 2, b.h + 2, src.fmt, mips = true)
        t.clear()
        g.blit(src, b, t, 1, 1)
        t.updateMips()
        filter(t)
        return t
    }

    /** «Sin suavizar» toma el píxel más cercano de la imagen, nunca de sus versiones reducidas. */
    private fun filter(t: Tex) {
        t.setFilter(if (smooth) GL.LINEAR else GL.NEAREST)
        t.setLevels(0, if (smooth) t.levels - 1 else 0)
    }

    internal fun set(q: FloatArray) {
        if (layer == null || q.size < 8 || !Homography.convex(q)) return
        q.copyInto(quad, 0, 0, 8)
        render()
    }

    internal fun setSmooth(on: Boolean) {
        smooth = on
        if (layer == null) return
        floating?.let(::filter); floatingSel?.let(::filter)
        render()
    }

    /** La caja que ocupa ahora lo que flota, dentro del lienzo. */
    private fun box(): IRect {
        var x0 = quad[0]; var y0 = quad[1]; var x1 = x0; var y1 = y0
        for (i in 1 until 4) {
            x0 = min(x0, quad[i * 2]); x1 = max(x1, quad[i * 2]); y0 = min(y0, quad[i * 2 + 1]); y1 = max(y1, quad[i * 2 + 1])
        }
        return IRect.ofF(x0, y0, x1, y1).grow(2).clip(e.doc.w, e.doc.h)
    }

    private fun render() {
        val t = shown!!
        val b = box()
        val r = drawn.union(b)
        drawn = b
        val base = rest
        if (base != null) g.copyRect(base, t, r) else t.clear(r)
        g.blendNormal()
        warp(floating!!, t, b)
        g.noBlend()
        e.liveChanged(r)
    }

    /** Dibuja lo que flota ([src]) en [r], con la mezcla que esté puesta. */
    private fun warp(src: Tex, dst: Tex, r: IRect) {
        if (r.empty) return
        dst.target()
        val p = g.warp.use()
        g.sampler(p, "u_tex", 0, src)
        p.mat("u_h", Homography.toGl(Homography.invert(Homography.unitTo(quad)), h))
        p.f2("u_size", home.w.toFloat(), home.h.toFloat())
        val u = Affine.unitTo(r)
        p.m("u_m", Affine.pxToClip(dst.w, dst.h) * u)
        p.m("u_t", u)
        g.quad.draw()
    }

    override fun end(apply: Boolean) {
        val l = layer ?: return
        val t = shown!!; val fs = floatingSel
        layer = null; shown = null
        val area = home.union(drawn)
        try {
            if (apply && moved() && l in e.doc.layers) {
                val steps = ArrayList<() -> Edit>()
                steps.add { e.replacePixels("", l, t, area) }
                if (fs != null) steps.add { e.perform(SelEdit("", e.sel, e.sel.saved, movedSelection(fs))) }
                e.record(e.together("Transformar", steps))
            } else {
                t.release()
                e.dirtyRect(area); e.publish()
            }
        } finally {
            rest?.release(); floating?.release(); fs?.release()
            rest = null; floating = null; floatingSel = null
        }
    }

    private fun moved(): Boolean {
        val r = floatArrayOf(home.x0.toFloat(), home.y0.toFloat(), home.x1.toFloat(), home.y0.toFloat(),
            home.x1.toFloat(), home.y1.toFloat(), home.x0.toFloat(), home.y1.toFloat())
        return !r.contentEquals(quad)
    }

    private fun movedSelection(fs: Tex): SelMask? = g.scope {
        val m = tex(e.doc.w, e.doc.h, TexFmt.R8)
        m.clear()
        g.noBlend()
        warp(fs, m, box())
        // fuera del lienzo no queda selección
        g.boundsOf(m, Channel.RED)?.let { SelMask(keep(m), it) }
    }
}

/** Empieza a transformar la capa activa (o lo seleccionado). Devuelve las 4 esquinas iniciales, o null si no hay nada. */
fun Engine.transformBegin(): FloatArray? {
    settle()
    val q = xf.begin() ?: return null
    openLive(xf)
    return q
}
fun Engine.transformSet(q: FloatArray) = xf.set(q)
/** Suavizar al deformar, o dejar los píxeles duros. */
fun Engine.transformSmooth(on: Boolean) = xf.setSmooth(on)
fun Engine.transformEnd(apply: Boolean) { if (live === xf) closeLive(apply) }
