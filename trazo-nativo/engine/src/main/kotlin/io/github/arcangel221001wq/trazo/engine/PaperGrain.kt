package io.github.arcangel221001wq.trazo.engine

import java.util.Random

/** El grano del papel: ruido suave de varias escalas que se repite sin costura (lo usan los pinceles con textura). */
object PaperGrain {
    /** Lado de la imagen (px). */
    const val N = 256

    /** N × N, un byte por píxel: lo claro deja pasar la tinta. Siempre sale igual. */
    fun make(): ByteArray {
        val acc = FloatArray(N * N)
        val rnd = Random(11)
        var amp = 1f
        for (per in intArrayOf(32, 16, 8, 4, 2, 1)) {
            octave(acc, per, amp, rnd)
            amp *= .7f
        }
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (f in acc) { if (f < lo) lo = f; if (f > hi) hi = f }
        return ByteArray(N * N) { i ->
            val u = ((acc[i] - lo) / (hi - lo)).coerceIn(0f, 1f)
            // más contraste: el papel tiene valles marcados
            (smooth(u) * 255f + .5f).toInt().toByte()
        }
    }

    private fun smooth(t: Float) = t * t * (3 - 2 * t)

    /** Suma a [acc] un ruido con celdas de [per] px; los bordes se unen (el resto de la división es la celda de enfrente). */
    private fun octave(acc: FloatArray, per: Int, amp: Float, rnd: Random) {
        val cells = N / per
        val v = FloatArray(cells * cells) { rnd.nextFloat() }
        for (y in 0 until N) for (x in 0 until N) {
            val fx = x.toFloat() / per; val fy = y.toFloat() / per
            val ix = fx.toInt(); val iy = fy.toInt()
            val x0 = ix % cells; val y0 = iy % cells; val x1 = (x0 + 1) % cells; val y1 = (y0 + 1) % cells
            val sx = smooth(fx - ix); val sy = smooth(fy - iy)
            val a = v[y0 * cells + x0] + (v[y0 * cells + x1] - v[y0 * cells + x0]) * sx
            val c = v[y1 * cells + x0] + (v[y1 * cells + x1] - v[y1 * cells + x0]) * sx
            acc[y * N + x] += (a + (c - a) * sy) * amp
        }
    }
}
