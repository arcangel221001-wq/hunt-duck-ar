package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Rectángulo entero en píxeles del documento (x0, y0 incluidos; x1, y1 excluidos). */
data class IRect(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val w get() = x1 - x0
    val h get() = y1 - y0
    val empty get() = x1 <= x0 || y1 <= y0

    /** El que encierra a los dos (uno vacío no cuenta). */
    fun union(o: IRect?): IRect = when {
        o == null || o.empty -> this
        empty -> o
        else -> IRect(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
    }

    /** Lo que queda dentro de una imagen de [w] × [h]. */
    fun clip(w: Int, h: Int) = IRect(x0.coerceIn(0, w), y0.coerceIn(0, h), x1.coerceIn(0, w), y1.coerceIn(0, h))
    fun grow(d: Int) = IRect(x0 - d, y0 - d, x1 + d, y1 + d)
    /** Está entero (y no vacío) dentro de una imagen de [w] × [h]. */
    fun inside(w: Int, h: Int) = !empty && x0 >= 0 && y0 >= 0 && x1 <= w && y1 <= h

    companion object {
        val EMPTY = IRect(0, 0, 0, 0)
        /** El menor rectángulo entero que tapa el de números con coma. */
        fun ofF(x0: Float, y0: Float, x1: Float, y1: Float) =
            IRect(floor(x0).toInt(), floor(y0).toInt(), ceil(x1).toInt(), ceil(y1).toInt())
    }
}

/** Transformación afín 2D: x' = a·x + c·y + e ; y' = b·x + d·y + f (como setTransform de un lienzo). */
data class Affine(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
    /** this ∘ o: primero o, después this. */
    operator fun times(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.e + c * o.f + e, b * o.e + d * o.f + f)

    fun mapX(x: Float, y: Float) = a * x + c * y + e
    fun mapY(x: Float, y: Float) = b * x + d * y + f

    fun inverse(): Affine {
        val det = a * d - b * c
        if (det == 0f || !det.isFinite()) return I // no pasa con el zoom limitado; mejor que llenar todo de NaN
        val ia = d / det; val ib = -b / det; val ic = -c / det; val id = a / det
        return Affine(ia, ib, ic, id, -(ia * e + ic * f), -(ib * e + id * f))
    }

    /** En orden de columnas, para uniformMatrix3fv. */
    fun mat3(out: FloatArray = FloatArray(9)): FloatArray {
        out[0] = a; out[1] = b; out[2] = 0f
        out[3] = c; out[4] = d; out[5] = 0f
        out[6] = e; out[7] = f; out[8] = 1f
        return out
    }

    companion object {
        val I = Affine()
        fun translate(x: Float, y: Float) = Affine(e = x, f = y)
        fun scale(sx: Float, sy: Float = sx) = Affine(a = sx, d = sy)
        fun rotate(r: Float): Affine { val cs = cos(r); val sn = sin(r); return Affine(cs, sn, -sn, cs) }
        /** De un rectángulo (px) del destino a coordenadas de recorte; fila 0 = y 0 (sin invertir). */
        fun pxToClip(tw: Int, th: Int) = Affine(a = 2f / tw, d = 2f / th, e = -1f, f = -1f)
        /** Para la pantalla: y hacia abajo. */
        fun screenToClip(sw: Int, sh: Int) = Affine(a = 2f / sw, d = -2f / sh, e = -1f, f = 1f)
        /** Cuadrado unidad → rectángulo. */
        fun unitTo(x: Float, y: Float, w: Float, h: Float) = Affine(a = w, d = h, e = x, f = y)
        fun unitTo(r: IRect) = unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat())
    }
}

/**
 * La parte del segmento (x0, y0)–(x1, y1) que queda dentro de 0..[w] × 0..[h], como (x0, y0, x1, y1), o null si no pasa
 * por ahí (Liang–Barsky). A diferencia de recortar cada número por su lado, el segmento no cambia de dirección.
 */
fun clipSegment(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, h: Float): FloatArray? {
    val dx = x1 - x0; val dy = y1 - y0
    var t0 = 0f; var t1 = 1f
    fun edge(p: Float, q: Float): Boolean {
        if (p == 0f) return q >= 0f
        val r = q / p
        if (p < 0f) { if (r > t1) return false; if (r > t0) t0 = r } else { if (r < t0) return false; if (r < t1) t1 = r }
        return true
    }
    if (!edge(-dx, x0) || !edge(dx, w - x0) || !edge(-dy, y0) || !edge(dy, h - y0)) return null
    return floatArrayOf(x0 + dx * t0, y0 + dy * t0, x0 + dx * t1, y0 + dy * t1)
}
