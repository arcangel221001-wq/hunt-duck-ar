package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Desenfoques. Guarda sus texturas de trabajo mientras se arrastra un control, para no crearlas en cada cuadro; al terminar
 * hay que soltarlas con [release] (a tamaño completo ocupan bastante).
 */
class Blurs internal constructor(private val g: Gfx) {
    private data class Key(val w: Int, val h: Int, val fmt: TexFmt, val slot: Int)
    private val pool = HashMap<Key, Tex>()

    private fun tmp(w: Int, h: Int, fmt: TexFmt, slot: Int): Tex = pool.getOrPut(Key(w, h, fmt, slot)) { g.tex(w, h, fmt) }
    fun release() { pool.values.forEach { it.release() }; pool.clear() }

    private fun pass(src: Tex, dst: Tex, dx: Float, dy: Float, sigma: Float, n: Int) {
        dst.target(); g.noBlend()
        val p = g.blur.use()
        g.sampler(p, "u_tex", 0, src)
        p.f2("u_dir", dx, dy); p.f("u_sigma", sigma); p.i("u_n", n)
        g.fullPass(p, dst)
    }

    /**
     * Desenfoque gaussiano de [src] en [dst] (mismo tamaño y formato), con desviación [sigma] px. Con sigma grande se trabaja a
     * menor resolución (cada nivel, la mitad) y se vuelve a ampliar: el resultado es casi igual y mucho más rápido.
     */
    fun gaussian(src: Tex, dst: Tex, sigma: Float) {
        if (sigma < .35f) { g.copyRect(src, dst, src.full); return }
        var k = 0
        while (sigma / (1 shl k) > 7f && k < 6) k++
        var cur = src
        for (i in 1..k) {
            val t = tmp((cur.w + 1) / 2, (cur.h + 1) / 2, src.fmt, 10 + i)
            g.drawScaled(cur, t)
            cur = t
        }
        val s = sigma / (1 shl k)
        val n = min(40, max(1, ceil(s * 3f).toInt()))
        val a = tmp(cur.w, cur.h, src.fmt, 1)
        val b = tmp(cur.w, cur.h, src.fmt, 2)
        pass(cur, a, 1f / cur.w, 0f, s, n)
        pass(a, b, 0f, 1f / cur.h, s, n)
        if (b.w == dst.w && b.h == dst.h) g.copyRect(b, dst, dst.full) else g.drawScaled(b, dst)
    }

    /** Desenfoque de movimiento: [len] px en el ángulo [deg]. La segunda pasada rellena los huecos entre las muestras de la primera. */
    fun motion(src: Tex, dst: Tex, len: Float, deg: Float) {
        if (len < .5f) { g.copyRect(src, dst, src.full); return }
        val a = Math.toRadians(deg.toDouble())
        val dx = (len * cos(a)).toFloat() / src.w; val dy = (len * sin(a)).toFloat() / src.h
        val t = tmp(src.w, src.h, src.fmt, 3)
        smear(src, t, dx, dy)
        smear(t, dst, dx / 24f, dy / 24f)
    }

    private fun smear(src: Tex, dst: Tex, dx: Float, dy: Float) {
        dst.target(); g.noBlend()
        val p = g.motion.use()
        g.sampler(p, "u_tex", 0, src); p.f2("u_dir", dx, dy)
        g.fullPass(p, dst)
    }
}
