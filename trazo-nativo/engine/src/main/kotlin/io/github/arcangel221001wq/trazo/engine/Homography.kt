package io.github.arcangel221001wq.trazo.engine

import kotlin.math.abs

/** Perspectiva: la homografía que lleva el cuadrado unidad a un cuadrilátero, y su inversa. Matrices 3 × 3 por filas. */
object Homography {
    /** (0,0)→p0, (1,0)→p1, (1,1)→p2, (0,1)→p3, con las esquinas seguidas en [q] (x, y). */
    fun unitTo(q: FloatArray): DoubleArray {
        val x0 = q[0].toDouble(); val y0 = q[1].toDouble(); val x1 = q[2].toDouble(); val y1 = q[3].toDouble()
        val x2 = q[4].toDouble(); val y2 = q[5].toDouble(); val x3 = q[6].toDouble(); val y3 = q[7].toDouble()
        val sx = x0 - x1 + x2 - x3; val sy = y0 - y1 + y2 - y3
        // un paralelogramo: no hay perspectiva
        if (abs(sx) < 1e-9 && abs(sy) < 1e-9) return doubleArrayOf(x1 - x0, x3 - x0, x0, y1 - y0, y3 - y0, y0, 0.0, 0.0, 1.0)
        val dx1 = x1 - x2; val dx2 = x3 - x2; val dy1 = y1 - y2; val dy2 = y3 - y2
        val den = dx1 * dy2 - dx2 * dy1
        val g = (sx * dy2 - dx2 * sy) / den
        val h = (dx1 * sy - sx * dy1) / den
        return doubleArrayOf(x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h, 1.0)
    }

    fun invert(m: DoubleArray): DoubleArray {
        val a = m[0]; val b = m[1]; val c = m[2]; val d = m[3]; val e = m[4]; val f = m[5]; val g = m[6]; val h = m[7]; val i = m[8]
        val ca = e * i - f * h; val cb = f * g - d * i; val cc = d * h - e * g
        val det = a * ca + b * cb + c * cc
        val k = if (abs(det) < 1e-12) 0.0 else 1.0 / det
        return doubleArrayOf(
            ca * k, (c * h - b * i) * k, (b * f - c * e) * k,
            cb * k, (a * i - c * g) * k, (c * d - a * f) * k,
            cc * k, (b * g - a * h) * k, (a * e - b * d) * k)
    }

    /** Por filas → por columnas, para uniformMatrix3fv. */
    fun toGl(m: DoubleArray, out: FloatArray = FloatArray(9)): FloatArray {
        for (r in 0 until 3) for (c in 0 until 3) out[c * 3 + r] = m[r * 3 + c].toFloat()
        return out
    }

    /**
     * El cuadrilátero es convexo: las cuatro esquinas doblan hacia el mismo lado (las dos vueltas valen: puede estar reflejado).
     * Si no, o si tres esquinas quedan en línea, la perspectiva no tiene sentido.
     */
    fun convex(q: FloatArray): Boolean {
        var side = 0
        for (i in 0 until 4) {
            val x = q[i * 2]; val y = q[i * 2 + 1]
            val x1 = q[(i * 2 + 2) % 8]; val y1 = q[(i * 2 + 3) % 8]
            val x2 = q[(i * 2 + 4) % 8]; val y2 = q[(i * 2 + 5) % 8]
            val turn = (x1 - x) * (y2 - y1) - (y1 - y) * (x2 - x1)
            if (!(abs(turn) > 1e-3f)) return false // también si no son números
            val s = if (turn > 0f) 1 else -1
            if (side != 0 && s != side) return false
            side = s
        }
        return true
    }
}
