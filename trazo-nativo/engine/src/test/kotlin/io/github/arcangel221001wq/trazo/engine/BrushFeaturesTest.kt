package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Puntas con imagen, giro, dispersión, afilado, extremos en punta, pinceles propios y muestras. */
class BrushFeaturesTest {
    private val gl = TestGL.gl

    private fun engine(w: Int, h: Int): Engine {
        val e = Engine(gl)
        e.newDoc(w, h)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f; e.view.f = 1f
        e.color = 0x000000
        return e
    }

    /** Un pincel opaco y sin presión, para medir. */
    private fun solid(size: Float = 20f) = BrushSettings(size, 1f, 1f, 1f, 0f, false, false, 1f, .05f)

    private fun ink(b: ByteBuffer, w: Int, x: Int, y: Int) = 255 - (b.get((y * w + x) * 4).toInt() and 255)

    /** Alto de la tinta (píxeles con tinta > 128) en la columna [x]. */
    private fun columnInk(b: ByteBuffer, w: Int, h: Int, x: Int) = (0 until h).count { ink(b, w, x, it) > 128 }

    private fun strokeLine(e: Engine, x0: Float, y0: Float, x1: Float, y1: Float, n: Int = 80, end: Boolean = true) {
        var t = 1000L
        e.strokeBegin(x0, y0, 1f, t)
        for (i in 1..n) {
            t += 8
            val u = i / n.toFloat()
            e.strokeMove(x0 + (x1 - x0) * u, y0 + (y1 - y0) * u, 1f, t)
            if (i % 6 == 0) e.flushComposite()
        }
        if (end) { e.strokeEnd(); e.flushComposite() }
    }

    private fun screen(e: Engine): ByteBuffer { e.flushComposite(); return e.comp.comp!!.read() }

    @Test fun afiladoEnLosDosExtremos() {
        val e = engine(600, 120)
        e.tool = "pincel"
        e.brushes["pincel"] = solid(30f).copy(taperIn = .5f, taperOut = .5f)   // cada punta: .5 × (30·6 + 30) = 105 px
        strokeLine(e, 50f, 60f, 550f, 60f, end = false)
        // mientras se dibuja, el final todavía se ve entero (provisional)
        val live = screen(e)
        val nearEndLive = columnInk(live, 600, 120, 540)
        assertTrue("el final se ve mientras se dibuja: $nearEndLive", nearEndLive >= 24)
        e.strokeEnd(); e.flushComposite()
        val c = e.readComposite(true)
        TestGL.savePng("afilado", 600, 120, c, flip = false)
        val mid = columnInk(c, 600, 120, 300)
        val start = columnInk(c, 600, 120, 70)
        val end = columnInk(c, 600, 120, 530)
        assertTrue("el medio tiene el tamaño entero: $mid", mid in 27..33)
        assertTrue("empieza fino: $start", start in 1..(mid / 2))
        assertTrue("termina fino: $end", end in 1..(mid / 2))
    }

    @Test fun puntaConImagenYGiro() {
        // la hoja es larga a lo largo de su eje x: con ángulo 0 queda acostada; con 90°, de pie
        for (ang in listOf(0f, 90f)) {
            val e = engine(200, 200)
            e.tool = "pincel"
            e.brushes["pincel"] = solid(120f).copy(tip = "hoja", angle = ang)
            e.strokeBegin(100f, 100f, 1f, 1000L); e.strokeEnd(); e.flushComposite()
            val c = e.readComposite(true)
            val across = (0 until 200).count { ink(c, 200, it, 100) > 128 }
            val down = (0 until 200).count { ink(c, 200, 100, it) > 128 }
            if (ang == 0f) assertTrue("acostada: $across × $down", across > down * 1.6f)
            else assertTrue("de pie: $across × $down", down > across * 1.6f)
        }
    }

