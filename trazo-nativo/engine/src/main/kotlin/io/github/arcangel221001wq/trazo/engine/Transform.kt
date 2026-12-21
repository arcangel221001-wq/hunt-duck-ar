package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max
import kotlin.math.min

/**
 * Homografía del cuadrado unidad a un cuadrilátero: (0,0)→p0, (1,0)→p1, (1,1)→p2, (0,1)→p3.
 * Devuelve la matriz 3×3 por filas [a b c; d e f; g h 1].
 */
object Homography {
    fun unitTo(q: FloatArray): DoubleArray {
        val x0 = q[0].toDouble(); val y0 = q[1].toDouble(); val x1 = q[2].toDouble(); val y1 = q[3].toDouble()
        val x2 = q[4].toDouble(); val y2 = q[5].toDouble(); val x3 = q[6].toDouble(); val y3 = q[7].toDouble()
        val sx = x0 - x1 + x2 - x3; val sy = y0 - y1 + y2 - y3
        return if (kotlin.math.abs(sx) < 1e-9 && kotlin.math.abs(sy) < 1e-9) {
            doubleArrayOf(x1 - x0, x3 - x0, x0, y1 - y0, y3 - y0, y0, 0.0, 0.0, 1.0)
        } else {
            val dx1 = x1 - x2; val dx2 = x3 - x2; val dy1 = y1 - y2; val dy2 = y3 - y2
            val den = dx1 * dy2 - dx2 * dy1
            val gg = (sx * dy2 - dx2 * sy) / den
            val hh = (dx1 * sy - sx * dy1) / den
            doubleArrayOf(x1 - x0 + gg * x1, x3 - x0 + hh * x3, x0, y1 - y0 + gg * y1, y3 - y0 + hh * y3, y0, gg, hh, 1.0)
        }
    }

    fun invert(m: DoubleArray): DoubleArray {
        val a = m[0]; val b = m[1]; val c = m[2]; val d = m[3]; val e = m[4]; val f = m[5]; val g = m[6]; val h = m[7]; val i = m[8]
        val A = e * i - f * h; val B = -(d * i - f * g); val C = d * h - e * g
        val det = a * A + b * B + c * C
        val k = if (kotlin.math.abs(det) < 1e-12) 0.0 else 1.0 / det
        return doubleArrayOf(
            A * k, -(b * i - c * h) * k, (b * f - c * e) * k,
            B * k, (a * i - c * g) * k, -(a * f - c * d) * k,
            C * k, -(a * h - b * g) * k, (a * e - b * d) * k)
    }

    /** Por filas → por columnas, para uniformMatrix3fv. */
    fun toGl(m: DoubleArray, out: FloatArray = FloatArray(9)): FloatArray {
        out[0] = m[0].toFloat(); out[1] = m[3].toFloat(); out[2] = m[6].toFloat()
        out[3] = m[1].toFloat(); out[4] = m[4].toFloat(); out[5] = m[7].toFloat()
        out[6] = m[2].toFloat(); out[7] = m[5].toFloat(); out[8] = m[8].toFloat()
        return out
    }

    /** El cuadrilátero es convexo y no está dado vuelta sobre sí mismo (si no, la perspectiva no tiene sentido). */
    fun convex(q: FloatArray): Boolean {
        var sign = 0
        for (i in 0 until 4) {
            val ax = q[(i * 2 + 2) % 8] - q[i * 2]; val ay = q[(i * 2 + 3) % 8] - q[i * 2 + 1]
            val bx = q[(i * 2 + 4) % 8] - q[(i * 2 + 2) % 8]; val by = q[(i * 2 + 5) % 8] - q[(i * 2 + 3) % 8]
            val cr = ax * by - ay * bx
            if (kotlin.math.abs(cr) < 1e-6f) continue
            val s = if (cr > 0) 1 else -1
            if (sign == 0) sign = s else if (s != sign) return false
        }
        return sign != 0
    }
}

/**
 * Transformar: lo que hay en la capa (o lo seleccionado) se separa y flota; se deforma con sus 4 esquinas (mover,
 * escalar, girar, reflejar o distorsionar en perspectiva) y se ve en vivo. Al aplicar, entra a la capa en un solo paso.
 */
class Transformer internal constructor(private val e: Engine) {
    private val g = e.g
    private val gl = g.gl
    var layer: Layer? = null
        private set
    private var before: Tex? = null
    private var base: Tex? = null
    private var src: Tex? = null
    private var selSrc: Tex? = null
    private var live: Tex? = null
    /** Dónde estaba lo que flota (px del documento). */
    var rect = IRect(0, 0, 0, 0)
        private set
    /** Esquinas actuales: arriba-izq, arriba-der, abajo-der, abajo-izq (x, y en px del documento). */
    val quad = FloatArray(8)
    var smooth = true
        private set
    private var lastBox: IRect? = null
    private val hm = FloatArray(9)
    val active get() = layer != null

