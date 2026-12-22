package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Reconocimiento de formas (sin GPU) y las formas y el bote de pintura en el motor. */
class ShapesTest {
    private val rnd = java.util.Random(42)

    /** Un trazo «a mano»: puntos por los segmentos de [path], con temblor. */
    private fun hand(path: List<P2>, step: Double = 3.0, jitter: Double = 1.2): List<P2> {
        val out = ArrayList<P2>()
        for (i in 1 until path.size) {
            val a = path[i - 1]; val b = path[i]; val n = maxOf(1, (Shapes.d(a, b) / step).toInt())
            for (k in 0 until n) {
                val u = k.toDouble() / n
                out.add(P2(a.x + (b.x - a.x) * u + rnd.nextGaussian() * jitter, a.y + (b.y - a.y) * u + rnd.nextGaussian() * jitter))
            }
        }
        out.add(path.last())
        return out
    }

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, rot: Double, from: Double = 0.0, sweep: Double = 2 * PI + .25, n: Int = 160) =
        (0..n).map { val t = from + sweep * it / n; val u = rx * cos(t); val v = ry * sin(t)
            P2(cx + u * cos(rot) - v * sin(rot), cy + u * sin(rot) + v * cos(rot)) }

    private fun rounded(pts: List<P2>, r: Double): List<P2> {
        // esquinas un poco redondeadas, como al dibujar rápido
        val out = ArrayList<P2>()
        val n = pts.size
        for (i in 0..n) {
            val p = pts[i % n]; val a = pts[(i - 1 + n) % n]; val b = pts[(i + 1) % n]
            val la = Shapes.d(p, a); val lb = Shapes.d(p, b)
            out.add(P2(p.x + (a.x - p.x) * r / la, p.y + (a.y - p.y) * r / la))
            out.add(P2(p.x + (b.x - p.x) * r / lb, p.y + (b.y - p.y) * r / lb))
        }
        return out
    }

    @Test fun linea() {
        val g = Shapes.recognize(hand(listOf(P2(50.0, 80.0), P2(420.0, 300.0))))
        assertNotNull(g); assertEquals("line", g!!.kind)
        // casi horizontal: se endereza
        val h = Shapes.recognize(hand(listOf(P2(50.0, 100.0), P2(450.0, 112.0))))!!
        assertEquals("line", h.kind)
        assertEquals(h.p[0].y, h.p[1].y, 1e-6)
    }

    @Test fun elipseYCirculo() {
        val c = Shapes.recognize(hand(ellipse(300.0, 300.0, 150.0, 146.0, 0.0), jitter = 1.5))!!
        assertEquals("ell", c.t)
        assertEquals(0.0, c.rot, 1e-9)
        assertEquals(300.0, c.c.x, 6.0); assertEquals(148.0, (c.rx + c.ry) / 2, 6.0)
        val e = Shapes.recognize(hand(ellipse(300.0, 260.0, 220.0, 90.0, .5)))!!
        assertEquals("ell", e.kind)
        assertEquals(.5, e.rot, .06)
        assertEquals(220.0, e.rx, 12.0); assertEquals(90.0, e.ry, 10.0)
        // la versión perfecta de una elipse es un círculo
        assertEquals("circ", Shapes.perfect(e).kind)
    }

    @Test fun rectanguloYTriangulo() {
        val rect = listOf(P2(100.0, 100.0), P2(500.0, 100.0), P2(500.0, 340.0), P2(100.0, 340.0))
        val r = Shapes.recognize(hand(rounded(rect, 8.0)))!!
        assertEquals("rect", r.kind)
        for ((a, b) in r.p.zip(rect)) assertTrue("$a ~ $b", Shapes.d(a, b) < 8.0)
        assertEquals("sq", Shapes.perfect(r).kind)
        val tri = listOf(P2(300.0, 60.0), P2(520.0, 420.0), P2(80.0, 400.0))
        val t = Shapes.recognize(hand(rounded(tri, 6.0)))!!
        assertEquals("tri", t.kind)
        val eq = Shapes.perfect(t)
        assertEquals("eq", eq.kind)
        val s = (0 until 3).map { Shapes.d(eq.p[it], eq.p[(it + 1) % 3]) }
        assertEquals(s[0], s[1], 1e-6); assertEquals(s[1], s[2], 1e-6)
    }

    @Test fun arcoYPolilinea() {
        val a = Shapes.recognize(hand(ellipse(300.0, 300.0, 200.0, 200.0, 0.0, from = PI, sweep = PI * .6, n = 80)))!!
        assertEquals("arc", a.kind)
        val o = Shapes.arc(a.p)!!
        assertEquals(200.0, o.r, 8.0)
        val z = Shapes.recognize(hand(listOf(P2(60.0, 300.0), P2(200.0, 80.0), P2(340.0, 300.0), P2(480.0, 80.0))))!!
        assertEquals("pl", z.kind)
        assertEquals(4, z.p.size)
    }

    @Test fun garabatoNoEsForma() {
        val p = ArrayList<P2>()
        for (i in 0..300) { val t = i / 300.0 * 14 * PI; p.add(P2(300 + 120 * cos(t) + 80 * sin(t * 2.7), 300 + 90 * sin(t * 1.3) + 60 * cos(t * 3.1))) }
        assertNull(Shapes.recognize(p))
        // un trazo muy corto tampoco
        assertNull(Shapes.recognize(listOf(P2(0.0, 0.0), P2(5.0, 3.0), P2(9.0, 2.0), P2(12.0, 6.0))))
    }

    @Test fun convertirYEditar() {
        val r = Geo("poly", listOf(P2(0.0, 0.0), P2(200.0, 0.0), P2(200.0, 100.0), P2(0.0, 100.0)), k = "rect")
        val e = Shapes.convert(r, "ell")!!
        assertEquals("ell", e.t); assertEquals(100.0, e.rx, 1e-6); assertEquals(50.0, e.ry, 1e-6)
        val pg = Shapes.convert(e, "reg", 6)!!
        assertEquals(6, pg.p.size)
        // arrastrar una esquina del rectángulo: la opuesta queda quieta y sigue siendo rectángulo
        val m = Shapes.moveHandle(r, 2, P2(260.0, 150.0))
        assertEquals(P2(0.0, 0.0), m.p[0])
        assertEquals(260.0, m.p[2].x, 1e-9); assertEquals(150.0, m.p[2].y, 1e-9)
        assertEquals(260.0, m.p[1].x, 1e-9); assertEquals(0.0, m.p[1].y, 1e-9)
        assertEquals(0.0, m.p[3].x, 1e-9); assertEquals(150.0, m.p[3].y, 1e-9)
        // la caja de una elipse girada
        val b = Shapes.box(Geo("ell", c = P2(10.0, 20.0), rx = 50.0, ry = 20.0, rot = .3))
        assertEquals(100.0, b.w, 1e-9); assertEquals(.3, b.a, 1e-9)
        // girar y escalar alrededor de un punto
        val s = Shapes.sim(Geo("line", listOf(P2(0.0, 0.0), P2(10.0, 0.0))), P2(0.0, 0.0), 2.0, PI / 2)
        assertEquals(0.0, s.p[1].x, 1e-9); assertEquals(20.0, s.p[1].y, 1e-9)
    }

    @Test fun coberturaDePoligono() {
        val sq = listOf(P2(10.0, 10.0), P2(30.0, 10.0), P2(30.0, 30.0), P2(10.0, 30.0))
        val (r, cov) = Shapes.coverage(sq, 64, 64)!!
        fun at(x: Int, y: Int) = cov.get((y - r.y0) * r.w + (x - r.x0)).toInt() and 255
        assertEquals(255, at(20, 20)); assertEquals(0, at(9, 20)); assertEquals(0, at(30, 20)); assertEquals(255, at(29, 29))
        // medio píxel cubierto
        val (r2, c2) = Shapes.coverage(listOf(P2(10.5, 10.0), P2(30.0, 10.0), P2(30.0, 30.0), P2(10.5, 30.0)), 64, 64)!!
        assertEquals(128.0, (c2.get((20 - r2.y0) * r2.w + (10 - r2.x0)).toInt() and 255).toDouble(), 2.0)
        // un círculo: el área se parece a πr²
        val circ = Shapes.outline(Geo("ell", c = P2(32.0, 32.0), rx = 20.0, ry = 20.0))
        val (r3, c3) = Shapes.coverage(circ, 64, 64)!!
        var sum = 0.0
        for (i in 0 until r3.w * r3.h) sum += (c3.get(i).toInt() and 255) / 255.0
        assertEquals(PI * 400, sum, 6.0)
    }

    // ---------- en el motor ----------

    private val gl get() = TestGL.gl

    private fun engine(w: Int, h: Int): Engine {
        val e = Engine(gl)
        e.newDoc(w, h)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        return e
    }

    private fun px(b: ByteBuffer, w: Int, x: Int, y: Int) = IntArray(4) { b.get((y * w + x) * 4 + it).toInt() and 255 }

    @Test fun formaComoTrazoPendiente() {
        val e = engine(400, 300)
        e.color = 0xC02020
        // un trazo cualquiera que luego se vuelve rectángulo (como al mantener el lápiz)
        assertTrue(e.strokeBegin(50f, 50f, .5f, 0L, "pluma"))
        e.strokeMove(120f, 90f, .5f, 8L); e.flushComposite()
        val rect = Geo("poly", listOf(P2(60.0, 60.0), P2(340.0, 60.0), P2(340.0, 240.0), P2(60.0, 240.0)), k = "rect")
        assertTrue(e.shapeStroke(Shapes.outline(rect), .8f, "pluma"))
        e.flushComposite()
        // se ve en la pantalla pero la capa sigue vacía hasta aplicar
        assertEquals(0, px(e.readLayer(e.doc.curLayer), 400, 200, 60)[3])
        // y se puede volver a pintar con otra forma (reemplaza a la anterior)
        val ell = Shapes.convert(rect, "ell")!!
        assertTrue(e.shapeStroke(Shapes.outline(ell), .8f, "pluma"))
        e.strokeEnd(); e.flushComposite()
        val l = e.readLayer(e.doc.curLayer)
        assertTrue(px(l, 400, 200, 60)[3] > 200)       // arriba de la elipse
        assertEquals(0, px(l, 400, 61, 61)[3])           // la esquina del rectángulo ya no está
        assertEquals(0, px(l, 400, 120, 90)[3])          // ni el trazo original
        assertEquals("Forma", e.hist.undoLabel)
        TestGL.savePng("forma.png", 400, 300, e.readComposite(true), flip = false)
        e.undo(); e.flushComposite()
        assertEquals(0, px(e.readLayer(e.doc.curLayer), 400, 200, 60)[3])
    }

    /** Lo que se ve en la pantalla: la composición guardada (no una nueva, que siempre sale bien). */
    private fun screen(e: Engine): ByteBuffer { e.flushComposite(); return e.comp.comp!!.read() }

    private fun paper(b: ByteBuffer, w: Int, x: Int, y: Int) = px(b, w, x, y).toList() == listOf(255, 255, 255, 255)

    @Test fun moverUnVerticeNoDejaFantasma() {
        // como en Vértices: la forma se vuelve a pintar cada vez que se mueve un punto
        val e = engine(400, 400)
        e.color = 0x101010
        assertTrue(e.shapeStroke(listOf(P2(40.0, 60.0), P2(360.0, 60.0)), .8f, "pluma"))
        var c = screen(e)
        assertTrue("se ve la línea", !paper(c, 400, 300, 60))
        // el punto se arrastra hacia abajo: la línea gira y deja libre donde estaba
        for (k in 1..6) {
            val a = k * 15.0 * PI / 180
            val q = P2(40.0 + 320 * cos(a), 60.0 + 320 * sin(a))
            assertTrue(e.shapeStroke(listOf(P2(40.0, 60.0), q), .8f, "pluma"))
            c = screen(e)
        }
        // donde estuvieron las líneas de antes se ve el papel (no un fantasma) y la última sí se ve
        for (x in listOf(200, 300, 350)) assertTrue("fantasma en ($x, 60): ${px(c, 400, x, 60).toList()}", paper(c, 400, x, 60))
        assertTrue("fantasma a 30°", paper(c, 400, (40 + 280 * cos(PI / 6)).toInt(), (60 + 280 * sin(PI / 6)).toInt()))
        val q = P2(40.0 + 200 * cos(PI / 2), 60.0 + 200 * sin(PI / 2))
        assertTrue("se ve la última", !paper(c, 400, q.x.toInt(), q.y.toInt()))
        // al aplicarla queda solo la última, también en la pantalla
        e.strokeEnd()
        c = screen(e)
        assertTrue(paper(c, 400, 300, 60))
        assertTrue(!paper(c, 400, q.x.toInt(), q.y.toInt()))
        TestGL.savePng("vertices-sin-fantasma", 400, 400, c, flip = false)
    }

    @Test fun verticesEnPantallaConElLienzoLejos() {
        // lo mismo, pero dibujando cuadros de verdad con el lienzo alejado (la pantalla usa los mipmaps): al terminar, la
        // pantalla tiene que quedar igual que si se compusiera todo de nuevo
        val e = engine(1200, 1200)
        e.color = 0x101010
        val sw = 500; val sh = 500
        val screen = Tex(gl, sw, sh)
        e.view.setScreen(sw, sh); e.view.fit(1200, 1200)
        e.frame(sw, sh, screen.fbo())
        for (k in 0..8) {
            val a = k * 10.0 * PI / 180
            assertTrue(e.shapeStroke(listOf(P2(100.0, 150.0), P2(100.0 + 900 * cos(a), 150.0 + 900 * sin(a))), .8f, "pluma"))
            e.frame(sw, sh, screen.fbo())
        }
        val got = screen.read()
        TestGL.savePng("vertices-lejos", sw, sh, got)
        // aplicada, la capa tiene solo la última línea: compuesta toda de nuevo es lo que se tenía que ver
        e.strokeEnd(); e.invalidate(); e.frame(sw, sh, screen.fbo())
        val want = screen.read()
        var bad = 0
        for (i in 0 until sw * sh) {
            var d = 0
            for (c in 0 until 3) d = maxOf(d, abs((got.get(i * 4 + c).toInt() and 255) - (want.get(i * 4 + c).toInt() and 255)))
            if (d > 48) bad++
        }
        screen.release()
        assertEquals("píxeles con fantasma en la pantalla", 0, bad)
    }

    @Test fun formaPendienteNoRevivePixelesViejos() {
        // un trazo que se deshace y después una forma pendiente en otra parte: si se recompone todo el lienzo (por ejemplo
        // al cambiar el papel), el trazo deshecho no debe volver a verse
        val e = engine(400, 300)
        e.color = 0x101010
        assertTrue(e.strokeBegin(40f, 250f, 1f, 0L, "rotulador"))
        for (i in 1..30) e.strokeMove(40f + i * 10f, 250f, 1f, i * 8L)
        e.strokeEnd(); e.flushComposite()
        e.undo()
        assertTrue(paper(screen(e), 400, 200, 250))
        assertTrue(e.shapeStroke(listOf(P2(40.0, 40.0), P2(360.0, 40.0)), .8f, "pluma"))
        e.invalidate()
        val c = screen(e)
        assertTrue("el trazo deshecho volvió: ${px(c, 400, 200, 250).toList()}", paper(c, 400, 200, 250))
        assertTrue(!paper(c, 400, 200, 40))
        e.strokeCancel()
    }

    @Test fun formaRellena() {
        val e = engine(300, 300)
        e.color = 0x2040A0
        assertTrue(e.shapeFill(Shapes.outline(Geo("ell", c = P2(150.0, 150.0), rx = 100.0, ry = 60.0))))
        e.strokeEnd(); e.flushComposite()
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(listOf(0x20, 0x40, 0xA0, 255), px(l, 300, 150, 150).toList())
        assertEquals(0, px(l, 300, 150, 80)[3])
        val row = (240..255).map { px(l, 300, it, 150)[3] }
        assertTrue("borde suave: $row", row.any { it in 1..254 } && row.last() == 0)
    }

    @Test fun botePintura() {
        val e = engine(300, 240)
        e.color = 0x101010
        e.tool = "rotulador"; e.brushes["rotulador"]!!.size = 8f; e.brushes["rotulador"]!!.opacity = 1f
        // un aro cerrado
        val ring = Shapes.outline(Geo("ell", c = P2(150.0, 120.0), rx = 90.0, ry = 70.0))
        assertTrue(e.shapeStroke(ring, 1f, "rotulador")); e.strokeEnd(); e.flushComposite()
        Fill.at(e, 150f, 120f, 0xE04020, 25, all = true, contiguous = true)
        e.flushComposite()
        val l = e.readLayer(e.doc.curLayer)
        assertEquals(listOf(0xE0, 0x40, 0x20, 255), px(l, 300, 150, 120).toList())   // dentro: rellenado
        assertEquals(0, px(l, 300, 10, 10)[3])                                      // fuera: nada
        assertEquals("Bote de pintura", e.hist.undoLabel)
        TestGL.savePng("bote.png", 300, 240, e.readComposite(true), flip = false)
        // no contiguo: también pinta fuera del aro (todo lo blanco)
        e.undo(); e.flushComposite()
        Fill.at(e, 150f, 120f, 0x20A040, 25, all = true, contiguous = false)
        val l2 = e.readLayer(e.doc.curLayer)
        assertEquals(255, px(l2, 300, 10, 10)[3])
        assertEquals(255, px(l2, 300, 150, 120)[3])
    }

    @Test fun reconocerEnPantallaGirada() {
        // la escala de la vista cambia los umbrales: lejos, un trazo corto en px de documento sigue contando
        val pts = hand(listOf(P2(0.0, 0.0), P2(30.0, 2.0)), step = .5, jitter = .05)
        assertNull(Shapes.recognize(pts, .5))
        assertNotNull(Shapes.recognize(pts, 4.0))
        assertTrue(abs(hypot(1.0, 1.0) - Shapes.d(P2(0.0, 0.0), P2(1.0, 1.0))) < 1e-12)
    }

    /** Ángulo (grados) entre la dirección con que el contorno llega al punto más cercano a [v] y con la que sale. */
    private fun turnAt(pts: List<P2>, v: P2): Double {
        val i = pts.indices.minByOrNull { Shapes.d(pts[it], v) }!!
        val a = pts[maxOf(0, i - 1)]; val b = pts[i]; val c = pts[minOf(pts.size - 1, i + 1)]
        val a1 = kotlin.math.atan2(b.y - a.y, b.x - a.x); val a2 = kotlin.math.atan2(c.y - b.y, c.x - b.x)
        var d = Math.toDegrees(a2 - a1)
        while (d > 180) d -= 360; while (d < -180) d += 360
        return abs(d)
    }

    @Test fun verticesEnCurvaYEnPunta() {
        val p = listOf(P2(0.0, 0.0), P2(100.0, 0.0), P2(150.0, 80.0), P2(250.0, 80.0), P2(300.0, 0.0))
        // todos en punta: una polilínea
        val plain = Geo("pl", p)
        assertEquals(p, Shapes.outline(plain))
        assertEquals("Polilínea", plain.name)
        // todos en curva: la curva suave de siempre, que pasa por todos los vértices sin esquinas
        val all = plain.withAllCurves(true)
        assertEquals("Curva", all.name)
        val ca = Shapes.outline(all)
        for (v in p.subList(1, 4)) {
            assertTrue("pasa por el vértice", ca.minOf { Shapes.d(it, v) } < 1e-6)
            assertTrue("sin esquina en $v: ${turnAt(ca, v)}", turnAt(ca, v) < 8)
        }
        // mezcla: curva en el vértice 1 y punta en el 2 (y en el 3 curva otra vez)
        val mix = plain.withCurve(1, true).withCurve(3, true)
        assertEquals("Trazado", mix.name)
        assertEquals(null, mix.allCurve)
        val cm = Shapes.outline(mix)
        assertTrue("curva en el 1: ${turnAt(cm, p[1])}", turnAt(cm, p[1]) < 8)
        assertTrue("punta en el 2: ${turnAt(cm, p[2])}", turnAt(cm, p[2]) > 35)
        assertTrue("curva en el 3: ${turnAt(cm, p[3])}", turnAt(cm, p[3]) < 8)
        // los extremos de una línea abierta no cambian nada
        assertTrue(!plain.withCurve(0, true).curved && !plain.bends(0) && !plain.bends(4) && plain.bends(2))
        // un tramo entre dos puntas es recto: de 100,0 a 150,80 todos los puntos están sobre la recta
        val seg = Geo("pl", p).withCurve(3, true)
        val c2 = Shapes.outline(seg).filter { it.x in 100.0..150.0 && it.y in 0.0..80.0 }
        for (q in c2) assertTrue("recto entre puntas", Shapes.ps(q, p[1], p[2]) < 1e-6)
        // cerrada: todos los vértices cuentan
        val poly = Geo("poly", listOf(P2(0.0, 0.0), P2(100.0, 0.0), P2(100.0, 100.0), P2(0.0, 100.0))).withCurve(0, true)
        assertTrue(poly.bends(0) && poly.curved && poly.name == "Trazado cerrado")
        val cp = Shapes.outline(poly)
        assertTrue("la figura curva cierra", Shapes.d(cp.first(), cp.last()) < 1e-9)
        assertTrue("curva en la esquina 0: ${turnAt(cp.drop(1) + cp.drop(1).take(3), P2(0.0, 0.0))}", turnAt(cp.drop(1) + cp.drop(1).take(3), P2(0.0, 0.0)) < 8)
        assertTrue("punta en la esquina 2: ${turnAt(cp, P2(100.0, 100.0))}", turnAt(cp, P2(100.0, 100.0)) > 45)
        // convertir la forma la deja sin curvas
        assertTrue(Shapes.convert(all, "line")!!.cv.isEmpty())
    }

}
