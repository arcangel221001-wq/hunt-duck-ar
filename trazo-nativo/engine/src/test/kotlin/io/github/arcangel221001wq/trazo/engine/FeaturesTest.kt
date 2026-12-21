package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Selección, transformar, ajustes, simetría, voltear y recortar, en la GPU de verdad (Mesa). */
class FeaturesTest {
    private val gl = TestGL.gl

    private fun engine(w: Int, h: Int): Engine {
        val e = Engine(gl)
        e.newDoc(w, h)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        return e
    }

    private fun px(b: ByteBuffer, w: Int, x: Int, y: Int): IntArray {
        val i = (y * w + x) * 4
        return IntArray(4) { b.get(i + it).toInt() and 255 }
    }

    private fun alpha(e: Engine, x: Int, y: Int) = px(e.readLayer(e.doc.curLayer), e.doc.w, x, y)[3]

    private fun stroke(e: Engine, x0: Float, y0: Float, x1: Float, y1: Float, tool: String = "rotulador") {
        var t = 1000L
        e.strokeBegin(x0, y0, 1f, t, tool)
        for (i in 1..40) { t += 8; e.strokeMove(x0 + (x1 - x0) * i / 40f, y0 + (y1 - y0) * i / 40f, 1f, t) }
        e.strokeEnd(); e.flushComposite()
    }

    private fun solid(e: Engine) { e.brushes["rotulador"]!!.apply { size = 30f; opacity = 1f; hardness = 1f } }

    @Test fun seleccionRecortaElTrazo() {
        val e = engine(300, 200)
        solid(e)
        e.selectRect(100f, 0f, 200f, 200f, SelMode.REPLACE)
        assertTrue(e.sel.has)
        assertEquals(IRect(100, 0, 200, 200), e.sel.bounds())
        stroke(e, 20f, 100f, 280f, 100f)
        assertEquals(0, alpha(e, 50, 100))
        assertEquals(255, alpha(e, 150, 100))
        assertEquals(0, alpha(e, 250, 100))
        // deshacer el trazo y la selección
        e.undo(); assertEquals(0, alpha(e, 150, 100))
        e.undo(); assertFalse(e.sel.has)
        e.redo(); assertTrue(e.sel.has)
        TestGL.savePng("sel-recorte", e.doc.w, e.doc.h, e.readComposite(true), flip = false)
    }

    @Test fun anadirRestarInvertir() {
        val e = engine(200, 200)
        e.selectRect(0f, 0f, 100f, 100f, SelMode.REPLACE)
        e.selectRect(100f, 100f, 200f, 200f, SelMode.ADD)
        assertEquals(IRect(0, 0, 200, 200), e.sel.bounds())
        e.selectRect(0f, 0f, 50f, 50f, SelMode.SUBTRACT)
        val m = e.sel.mask!!.read()
        assertEquals(0, px(m, 200, 25, 25)[0])
        assertEquals(255, px(m, 200, 75, 75)[0])
        assertEquals(255, px(m, 200, 150, 150)[0])
        assertEquals(0, px(m, 200, 150, 50)[0])
        e.selectInvert()
        val n = e.sel.mask!!.read()
        assertEquals(255, px(n, 200, 25, 25)[0])
        assertEquals(255, px(n, 200, 150, 50)[0])
        assertEquals(0, px(n, 200, 150, 150)[0])
        e.selectNone(); assertNull(e.sel.mask)
        e.undo(); assertNotNull(e.sel.mask)
    }

    @Test fun seleccionAutomaticaYRelleno() {
        val e = engine(200, 200)
        solid(e)
        e.color = 0x000000
        // un marco negro: la selección automática dentro del marco no se escapa
        stroke(e, 40f, 40f, 160f, 40f); stroke(e, 160f, 40f, 160f, 160f); stroke(e, 160f, 160f, 40f, 160f); stroke(e, 40f, 160f, 40f, 40f)
        e.selectAuto(100f, 100f, 20f, SelMode.REPLACE, final = false)
        e.selectAuto(100f, 100f, 30f, SelMode.REPLACE, final = true)
        val b = e.sel.bounds()!!
        assertTrue("$b", b.x0 > 40 && b.x1 < 160 && b.y0 > 40 && b.y1 < 160)
        e.fillLayer(0xFF0000)
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(255, px(l, 200, 100, 100)[0])
        assertEquals(0, px(l, 200, 10, 10)[3])
        // un solo paso para la selección automática con dos umbrales
        e.undo(); e.undo()
        assertNull(e.sel.mask)
    }

