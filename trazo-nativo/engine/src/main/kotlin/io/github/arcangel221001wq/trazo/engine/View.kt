package io.github.arcangel221001wq.trazo.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * La vista del lienzo, igual que en la versión web: pantalla = T(x, y) · R(r) · S(s·f, s) · documento.
 * Zoom de 0,02 a 40; al girar con dos dedos se ajusta a 0° cerca de 4°.
 */
class View {
    var s = 1f
    var r = 0f
    var x = 0f
    var y = 0f
    /** 1 o −1 (vista volteada). */
    var f = 1f
    var sw = 1
        private set
    var sh = 1
        private set
    /** Márgenes que tapan las barras (para encajar el lienzo en el espacio libre). */
    var insetL = 0f; var insetT = 0f; var insetR = 0f; var insetB = 0f
    var fitted = true

    fun setScreen(w: Int, h: Int) { sw = maxOf(1, w); sh = maxOf(1, h) }

    fun m(): Affine {
        val c = cos(r) * s; val sn = sin(r) * s
        return Affine(c * f, sn * f, -sn, c, x, y)
    }
    fun inv(): Affine = m().inverse()

    fun toDocX(px: Float, py: Float): Float { val X = px - x; val Y = py - y; return (cos(r) * X + sin(r) * Y) / (s * f) }
    fun toDocY(px: Float, py: Float): Float { val X = px - x; val Y = py - y; return (-sin(r) * X + cos(r) * Y) / s }

    /** Pone el punto (X, Y) del documento en (px, py) de la pantalla. */
    fun anchor(X: Float, Y: Float, px: Float, py: Float) {
        val m = m()
        x = px - (m.a * X + m.c * Y); y = py - (m.b * X + m.d * Y)
    }

    fun fit(dw: Int, dh: Int) {
        val w = sw - insetL - insetR; val h = sh - insetT - insetB
        s = maxOf(.02f, minOf((w - 48f) / dw, (h - 48f) / dh))
        r = 0f
        anchor(dw / 2f, dh / 2f, insetL + w / 2f, insetT + h / 2f)
        fitted = true
    }

    fun zoomAt(px: Float, py: Float, k: Float) {
        val X = toDocX(px, py); val Y = toDocY(px, py)
        s = (s * k).coerceIn(.02f, 40f); anchor(X, Y, px, py); fitted = false
    }

    fun setZoom(z: Float) {
        val cx = sw / 2f; val cy = sh / 2f
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        s = z.coerceIn(.02f, 40f); anchor(X, Y, cx, cy); fitted = false
    }

    fun resetRotation() {
        val cx = sw / 2f; val cy = sh / 2f
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        r = 0f; anchor(X, Y, cx, cy)
    }

    fun flip() {
        val cx = sw / 2f; val cy = sh / 2f
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        f = -f; anchor(X, Y, cx, cy)
    }

    // pellizcar con dos dedos
    private var g0s = 1f; private var g0r = 0f; private var g0d = 1f; private var g0a = 0f
    private var gX = 0f; private var gY = 0f

    fun pinchBegin(x1: Float, y1: Float, x2: Float, y2: Float) {
        val mx = (x1 + x2) / 2f; val my = (y1 + y2) / 2f
        g0s = s; g0r = r; g0d = hypot(x2 - x1, y2 - y1); g0a = atan2(y2 - y1, x2 - x1)
        gX = toDocX(mx, my); gY = toDocY(mx, my)
    }

    fun pinchMove(x1: Float, y1: Float, x2: Float, y2: Float) {
        val mx = (x1 + x2) / 2f; val my = (y1 + y2) / 2f
        val d = hypot(x2 - x1, y2 - y1); val a = atan2(y2 - y1, x2 - x1)
        s = (g0s * d / maxOf(g0d, 1f)).coerceIn(.02f, 40f)
        var rr = g0r + a - g0a
        rr = atan2(sin(rr), cos(rr))
        if (abs(rr) < .07f) rr = 0f
        r = rr
        anchor(gX, gY, mx, my)
        fitted = false
    }

    fun pan(dx: Float, dy: Float) { x += dx; y += dy; fitted = false }

    fun copyFrom(o: View) { s = o.s; r = o.r; x = o.x; y = o.y; f = o.f; fitted = o.fitted }
}
