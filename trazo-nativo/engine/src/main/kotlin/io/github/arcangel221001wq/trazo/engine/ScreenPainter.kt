package io.github.arcangel221001wq.trazo.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Guías de dibujo que se ven sobre el lienzo: 0 ninguna, 1 cuadrícula, 2 isométrica. [step] en px del documento. */
data class Guide(val kind: Int = 0, val step: Float = 100f, val rgb: Int = 0x3B85FF, val opacity: Float = .45f)

/** Dibuja un cuadro en la pantalla: la zona de trabajo, el lienzo, las guías, el borde de la selección y el cursor del pincel. */
internal class ScreenPainter(private val e: Engine) {
    private val g = e.g
    private val gl = e.gl
    private val over = Overlay(e)
    /** El lienzo que se está viendo en píxeles (de cerca); los demás se ven suaves. */
    private var crisp: Tex? = null

    /** [c]: el dibujo, como se tiene que ver. */
    fun draw(sw: Int, sh: Int, fbo: Int, c: Tex?) {
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo)
        gl.viewport(0, 0, sw, sh)
        gl.clearColor(Rgb.r(e.workspace), Rgb.g(e.workspace), Rgb.b(e.workspace), 1f)
        gl.clear(GL.COLOR_BUFFER_BIT)
        if (c == null) return
        // del cuadrado unidad (el lienzo) a la pantalla
        val m = Affine.screenToClip(sw, sh) * e.view.m() * Affine.unitTo(e.doc.full)
        fun canvas(p: Program) { p.m("u_m", m); p.m("u_t", Affine.I); g.quad.draw() }

        g.noBlend()
        if (!e.doc.paperOn) {
            val p = g.check.use()
            p.f("u_cs", 12f); p.f4("u_a", 1f, 1f, 1f, 1f); p.f4("u_b", .85f, .85f, .87f, 1f)
            canvas(p)
        }
        val near = e.view.s >= 2f
        if (near != (crisp === c)) { c.setMag(if (near) GL.NEAREST else GL.LINEAR); crisp = if (near) c else null }
        g.blendNormal()
        g.copy.use().let { p -> g.sampler(p, "u_tex", 0, c); p.f("u_op", 1f); canvas(p) }
        // mientras se reproduce se ve solo la animación
        if (e.playing) { g.noBlend(); return }

        val gd = e.guide
        if (gd.kind != 0) {
            val p = g.grid.use()
            p.f2("u_doc", e.doc.w.toFloat(), e.doc.h.toFloat()); p.f("u_step", gd.step.coerceAtLeast(4f)); p.i("u_kind", gd.kind - 1)
            p.rgb("u_col", gd.rgb, gd.opacity)
            canvas(p)
        }
        if (e.selVisible) e.sel.mask?.let { mask ->
            val p = g.selView.use()
            g.sampler(p, "u_sel", 0, mask)
            p.f("u_time", (System.currentTimeMillis() % 600000L) / 1000f)
            p.f4("u_tint", .08f, .09f, .11f, .28f)
            canvas(p)
        }
        over.begin(sw, sh)
        if (e.showSymAxes) axes()
        cursor()
        e.overlay?.invoke(over)
        over.end()
    }

    /** Los ejes de la simetría, cortados donde termina el lienzo. */
    private fun axes() {
        val angles = when (e.symmetry.mode) {
            1 -> doubleArrayOf(PI / 2)
            2 -> doubleArrayOf(0.0)
            3 -> doubleArrayOf(0.0, PI / 2)
            4 -> DoubleArray(4) { it * PI / 4 }
            else -> return
        }
        val w = e.doc.w.toFloat(); val h = e.doc.h.toFloat()
        val r = max(w, h)
        for (a in angles) {
            val dx = (cos(a) * r).toFloat(); val dy = (sin(a) * r).toFloat()
            val s = clipSegment(w / 2f - dx, h / 2f - dy, w / 2f + dx, h / 2f + dy, w, h) ?: continue
            over.line(over.sx(s[0], s[1]), over.sy(s[0], s[1]), over.sx(s[2], s[3]), over.sy(s[2], s[3]), 1.6f, .23f, .52f, 1f, .85f)
        }
    }

    /** El contorno del pincel: bajo el lápiz que flota y, al licuar, también mientras se arrastra. */
    private fun cursor() {
        val liq = e.liq.takeIf { e.liquifying }
        val drag = liq?.down == true
        val x = if (drag) over.sx(liq.x, liq.y) else e.hoverX
        val y = if (drag) over.sy(liq.x, liq.y) else e.hoverY
        if (x.isNaN() || e.stroking || (liq == null && !Brushes.isBrush(e.tool))) return
        val size = if (liq != null) e.liquify.size else (e.brushes[e.tool] ?: Brushes.def(e.tool).defaults).size
        val r = max(size / 2f * e.view.s, 1.5f)
        over.ring(x, y, r, 3f, 0f, 0f, 0f, .5f)
        over.ring(x, y, r, 1.2f, 1f, 1f, 1f, .92f)
    }
}
