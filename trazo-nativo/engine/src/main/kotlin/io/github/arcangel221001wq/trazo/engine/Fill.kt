package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor

/** Bote de pintura, igual que la versión web: tolerancia por canal, contiguo o no, y crece 1 px para tapar el borde. */
object Fill {
    class Region(val mask: ByteArray, val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    fun at(e: Engine, xf: Float, yf: Float, rgb: Int, tol: Int, all: Boolean, contiguous: Boolean, grow: Int = 1, opacity: Float = 1f) {
        val d = e.doc
        val x = floor(xf).toInt(); val y = floor(yf).toInt()
        if (x < 0 || y < 0 || x >= d.w || y >= d.h) return
        val l = d.curLayer
        if (!l.visible) { e.toast("Esta capa está oculta: actívala para trabajar en ella"); return }
        val src = if (all) e.readComposite(false) else e.readLayer(l)
        val px = ByteArray(d.w * d.h * 4)
        src.position(0); src.get(px)
        unpremultiply(px)
        var reg = flood(px, d.w, d.h, x, y, tol, contiguous) ?: return
        if (grow > 0) reg = dilate(reg, d.w, d.h, grow)
        val r = IRect(reg.x0, reg.y0, reg.x1 + 1, reg.y1 + 1)
        val cov = ByteBuffer.allocateDirect(r.w * r.h).order(ByteOrder.nativeOrder())
        for (yy in r.y0 until r.y1) {
            val row = yy * d.w
            for (xx in r.x0 until r.x1) cov.put(if (reg.mask[row + xx].toInt() != 0) 255.toByte() else 0)
        }
        cov.flip()
        e.paintCoverage(r, cov, rgb, opacity, "Bote de pintura")
    }

    /** Como getImageData: colores sin premultiplicar. */
    fun unpremultiply(px: ByteArray) {
        var i = 0
        while (i < px.size) {
            val a = px[i + 3].toInt() and 255
            if (a in 1..254) {
                for (k in 0..2) { val c = px[i + k].toInt() and 255; px[i + k] = minOf(255, (c * 255 + a / 2) / a).toByte() }
            } else if (a == 0) { px[i] = 0; px[i + 1] = 0; px[i + 2] = 0 }
            i += 4
        }
    }

    fun flood(px: ByteArray, w: Int, h: Int, sx: Int, sy: Int, tol: Int, contiguous: Boolean): Region? {
        val t = Math.round(tol * 2.55f)
        val o = (sy * w + sx) * 4
        val r0 = px[o].toInt() and 255; val g0 = px[o + 1].toInt() and 255; val b0 = px[o + 2].toInt() and 255; val a0 = px[o + 3].toInt() and 255
        fun ok(i: Int): Boolean {
            val j = i * 4
            return abs((px[j].toInt() and 255) - r0) <= t && abs((px[j + 1].toInt() and 255) - g0) <= t &&
                abs((px[j + 2].toInt() and 255) - b0) <= t && abs((px[j + 3].toInt() and 255) - a0) <= t
        }
        val m = ByteArray(w * h)
        var x0 = sx; var x1 = sx; var y0 = sy; var y1 = sy
        if (!contiguous) {
            x0 = w; y0 = h; x1 = -1; y1 = -1
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (ok(i)) { m[i] = 1; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; y1 = y }
            }
            return if (x1 < 0) null else Region(m, x0, y0, x1, y1)
        }
        var st = IntArray(1024); var n = 0
        fun push(x: Int, y: Int) { if (n + 2 > st.size) st = st.copyOf(st.size * 2); st[n++] = x; st[n++] = y }
        push(sx, sy)
        while (n > 0) {
            val y = st[--n]; val x = st[--n]
            val row = y * w
            if (m[row + x].toInt() != 0 || !ok(row + x)) continue
            var l = x; var r = x
            while (l > 0 && m[row + l - 1].toInt() == 0 && ok(row + l - 1)) l--
            while (r < w - 1 && m[row + r + 1].toInt() == 0 && ok(row + r + 1)) r++
            java.util.Arrays.fill(m, row + l, row + r + 1, 1)
            if (l < x0) x0 = l; if (r > x1) x1 = r; if (y < y0) y0 = y; if (y > y1) y1 = y
            for (ny in intArrayOf(y - 1, y + 1)) {
                if (ny < 0 || ny >= h) continue
                var inside = false
                val nr = ny * w
                for (k in l..r) {
                    if (m[nr + k].toInt() == 0 && ok(nr + k)) { if (!inside) { push(k, ny); inside = true } } else inside = false
                }
            }
        }
        return Region(m, x0, y0, x1, y1)
    }

    fun dilate(f: Region, w: Int, h: Int, n: Int): Region {
        var m = f.mask; var x0 = f.x0; var y0 = f.y0; var x1 = f.x1; var y1 = f.y1
        repeat(n) {
            val o = m.copyOf()
            val ax = maxOf(0, x0 - 1); val bx = minOf(w - 1, x1 + 1); val ay = maxOf(0, y0 - 1); val by = minOf(h - 1, y1 + 1)
            for (y in ay..by) for (x in ax..bx) {
                val i = y * w + x
                if (m[i].toInt() == 0 && ((x > 0 && m[i - 1].toInt() != 0) || (x < w - 1 && m[i + 1].toInt() != 0) ||
                        (y > 0 && m[i - w].toInt() != 0) || (y < h - 1 && m[i + w].toInt() != 0))) o[i] = 1
            }
            m = o; x0 = ax; x1 = bx; y0 = ay; y1 = by
        }
        return Region(m, x0, y0, x1, y1)
    }
}