    @Test fun rellenarArrastrandoElColor() {
        val e = engine(200, 200)
        solid(e)
        e.color = 0x000000
        stroke(e, 100f, 0f, 100f, 200f)
        e.colorDrop(20f, 100f, 0x00FF00, 10f, final = false)
        e.colorDrop(20f, 100f, 0x00FF00, 40f, final = true)
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(255, px(l, 200, 20, 100)[1])
        assertEquals(0, px(l, 200, 180, 100)[3])
        e.undo()
        assertEquals(0, alpha(e, 20, 100))
    }

    @Test fun transformarMueveYDeshace() {
        val e = engine(200, 200)
        e.fillLayer(0x000000) // capa llena
        e.clearLayer()
        solid(e)
        stroke(e, 20f, 30f, 60f, 30f)
        val q = e.transformBegin()!!
        // la caja del contenido, y moverla 100 px a la derecha y 100 abajo
        assertTrue(q[0] < 10f && q[2] > 70f)
        val m = FloatArray(8) { if (it % 2 == 0) q[it] + 100f else q[it] + 100f }
        e.transformSet(m)
        e.flushComposite()
        e.transformEnd(true)
        assertEquals(0, alpha(e, 40, 30))
        assertEquals(255, alpha(e, 140, 130))
        e.undo()
        assertEquals(255, alpha(e, 40, 30))
        assertEquals(0, alpha(e, 140, 130))
    }

    @Test fun transformarSeleccionYPerspectiva() {
        val e = engine(240, 160)
        e.fillLayer(0x2244AA)
        e.selectRect(0f, 0f, 120f, 160f, SelMode.REPLACE)
        val q = e.transformBegin()!!
        assertEquals(0f, q[0], .01f); assertEquals(120f, q[2], .01f)
        // reflejar horizontalmente: las esquinas se cambian de lado
        e.transformSet(floatArrayOf(q[2], q[3], q[0], q[1], q[6], q[7], q[4], q[5]))
        // perspectiva (esquina de abajo a la derecha hacia adentro): es convexa, se acepta
        e.transformSet(floatArrayOf(120f, 0f, 0f, 0f, 10f, 140f, 120f, 160f))
        e.transformEnd(true)
        // la mitad derecha no se tocó; la izquierda quedó en perspectiva (la esquina de abajo a la izquierda vacía)
        assertEquals(255, alpha(e, 200, 80))
        assertEquals(0, alpha(e, 2, 157))
        assertEquals(255, alpha(e, 60, 60))
        // la selección se movió con el contenido
        assertNotNull(e.sel.mask)
        TestGL.savePng("transformar", e.doc.w, e.doc.h, e.readComposite(true), flip = false)
    }

    @Test fun ajustesEnVivoYAplicados() {
        val e = engine(120, 80)
        e.fillLayer(0xFF0000)
        assertTrue(e.adjustBegin(AdjKind.HSB))
        e.adjustSet(AdjParams(a = floatArrayOf(1f / 3f, 0f, 0f, 0f))) // tono +120°: rojo → verde
        e.flushComposite()
        // la capa aún no cambia (solo se ve)
        assertEquals(255, px(e.readLayer(e.doc.curLayer), 120, 10, 10)[0])
        val c = e.comp.comp!!.read()
        assertTrue(px(c, 120, 10, 10)[1] > 240 && px(c, 120, 10, 10)[0] < 15)
        e.adjustEnd(true)
        assertTrue(px(e.readLayer(e.doc.curLayer), 120, 10, 10)[1] > 240)
        e.undo()
        assertEquals(255, px(e.readLayer(e.doc.curLayer), 120, 10, 10)[0])
        // invertir solo dentro de la selección
        e.selectRect(0f, 0f, 60f, 80f, SelMode.REPLACE)
        e.adjustNow(AdjKind.INVERT)
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(0, px(l, 120, 10, 10)[0]); assertEquals(255, px(l, 120, 10, 10)[1])
        assertEquals(255, px(l, 120, 100, 10)[0])
        // cancelar no cambia nada
        e.adjustBegin(AdjKind.GAUSSIAN); e.adjustSet(AdjParams(.8f)); e.adjustEnd(false)
        assertEquals(255, px(e.readLayer(e.doc.curLayer), 120, 100, 10)[0])
    }