    internal fun begin(): FloatArray? {
        if (active) end(true)
        val d = e.doc
        val l = d.curLayer
        if (!e.editable(l)) return null
        val full = IRect(0, 0, d.w, d.h)
        val hasSel = e.sel.mask != null
        val cont = if (hasSel) e.selectedContent(l.tex) else Tex(gl, d.w, d.h).also { g.copyRect(l.tex, it, full) }
        val b = Selection.alphaBounds(cont.read(), d.w, d.h)
        if (b == null) { cont.release(); e.toast("No hay nada que transformar en esta capa"); return null }
        layer = l
        rect = b
        before = Tex(gl, d.w, d.h).also { g.copyRect(l.tex, it, full) }
        base = if (hasSel) e.selectedContent(l.tex, inverse = true) else Tex(gl, d.w, d.h).also { it.clear() }
        src = Tex(gl, b.w + 2, b.h + 2).also { it.clear(); g.blit(cont, b, it, 1, 1); it.setFilter(if (smooth) GL.LINEAR else GL.NEAREST) }
        cont.release()
        e.sel.mask?.let { m -> selSrc = Tex(gl, b.w + 2, b.h + 2, TexFmt.R8).also { it.clear(); g.blit(m, b, it, 1, 1) } }
        live = Tex(gl, d.w, d.h).also { g.copyRect(base!!, it, full) }
        reset()
        lastBox = null
        e.fxLayer = l; e.fxTex = live
        render()
        e.invalidate(); e.publish()
        return quad.copyOf()
    }

    /** Vuelve al tamaño y lugar de antes. */
    fun reset() {
        val r = rect
        quad[0] = r.x0.toFloat(); quad[1] = r.y0.toFloat(); quad[2] = r.x1.toFloat(); quad[3] = r.y0.toFloat()
        quad[4] = r.x1.toFloat(); quad[5] = r.y1.toFloat(); quad[6] = r.x0.toFloat(); quad[7] = r.y1.toFloat()
    }

    internal fun set(q: FloatArray) {
        if (!active || q.size < 8) return
        if (!Homography.convex(q)) return
        System.arraycopy(q, 0, quad, 0, 8)
        render()
    }

    internal fun setSmooth(on: Boolean) {
        smooth = on
        src?.setFilter(if (on) GL.LINEAR else GL.NEAREST)
        lastBox = null
        render()
    }

    private fun box(): IRect {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until 4) {
            x0 = min(x0, quad[i * 2]); x1 = max(x1, quad[i * 2]); y0 = min(y0, quad[i * 2 + 1]); y1 = max(y1, quad[i * 2 + 1])
        }
        return IRect.ofF(x0, y0, x1, y1).grow(2).clip(e.doc.w, e.doc.h)
    }

    /** Matriz documento → imagen flotante (0..1). */
    private fun inverseH(): FloatArray = Homography.toGl(Homography.invert(Homography.unitTo(quad)), hm)

    private fun render() {
        val lv = live ?: return
        val s = src ?: return
        val d = e.doc
        val nb = box()
        val r = (lastBox?.union(nb) ?: IRect(0, 0, d.w, d.h)).clip(d.w, d.h)
        lastBox = nb
        if (r.empty) return
        g.copyRect(base!!, lv, r)
        if (!nb.empty) warpInto(lv, s, nb, rect.w, rect.h)
        e.dirtyRect(r)
    }

    private fun warpInto(dst: Tex, s: Tex, r: IRect, cw: Int, ch: Int, blend: Boolean = true) {
        dst.target()
        if (blend) g.blendNormal() else g.noBlend()
        s.bind(0)
        val p = g.warp.use()
        p.i("u_tex", 0); p.mat("u_h", inverseH()); p.f2("u_size", cw.toFloat(), ch.toFloat()); p.f("u_op", 1f)
        val u = Affine.unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat())
        p.m("u_m", Affine.pxToClip(dst.w, dst.h) * u)
        p.m("u_t", u)
        g.quad.draw()
        g.noBlend()
    }

    /** Termina: [apply] deja el resultado en la capa (y mueve la selección con él); si no, todo queda como estaba. */
    internal fun end(apply: Boolean) {
        val l = layer ?: return
        val d = e.doc
        val full = IRect(0, 0, d.w, d.h)
        val b = before!!
        if (apply && d.layers.contains(l)) {
            render()
            g.copyRect(live!!, l.tex, full)
            l.touch()
            val parts = ArrayList<Edit>()
            parts.add(PixelEdit("", l, full, b))
            val ss = selSrc
            if (ss != null && e.sel.mask != null) {
                val nm = Tex(gl, d.w, d.h, TexFmt.R8).also { it.clear() }
                ss.setFilter(if (smooth) GL.LINEAR else GL.NEAREST)
                val nb = box()
                if (!nb.empty) warpInto(nm, ss, nb, rect.w, rect.h, blend = false)
                parts.add(SelEdit("", e.sel, e.sel.mask, nm))
                e.sel.mask = nm; e.sel.version++
                e.stroke.sel = nm
            }
            e.hist.push(CompoundEdit("Transformar", parts))
            e.queueThumb(l.id)
        } else b.release()
        base?.release(); src?.release(); selSrc?.release(); live?.release()
        before = null; base = null; src = null; selSrc = null; live = null
        layer = null; lastBox = null
        e.fxLayer = null; e.fxTex = null
        e.invalidate(); e.publish()
    }

    fun release() {
        before?.release(); base?.release(); src?.release(); selSrc?.release(); live?.release()
        before = null; base = null; src = null; selSrc = null; live = null; layer = null
    }
}

/** Empieza a transformar la capa activa (o lo seleccionado). Devuelve las 4 esquinas iniciales, o null si no hay nada. */
fun Engine.transformBegin(): FloatArray? { commitProps(); if (stroke.active) strokeEnd(); return xf.begin() }
fun Engine.transformSet(q: FloatArray) = xf.set(q)
fun Engine.transformSmooth(on: Boolean) = xf.setSmooth(on)
fun Engine.transformEnd(apply: Boolean) = xf.end(apply)