    @Test fun seguirElTrazoGiraLaPunta() {
        // cerdas (puntos a lo ancho) que siguen el trazo: en una raya vertical, las líneas de las cerdas quedan verticales
        val e = engine(300, 300)
        e.tool = "pincel"
        e.brushes["pincel"] = solid(80f).copy(tip = "cerdas", follow = true, spacing = .02f)
        strokeLine(e, 150f, 40f, 150f, 260f)
        val c = e.readComposite(true)
        TestGL.savePng("cerdas", 300, 300, c, flip = false)
        // a lo ancho (fila del medio) hay rayas con huecos; a lo largo de una raya la tinta es continua
        val row = (110 until 190).map { ink(c, 300, it, 150) > 100 }
        val changes = row.zipWithNext().count { it.first != it.second }
        assertTrue("rayas separadas a lo ancho: $changes", changes >= 8)
        val col = (0 until 300).firstOrNull { x -> (120 until 180).all { ink(c, 300, x, it) > 100 } }
        assertTrue("una raya continua a lo largo", col != null)
        // la primera estampa ya sale girada: no hay cerdas atravesadas antes del principio
        val before = (0 until 28).sumOf { y -> (100..200).count { x -> ink(c, 300, x, y) > 60 } }
        assertEquals("nada antes del principio", 0, before)
    }

    @Test fun simetriaReflejaLaPunta() {
        for (rot in listOf(false, true)) {
            val e = engine(240, 160)
            e.tool = "pincel"
            e.brushes["pincel"] = solid(70f).copy(tip = "hoja", angle = 30f)
            e.symmetry = Symmetry(1, rot)
            e.strokeBegin(60f, 60f, 1f, 1000L); e.strokeEnd(); e.flushComposite()
            val c = e.readComposite(true)
            var diff = 0; var inked = 0
            for (y in 0 until 160) for (x in 0 until 120) {
                val a = ink(c, 240, x, y)
                val b = if (rot) ink(c, 240, 239 - x, 159 - y) else ink(c, 240, 239 - x, y)
                if (a > 128) inked++
                if (kotlin.math.abs(a - b) > 40) diff++
            }
            assertTrue("hay tinta: $inked", inked > 400)
            assertTrue("la copia es el reflejo (giro=$rot): $diff de $inked", diff < inked / 50 + 4)
        }
    }

    @Test fun dispersionYGiroSonRepetibles() {
        val s = solid(24f).copy(tip = "estrella", scatter = 1f, rotJitter = 1f, sizeJitter = .5f, count = 3, spacing = .8f)
        val pts = (0..40).map { P2(40.0 + it * 13.0, 120.0) }
        fun run(seed: Long): ByteBuffer {
            val e = engine(600, 240)
            assertTrue(e.shapeStroke(pts, 1f, "pincel", s, seed = seed))
            e.strokeEnd(); e.flushComposite()
            return e.readComposite(true)
        }
        val a = run(11L); val b = run(11L); val c = run(12L)
        val aa = ByteArray(a.remaining()).also { a.get(it) }
        val bb = ByteArray(b.remaining()).also { b.get(it) }
        val cc = ByteArray(c.remaining()).also { c.get(it) }
        assertArrayEquals("misma semilla, mismo trazo", aa, bb)
        assertTrue("otra semilla, otro trazo", !aa.contentEquals(cc))
        // la dispersión saca estampas lejos del camino (hasta 3 radios a cada lado)
        val far = (0 until 600).count { x -> (60 until 100).any { y -> 255 - (aa[(y * 600 + x) * 4].toInt() and 255) > 128 } }
        assertTrue("estampas lejos del camino: $far", far > 10)
    }