    @Test fun desenfoquesYResto() {
        val e = engine(256, 256)
        e.brushes["rotulador"]!!.apply { size = 12f; opacity = 1f; hardness = 1f }
        stroke(e, 20f, 128f, 236f, 128f)
        for (k in AdjKind.entries) {
            assertTrue(k.name, e.adjustBegin(k))
            e.adjustSet(AdjParams(.6f, a = floatArrayOf(30f, 0f, 0f, 0f), lut = Adjuster.identityLut()))
            e.flushComposite()
            e.adjustEnd(false)
        }
        assertEquals(0, gl.getError())
        e.adjustBegin(AdjKind.GAUSSIAN); e.adjustSet(AdjParams(.5f)); e.adjustEnd(true)
        // el desenfoque reparte el trazo hacia arriba y abajo
        assertTrue(alpha(e, 128, 138) > 0)
        assertTrue(alpha(e, 128, 128) < 255)
        TestGL.savePng("desenfoque", e.doc.w, e.doc.h, e.readComposite(true), flip = false)
    }

    @Test fun simetriaRadialYCuadrante() {
        val e = engine(200, 200)
        e.brushes["rotulador"]!!.apply { size = 8f; opacity = 1f; hardness = 1f }
        e.symmetry = Symmetry(3)
        stroke(e, 20f, 20f, 40f, 20f)
        assertEquals(255, alpha(e, 30, 20))
        assertEquals(255, alpha(e, 170, 20))
        assertEquals(255, alpha(e, 30, 180))
        assertEquals(255, alpha(e, 170, 180))
        e.clearLayer()
        e.symmetry = Symmetry(4, rotational = true)
        stroke(e, 100f, 10f, 100f, 30f)
        // girado 90°: a la derecha del centro
        assertEquals(255, alpha(e, 180, 100))
        assertEquals(255, alpha(e, 100, 180))
        TestGL.savePng("simetria", e.doc.w, e.doc.h, e.readComposite(true), flip = false)
    }

    @Test fun voltearYRecortarLienzo() {
        val e = engine(200, 100)
        solid(e)
        stroke(e, 10f, 20f, 40f, 20f)
        e.flipCanvas(true)
        assertEquals(255, alpha(e, 175, 20))
        assertEquals(0, alpha(e, 25, 20))
        e.undo()
        assertEquals(255, alpha(e, 25, 20))
        e.resizeCanvas(100, 100, -10, 0, scale = false)
        assertEquals(100, e.doc.w)
        assertEquals(255, alpha(e, 15, 20))
        assertEquals(100, e.comp.w)
        e.undo()
        assertEquals(200, e.doc.w)
        assertEquals(255, alpha(e, 25, 20))
        e.redo()
        assertEquals(100, e.doc.w)
        e.resizeCanvas(50, 50, 0, 0, scale = true)
        assertEquals(50, e.doc.w)
    }

    @Test fun copiarPegarYCortar() {
        val e = engine(200, 200)
        e.fillLayer(0x112233)
        e.selectRect(0f, 0f, 50f, 50f, SelMode.REPLACE)
        assertTrue(e.cutAndPaste())
        assertEquals(2, e.doc.layers.size)
        assertEquals(255, alpha(e, 10, 10))
        assertEquals(0, alpha(e, 100, 100))
        e.selectFromLayer(e.doc.curLayer.id)
        assertEquals(IRect(0, 0, 50, 50), e.sel.bounds())
        e.selectFromLayer(e.doc.layers[0].id)
        val mm = e.sel.mask!!.read()
        assertEquals(0, px(mm, 200, 10, 10)[0])
    }

    @Test fun capaBloqueadaNoSePinta() {
        val e = engine(100, 100)
        solid(e)
        e.setProps(e.doc.curLayer.id) { it.locked = true }
        assertFalse(e.strokeBegin(10f, 10f, 1f, 0L, "rotulador"))
        e.undo()
        assertTrue(e.strokeBegin(10f, 10f, 1f, 0L, "rotulador"))
        e.strokeEnd()
    }

    @Test fun pincelConGranoYPuntaPlana() {
        val e = engine(300, 120)
        e.brushes["pincel"]!!.apply { size = 60f; grain = .9f; roundness = .3f; angle = 45f; hardness = .9f; opacity = 1f; flow = 1f }
        var t = 0L
        e.strokeBegin(30f, 60f, 1f, t, "pincel")
        for (i in 1..40) { t += 8; e.strokeMove(30f + i * 6f, 60f, 1f, t) }
        e.strokeEnd(); e.flushComposite()
        // con grano, el trazo no es parejo
        val l = e.readLayer(e.doc.curLayer)
        val seen = HashSet<Int>()
        for (x in 60 until 240) seen.add(px(l, 300, x, 60)[3] / 32)
        assertTrue("$seen", seen.size >= 3)
        assertEquals(0, gl.getError())
        TestGL.savePng("grano", e.doc.w, e.doc.h, e.readComposite(true), flip = false)
    }
}
