package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Licuar: qué hace cada modo, que respete lo que tiene que respetar y que no deje rastro cuando se cancela o se deshace. */
class LicuarTest {
    private val toasts = ArrayList<String>()
    private var closed = 0
    private val listener = object : EngineListener {
        override fun onToast(msg: String) { toasts.add(msg) }
        override fun onLiveClosed() { closed++ }
    }

    /** Una imagen de [w] × [h] pintada con [f], que da el color de cada píxel (0xAARRGGBB, sin premultiplicar). */
    private fun paint(w: Int, h: Int, f: (Int, Int) -> Long): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until h) for (x in 0 until w) {
            val c = f(x, y); val a = (c shr 24).toInt() and 255
            for (s in intArrayOf(16, 8, 0)) b.put((((c shr s).toInt() and 255) * a / 255).toByte())
            b.put(a.toByte())
        }
        b.flip(); return b
    }

    private fun open(w: Int, h: Int, px: ByteBuffer?, lock: Boolean = false, gl: GL = TestGL.gl, locked: Boolean = false, visible: Boolean = true): Engine {
        val e = Engine(gl, listener)
        e.loadDoc(w, h, listOf(LoadedLayer("a", 1f, visible, Blend.NORMAL, lock, false, px, locked = locked)), 0)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f
        e.flushComposite()
        return e
    }

    private fun bytes(b: ByteBuffer): ByteArray { val d = b.duplicate(); d.rewind(); return ByteArray(d.remaining()).also { d.get(it) } }
    /** La capa como se ve ahora. */
    private fun now(e: Engine): ByteArray { e.flushComposite(); return bytes((e.live?.shown ?: e.doc.curLayer.tex).read()) }
    private fun kept(e: Engine) = bytes(e.doc.curLayer.tex.read())
    private fun seen(e: Engine): ByteArray { e.flushComposite(); return bytes(e.comp.comp!!.read()) }
    private fun ByteArray.a(x: Int, y: Int, w: Int) = this[(y * w + x) * 4 + 3].toInt() and 255

    private var clock = 1000L
    /** Un trazo por [pts], con [each] pasos entre punto y punto y un cuadro cada tanto. */
    private fun drag(e: Engine, b: LiquifyBrush, vararg pts: Pair<Float, Float>, p: Float = 1f, each: Int = 20, up: Boolean = true) {
        e.liquifyDown(pts[0].first, pts[0].second, p, clock, b)
        for (i in 1 until pts.size) for (k in 1..each) {
            clock += 8
            val (x0, y0) = pts[i - 1]; val (x1, y1) = pts[i]
            e.liquifyMove(x0 + (x1 - x0) * k / each, y0 + (y1 - y0) * k / each, p, clock)
            if (k % 5 == 0) e.flushComposite()
        }
        if (up) e.liquifyUp()
    }

    /** El lápiz quieto en ([x], [y]) durante [ms]. */
    private fun press(e: Engine, b: LiquifyBrush, x: Float, y: Float, ms: Int, p: Float = 1f) {
        e.liquifyDown(x, y, p, clock, b)
        repeat(ms / 16) { clock += 16; e.liquifyHold(clock); if (it % 4 == 0) e.flushComposite() }
        e.liquifyUp()
    }

    private val W = 300
    private val H = 200
    private val brush = LiquifyBrush(size = 100f, strength = 1f)
    /** Una raya vertical de 20 px, centrada en x = 150. */
    private fun stripe() = paint(W, H, { x, _ -> if (x in 140 until 160) 0xFF2040C0 else 0L })
    /** Un disco de radio [r] en el centro. */
    private fun disc(r: Int) = paint(W, H, { x, y -> if (hypot(x + .5f - 150, y + .5f - 100) <= r) 0xFFC03020 else 0L })
    /** Dibujo con detalle en todos lados. */
    private fun busy(w: Int = W, h: Int = H) = paint(w, h) { x, y ->
        val a = if ((x / 9 + y / 7) % 5 == 0) 0L else 90L + (x * 5 + y * 3) % 166
        (a shl 24) or ((x * 255 / w).toLong() shl 16) or ((y * 255 / h).toLong() shl 8) or ((x * 7 + y * 11) % 256).toLong()
    }

    /** El centro (x) de lo pintado en la fila [y]. */
    private fun rowCenter(px: ByteArray, y: Int): Double {
        var s = 0.0; var n = 0.0
        for (x in 0 until W) { val a = px.a(x, y, W); s += (x + .5) * a; n += a }
        return s / n
    }
    private fun area(px: ByteArray) = (0 until px.size / 4).sumOf { (px[it * 4 + 3].toInt() and 255) / 255.0 }

    // ---------- qué hace cada modo ----------

    @Test fun empujarLlevaElDibujoConElLapiz() {
        val e = open(W, H, stripe())
        assertTrue(e.liquifyBegin())
        drag(e, brush, 150f to 100f, 190f to 100f)
        val px = now(e)
        assertEquals("bajo el lápiz, la raya lo sigue", 190.0, rowCenter(px, 100), 5.0)
        assertEquals(255, px.a(190, 100, W)); assertEquals("por delante no hay nada", 0, px.a(203, 100, W))
        assertTrue("a la mitad del pincel, menos: ${rowCenter(px, 75)}", rowCenter(px, 75) in 155.0..175.0)
        for (y in listOf(0, 20, 49, 151, 180)) assertEquals("lejos no se mueve nada", 150.0, rowCenter(px, y), 0.01)
        // el ancho de la raya donde pasó el centro del pincel sigue siendo parecido: se movió, no se borró
        assertTrue((0 until W).sumOf { px.a(it, 100, W) } / 255.0 in 12.0..45.0)
    }

    @Test fun conMenosFuerzaOPresionSeMueveMenos() {
        fun shift(b: LiquifyBrush, p: Float): Double {
            val e = open(W, H, stripe()); e.liquifyBegin(); drag(e, b, 150f to 100f, 190f to 100f, p = p); return rowCenter(now(e), 100) - 150
        }
        val full = shift(brush, 1f); val soft = shift(brush.copy(strength = .3f), 1f); val light = shift(brush, .2f)
        assertTrue("$full $soft $light", soft > 4 && soft < full * .8 && light > 4 && light < full * .8)
        assertEquals("apoyando normal ya va casi toda la fuerza", full, shift(brush, .65f), 1.0)
    }

    @Test fun inflarAgrandaYEncogerAchica() {
        for ((mode, bigger) in listOf(LiquifyMode.BLOAT to true, LiquifyMode.PINCH to false)) {
            val e = open(W, H, disc(20)); e.liquifyBegin()
            val before = area(now(e))
            press(e, brush.copy(mode = mode), 150f, 100f, 600)
            val px = now(e); val after = area(px)
            assertTrue("$mode: $before → $after", if (bigger) after > before * 1.5 else after < before * .6)
            // y sigue centrado
            assertEquals(150.0, rowCenter(px, 100), 1.0)
            // con el lápiz quieto más tiempo, el efecto sigue
            press(e, brush.copy(mode = mode), 150f, 100f, 300)
            assertTrue(if (bigger) area(now(e)) > after else area(now(e)) < after)
        }
    }

    @Test fun elRemolinoGiraParaElLadoElegido() {
        // una raya corta horizontal que empieza en el centro y va a la derecha
        val bar = paint(W, H) { x, y -> if (x in 150 until 185 && y in 97 until 103) 0xFF108030 else 0L }
        fun angle(reverse: Boolean, flip: Boolean = false): Double {
            val e = open(W, H, bar)
            if (flip) { e.view.f = -1f; e.view.x = W.toFloat() }
            e.liquifyBegin()
            press(e, brush.copy(mode = LiquifyMode.TWIRL, reverse = reverse), 150f, 100f, 500)
            val px = now(e)
            // hacia dónde quedó lo que estaba cerca del centro
            var sx = 0.0; var sy = 0.0
            for (y in 0 until H) for (x in 0 until W) { val d = hypot(x + .5 - 150, y + .5 - 100); if (d > 6 && d < 15) { val a = px.a(x, y, W); sx += a * (x + .5 - 150); sy += a * (y + .5 - 100) } }
            return Math.toDegrees(atan2(sy, sx))
        }
        // con y hacia abajo, un ángulo positivo es a la derecha (como las agujas del reloj)
        assertTrue("${angle(false)}", angle(false) in 30.0..70.0)
        assertTrue("${angle(true)}", angle(true) in -70.0..-30.0)
        // con la vista volteada, en la pantalla sigue girando para el mismo lado
        assertTrue(angle(false, flip = true) in -70.0..-30.0)
    }

    @Test fun restaurarDevuelveExactamenteLoQueHabia() {
        val e = open(W, H, busy()); e.liquifyBegin()
        val before = now(e)
        drag(e, brush, 120f to 80f, 170f to 120f, 130f to 130f)
        press(e, brush.copy(mode = LiquifyMode.TWIRL), 160f, 90f, 400)
        assertFalse(before.contentEquals(now(e)))
        val back = brush.copy(mode = LiquifyMode.RESTORE, size = 400f)
        repeat(6) { press(e, back, 150f, 100f, 600) }
        assertArrayEquals(before, now(e))
    }

    @Test fun insistirNoVaPoniendoBorrosaLaImagen() {
        // ida y vuelta muchas veces por una zona: la raya fina sigue nítida (la imagen sale siempre de la original)
        val e = open(W, H, paint(W, H) { x, _ -> if (x % 8 < 4) 0xFF000000 else 0xFFFFFFFF }); e.liquifyBegin()
        repeat(12) { drag(e, brush, 130f to 100f, 170f to 100f, 130f to 100f) }
        val px = now(e)
        val row = IntArray(60) { px[(100 * W + 120 + it) * 4].toInt() and 255 }
        assertTrue("sigue habiendo blancos y negros: ${row.min()}..${row.max()}", row.min() < 25 && row.max() > 230)
    }

    // ---------- lo que se respeta ----------

    @Test fun fueraDelPincelNoCambiaNingunPixel() {
        val e = open(W, H, busy()); e.liquifyBegin()
        val before = now(e)
        drag(e, brush.copy(size = 60f), 100f to 100f, 160f to 100f)
        val px = now(e)
        var changed = 0
        for (y in 0 until H) for (x in 0 until W) {
            val same = (0..3).all { px[(y * W + x) * 4 + it] == before[(y * W + x) * 4 + it] }
            if (!same) { changed++; assertTrue("($x, $y)", x in 69..191 && y in 69..131) }
        }
        assertTrue(changed > 1000)
    }

    @Test fun respetaLaSeleccion() {
        val e = open(W, H, busy())
        e.selectRect(150f, 0f, 300f, 200f, SelMode.REPLACE)
        val before = kept(e)
        e.liquifyBegin()
        drag(e, brush, 130f to 100f, 190f to 110f)
        val px = now(e)
        for (y in 0 until H) for (x in 0 until 150) for (c in 0..3) assertEquals("($x, $y)", before[(y * W + x) * 4 + c], px[(y * W + x) * 4 + c])
        assertTrue((150 until 200).any { px.a(it, 100, W) != before.a(it, 100, W) })
        e.liquifyEnd(true)
        assertArrayEquals(px, kept(e))
        assertTrue("la selección sigue", e.sel.has)
    }

    @Test fun conBloqueoDeTransparenciaSeMueveElColorYNoElContorno() {
        val art = paint(W, H) { x, y -> if (hypot(x - 150f, y - 100f) > 60) 0L else if (x < 150) 0xFFFF0000 else 0xFF0000FF }
        val e = open(W, H, art, lock = true); e.liquifyBegin()
        val before = kept(e)
        drag(e, brush, 150f to 100f, 200f to 100f)
        // y desde afuera hacia adentro: no deja agujeros
        drag(e, brush, 60f to 100f, 120f to 100f)
        val px = now(e)
        for (i in 3 until px.size step 4) assertEquals("el alfa no cambia", before[i], px[i])
        assertTrue("el rojo pasó a la derecha", (px[(100 * W + 175) * 4].toInt() and 255) > 200)
        for (i in 0 until px.size / 4) if (before[i * 4 + 3].toInt() == -1) assertTrue("sin agujeros", (px[i * 4].toInt() and 255) + (px[i * 4 + 2].toInt() and 255) > 235)
    }

    @Test fun desdeElBordeDelLienzoNoEntraTransparencia() {
        val flat = paint(W, H) { _, _ -> 0xFF4080C0 }
        val e = open(W, H, flat); e.liquifyBegin()
        val before = now(e)
        drag(e, brush, -20f to 100f, 80f to 100f)
        drag(e, brush, 150f to -30f, 150f to 60f)
        press(e, brush.copy(mode = LiquifyMode.PINCH), 298f, 198f, 500)
        assertArrayEquals("un color liso queda igual", before, now(e))
    }

    @Test fun laSimetriaDeformaIgualLosDosLados() {
        // un dibujo simétrico, deformado con simetría vertical, sigue siendo simétrico
        val art = paint(W, H) { x, y -> val d = if (x < 150) 149 - x else x - 150; if ((d / 11 + y / 13) % 2 == 0) 0xFF3060A0 else 0xFFF0E0C0 }
        for (mode in LiquifyMode.entries.filter { it != LiquifyMode.RESTORE }) {
            val e = open(W, H, art); e.symmetry = Symmetry(1); e.liquifyBegin()
            val before = now(e)
            drag(e, brush.copy(mode = mode), 190f to 70f, 215f to 110f, 180f to 130f)
            val px = now(e)
            assertFalse(before.contentEquals(px))
            var worst = 0; var sum = 0L
            for (y in 0 until H) for (x in 0 until 150) for (c in 0..2) {
                val d = abs((px[(y * W + x) * 4 + c].toInt() and 255) - (px[(y * W + W - 1 - x) * 4 + c].toInt() and 255)); worst = maxOf(worst, d); sum += d
            }
            assertTrue("$mode: diferencia media ${sum / 90000.0}, peor $worst", sum / 90000.0 < .4)
        }
    }

    // ---------- deshacer, cancelar y aplicar ----------

    @Test fun cadaTrazoSeDeshaceYSeRehaceSinSalir() {
        val e = open(W, H, busy()); e.liquifyBegin()
        val states = arrayListOf(now(e))
        assertFalse(e.info().canUndo)
        drag(e, brush, 100f to 60f, 160f to 90f); states.add(now(e))
        press(e, brush.copy(mode = LiquifyMode.BLOAT), 200f, 120f, 300); states.add(now(e))
        press(e, brush.copy(mode = LiquifyMode.TWIRL), 150f, 80f, 300); states.add(now(e))
        for (i in 1 until states.size) assertFalse("el trazo $i cambió algo", states[i].contentEquals(states[i - 1]))
        for (i in 2 downTo 0) { assertTrue(e.info().canUndo); e.undo(); assertArrayEquals("deshacer hasta $i", states[i], now(e)) }
        assertFalse(e.info().canUndo)
        for (i in 1..3) { assertTrue(e.info().canRedo); e.redo(); assertArrayEquals("rehacer hasta $i", states[i], now(e)) }
        assertFalse(e.info().canRedo)
        e.undo(); e.undo()
        // un trazo nuevo olvida lo que se podía rehacer
        drag(e, brush, 200f to 60f, 160f to 90f)
        assertFalse(e.info().canRedo)
        e.undo(); assertArrayEquals(states[1], now(e))
        e.redo()
        val last = now(e)
        e.liquifyEnd(true)
        assertArrayEquals("al aplicar queda como se veía", last, kept(e))
        assertEquals("Licuar", e.hist.undoLabel); assertEquals("un solo paso", 1, e.hist.size)
        e.undo(); assertArrayEquals("deshacer vuelve a la capa de antes de licuar", states[0], kept(e))
        e.redo(); assertArrayEquals(last, kept(e))
    }

    @Test fun restablecerDejaTodoComoAntesYTambienSeDeshace() {
        val e = open(W, H, busy()); e.liquifyBegin()
        val before = now(e)
        drag(e, brush, 100f to 60f, 160f to 90f); drag(e, brush, 220f to 160f, 160f to 90f)
        val after = now(e)
        e.liquifyReset()
        assertArrayEquals(before, now(e))
        e.undo(); assertArrayEquals(after, now(e))
        e.redo(); assertArrayEquals(before, now(e))
        // sin nada deformado, aplicar no deja un paso
        e.liquifyEnd(true)
        assertFalse(e.hist.canUndo)
        assertArrayEquals(before, kept(e))
    }

    @Test fun cancelarElTrazoYSalirSinAplicarNoDejanRastro() {
        val e = open(W, H, busy())
        val before = seen(e)
        e.liquifyBegin()
        drag(e, brush, 100f to 60f, 160f to 90f)
        val one = now(e)
        // la palma: se cancela a mitad, con cuadros ya dibujados
        drag(e, brush, 150f to 160f, 60f to 40f, 200f to 30f, up = false)
        assertFalse(one.contentEquals(now(e)))
        e.liquifyCancel()
        assertArrayEquals(one, now(e))
        e.liquifyMove(10f, 10f, 1f, clock); e.liquifyHold(clock + 50); e.liquifyUp()
        assertArrayEquals("sin el lápiz apoyado no hace nada", one, now(e))
        drag(e, brush, 150f to 160f, 60f to 40f, up = false)
        e.liquifyEnd(false)
        assertArrayEquals("lo que se ve", before, seen(e))
        assertFalse(e.hist.canUndo); assertFalse(e.liquifying)
        assertEquals("cerrar uno mismo no avisa", 0, closed)
    }

    @Test fun otraOperacionLoAplicaYAvisa() {
        val e = open(W, H, busy()); e.liquifyBegin()
        drag(e, brush, 100f to 60f, 160f to 90f, up = false)
        e.addLayer()
        assertEquals(1, closed); assertFalse(e.liquifying)
        assertEquals("licuar y la capa nueva", 2, e.hist.size)
        e.undo(); e.undo()
        assertArrayEquals(bytes(busy()), kept(e))
        // un clic sin mover, empujando, no hace nada
        e.liquifyBegin(); drag(e, brush, 100f to 60f); e.liquifyEnd(true)
        assertEquals(0, e.hist.size)
    }

    @Test fun cambiarElBloqueoMientrasSeLicuaSeVeEnseguida() {
        val e = open(W, H, disc(40)); e.liquifyBegin()
        val before = now(e)
        drag(e, brush, 150f to 100f, 210f to 100f)
        assertNotEquals(area(before), area(now(e)), 1.0)
        e.setProps(e.doc.curLayer.id) { it.lockAlpha = true }
        val px = now(e)
        for (i in 3 until px.size step 4) assertEquals(before[i], px[i])
        assertTrue("sigue licuando", e.liquifying)
    }

    @Test fun avisaSiNoSePuede() {
        for ((e, msg) in listOf(open(W, H, null) to "No hay nada", open(W, H, busy(), locked = true) to "bloqueada", open(W, H, busy(), visible = false) to "oculta")) {
            toasts.clear()
            assertFalse(e.liquifyBegin()); assertFalse(e.liquifying)
            assertTrue("$toasts", toasts.single().contains(msg))
        }
    }

    /** Lo que se guarda solo: los píxeles que se ven, con una versión distinta cada vez que cambian. */
    @Test fun loQueSeGuardaEsLoQueSeVe() {
        val e = open(W, H, busy()); val l = e.doc.curLayer
        l.source = "un texto"
        fun look() = e.look(l).let { Triple(it.version, bytes(it.tex.read()), it.source) }
        val v0 = look()
        assertEquals(l.version, v0.first)
        e.liquifyBegin()
        assertEquals("recién empezado no cambió nada", v0.first, look().first)
        drag(e, brush, 100f to 60f, 160f to 90f)
        val v1 = look()
        assertArrayEquals(now(e), v1.second); assertFalse(v0.second.contentEquals(v1.second))
        assertNull("ya no son los píxeles de ese texto", v1.third)
        assertEquals("si no cambia, es la misma versión", v1.first, look().first)
        drag(e, brush, 150f to 60f, 160f to 150f, up = false)
        val v2 = look()
        assertNotEquals(v1.first, v2.first); assertArrayEquals(now(e), v2.second)
        e.liquifyEnd(false)
        assertEquals("al cancelar, la de antes", v0.first, look().first); assertEquals("un texto", look().third)
        // un ajuste y una transformación, igual
        e.adjustBegin(AdjKind.INVERT); assertEquals(v0.first, look().first)
        e.adjustSet(AdjParams(1f))
        val v3 = look()
        assertTrue(v3.first !in listOf(v0.first, v1.first, v2.first)); assertFalse(v0.second.contentEquals(v3.second))
        e.adjustEnd(true)
        assertArrayEquals(v3.second, look().second); assertEquals(l.version, look().first)
        val q = e.transformBegin()!!
        assertEquals(l.version, look().first)
        e.transformSet(FloatArray(8) { q[it] + if (it % 2 == 0) 20f else 0f })
        val v4 = look()
        assertTrue(v4.first < 0 && v4.first != v3.first); assertFalse(v3.second.contentEquals(v4.second))
        e.transformEnd(true)
        assertArrayEquals(v4.second, look().second)
    }

    // ---------- lienzos grandes y poca memoria ----------

    @Test fun enUnLienzoGrandeElMapaVaALaMitadYSeVeIgualDeBien() {
        // 2400 px de ancho: el mapa tiene un punto cada 2 px. Una raya empujada queda en el mismo lugar que en un lienzo chico
        fun shift(w: Int): Pair<Double, ByteArray> {
            val e = open(w, 301, paint(w, 301) { x, _ -> if (x in 340 until 360) 0xFF2040C0 else 0L })
            e.liquifyBegin()
            val before = now(e)
            drag(e, brush.copy(size = 160f), 350f to 150f, 410f to 150f)
            val px = now(e)
            var s = 0.0; var n = 0.0
            for (x in 0 until w) { val a = px.a(x, 150, w); s += (x + .5) * a; n += a }
            e.undo(); assertArrayEquals(before, now(e))
            e.release()
            return s / n to px
        }
        val (small, a) = shift(1000); val (big, b) = shift(2400)
        assertEquals(410.0, small, 3.0); assertEquals(small, big, 1.0)
        var diff = 0L
        for (y in 0 until 301) for (x in 200 until 600) diff += abs(a.a(x, y, 1000) - b.a(x, y, 2400))
        assertTrue("parecidas: ${diff / (301.0 * 400)}", diff / (301.0 * 400) < 1.5)
    }

    @Test fun losDesplazamientosLargosNoPierdenPrecision() {
        // una raya que se arrastra 1000 px con el pincel más grande llega casi entera, y justo bajo el lápiz
        val e = open(1700, 600, paint(1700, 600) { x, _ -> if (x in 240 until 260) 0xFF2040C0 else 0L }); e.liquifyBegin()
        drag(e, brush.copy(size = 1000f), 250f to 300f, 750f to 300f, 1250f to 300f, each = 50)
        val px = now(e)
        var s = 0.0; var n = 0.0
        for (x in 0 until 1700) { val a = px.a(x, 300, 1700); s += (x + .5) * a; n += a }
        assertEquals(1250.0, s / n, 1.5); assertEquals("el ancho", 20.0, n / 255, 2.0)
    }

    @Test fun sinMemoriaNoSePierdeNada() {
        val mem = MemGL(TestGL.gl)
        val e = open(W, H, busy(), gl = mem)
        val before = kept(e)
        val idle = mem.textures
        // no alcanza para empezar: todo queda como estaba
        for (free in listOf(0L, 100_000L, 700_000L, 1_000_000L)) {
            mem.limit = mem.used + free
            val r = try { e.liquifyBegin() } catch (x: GpuMemoryException) { null }
            mem.limit = Long.MAX_VALUE
            assertNotEquals("con $free no alcanza", true, r)
            e.recover()
            assertFalse(e.liquifying)
            assertEquals("no quedan texturas perdidas", idle, mem.textures)
        }
        assertTrue(e.liquifyBegin())
        drag(e, brush, 100f to 60f, 160f to 90f)
        // sin lugar para recordar cómo era antes: el trazo queda igual, pero ya no se puede deshacer por separado
        mem.limit = mem.used
        drag(e, brush, 200f to 160f, 120f to 90f)
        val last = now(e)
        assertFalse(e.info().canUndo)
        mem.limit = Long.MAX_VALUE
        e.liquifyEnd(true)
        assertArrayEquals(last, kept(e))
        e.undo(); assertArrayEquals(before, kept(e))
        e.release()
        assertTrue("quedaron ${mem.textures}", mem.textures <= 2)
    }

    @Test fun elPincelSeVeMientrasSeLicua() {
        val e = open(W, H, busy())
        val s = e.g.tex(W, H)
        fun screen(): ByteArray { e.frame(W, H, s.fbo()); return bytes(s.read()) }
        e.liquifyBegin(); e.liquify = brush
        val plain = screen()
        e.hover(150f, 100f)
        val hover = screen()
        assertFalse("flotando se ve el círculo", plain.contentEquals(hover))
        e.hoverEnd()
        assertArrayEquals(plain, screen())
        e.liquifyDown(150f, 100f, 1f, clock)
        assertArrayEquals("y con el lápiz apoyado también", hover, screen())
        e.liquifyCancel()
        assertArrayEquals(plain, screen())
        s.release()
    }
}