    @Test fun formasConExtremosEnPunta() {
        val pts = (0..50).map { P2(60.0 + it * 9.6, 80.0) }   // 480 px
        fun ends(pointed: Boolean, closed: Boolean = false): Triple<Int, Int, Int> {
            val e = engine(600, 160)
            val path = if (closed) listOf(P2(100.0, 40.0), P2(500.0, 40.0), P2(500.0, 120.0), P2(100.0, 120.0), P2(100.0, 40.0)) else pts
            assertTrue(e.shapeStroke(path, 1f, "pincel", solid(24f), pointed = pointed))
            e.strokeEnd(); e.flushComposite()
            val c = e.readComposite(true)
            return if (closed) Triple(columnInk(c, 600, 160, 101), columnInk(c, 600, 160, 300), 0)
            else Triple(columnInk(c, 600, 160, 66), columnInk(c, 600, 160, 300), columnInk(c, 600, 160, 534))
        }
        val (r0, rm, r1) = ends(false)
        assertTrue("redondos: $r0 $rm $r1", r0 >= rm - 4 && r1 >= rm - 4)
        val (p0, pm, p1) = ends(true)
        assertTrue("en punta: $p0 $pm $p1", p0 < pm / 2 && p1 < pm / 2 && pm >= 20)
        // una figura cerrada no tiene extremos: ni el afilado ni «en punta» la adelgazan
        val (left, top, _) = ends(true, closed = true)
        assertTrue("cerrada sin puntas: $left $top", left > 60 && top >= 40)
    }

    @Test fun puntaImportadaYPincelPropio() {
        val e = engine(200, 200)
        // media punta: sólo la mitad izquierda tiene tinta
        val n = 64
        val a = ByteArray(n * n) { i -> if (i % n < n / 2) 255.toByte() else 0 }
        e.setTipImage("img:prueba", n, a)
        Brushes.setCustom(listOf(BrushDef("c_prueba", "Mi pincel", BrushKind.PAINT, solid(100f).copy(tip = "img:prueba"))))
        try {
            assertTrue(Brushes.isBrush("c_prueba") && Brushes.isCustom("c_prueba"))
            e.tool = "c_prueba"
            assertTrue(e.strokeBegin(100f, 100f, 1f, 1000L)); e.strokeEnd(); e.flushComposite()
            val c = e.readComposite(true)
            assertTrue("izquierda con tinta", ink(c, 200, 75, 100) > 200)
            assertTrue("derecha sin tinta", ink(c, 200, 125, 100) < 30)
            assertEquals("Mi pincel", e.hist.undoLabel)
        } finally {
            Brushes.setCustom(emptyList())
        }
        assertTrue(!Brushes.isBrush("c_prueba"))
    }

    @Test fun muestrasDeLosPinceles() {
        val e = engine(64, 64)
        val w = 300; val h = 90
        for (b in Brushes.all) {
            val px = e.brushSample(b.defaults, b.kind, w, h, 0x202020)
            assertEquals(w * h * 4, px.remaining())
            var on = 0; var cut = 0
            for (i in 0 until w * h) {
                val a = px.get(i * 4 + 3).toInt() and 255
                if (a > 2) on++
                val y = i / w
                if (y >= h / 5 && y < h - h / 5 && a < 245) cut++
            }
            when (b.kind) {
                // el pincel deja tinta en una parte del dibujo
                BrushKind.PAINT -> assertTrue("${b.id}: $on", on > 150 && on < w * h * 3 / 4)
                // el borrador abre un hueco en la franja de tinta
                BrushKind.ERASE -> assertTrue("${b.id}: $cut", cut > 150)
                BrushKind.SMUDGE -> assertTrue("${b.id}: $on", on > w * h / 3)
            }
        }
        // una muestra con los trazos de la zona de prueba
        val strokes = listOf(listOf(PenPoint(20f, 20f, 1f, 0L), PenPoint(280f, 70f, 1f, 160L)))
        val px = e.brushSample(solid(12f), BrushKind.PAINT, w, h, 0xFF0000, strokes)
        val i = (45 * w + 150) * 4
        assertTrue("el trazo de prueba pinta: ${px.get(i).toInt() and 255}", (px.get(i).toInt() and 255) > 200)
        TestGL.savePng("muestra", w, h, e.brushSample(Brushes.def("follaje").defaults, BrushKind.PAINT, w, h, 0x2E7D32), flip = false)
        // reforzada: el pincel tenue se ve
        val faint = e.brushSample(Brushes.def("nube").defaults, BrushKind.PAINT, w, h, 0x202020, boost = true)
        var mx = 0
        for (k in 0 until w * h) mx = maxOf(mx, faint.get(k * 4 + 3).toInt() and 255)
        assertTrue("muestra reforzada: $mx", mx in 100..255)
    }
}
