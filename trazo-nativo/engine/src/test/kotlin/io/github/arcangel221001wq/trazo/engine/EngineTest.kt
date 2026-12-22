package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class EngineTest {
    private val gl = TestGL.gl

    private fun engine(w: Int, h: Int, paper: Boolean = true): Engine {
        val e = Engine(gl)
        e.newDoc(w, h)
        if (!paper) e.setPaper(0xFFFFFF, false)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        return e
    }

    /** Un trazo por puntos (x, y, presión), simulando cuadros cada [every] puntos. */
    private fun draw(e: Engine, pts: List<FloatArray>, tool: String = e.tool, every: Int = 6): Boolean {
        var t = 1000L
        if (!e.strokeBegin(pts[0][0], pts[0][1], pts[0][2], t, tool)) return false
        for (i in 1 until pts.size) {
            t += 8
            e.strokeMove(pts[i][0], pts[i][1], pts[i][2], t)
            if (i % every == 0) e.flushComposite()
        }
        e.strokeEnd()
        e.flushComposite()
        return true
    }

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 60, p: (Float) -> Float = { .5f + .5f * sin(it * PI.toFloat()) }) =
        (0..n).map { val u = it / n.toFloat(); floatArrayOf(x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, p(u)) }

    private fun wave(x0: Float, y: Float, len: Float, amp: Float, n: Int = 80) =
        (0..n).map { val u = it / n.toFloat(); floatArrayOf(x0 + len * u, y + amp * sin(u * 2 * PI.toFloat()), .25f + .75f * sin(u * PI.toFloat())) }

    private fun px(b: ByteBuffer, w: Int, x: Int, y: Int): IntArray {
        val i = (y * w + x) * 4
        return IntArray(4) { b.get(i + it).toInt() and 255 }
    }

    private fun save(name: String, e: Engine, paper: Boolean = true) =
        TestGL.savePng(name, e.doc.w, e.doc.h, e.readComposite(paper), flip = false)

    @Test fun pinceles() {
        // una fila por pincel (todos los de la biblioteca, menos el dedo)
        val rows = Brushes.all.count { it.kind != BrushKind.SMUDGE }
        val e = engine(900, 100 * rows + 60)
        var y = 70f
        for (b in Brushes.all) {
            if (b.kind == BrushKind.SMUDGE) continue
            e.color = if (b.kind == BrushKind.ERASE) 0 else 0x2050C0
            if (b.kind == BrushKind.ERASE) {
                // el borrador sobre una franja pintada
                e.tool = "rotulador"; e.brushes["rotulador"]!!.size = 60f
                draw(e, line(60f, y, 840f, y, p = { 1f }))
            }
            e.tool = b.id
            assertTrue(draw(e, wave(60f, y, 780f, 30f)))
            y += 100f
        }
        save("pinceles.png", e)
        val c = e.readComposite(true)
        // el pincel deja color en su línea y el papel sigue blanco lejos de ella
        val onStroke = px(c, e.doc.w, 450, 70)
        assertTrue("pincel: ${onStroke.toList()}", onStroke[2] > 120 && onStroke[0] < 120)
        val paper = px(c, e.doc.w, 450, 20)
        assertEquals(listOf(255, 255, 255, 255), paper.toList())
        // un paso por pincel y uno más por cada franja que borran los borradores
        assertEquals(rows + Brushes.all.count { it.kind == BrushKind.ERASE }, e.hist.size)
    }

    @Test fun deshacerYRehacer() {
        val e = engine(400, 300)
        e.tool = "pincel"
        draw(e, wave(40f, 150f, 320f, 60f))
        val after = e.readLayer(e.doc.curLayer)
        assertTrue(px(after, 400, 200, 150)[3] > 0 || px(after, 400, 120, 107)[3] > 0)
        e.undo(); e.flushComposite()
        val undone = e.readLayer(e.doc.curLayer)
        for (i in 0 until undone.capacity()) if (undone.get(i).toInt() != 0) throw AssertionError("deshacer dejó píxeles en $i")
        e.redo(); e.flushComposite()
        val redone = e.readLayer(e.doc.curLayer)
        assertEquals(after, redone)
        assertTrue(e.hist.canUndo)
    }

    @Test fun borrador() {
        val e = engine(300, 200)
        e.fillLayer(0xFF0000)
        e.tool = "borrador"; e.brushes["borrador"]!!.size = 40f
        draw(e, line(20f, 100f, 280f, 100f, p = { 1f }))
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(0, px(l, 300, 150, 100)[3])
        assertEquals(255, px(l, 300, 150, 30)[3])
        save("borrador.png", e)
    }

    @Test fun bloqueoDeTransparencia() {
        val e = engine(300, 200, paper = false)
        e.tool = "rotulador"; e.color = 0x0000FF
        val rot = e.brushes["rotulador"]!!; rot.size = 50f; rot.opacity = 1f
        draw(e, line(150f, 40f, 150f, 160f, p = { 1f }))
        e.setProps(e.doc.curLayer.id) { it.lockAlpha = true }
        e.color = 0xFF0000; rot.size = 80f
        draw(e, line(20f, 100f, 280f, 100f, p = { 1f }))
        val l = e.readLayer(e.doc.curLayer)
        val inside = px(l, 300, 150, 100); val outside = px(l, 300, 40, 100)
        assertTrue("dentro: ${inside.toList()}", inside[0] > 200 && inside[2] < 40 && inside[3] == 255)
        assertEquals(0, outside[3])
        save("bloqueo.png", e, paper = false)
    }

    @Test fun mascaraDeRecorte() {
        val e = engine(300, 200, paper = false)
        e.tool = "pluma"; e.color = 0x000000
        e.brushes["pluma"]!!.size = 60f; e.brushes["pluma"]!!.pressureSize = false
        draw(e, line(100f, 100f, 200f, 100f, p = { 1f }))
        e.addLayer()
        e.fillLayer(0x00C000)
        e.setProps(e.doc.curLayer.id) { it.clip = true }
        e.flushComposite()
        val c = e.readComposite(false)
        assertTrue(px(c, 300, 150, 100).let { it[1] > 150 && it[0] < 60 && it[3] == 255 })
        assertEquals(0, px(c, 300, 20, 20)[3])
        save("recorte.png", e, paper = false)
    }

    @Test fun modosDeMezcla() {
        // abajo: degradado opaco; arriba: gris 70 % con cada modo; se compara con la fórmula en la CPU
        val w = 64; val h = 16
        val e = engine(w, h, paper = false)
        val base = ByteBuffer.allocateDirect(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) { base.put((x * 4).toByte()); base.put((255 - x * 3).toByte()); base.put(90.toByte()); base.put(255.toByte()) }
        base.flip()
        val top = ByteBuffer.allocateDirect(w * h * 4)
        for (i in 0 until w * h) { top.put(150.toByte()); top.put(60.toByte()); top.put(200.toByte()); top.put(255.toByte()) }
        top.flip()
        for (mode in Blend.entries) {
            e.loadDoc(w, h, listOf(
                LoadedLayer("a", 1f, true, Blend.NORMAL, false, false, base),
                LoadedLayer("b", .7f, true, mode, false, false, top)), 1, paperOn = false)
            val c = e.readComposite(false)
            for (x in intArrayOf(3, 30, 60)) {
                val got = px(c, w, x, 5)
                val exp = ref(mode, floatArrayOf(x * 4 / 255f, (255 - x * 3) / 255f, 90 / 255f), floatArrayOf(150 / 255f, 60 / 255f, 200 / 255f), .7f)
                for (k in 0..2) assertTrue("${mode.label} x=$x canal $k: ${got[k]} vs ${exp[k]}", abs(got[k] - exp[k]) <= 3)
            }
        }
    }

    /** Referencia en la CPU (W3C) con fondo opaco: resultado = (1 − a)·b + a·B(b, s). */
    private fun ref(m: Blend, b: FloatArray, s: FloatArray, a: Float): IntArray {
        fun lum(c: FloatArray) = .3f * c[0] + .59f * c[1] + .11f * c[2]
        fun clipC(c: FloatArray): FloatArray {
            val l = lum(c); val n = minOf(c[0], c[1], c[2]); val x = maxOf(c[0], c[1], c[2])
            var r = c
            if (n < 0) r = FloatArray(3) { l + (r[it] - l) * l / (l - n) }
            if (x > 1) r = FloatArray(3) { l + (r[it] - l) * (1 - l) / (x - l) }
            return r
        }
        fun setLum(c: FloatArray, l: Float): FloatArray { val d = l - lum(c); return clipC(FloatArray(3) { c[it] + d }) }
        fun sat(c: FloatArray) = maxOf(c[0], c[1], c[2]) - minOf(c[0], c[1], c[2])
        fun setSat(c: FloatArray, sv: Float): FloatArray {
            val mx = maxOf(c[0], c[1], c[2]); val mn = minOf(c[0], c[1], c[2])
            return if (mx > mn) FloatArray(3) { (c[it] - mn) * sv / (mx - mn) } else FloatArray(3)
        }
        fun hard(bb: Float, ss: Float) = if (ss <= .5f) bb * 2 * ss else bb + (2 * ss - 1) - bb * (2 * ss - 1)
        fun soft(bb: Float, ss: Float): Float {
            if (ss <= .5f) return bb - (1 - 2 * ss) * bb * (1 - bb)
            val d = if (bb <= .25f) ((16 * bb - 12) * bb + 4) * bb else kotlin.math.sqrt(bb)
            return bb + (2 * ss - 1) * (d - bb)
        }
        val mixed: FloatArray = when (m) {
            Blend.NORMAL -> s
            Blend.MULTIPLY -> FloatArray(3) { b[it] * s[it] }
            Blend.SCREEN -> FloatArray(3) { b[it] + s[it] - b[it] * s[it] }
            Blend.OVERLAY -> FloatArray(3) { hard(s[it], b[it]) }
            Blend.DARKEN -> FloatArray(3) { minOf(b[it], s[it]) }
            Blend.LIGHTEN -> FloatArray(3) { maxOf(b[it], s[it]) }
            Blend.DODGE -> FloatArray(3) { if (b[it] <= 0f) 0f else if (s[it] >= 1f) 1f else minOf(1f, b[it] / (1 - s[it])) }
            Blend.BURN -> FloatArray(3) { if (b[it] >= 1f) 1f else if (s[it] <= 0f) 0f else 1 - minOf(1f, (1 - b[it]) / s[it]) }
            Blend.SOFT -> FloatArray(3) { soft(b[it], s[it]) }
            Blend.HARD -> FloatArray(3) { hard(b[it], s[it]) }
            Blend.DIFFERENCE -> FloatArray(3) { abs(b[it] - s[it]) }
            Blend.EXCLUSION -> FloatArray(3) { b[it] + s[it] - 2 * b[it] * s[it] }
            Blend.HUE -> setLum(setSat(s, sat(b)), lum(b))
            Blend.SATURATION -> setLum(setSat(b, sat(s)), lum(b))
            Blend.COLOR -> setLum(s, lum(b))
            Blend.LUMINOSITY -> setLum(b, lum(s))
        }
        return IntArray(3) { (((1 - a) * b[it] + a * mixed[it]) * 255 + .5f).toInt().coerceIn(0, 255) }
    }

    @Test fun dedo() {
        val w = 300; val h = 200
        val e = engine(w, h)
        val px0 = ByteBuffer.allocateDirect(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) { val v = if (x < 150) 0 else 255; px0.put(v.toByte()); px0.put(v.toByte()); px0.put(v.toByte()); px0.put(255.toByte()) }
        px0.flip()
        e.loadDoc(w, h, listOf(LoadedLayer("a", 1f, true, Blend.NORMAL, false, false, px0)), 0)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f
        e.tool = "dedo"
        draw(e, line(100f, 100f, 250f, 100f, n = 50, p = { 1f }), every = 3)
        val l = e.readLayer(e.doc.curLayer)
        save("dedo.png", e)
        val v = px(l, w, 180, 100)
        // el negro llega hasta donde termina el trazo y se va aclarando; nunca queda transparente
        assertTrue("el dedo arrastra el negro: ${v.toList()}", v[0] < 200 && v[3] == 255)
        assertTrue(px(l, w, 240, 100)[0] > px(l, w, 170, 100)[0])
        assertEquals(255, px(l, w, 180, 20)[0])
        for (x in 0 until w) assertEquals(255, px(l, w, x, 100)[3])
        e.undo()
        assertEquals(255, px(e.readLayer(e.doc.curLayer), w, 180, 100)[0])
    }

    @Test fun prediccionNoQueda() {
        val e = engine(300, 200, paper = false)
        e.tool = "pluma"; e.color = 0
        e.strokeBegin(20f, 100f, 1f, 0L)
        e.strokeMove(60f, 100f, 1f, 8L)
        e.strokePredict(listOf(PenPoint(200f, 100f, 1f, 16L), PenPoint(260f, 100f, 1f, 24L)))
        e.flushComposite()
        val live = e.comp.comp!!.read()
        assertTrue("la predicción se ve", px(live, 300, 150, 100)[3] > 0)
        e.strokePredict(null)
        e.strokeEnd(); e.flushComposite()
        val c = e.comp.comp!!.read()
        assertEquals("y no queda al soltar", 0, px(c, 300, 150, 100)[3])
        assertTrue(px(c, 300, 40, 100)[3] > 200)
    }

    @Test fun capas() {
        val e = engine(120, 80)
        e.addLayer(); e.addLayer()
        assertEquals(3, e.doc.layers.size)
        e.deleteLayer(); assertEquals(2, e.doc.layers.size)
        e.undo(); assertEquals(3, e.doc.layers.size)
        e.moveLayer(2, 0); assertEquals(0, e.doc.cur)
        e.undo(); assertEquals(2, e.doc.cur)
        e.fillLayer(0x00FF00)
        e.selectLayer(1)
        e.mergeDown()
        assertEquals(2, e.doc.layers.size)
        e.undo(); assertEquals(3, e.doc.layers.size)
        e.redo(); assertEquals(2, e.doc.layers.size)
        e.setProps(e.doc.curLayer.id, final = false) { it.opacity = .5f }
        e.setProps(e.doc.curLayer.id, final = false) { it.opacity = .3f }
        e.setProps(e.doc.curLayer.id, final = true) { it.opacity = .2f }
        assertEquals("Opacidad de capa", e.hist.undoLabel)
        e.undo(); assertEquals(1f, e.doc.curLayer.opacity, 0f)
    }

    @Test fun pantallaConVistaGirada() {
        val e = engine(600, 400)
        e.tool = "pincel"; e.color = 0xFF5A36
        draw(e, wave(60f, 200f, 480f, 120f))
        val sw = 500; val sh = 400
        val screen = Tex(gl, sw, sh)
        e.view.setScreen(sw, sh)
        e.view.fit(600, 400)
        e.view.pinchBegin(200f, 200f, 300f, 200f)
        e.view.pinchMove(180f, 210f, 300f, 260f)
        e.hover(250f, 200f)
        e.frame(sw, sh, screen.fbo())
        TestGL.savePng("pantalla.png", sw, sh, screen.read())
        // zoom lejano (mipmaps parciales) y otro trazo
        e.view.setZoom(.3f)
        e.frame(sw, sh, screen.fbo())
        draw(e, line(100f, 50f, 500f, 350f))
        e.frame(sw, sh, screen.fbo())
        TestGL.savePng("pantalla_lejos.png", sw, sh, screen.read())
        screen.release()
        assertEquals(GL.NO_ERROR, gl.getError())
    }

    /** Como al abrir la app: el dibujo se carga sin ventana; cuando llega, el lienzo queda ajustado y a la vista. */
    @Test fun alAbrirElLienzoQuedaALaVista() {
        val e = Engine(gl)
        val sw = 640; val sh = 400; val iL = 30f; val iT = 26f
        e.view.setInsets(iL, iT, 0f, 0f)
        e.newDoc(1200, 1700)
        val screen = Tex(gl, sw, sh)
        e.frame(sw, sh, screen.fbo())
        val px = screen.read()
        TestGL.savePng("abrir", sw, sh, px)
        fun rgb(x: Int, y: Int): Int { val i = (y * sw + x) * 4; return ((px.get(i).toInt() and 255) shl 16) or ((px.get(i + 1).toInt() and 255) shl 8) or (px.get(i + 2).toInt() and 255) }
        val cx = (iL + (sw - iL) / 2f); val cy = (iT + (sh - iT) / 2f)
        assertEquals("papel en el centro", 0xFFFFFF, rgb(cx.toInt(), cy.toInt()))
        assertTrue("fondo junto a la barra", rgb(8, sh / 2) != 0xFFFFFF)
        val m = e.screenM
        assertEquals(cx, m.mapX(600f, 850f), .5f); assertEquals(cy, m.mapY(600f, 850f), .5f)
        assertEquals(minOf((sw - iL - 48f) / 1200f, (sh - iT - 48f) / 1700f), e.view.s, 1e-4f)
        // con la vista que se dejó: zoom y centro en otra parte del dibujo
        val v = View.Saved(.8f, 0f, 1f, 300f, 400f, false)
        e.newDoc(1200, 1700)
        e.restoreView(v)
        e.frame(sw, sh, screen.fbo())
        assertEquals(.8f, e.view.s, 1e-5f)
        assertEquals(cx, e.screenM.mapX(300f, 400f), .5f); assertEquals(cy, e.screenM.mapY(300f, 400f), .5f)
        screen.release()
        assertEquals(GL.NO_ERROR, gl.getError())
    }

    @Test fun rendimiento() {
        val e = engine(2048, 1536)
        e.tool = "pincel"; e.brushes["pincel"]!!.size = 60f
        val n = 1500
        val pts = (0..n).map { val u = it / n.toFloat(); floatArrayOf(200f + 1600f * u, 768f + 500f * sin(u * 12f), .3f + .7f * abs(cos(u * 9f))) }
        val t0 = System.nanoTime()
        draw(e, pts, every = 4)
        gl.finish()
        val ms = (System.nanoTime() - t0) / 1e6
        println("rendimiento: $n puntos, ${"%.1f".format(ms)} ms en total (${"%.2f".format(ms / (n / 4))} ms por cuadro) en ${e.g.renderer}; máscara ${e.g.maskFmt}")
    }
}
