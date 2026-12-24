package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Una prueba por cada error que tenía la 2.7, para que no vuelva. */
class CorreccionesTest {
    private val W = 200
    private val H = 120
    private val toasts = ArrayList<String>()
    private var closed = 0
    private val listener = object : EngineListener {
        override fun onToast(msg: String) { toasts.add(msg) }
        override fun onLiveClosed() { closed++ }
    }

    /** Un color liso (RGB y alfa 0..255, sin premultiplicar) en [r]; el resto, transparente. */
    private fun flat(rgb: Int, a: Int = 255, r: IRect = IRect(0, 0, W, H), w: Int = W, h: Int = H): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        fun c(s: Int) = (((rgb shr s) and 255) * a / 255).toByte()
        for (y in 0 until h) for (x in 0 until w) {
            if (x in r.x0 until r.x1 && y in r.y0 until r.y1) { b.put(c(16)); b.put(c(8)); b.put(c(0)); b.put(a.toByte()) } else b.putInt(0)
        }
        b.flip(); return b
    }

    private fun layer(name: String, px: ByteBuffer?, opacity: Float = 1f, visible: Boolean = true, blend: Blend = Blend.NORMAL, clip: Boolean = false,
                      mask: ByteBuffer? = null, locked: Boolean = false, source: String? = null, extra: String? = null) =
        LoadedLayer(name, opacity, visible, blend, false, clip, px, mask, true, extra, locked, source)

    private fun load(vararg l: LoadedLayer, cur: Int = l.size - 1, w: Int = W, h: Int = H, gl: GL = TestGL.gl): Engine {
        val e = Engine(gl, listener)
        e.loadDoc(w, h, l.toList(), cur)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f
        // como en la app: el dibujo ya se vio en pantalla antes de tocarlo
        e.flushComposite()
        return e
    }

    private fun at(b: ByteBuffer, x: Int, y: Int, w: Int = W): List<Int> { val i = (y * w + x) * 4; return List(4) { b.get(i + it).toInt() and 255 } }
    private fun bytes(b: ByteBuffer): ByteArray { val d = b.duplicate(); d.rewind(); return ByteArray(d.remaining()).also { d.get(it) } }
    private fun seen(e: Engine): ByteArray { e.flushComposite(); return bytes(e.comp.comp!!.read()) }
    private fun assertClose(msg: String, a: ByteArray, b: ByteArray, tol: Int = 1) {
        assertEquals(a.size, b.size)
        for (i in a.indices) { val d = abs((a[i].toInt() and 255) - (b[i].toInt() and 255)); if (d > tol) throw AssertionError("$msg: el byte $i cambió $d") }
    }

    // ---------- combinar capas ----------

    @Test fun combinarDosCapasConLaMismaBaseNoPierdePixeles() {
        val e = load(layer("base", flat(0x3366CC, r = IRect(20, 10, 180, 110))),
            layer("izquierda", flat(0xFF0000, r = IRect(0, 0, 90, 120)), clip = true),
            layer("derecha", flat(0x00FF00, r = IRect(110, 0, 200, 120)), clip = true))
        val before = seen(e)
        e.mergeDown()
        assertEquals(2, e.doc.layers.size)
        assertClose("combinar no cambia lo que se ve", before, seen(e))
        assertTrue("sigue recortada a la base", e.doc.curLayer.clip)
        // lo que quedaba fuera de la base no se pierde: sigue ahí si se quita el recorte
        assertEquals(255, at(e.readLayer(e.doc.curLayer), 5, 5)[3])
        e.undo()
        assertClose("deshecho", before, seen(e))
        assertEquals(3, e.doc.layers.size)
    }

    @Test fun combinarRespetaLaOpacidadDeLaCapaDeAbajo() {
        val e = load(layer("fondo", flat(0xFFFFFF)), layer("media", flat(0x0000FF, r = IRect(0, 0, 120, 120)), opacity = .5f),
            layer("arriba", flat(0xFF0000, r = IRect(80, 0, 200, 120))))
        val before = seen(e)
        e.mergeDown()
        assertClose("combinar no cambia lo que se ve", before, seen(e))
        assertEquals(1f, e.doc.curLayer.opacity)
        e.undo()
        assertEquals(.5f, e.doc.layers[1].opacity)
        assertClose("deshecho", before, seen(e))
    }

    @Test fun combinarUnaCapaSobreOtraRecortadaNoCambiaLoQueSeVe() {
        val e = load(layer("base", flat(0x3366CC, r = IRect(20, 10, 180, 110))),
            layer("recortada", flat(0xFF0000), clip = true, opacity = .7f, mask = flat(0xFFFFFF, r = IRect(40, 0, 160, 120))),
            layer("suelta", flat(0x00FF00, a = 128, r = IRect(100, 0, 200, 120))))
        val before = seen(e)
        e.mergeDown()
        assertClose("combinar no cambia lo que se ve", before, seen(e), 2)
        assertFalse(e.doc.curLayer.clip)
        assertNull(e.doc.curLayer.mask)
    }

    @Test fun combinarNoTocaCapasBloqueadasNiOcultas() {
        for (locked in listOf(true, false)) for (which in 0..1) {
            toasts.clear()
            val e = load(layer("a", flat(0xFF0000), locked = locked && which == 0, visible = locked || which != 0),
                layer("b", flat(0x00FF00), locked = locked && which == 1, visible = locked || which != 1))
            e.mergeDown()
            assertEquals(2, e.doc.layers.size)
            assertFalse(e.hist.canUndo)
            assertEquals(1, toasts.size)
        }
    }

    @Test fun combinarQuitaElTextoEditableYDeshacerLoDevuelve() {
        val e = load(layer("texto", flat(0xFF0000), source = "{\"text\":1}", extra = "{\"fx\":2}"), layer("b", flat(0x00FF00, a = 90)))
        e.mergeDown()
        assertNull("los píxeles ya no son los del texto", e.doc.curLayer.source)
        assertEquals("los datos que aquí no se usan se conservan", "{\"fx\":2}", e.doc.curLayer.extra)
        e.undo()
        assertEquals("{\"text\":1}", e.doc.layers[0].source)
    }

    // ---------- el dedo ----------

    @Test fun elDedoEnDiagonalNoBorraLoQueNoToco() {
        for (path in listOf<(Int) -> Pair<Float, Float>>({ 40f + it * 7f to 40f + it * 7f }, { 60f + it * 6f to 250f + 180f * kotlin.math.sin(it / 9f) })) {
            val e = load(layer("a", flat(0xC8281E, w = 512, h = 512, r = IRect(0, 0, 512, 512))), w = 512, h = 512)
            val (x0, y0) = path(0)
            assertTrue(e.strokeBegin(x0, y0, 1f, 0L, "dedo"))
            for (i in 1..60) { val (x, y) = path(i); e.strokeMove(x, y, 1f, i * 8L); if (i % 6 == 0) e.flushComposite() }
            e.strokeEnd()
            val px = e.readLayer(e.doc.curLayer)
            assertEquals(0, (0 until 512 * 512).count { px.get(it * 4 + 3).toInt() != -1 })
            assertEquals("lo que se ve también", 0, seen(e).let { s -> (0 until 512 * 512).count { s[it * 4 + 3].toInt() != -1 || abs((s[it * 4].toInt() and 255) - 200) > 2 } })
        }
    }

    /** Pasa el dedo por [pts] (px de la pantalla, que aquí es la del dibujo). */
    private fun rub(e: Engine, vararg pts: Pair<Float, Float>) {
        e.brushes["dedo"] = Brushes.def("dedo").defaults.copy(size = 40f, opacity = 1f)
        assertTrue(e.strokeBegin(pts[0].first, pts[0].second, 1f, 0L, "dedo"))
        var t = 0L
        for (i in 1 until pts.size) for (k in 1..12) {
            val (x0, y0) = pts[i - 1]; val (x1, y1) = pts[i]
            e.strokeMove(x0 + (x1 - x0) * k / 12, y0 + (y1 - y0) * k / 12, 1f, 8L * ++t)
        }
        e.strokeEnd()
    }

    @Test fun elDedoNoTraeTransparenciaDesdeElBordeDelLienzo() {
        for (path in listOf(arrayOf(2f to 60f, 60f to 60f), arrayOf(-60f to 30f, 100f to 40f), arrayOf(198f to 118f, 150f to 90f),
            arrayOf(100f to 60f, 100f to 180f, 40f to 180f, 40f to 60f))) {
            val e = load(layer("a", flat(0xC8281E)))
            rub(e, *path)
            val px = bytes(e.readLayer(e.doc.curLayer))
            assertClose("un color liso queda igual", bytes(flat(0xC8281E)), px, 2)
        }
    }

    @Test fun elDedoRespetaLaTransparenciaBloqueada() {
        val r = IRect(60, 30, 140, 90)
        val px = flat(0xC8281E, r = r).also { b -> for (y in 30 until 90) for (x in 100 until 140) { val i = (y * W + x) * 4; b.put(i, 0); b.put(i + 1, 90); b.put(i + 2, -56) } }
        val e = load(layer("a", px))
        val l = e.doc.curLayer
        l.lockAlpha = true
        val before = bytes(e.readLayer(l))
        rub(e, 40f to 60f, 160f to 60f, 100f to 20f)
        val after = bytes(e.readLayer(l))
        assertTrue("el color sí se mueve", (0 until W * H).any { abs((after[it * 4].toInt() and 255) - (before[it * 4].toInt() and 255)) > 30 })
        for (i in 0 until W * H) assertEquals("el alfa no cambia", before[i * 4 + 3], after[i * 4 + 3])
        assertTrue("premultiplicado", (0 until W * H).all { i -> (0..2).all { (after[i * 4 + it].toInt() and 255) <= (after[i * 4 + 3].toInt() and 255) + 1 } })
    }

    // ---------- cortar, copiar y pegar ----------

    @Test fun cortarDeUnaCapaBloqueadaNoCopiaNiBorra() {
        for (paste in listOf(false, true)) {
            val e = load(layer("a", flat(0xFF0000), locked = true))
            assertFalse(if (paste) e.cutAndPaste() else e.cutSelection())
            assertFalse(e.hasClipboard)
            assertFalse(e.hist.canUndo)
            assertEquals(1, e.doc.layers.size)
        }
    }

    @Test fun cortarYPegarEsUnSoloPaso() {
        val e = load(layer("a", flat(0xFF0000)))
        val before = seen(e)
        e.selectRect(20f, 20f, 60f, 60f, SelMode.REPLACE)
        val n = e.hist.size
        assertTrue(e.cutAndPaste())
        assertEquals(n + 1, e.hist.size)
        assertEquals("Cortar y pegar", e.hist.undoLabel)
        assertArrayEquals("queda en su lugar", before, seen(e))
        assertEquals(0, at(e.readLayer(e.doc.layers[0]), 40, 40)[3])
        e.undo()
        assertEquals(1, e.doc.layers.size)
        assertEquals(255, at(e.readLayer(e.doc.layers[0]), 40, 40)[3])
    }

    // ---------- selección ----------

    @Test fun quitarSinSeleccionDejaTodoMenosEso() {
        val e = load(layer("a", flat(0xFF0000)))
        e.selectRect(0f, 0f, 50f, 120f, SelMode.SUBTRACT)
        assertEquals(IRect(50, 0, W, H), e.sel.bounds())
        e.selectNone()
        e.selectRect(10f, 10f, 50f, 50f, SelMode.INTERSECT)
        assertEquals(IRect(10, 10, 50, 50), e.sel.bounds())
    }

    @Test fun unaSeleccionVaciaDeselecciona() {
        val e = load(layer("a", flat(0xFF0000)))
        e.selectRect(10f, 10f, 50f, 50f, SelMode.REPLACE)
        e.selectRect(0f, 0f, 200f, 120f, SelMode.SUBTRACT)
        assertFalse("con una selección vacía no se podría pintar", e.sel.has)
        assertEquals("No queda nada seleccionado", toasts.last())
        e.undo()
        assertEquals(IRect(10, 10, 50, 50), e.sel.bounds())
    }

    @Test fun invertirCuentaLoQueSeEstaAjustando() {
        val e = load(layer("a", flat(0xFF0000)))
        e.selectRect(0f, 0f, 100f, 120f, SelMode.REPLACE, final = false)
        e.selectInvert()
        assertEquals(IRect(100, 0, W, H), e.sel.bounds())
        e.undo()
        assertEquals("lo que se ajustaba quedó como un paso", IRect(0, 0, 100, H), e.sel.bounds())
    }

    @Test fun unaVistaPreviaVaciaNoDejaLaAnterior() {
        val e = load(layer("a", flat(0xFF0000)))
        e.selectRect(10f, 10f, 50f, 50f, SelMode.REPLACE, final = false)
        assertTrue(e.sel.has)
        e.selectPolygon(listOf(P2(5.0, 5.0)), SelMode.REPLACE, final = false)
        assertFalse(e.sel.has)
        e.selectCancel()
        assertFalse(e.sel.pending)
        assertEquals(0, e.hist.size)
    }

    // ---------- color arrastrado ----------

    @Test fun arrastrarElColorNoTocaLaCapaHastaSoltar() {
        val mem = MemGL(TestGL.gl)
        val e = load(layer("a", flat(0xFF0000)), gl = mem)
        val v = e.doc.curLayer.version
        val reads = mem.reads
        e.colorDrop(50f, 50f, 0x00FF00, 10f, false)
        val first = mem.reads
        for (t in 11..20) { e.colorDrop(50f, 50f, 0x00FF00, t.toFloat(), false); e.flushComposite() }
        assertEquals("la capa se lee una vez por gesto", first, mem.reads)
        assertEquals(1, first - reads)
        assertEquals(v, e.doc.curLayer.version)
        assertEquals(listOf(0, 255, 0, 255), at(e.comp.comp!!.read(), 50, 50))
        // un gesto cancelado no deja nada
        e.strokeCancel()
        assertEquals(listOf(255, 0, 0, 255), at(e.readComposite(true), 50, 50))
        assertFalse(e.hist.canUndo)
        e.colorDrop(50f, 50f, 0x0000FF, 10f, true)
        assertEquals(listOf(0, 0, 255, 255), at(e.readLayer(e.doc.curLayer), 50, 50))
        assertEquals(1, e.hist.size)
    }

    // ---------- máscaras de capa ----------

    @Test fun cambiarLaMascaraSeVuelveAGuardar() {
        val e = load(layer("a", flat(0xFF0000), mask = flat(0xFFFFFF, r = IRect(0, 0, 100, 120))))
        val l = e.doc.curLayer
        val v0 = l.maskVersion
        e.flipCanvas(true)
        val v1 = l.maskVersion
        assertTrue(v1 > v0)
        e.resizeCanvas(150, 100, 0, 0, scale = false)
        assertTrue(l.maskVersion > v1)
    }

    @Test fun ampliarElLienzoDejaALaVistaLoNuevoDeLaMascara() {
        val e = load(layer("a", flat(0xFF0000), mask = flat(0xFFFFFF, r = IRect(0, 0, 100, 120))))
        e.resizeCanvas(300, 120, 100, 0, scale = false)
        // en lo que se agregó se puede pintar y se ve
        assertTrue(e.strokeBegin(30f, 60f, 1f, 0L, "rotulador")); e.strokeEnd()
        val m = e.doc.curLayer.mask!!.read()
        assertEquals(255, at(m, 30, 60, 300)[3])
        assertEquals("lo que tapaba la máscara sigue tapado", 0, at(m, 250, 60, 300)[3])
    }

    // ---------- achicar ----------

    /** Rayas de 1 px: al achicarlas tienen que promediarse, no quedar unas sí y otras no. */
    private fun stripes(w: Int, h: Int): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until h) for (x in 0 until w) { val v = if (x % 2 == 0) 255 else 0; repeat(3) { b.put(v.toByte()) }; b.put(-1) }
        b.flip(); return b
    }

    @Test fun achicarMuchoElLienzoPromedia() {
        val e = load(layer("a", stripes(400, 240)), w = 400, h = 240)
        e.resizeCanvas(70, 42, 0, 0, scale = true)
        val px = e.readLayer(e.doc.curLayer)
        for (x in 2 until 68) assertTrue("columna $x: ${at(px, x, 20, 70)}", abs(at(px, x, 20, 70)[0] - 128) < 45)
    }

    @Test fun transformarAchicandoPromedia() {
        val e = load(layer("a", stripes(400, 240)), w = 400, h = 240)
        val q = e.transformBegin()!!
        e.transformSet(FloatArray(8) { q[it] / 5f + 3f })
        e.transformEnd(true)
        val px = e.readLayer(e.doc.curLayer)
        for (x in 10 until 75) assertTrue("columna $x: ${at(px, x, 20, 400)}", abs(at(px, x, 20, 400)[0] - 128) < 45)
    }

    // ---------- terminar lo que está a medias ----------

    @Test fun otraOperacionCierraElAjusteYAvisa() {
        val e = load(layer("a", flat(0xFF0000)))
        assertTrue(e.adjustBegin(AdjKind.INVERT)); e.adjustSet(AdjParams(1f))
        e.flipCanvas(true)
        assertEquals("se avisa a la interfaz", 1, closed)
        assertEquals("el ajuste entró como un paso y voltear como otro", 2, e.hist.size)
        assertEquals(listOf(0, 255, 255, 255), at(e.readLayer(e.doc.curLayer), 10, 10))
        // lo que mande después la interfaz ya no hace nada
        e.adjustSet(AdjParams(1f)); e.adjustEnd(true)
        assertEquals(2, e.hist.size)
        assertNotNull(e.transformBegin())
        e.addLayer()
        assertEquals(2, closed)
        assertEquals(2, e.doc.layers.size)
    }

    @Test fun losDesenfoquesNoSeQuedanConLaMemoria() {
        val mem = MemGL(TestGL.gl)
        val e = load(layer("a", flat(0xFF0000)), gl = mem)
        e.adjustNow(AdjKind.INVERT)
        e.undo()
        val base = mem.used
        for (k in listOf(AdjKind.GAUSSIAN, AdjKind.MOTION, AdjKind.BLOOM, AdjKind.SHARPEN)) {
            e.adjustBegin(k); e.adjustSet(AdjParams(.8f)); e.flushComposite(); e.adjustEnd(false)
            assertEquals("$k", base, mem.used)
        }
    }

    // ---------- máscaras de recorte ----------

    @Test fun unaCapaNuevaEntreLasRecortadasNoLasEsconde() {
        val e = load(layer("base", flat(0x3366CC, r = IRect(20, 10, 180, 110))), layer("r1", flat(0xFF0000, a = 120), clip = true),
            layer("r2", flat(0x00FF00, a = 90), clip = true), cur = 0)
        val before = seen(e)
        val l = e.addLayer()
        assertTrue("entra al grupo", l.clip)
        assertArrayEquals(before, seen(e))
        e.undo()
        e.selectRect(0f, 0f, 40f, 40f, SelMode.REPLACE); e.copySelection(); e.selectNone()
        assertTrue(e.paste())
        assertEquals("lo pegado va encima del grupo", 3, e.doc.cur)
        assertFalse(e.doc.curLayer.clip)
    }

    // ---------- pantalla ----------

    private fun screen(e: Engine, w: Int, h: Int): ByteBuffer {
        val t = Tex(TestGL.gl, w, h)
        e.frame(w, h, t.fbo())
        // en pantalla la fila 0 es la de abajo
        val b = t.read(); t.release()
        return b
    }

    @Test fun losEjesRadialesPasanPorElCentroSinDoblarse() {
        val e = load(layer("a", null), w = 200, h = 120)
        e.symmetry = Symmetry(4)
        e.view.setScreen(200, 120)
        e.view.s = 1f; e.view.x = 0f; e.view.y = 0f
        val px = screen(e, 200, 120)
        fun blue(x: Int, y: Int): Boolean { val c = at(px, x, 119 - y); return c[2] - c[0] > 90 }
        // a 45° del centro (100, 60), en los cuatro sentidos
        for (d in intArrayOf(10, 25, 40, 55)) {
            assertTrue("+$d", blue(100 + d, 60 + d) && blue(100 - d, 60 - d) && blue(100 + d, 60 - d) && blue(100 - d, 60 + d))
        }
        assertFalse(blue(10, 20)); assertFalse(blue(190, 100))
    }

    @Test fun deCercaSiguenViendoseLosPixelesAunqueCambieElTamano() {
        val e = load(layer("a", stripes(W, H)))
        e.view.setScreen(200, 120)
        fun sharp(): Boolean {
            e.view.s = 4f; e.view.x = 0f; e.view.y = 0f
            val px = screen(e, 200, 120)
            // con píxeles nítidos solo hay blanco y negro
            return (8 until 192).all { at(px, it, 60)[0].let { v -> v < 5 || v > 250 } }
        }
        assertTrue(sharp())
        e.resizeCanvas(160, 100, 0, 0, scale = false)
        assertTrue(sharp())
    }

    @Test fun elCuentagotasFueraDelLienzoNoTomaElBorde() {
        val e = load(layer("a", flat(0xFF0000)))
        assertEquals(0xFF0000, e.pickAt(.5f, .5f))
        assertNull(e.pickAt(-.5f, 50f))
        assertNull(e.pickAt(50f, -.4f))
    }

    // ---------- historial, miniaturas y memoria ----------

    @Test fun cambiarPropiedadesActualizaLaMiniaturaDelDibujo() {
        val got = ArrayList<Int>()
        val e = Engine(TestGL.gl, object : EngineListener { override fun onThumb(t: Thumb) { got.add(t.id) } })
        e.newDoc(64, 64)
        fun wait() { val until = System.currentTimeMillis() + 3000; while (e.thumbsPending && System.currentTimeMillis() < until) { e.thumbs(); Thread.sleep(5) } }
        wait(); got.clear()
        e.setProps(e.doc.curLayer.id) { it.opacity = .4f }
        wait()
        assertEquals(listOf(-1), got)
    }

    @Test fun elHistorialCuentaSoloLoSuyo() {
        val e = load(layer("a", flat(0xFF0000)))
        e.addLayer()
        assertEquals("la capa nueva es del dibujo, no del historial", 0L, e.hist.bytes)
        e.undo()
        assertEquals(e.doc.curLayer.tex.bytes, e.hist.bytes)
    }

    @Test fun elHistorialSueltaTodoLoQueOlvida() {
        val mem = MemGL(TestGL.gl)
        val e = load(layer("a", flat(0xFF0000)), layer("b", flat(0x00FF00, a = 100)), gl = mem)
        e.hist.clear()
        val base = mem.used
        e.fillLayer(0x112233); e.undo(); e.fillLayer(0x445566)
        e.selectRect(10f, 10f, 90f, 90f, SelMode.REPLACE); e.clearLayer(); e.selectNone()
        e.addLayer(); e.deleteLayer(); e.mergeDown(); e.undo(); e.flipCanvas(true); e.flipCanvas(true)
        assertTrue(mem.used > base)
        e.hist.clear()
        assertEquals(base, mem.used)
    }

    // ---------- sin documento, sin memoria ----------

    @Test fun mientrasSeAbreUnDibujoNoSePuedeTocar() {
        val e = Engine(TestGL.gl, listener)
        assertFalse(e.ready)
        fun poke() {
            assertFalse(e.strokeBegin(10f, 10f, 1f, 0L))
            assertFalse(e.shapeFill(listOf(P2(0.0, 0.0), P2(9.0, 0.0), P2(9.0, 9.0))))
            e.colorDrop(5f, 5f, 0, 10f, true)
            assertNull(e.pickAt(5f, 5f))
            e.undo(); e.redo(); e.frame(64, 64); e.thumbs()
            assertFalse(e.hist.canUndo)
        }
        poke()
        e.beginDoc(W, H)
        poke()
        e.appendLayer(layer("a", flat(0xFF0000)))
        poke()
        e.finishDoc(0)
        assertTrue(e.ready)
        assertTrue(e.strokeBegin(10f, 10f, 1f, 0L)); e.strokeEnd()
    }

    @Test fun siFaltaMemoriaSeOlvidanPasosAntesDeFallar() {
        val mem = MemGL(TestGL.gl)
        val e = load(layer("a", flat(0xFF0000)), gl = mem)
        repeat(12) { e.fillLayer(it * 0x101010) }
        assertEquals(12, e.hist.size)
        mem.limit = mem.used + 1000
        e.fillLayer(0xFFFFFF)
        assertTrue("hubo que soltar pasos viejos", mem.denied > 0 && e.hist.size in 1..12)
        assertEquals(255, at(e.readLayer(e.doc.curLayer), 5, 5)[0])
        e.undo()
        assertEquals(11, at(e.readLayer(e.doc.curLayer), 5, 5)[0] / 16)
    }

    // ---------- pinceles ----------

    @Test fun cambiarLaPuntaDeUnPincelMientrasPinta() {
        val e = load(layer("a", null))
        val s = Brushes.def("pincel").defaults.copy(size = 30f, tip = "img:x")
        e.brushes["pincel"] = s
        e.setTipImage("img:x", 16, ByteArray(256) { -1 })
        assertTrue(e.strokeBegin(30f, 60f, 1f, 0L, "pincel"))
        e.strokeMove(60f, 60f, 1f, 20L); e.flushComposite()
        e.setTipImage("img:x", 16, ByteArray(256) { 60 })
        e.dropTip("img:x")
        e.strokeMove(120f, 60f, 1f, 60L); e.flushComposite(); e.strokeEnd()
        assertTrue(at(e.readLayer(e.doc.curLayer), 90, 60)[3] > 200)
    }

    @Test fun unaFormaRellenaSeRepiteConLaSimetria() {
        val e = load(layer("a", null))
        e.symmetry = Symmetry(1)
        assertTrue(e.shapeFill(listOf(P2(20.0, 20.0), P2(60.0, 20.0), P2(60.0, 60.0), P2(20.0, 60.0))))
        e.strokeEnd()
        val px = e.readLayer(e.doc.curLayer)
        assertEquals(255, at(px, 40, 40)[3])
        assertEquals(255, at(px, 160, 40)[3])
        assertEquals(0, at(px, 100, 40)[3])
        assertEquals(1, e.hist.size)
    }

    @Test fun unPuntoQueNoEsUnNumeroNoArruinaElTrazo() {
        val e = load(layer("a", null))
        assertFalse(e.strokeBegin(Float.NaN, 60f, 1f, 0L, "rotulador"))
        assertTrue(e.strokeBegin(30f, 60f, Float.NaN, 0L, "rotulador"))
        e.strokeMove(60f, Float.NaN, 1f, 8L); e.strokeMove(80f, 60f, Float.NaN, 16L); e.strokeMove(150f, 60f, 1f, 24L)
        e.strokeEnd()
        assertTrue(at(e.readLayer(e.doc.curLayer), 120, 60)[3] > 100)
    }

    @Test fun unaPuntaEnormeDe16BitsNoDesbordaLaSuma() {
        val n = 200
        val src = ByteBuffer.allocate(n * n * 2)
        while (src.hasRemaining()) src.put(-1)
        src.flip()
        val g = Abr.Sample("x", n, n, 16, false, src, 0, n * n * 2).alpha(1)
        assertEquals(255, g.px[0].toInt() and 255)
    }
}
