package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La vista al abrir un dibujo: se ajusta con el tamaño real de la pantalla y vuelve a como se dejó. */
class ViewTest {
    private val sw = 2560; private val sh = 1600
    private val iL = 116f; private val iT = 100f

    /** Dónde queda en la pantalla el punto (X, Y) del dibujo. */
    private fun at(v: View, X: Float, Y: Float): Pair<Float, Float> { val m = v.m(); return m.mapX(X, Y) to m.mapY(X, Y) }

    private fun near(msg: String, a: Float, b: Float, tol: Float = .5f) = assertEquals(msg, a, b, tol)

    /** El dibujo ocupa el espacio libre y su centro queda en el centro de ese espacio. */
    private fun assertFitted(v: View, dw: Int, dh: Int) {
        val fw = v.sw - v.insetL - v.insetR; val fh = v.sh - v.insetT - v.insetB
        near("zoom ajustado", minOf((fw - 48f) / dw, (fh - 48f) / dh), v.s, 1e-4f)
        val (x, y) = at(v, dw / 2f, dh / 2f)
        near("centro x", v.insetL + fw / 2f, x); near("centro y", v.insetT + fh / 2f, y)
        assertTrue(v.fitted)
    }

    @Test fun seAjustaCuandoLlegaLaPantalla() {
        // así abre la app: el dibujo se carga antes de que exista la ventana del lienzo (pantalla de 1 × 1)
        val v = View()
        v.setInsets(iL, iT, 0f, 0f)
        v.fit(2480, 3508)
        assertTrue("sin pantalla todavía", !v.known)
        assertTrue("llega la ventana", v.setScreen(sw, sh))
        assertFitted(v, 2480, 3508)
        // la misma medida otra vez no cambia nada
        assertFalse(v.setScreen(sw, sh))
        // girar la tableta con el lienzo ajustado: se vuelve a ajustar
        v.setScreen(sh, sw)
        assertFitted(v, 2480, 3508)
        // ocultar las barras: también
        v.setInsets(0f, 0f, 0f, 0f)
        assertFitted(v, 2480, 3508)
    }

    @Test fun conZoomSeMantieneElCentro() {
        val v = View()
        v.setScreen(sw, sh); v.setInsets(iL, iT, 0f, 0f)
        v.fit(3000, 2000)
        v.zoomAt(900f, 700f, 3f)
        v.pan(-200f, 120f)
        assertFalse(v.fitted)
        val c = v.saved()
        // girar la tableta: el punto del dibujo que estaba en el centro sigue en el centro, con el mismo zoom
        val s0 = v.s
        v.setScreen(sh, sw)
        val (x, y) = at(v, c.cx, c.cy)
        near("x", iL + (sh - iL) / 2f, x); near("y", iT + (sw - iT) / 2f, y)
        near("zoom", s0, v.s, 1e-6f)
        assertFalse(v.fitted)
        // cambiar la vista a mano también la deja sin ajustar
        val w = View(); w.setScreen(sw, sh); w.fit(100, 100); w.s = 2f
        assertFalse(w.fitted)
    }

    @Test fun vuelveComoSeDejo() {
        // se trabaja con zoom, giro y volteo; se guarda
        val a = View()
        a.setScreen(sw, sh); a.setInsets(iL, iT, 0f, 0f)
        a.fit(2480, 3508)
        a.zoomAt(1200f, 800f, 4f)
        a.pinchBegin(1000f, 800f, 1400f, 800f); a.pinchMove(1000f, 800f, 1380f, 900f)
        a.flip()
        val saved = a.saved()
        // se abre otra vez, antes de que haya pantalla (como al abrir la app): espera y después queda igual
        val b = View()
        b.setInsets(iL, iT, 0f, 0f)
        b.fit(2480, 3508)
        b.restore(saved, 2480, 3508)
        assertEquals("guardar mientras espera devuelve la misma vista", saved, b.saved())
        b.setScreen(sw, sh)
        near("zoom", a.s, b.s, 1e-5f); near("giro", a.r, b.r, 1e-5f); assertEquals(a.f, b.f, 0f)
        for ((X, Y) in listOf(0f to 0f, 2480f to 3508f, 700f to 1900f)) {
            val (ax, ay) = at(a, X, Y); val (bx, by) = at(b, X, Y)
            near("x de ($X, $Y)", ax, bx, 1f); near("y de ($X, $Y)", ay, by, 1f)
        }
        // si ya hay pantalla, se pone enseguida
        val c = View(); c.setScreen(sw, sh); c.setInsets(iL, iT, 0f, 0f); c.fit(2480, 3508)
        c.restore(saved, 2480, 3508)
        near("zoom enseguida", a.s, c.s, 1e-5f)
        // un dibujo que se dejó ajustado se abre ajustado (y se reajusta con la pantalla)
        val d = View(); d.fit(800, 600)
        d.restore(View.Saved(1f, 0f, 1f, 400f, 300f, true), 800, 600)
        d.setScreen(sw, sh)
        assertFitted(d, 800, 600)
    }

    @Test fun unaVistaPerdidaSeAjusta() {
        val v = View(); v.setScreen(sw, sh); v.setInsets(iL, iT, 0f, 0f)
        v.fit(1000, 1000)
        // el centro de la vista muy lejos del dibujo (se vería la pantalla vacía)
        v.restore(View.Saved(2f, 0f, 1f, 9000f, -5000f, false), 1000, 1000)
        assertFitted(v, 1000, 1000)
        // valores rotos
        v.restore(View.Saved(Float.NaN, 0f, 1f, 500f, 500f, false), 1000, 1000)
        assertFitted(v, 1000, 1000)
        v.restore(View.Saved(0f, 0f, 1f, 500f, 500f, false), 1000, 1000)
        assertFitted(v, 1000, 1000)
        // un poco afuera, pero con dibujo a la vista: se respeta
        v.restore(View.Saved(1f, 0f, 1f, 1100f, 500f, false), 1000, 1000)
        assertFalse(v.fitted); near("zoom", 1f, v.s, 1e-6f)
    }

    @Test fun voltearUnLienzoAjustadoSigueAjustado() {
        val v = View(); v.setScreen(sw, sh); v.setInsets(iL, iT, 0f, 0f)
        v.fit(2000, 1000)
        v.flip()
        assertTrue(v.fitted)
        val (x, y) = at(v, 1000f, 500f)
        near("centro x", iL + (sw - iL) / 2f, x); near("centro y", iT + (sh - iT) / 2f, y)
    }
}
