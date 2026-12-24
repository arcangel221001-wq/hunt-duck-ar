package io.github.arcangel221001wq.trazo.engine

import kotlin.math.cos
import kotlin.math.sin

/**
 * Dibujo de ayudas en pantalla (px de pantalla, y hacia abajo): círculos, aros y segmentos suavizados, en el orden de las llamadas.
 * Los colores van sin premultiplicar.
 */
class Overlay internal constructor(private val e: Engine) {
    private val g = e.g
    private var sw = 1
    private var sh = 1
    private var m = Affine.I

    fun begin(w: Int, h: Int) { sw = w; sh = h; m = e.view.m(); g.blendNormal(); g.dots.reset(); g.lines.reset() }
    fun end() { flushLines(); flushDots(); g.noBlend() }

    /** Círculo relleno. */
    fun dot(x: Float, y: Float, r: Float, cr: Float, cg: Float, cb: Float, ca: Float) = circle(x, y, r, 0f, cr, cg, cb, ca)
    /** Aro de grosor [width]. */
    fun ring(x: Float, y: Float, r: Float, width: Float, cr: Float, cg: Float, cb: Float, ca: Float) = circle(x, y, r, width, cr, cg, cb, ca)

    private fun circle(x: Float, y: Float, r: Float, width: Float, cr: Float, cg: Float, cb: Float, ca: Float) {
        flushLines()
        if (g.dots.full) flushDots()
        g.dots.put8(x, y, r, width, cr * ca, cg * ca, cb * ca, ca)
    }

    /** Segmento de puntas redondas; con [dash], cortado en guiones de ese largo que empiezan en [phase]. */
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, cr: Float, cg: Float, cb: Float, ca: Float, dash: Float = 0f, phase: Float = 0f) =
        segment(x0, y0, x1, y1, width, dash, phase, 0f, cr, cg, cb, ca)

    /** Cuadrado relleno de lado 2·[half], girado [rot] radianes (con π/4, un rombo). */
    fun square(x: Float, y: Float, half: Float, rot: Float, cr: Float, cg: Float, cb: Float, ca: Float) {
        val c = cos(rot) * half; val s = sin(rot) * half
        segment(x - c, y - s, x + c, y + s, half * 2f, 0f, 0f, 1f, cr, cg, cb, ca)
    }

    private fun segment(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, dash: Float, phase: Float, flat: Float,
                        cr: Float, cg: Float, cb: Float, ca: Float) {
        flushDots()
        if (g.lines.full) flushLines()
        g.lines.put12(x0, y0, x1, y1, width, dash, phase, flat, cr * ca, cg * ca, cb * ca, ca)
    }

    /** Pasa de documento a pantalla. */
    fun sx(x: Float, y: Float) = m.mapX(x, y)
    fun sy(x: Float, y: Float) = m.mapY(x, y)
    val scale get() = e.view.s

    private fun flushDots() { if (g.dots.count > 0) { g.dot.use().m("u_m", Affine.screenToClip(sw, sh)); g.dots.draw() } }
    private fun flushLines() { if (g.lines.count > 0) { g.line.use().m("u_m", Affine.screenToClip(sw, sh)); g.lines.draw() } }
}
