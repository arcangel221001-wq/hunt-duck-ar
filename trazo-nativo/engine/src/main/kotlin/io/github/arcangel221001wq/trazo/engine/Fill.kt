package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.util.Arrays
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Zona de color parecido: bote de pintura, igual que la versión completa (tolerancia por canal, contigua o no). */
object Fill {
    /** Los píxeles elegidos de una imagen de ancho [w] (1 en [mask]) y la caja que los encierra. */
    class Region(val mask: ByteArray, val w: Int, val rect: IRect) {
        /** Un byte por píxel de [rect]: 255 donde está elegido. */
        fun coverage(): ByteBuffer {
            val out = ByteArray(rect.w * rect.h)
            var o = 0
            for (y in rect.y0 until rect.y1) for (i in y * w + rect.x0 until y * w + rect.x1) { if (mask[i].toInt() != 0) out[o] = -1; o++ }
            return directOf(out)
        }
    }

    /**
     * Rellena con [rgb] la zona parecida al punto ([xf], [yf]) del documento. [all]: mira todo el lienzo y no solo la capa activa.
     * [grow]: cuánto crece la zona, para tapar el borde suavizado de las líneas.
     */
    fun at(e: Engine, xf: Float, yf: Float, rgb: Int, tol: Int, all: Boolean, contiguous: Boolean, grow: Int = 1, opacity: Float = 1f) {
        e.settle()
        val d = e.doc
        val x = floor(xf).toInt(); val y = floor(yf).toInt()
        if (!d.contains(x, y) || !e.editable(d.curLayer)) return
        val px = pixels(if (all) e.readComposite(false) else e.readLayer(d.curLayer))
        val reg = dilate(flood(px, d.w, d.h, x, y, tol, contiguous) ?: return, d.h, grow)
        e.paintCoverage(reg.rect, reg.coverage(), rgb, opacity, "Bote de pintura")
    }

    /** Los píxeles de una lectura de la GPU, sin premultiplicar (como los da un lienzo de la web). */
    internal fun pixels(src: ByteBuffer): ByteArray {
        val b = src.duplicate()
        b.rewind()
        return ByteArray(b.remaining()).also { b.get(it); unpremultiply(it) }
    }

    /** Como getImageData: colores sin premultiplicar. */
    fun unpremultiply(px: ByteArray) {
        var i = 0
        while (i < px.size) {
            val a = px[i + 3].toInt() and 255
            if (a in 1..254) {
                for (k in 0..2) { val c = px[i + k].toInt() and 255; px[i + k] = min(255, (c * 255 + a / 2) / a).toByte() }
            } else if (a == 0) { px[i] = 0; px[i + 1] = 0; px[i + 2] = 0 }
            i += 4
        }
    }

    /**
     * Los píxeles de [px] (RGBA sin premultiplicar, [w] × [h]) que se parecen al de ([sx], [sy]): ningún canal se aparta más de
     * [tol] (0..100). [contiguous]: solo los que se tocan con él.
     */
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
        var x0 = w; var x1 = -1; var y0 = h; var y1 = -1
        if (!contiguous) {
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (ok(i)) { m[i] = 1; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = y }
            }
        } else {
            // por tramos horizontales: de cada uno se buscan los que empiezan en la fila de arriba y en la de abajo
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
                Arrays.fill(m, row + l, row + r + 1, 1)
                x0 = min(x0, l); x1 = max(x1, r); y0 = min(y0, y); y1 = max(y1, y)
                for (dy in -1..1 step 2) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    var inside = false
                    for (k in l..r) {
                        val i = ny * w + k
                        if (m[i].toInt() == 0 && ok(i)) { if (!inside) { push(k, ny); inside = true } } else inside = false
                    }
                }
            }
        }
        return if (x1 < 0) null else Region(m, w, IRect(x0, y0, x1 + 1, y1 + 1))
    }

    /** La zona [f] crecida [n] px (arriba, abajo y a los lados) dentro de una imagen de alto [h]. */
    fun dilate(f: Region, h: Int, n: Int): Region {
        val w = f.w
        var m = f.mask; var r = f.rect
        repeat(n) {
            val o = m.copyOf()
            r = r.grow(1).clip(w, h)
            for (y in r.y0 until r.y1) for (x in r.x0 until r.x1) {
                val i = y * w + x
                if (m[i].toInt() == 0 && ((x > 0 && m[i - 1].toInt() != 0) || (x < w - 1 && m[i + 1].toInt() != 0) ||
                        (y > 0 && m[i - w].toInt() != 0) || (y < h - 1 && m[i + w].toInt() != 0))) o[i] = 1
            }
            m = o
        }
        return Region(m, w, r)
    }
}
