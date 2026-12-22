package io.github.arcangel221001wq.trazo.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * La vista del lienzo, igual que en la versión web: pantalla = T(x, y) · R(r) · S(s·f, s) · documento.
 * Zoom de 0,02 a 40; al girar con dos dedos se ajusta a 0° cerca de 4°.
 *
 * Antes de la primera ventana no se sabe el tamaño de la pantalla (es 1 × 1): el lienzo se vuelve a poner en su lugar
 * cuando llega ([setScreen]), y también si cambia (al girar la tableta) o si cambian las barras ([setInsets]).
 */
class View {
    /** Zoom. Cambiarlo a mano (o el giro o la posición) deja la vista sin ajustar ([fitted]). */
    var s = 1f
        set(v) { field = v; fitted = false }
    var r = 0f
        set(v) { field = v; fitted = false }
    var x = 0f
        set(v) { field = v; fitted = false }
    var y = 0f
        set(v) { field = v; fitted = false }
    /** 1 o −1 (vista volteada). */
    var f = 1f
    var sw = 1
        private set
    var sh = 1
        private set
    /** Márgenes que tapan las barras (para encajar el lienzo en el espacio libre). */
    var insetL = 0f; private set
    var insetT = 0f; private set
    var insetR = 0f; private set
    var insetB = 0f; private set
    /** El lienzo está ajustado al espacio libre (nadie movió la vista desde [fit]): si ese espacio cambia, se reajusta. */
    var fitted = true

    /** El tamaño del dibujo del último [fit] o [restore]. */
    private var docW = 0
    private var docH = 0
    /** Una vista guardada que espera el tamaño de la pantalla. */
    private var pending: Saved? = null

    /** Ya se sabe el tamaño de la pantalla. */
    val known get() = sw > 1 && sh > 1
    /** El centro del espacio que no tapan las barras. */
    private val freeCX get() = insetL + (sw - insetL - insetR) / 2f
    private val freeCY get() = insetT + (sh - insetT - insetB) / 2f

    /** La pantalla mide [w] × [h] px. Si cambió, el lienzo se vuelve a poner en su lugar (y devuelve true). */
    fun setScreen(w: Int, h: Int): Boolean {
        val nw = maxOf(1, w); val nh = maxOf(1, h)
        if (nw == sw && nh == sh) return false
        relayout { sw = nw; sh = nh }
        return true
    }

    /** Lo que tapan las barras en cada borde, en px. Si cambió, el lienzo se vuelve a poner en su lugar (y devuelve true). */
    fun setInsets(l: Float, t: Float, r: Float, b: Float): Boolean {
        if (l == insetL && t == insetT && r == insetR && b == insetB) return false
        relayout { insetL = l; insetT = t; insetR = r; insetB = b }
        return true
    }

    /**
     * Cambia el espacio libre ([change]) y vuelve a poner el lienzo: la vista guardada que esperaba, ajustado si lo
     * estaba, o con el mismo punto del dibujo en el centro.
     */
    private inline fun relayout(change: () -> Unit) {
        val wasKnown = known; val wasFitted = fitted
        val cx = toDocX(freeCX, freeCY); val cy = toDocY(freeCX, freeCY)
        change()
        if (!known) return
        val p = pending
        when {
            p != null -> apply(p)
            wasFitted && docW > 0 -> fit(docW, docH)
            wasKnown -> { anchor(cx, cy, freeCX, freeCY); fitted = wasFitted }
        }
    }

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
        docW = dw; docH = dh; pending = null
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
        val cx = freeCX; val cy = freeCY
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        s = z.coerceIn(.02f, 40f); anchor(X, Y, cx, cy); fitted = false
    }

    fun resetRotation() {
        val cx = freeCX; val cy = freeCY
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        r = 0f; anchor(X, Y, cx, cy)
    }

    /** Voltea la vista alrededor del centro (un lienzo ajustado sigue ajustado). */
    fun flip() {
        val cx = freeCX; val cy = freeCY
        val X = toDocX(cx, cy); val Y = toDocY(cx, cy)
        val wf = fitted
        f = -f; anchor(X, Y, cx, cy)
        fitted = wf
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

    // ---------- la vista de cada dibujo ----------

    /** Lo que se guarda con un dibujo: zoom, giro, volteo, el punto del dibujo en el centro de la vista y si estaba ajustado. */
    data class Saved(val s: Float, val r: Float, val f: Float, val cx: Float, val cy: Float, val fitted: Boolean)

    /** La vista de ahora para guardarla (o la que espera la pantalla, si todavía no se puso). */
    fun saved(): Saved = pending ?: Saved(s, r, f, toDocX(freeCX, freeCY), toDocY(freeCX, freeCY), fitted)

    /** Vuelve a la vista [v] de un dibujo de [dw] × [dh]; si aún no se sabe el tamaño de la pantalla, cuando llegue. */
    fun restore(v: Saved, dw: Int, dh: Int) {
        docW = dw; docH = dh
        f = if (v.f < 0f) -1f else 1f
        if (v.fitted) { fit(dw, dh); return }
        if (known) apply(v) else pending = v
    }

    private fun apply(v: Saved) {
        pending = null
        if (docW <= 0) return
        if (!(v.s.isFinite() && v.r.isFinite() && v.cx.isFinite() && v.cy.isFinite()) || v.s <= 0f) { fit(docW, docH); return }
        val z = v.s.coerceIn(.02f, 40f)
        // si el centro de la vista quedaba lejos del dibujo, se vería la pantalla vacía: mejor ajustarlo
        val m = minOf(sw - insetL - insetR, sh - insetT - insetB) / 4f / z
        if (v.cx < -m || v.cy < -m || v.cx > docW + m || v.cy > docH + m) { fit(docW, docH); return }
        s = z; r = v.r; f = if (v.f < 0f) -1f else 1f
        anchor(v.cx, v.cy, freeCX, freeCY)
    }
}
