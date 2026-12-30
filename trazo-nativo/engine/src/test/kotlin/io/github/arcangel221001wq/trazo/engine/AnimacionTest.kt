package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/** La animación: cuadros, capas fijas y animadas, historial, papel cebolla, reproducción y video. */
class AnimacionTest {
    private val W = 160
    private val H = 120
    private val toasts = ArrayList<String>()
    private val frameThumbs = LinkedHashMap<Int, Thumb>()
    private val plays = ArrayList<Playing?>()
    private val listener = object : EngineListener {
        override fun onToast(msg: String) { toasts.add(msg) }
        override fun onFrameThumb(t: Thumb) { frameThumbs[t.id] = t }
        override fun onPlaying(p: Playing?) { plays.add(p) }
    }

    /** Un color liso (RGB y alfa, sin premultiplicar) en [r]; el resto, transparente. */
    private fun flat(rgb: Int, r: IRect = IRect(0, 0, W, H), a: Int = 255, w: Int = W, h: Int = H): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        fun c(s: Int) = (((rgb shr s) and 255) * a / 255).toByte()
        for (y in 0 until h) for (x in 0 until w) {
            if (x in r.x0 until r.x1 && y in r.y0 until r.y1) { b.put(c(16)); b.put(c(8)); b.put(c(0)); b.put(a.toByte()) } else b.putInt(0)
        }
        b.flip(); return b
    }

    /** Algo con detalle, para notar un píxel corrido. */
    private fun art(seed: Int, r: IRect = IRect(7, 5, W - 11, H - 9), w: Int = W, h: Int = H): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until h) for (x in 0 until w) {
            if (x !in r.x0 until r.x1 || y !in r.y0 until r.y1 || (x / 9 + y / 7 + seed) % 4 == 0) { b.putInt(0); continue }
            val a = 90 + (x * 5 + y * 3 + seed * 40) % 166
            b.put(((x * 3 + seed * 70) % 256 * a / 255).toByte()); b.put(((y * 4 + seed * 30) % 256 * a / 255).toByte())
            b.put((((x + y) * 2) % 256 * a / 255).toByte()); b.put(a.toByte())
        }
        b.flip(); return b
    }

    private fun layer(name: String, px: ByteBuffer?, opacity: Float = 1f, visible: Boolean = true, blend: Blend = Blend.NORMAL, clip: Boolean = false,
                      mask: ByteBuffer? = null, locked: Boolean = false, source: String? = null, cels: Map<Int, Cel>? = null, video: Boolean = false) =
        LoadedLayer(name, opacity, visible, blend, false, clip, px, mask, true, null, locked, source, cels, video)

    private fun load(vararg l: LoadedLayer, cur: Int = l.size - 1, w: Int = W, h: Int = H, gl: GL = TestGL.gl): Engine {
        val e = Engine(gl, listener)
        e.onion = Onion(on = false)
        e.loadDoc(w, h, l.toList(), cur)
        e.view.s = 1f; e.view.r = 0f; e.view.x = 0f; e.view.y = 0f
        e.flushComposite()
        return e
    }

    private fun bytes(b: ByteBuffer): ByteArray { val d = b.duplicate(); d.rewind(); return ByteArray(d.remaining()).also { d.get(it) } }
    private fun at(b: ByteBuffer, x: Int, y: Int, w: Int = W): List<Int> { val i = (y * w + x) * 4; return List(4) { b.get(i + it).toInt() and 255 } }
    private fun seen(e: Engine): ByteArray { e.flushComposite(); return bytes(e.comp.comp!!.read()) }
    private fun Engine.put(px: ByteBuffer, l: Layer = doc.curLayer) = record(paintLayer("pintar", l, doc.full) { l.tex.write(doc.full, px) })
    private val Engine.at get() = doc.anim!!.at
    private val Engine.count get() = doc.anim!!.frames.size

    /** Lo que tiene [l] en el cuadro del lugar [i], sin mostrarlo. */
    private fun Engine.has(l: Layer, i: Int): ByteArray = cels.use { texAt(l, doc.anim!!.frames[i].id)?.let { bytes(it.read()) } ?: ByteArray(doc.w * doc.h * 4) }
    private fun Engine.look(i: Int): ByteArray = bytes(readFrame(i, doc.w, doc.h))
    private fun far(a: ByteArray, b: ByteArray): Int { assertEquals(a.size, b.size); var d = 0; for (i in a.indices) d = max(d, abs((a[i].toInt() and 255) - (b[i].toInt() and 255))); return d }

    /** Un fondo fijo y una capa animada con [n] cuadros distintos; se ve el último. */
    private fun movie(n: Int, gl: GL = TestGL.gl): Engine {
        val e = load(layer("fondo", flat(0x3366CC, IRect(0, 60, W, H))), layer("tinta", art(0)), gl = gl)
        e.animate(AnimStart.ACTIVE)
        for (i in 1 until n) { e.addFrame(); e.put(art(i)) }
        return e
    }

    // ---------- los cuadros ----------

    @Test fun cadaCuadroTieneLoSuyoYLasCapasFijasSeVenEnTodos() {
        val e = movie(3)
        assertEquals(3, e.count); assertEquals(2, e.at)
        for (i in intArrayOf(0, 2, 1, 0, 1, 2)) {
            e.showFrame(i)
            assertEquals(i, e.at)
            assertArrayEquals("cuadro $i", bytes(art(i)), bytes(e.readLayer(e.doc.layers[1])))
            assertArrayEquals(bytes(flat(0x3366CC, IRect(0, 60, W, H))), bytes(e.readLayer(e.doc.layers[0])))
            // lo que se ve es lo que se exporta
            assertArrayEquals(seen(e), e.look(i))
        }
        // pintar en la capa fija cambia todos los cuadros
        e.selectLayer(0); e.put(flat(0x00FF00))
        for (i in 0..2) { e.showFrame(i); assertEquals(listOf(0, 255, 0, 255), at(e.readLayer(e.doc.layers[0]), 80, 60)) }
        e.release()
    }

    @Test fun pasarDeCuadroNoEsUnPasoNiGuardaOtraVezLoQueNoCambio() {
        val e = movie(3)
        val n = e.hist.size
        var saved = 0
        val boxes = e.boxes
        e.boxes = object : Boxes { override fun put(px: ByteBuffer, w: Int, h: Int): Box { saved++; return boxes.put(px, w, h) } }
        e.showFrame(0); assertEquals("el que se estaba viendo", 1, saved)
        repeat(3) { e.showFrame(1); e.showFrame(2); e.showFrame(0) }
        assertEquals(1, saved)
        assertEquals(n, e.hist.size)
        // un trazo que se deshace deja todo como estaba: tampoco se guarda
        e.put(flat(0xFF0000)); e.undo(); e.showFrame(1)
        assertEquals(1, saved)
        // de una capa se guarda solo la parte donde hay algo
        e.showFrame(0); e.put(flat(0xFF0000, IRect(30, 20, 34, 50))); e.showFrame(1)
        val c = e.doc.layers[1].cels!![e.doc.anim!!.frames[0].id]!!
        assertEquals(4, c.box!!.w); assertEquals(30, c.box!!.h); assertEquals(Place.at(IRect(30, 20, 34, 50)), c.place)
        e.release()
    }

    @Test fun unCuadroNuevoEstaVacioYUnoDuplicadoTieneLoMismo() {
        val e = movie(1)
        e.addFrame()
        assertEquals(1, e.at); assertEquals(2, e.count)
        assertTrue(bytes(e.readLayer(e.doc.layers[1])).all { it.toInt() == 0 })
        e.showFrame(0)
        e.duplicateFrame()
        assertEquals(1, e.at); assertEquals(3, e.count)
        assertArrayEquals(bytes(art(0)), bytes(e.readLayer(e.doc.layers[1])))
        // cambiar la copia no cambia el original
        e.put(flat(0xFF0000, IRect(0, 0, 5, 5)))
        assertArrayEquals(bytes(art(0)), e.has(e.doc.layers[1], 0))
        e.showFrame(0)
        assertArrayEquals(bytes(art(0)), bytes(e.readLayer(e.doc.layers[1])))
        e.release()
    }

    @Test fun eliminarMoverYDuracion() {
        val e = movie(4)
        fun order() = (0 until e.count).map { i -> (0..3).first { e.has(e.doc.layers[1], i).contentEquals(bytes(art(it))) } }
        e.showFrame(1)
        e.moveFrame(3, 0)
        assertEquals(listOf(3, 0, 1, 2), order()); assertEquals("se sigue viendo el mismo", 2, e.at)
        e.moveFrame(2, 3)
        assertEquals(listOf(3, 0, 2, 1), order()); assertEquals(3, e.at)
        e.deleteFrame(3)
        assertEquals(listOf(3, 0, 2), order()); assertEquals(2, e.at)
        assertArrayEquals(bytes(art(2)), bytes(e.readLayer(e.doc.layers[1])))
        e.deleteFrame(0)
        assertEquals(listOf(0, 2), order()); assertEquals(1, e.at)
        e.showFrame(0); e.deleteFrame(0)
        assertEquals(listOf(2), order()); assertEquals(0, e.at)
        toasts.clear(); e.deleteFrame(0)
        assertEquals(1, e.count); assertEquals(1, toasts.size)
        e.holdFrame(0, 3); assertEquals(3, e.doc.anim!!.frames[0].hold)
        val n = e.hist.size
        e.holdFrame(0, 3); e.moveFrame(0, 0); e.moveFrame(0, 5); e.deleteFrame(7); e.holdFrame(9, 2)
        assertEquals("lo que no cambia nada no es un paso", n, e.hist.size)
        e.holdFrame(0, 5000); assertEquals(Anim.MAX_HOLD, e.doc.anim!!.frames[0].hold)
        while (e.hist.canUndo) e.undo()
        assertNull(e.doc.anim); assertFalse(e.doc.layers[1].animated)
        assertArrayEquals(bytes(art(0)), bytes(e.readLayer(e.doc.layers[1])))
        while (e.hist.canRedo) e.redo()
        assertEquals(listOf(2), order())
        e.release()
    }

    @Test fun deshacerMuestraElCuadroDondeSeHizo() {
        val e = movie(3)
        e.showFrame(0)
        e.put(flat(0xFF0000))
        e.showFrame(2)
        e.undo()
        assertEquals("vuelve al cuadro del cambio", 0, e.at)
        assertArrayEquals(bytes(art(0)), bytes(e.readLayer(e.doc.layers[1])))
        e.showFrame(1); e.redo()
        assertEquals(0, e.at)
        assertEquals(listOf(255, 0, 0, 255), at(e.readLayer(e.doc.layers[1]), 3, 3))
        // lo que no es de un cuadro se deshace sin moverse
        e.setProps(e.doc.layers[1].id) { it.opacity = .5f }
        e.selectLayer(0); e.put(flat(0x00FF00))
        e.showFrame(2)
        e.undo(); e.undo()
        assertEquals(2, e.at); assertEquals(1f, e.doc.layers[1].opacity)
        e.release()
    }

    @Test fun deshacerUnCuadroNuevoVuelveAlAnteriorYRehacerloLoMuestra() {
        val e = movie(3)
        e.showFrame(0)
        e.addFrame()
        assertEquals(1, e.at)
        e.showFrame(3)
        e.undo()
        assertEquals(3, e.count); assertEquals(0, e.at)
        e.showFrame(2)
        e.redo()
        assertEquals(4, e.count); assertEquals(1, e.at)
        e.release()
    }

    // ---------- capas ----------

    @Test fun lasCapasNuevasSonAnimadasYSePuedenHacerFijas() {
        val e = movie(3)
        e.showFrame(1)
        val l = e.addLayer()
        assertTrue(l.animated)
        e.put(flat(0xFF00FF, IRect(0, 0, 20, 20)))
        assertTrue(e.has(l, 0).all { it.toInt() == 0 })
        e.setAnimated(l.id, false)
        assertFalse(l.animated)
        for (i in 0..2) { e.showFrame(i); assertEquals(listOf(255, 0, 255, 255), at(e.readLayer(l), 5, 5)) }
        e.setAnimated(l.id, true)
        e.showFrame(0); e.clearLayer()
        assertEquals(0, at(e.readLayer(l), 5, 5)[3])
        e.showFrame(2)
        assertEquals("los otros siguen igual", 255, at(e.readLayer(l), 5, 5)[3])
        // deshacer todo, desde cualquier cuadro
        repeat(3) { e.undo() }
        e.showFrame(0); assertEquals(0, at(e.readLayer(l), 5, 5)[3])
        e.showFrame(1); assertEquals(255, at(e.readLayer(l), 5, 5)[3])
        repeat(3) { e.redo() }
        e.showFrame(0); assertEquals(0, at(e.readLayer(l), 5, 5)[3])
        e.showFrame(1); assertEquals(255, at(e.readLayer(l), 5, 5)[3])
        e.release()
    }

    @Test fun duplicarYBorrarUnaCapaAnimada() {
        val e = movie(3)
        e.showFrame(1)
        e.duplicateLayer()
        val copy = e.doc.curLayer
        for (i in 0..2) assertArrayEquals(bytes(art(i)), e.has(copy, i))
        e.put(flat(0xFF0000))
        assertArrayEquals(bytes(art(1)), e.has(e.doc.layers[1], 1))
        e.selectLayer(1); e.deleteLayer()
        e.showFrame(0)
        e.undo()
        assertEquals(1, e.at)
        for (i in 0..2) assertArrayEquals("cuadro $i", bytes(art(i)), e.has(e.doc.layers[1], i))
        e.release()
    }

    @Test fun unDibujoNuevoPuedeSerYaUnaAnimacion() {
        val e = Engine(TestGL.gl, listener)
        e.newDoc(W, H, name = "Corto", animated = true)
        assertEquals(1, e.count); assertEquals(Anim.FPS, e.doc.anim!!.fps)
        assertTrue(e.doc.curLayer.animated)
        // no es algo que se pueda deshacer: nació así
        assertFalse(e.hist.canUndo)
        e.put(art(0)); e.addFrame()
        assertArrayEquals(bytes(art(0)), e.has(e.doc.curLayer, 0)); assertTrue(e.has(e.doc.curLayer, 1).all { it.toInt() == 0 })
        e.release()
    }

    @Test fun seSabeSiUnDibujoEstaRecienEmpezado() {
        val e = Engine(TestGL.gl, listener)
        e.newDoc(W, H)
        assertTrue(e.blank)
        e.put(flat(0xFF0000, IRect(3, 3, 5, 5))); assertFalse("tiene algo", e.blank)
        e.undo(); assertTrue(e.blank)
        e.addLayer(); assertFalse("dos capas", e.blank)
        e.undo(); e.setProps(e.doc.curLayer.id) { it.locked = true }; assertFalse("bloqueada", e.blank)
        e.release()
    }

    @Test fun pegarEnLaCapaLlevaAlgoDeUnCuadroAOtro() {
        val e = movie(3)
        val ink = e.doc.layers[1]
        e.showFrame(0); e.selectRect(20f, 20f, 60f, 50f, SelMode.REPLACE); assertTrue(e.copySelection()); e.selectNone()
        e.showFrame(2)
        val steps = e.hist.size
        assertTrue(e.pasteInto())
        assertEquals("un solo paso, en la misma capa", steps + 1, e.hist.size); assertEquals(2, e.doc.layers.size)
        val want = bytes(art(2)); val from = bytes(art(0))
        val now = bytes(e.readLayer(ink))
        for (y in 0 until H) for (x in 0 until W) {
            val i = (y * W + x) * 4
            // el orden es rojo, verde, azul y alfa, ya multiplicados: lo pegado va encima
            val a = if (x in 20 until 60 && y in 20 until 50) from[i + 3].toInt() and 255 else 0
            for (c in 0..3) {
                val top = if (a == 0) 0 else from[i + c].toInt() and 255
                val v = top + (want[i + c].toInt() and 255) * (255 - a) / 255f
                assertEquals("($x, $y) $c", v, (now[i + c].toInt() and 255).toFloat(), 1.01f)
            }
        }
        // los otros cuadros no cambian
        assertArrayEquals(bytes(art(0)), e.has(ink, 0)); assertArrayEquals(bytes(art(1)), e.has(ink, 1))
        e.undo(); assertArrayEquals(want, bytes(e.readLayer(ink)))
        // con la transparencia bloqueada, solo sobre lo que ya había
        e.setProps(ink.id) { it.lockAlpha = true }
        e.pasteInto()
        val on = bytes(e.readLayer(ink)); for (i in 3 until on.size step 4) assertEquals(want[i], on[i])
        e.setProps(ink.id) { it.locked = true }
        val n = e.hist.size
        assertFalse(e.pasteInto()); assertEquals(n, e.hist.size); assertTrue("bloqueada" in toasts.last())
        e.release()
    }

    @Test fun pegarEsSoloEnEsteCuadroYUnaImagenVaEnTodos() {
        val e = movie(2)
        e.selectRect(10f, 10f, 40f, 40f, SelMode.REPLACE)
        e.copySelection(); e.paste()
        assertTrue(e.doc.curLayer.animated)
        assertTrue(e.has(e.doc.curLayer, 0).all { it.toInt() == 0 }); assertFalse(e.has(e.doc.curLayer, 1).all { it.toInt() == 0 })
        e.addImageLayer("foto", flat(0x888888))
        assertFalse(e.doc.curLayer.animated)
        e.release()
    }

    // ---------- empezar y terminar ----------

    @Test fun todoComoFondoYUnaCapaParaAnimar() {
        val e = load(layer("a", art(1)), layer("b", art(2)))
        val before = seen(e)
        e.animate(AnimStart.OVER)
        assertEquals(3, e.doc.layers.size); assertTrue(e.doc.curLayer.animated); assertFalse(e.doc.layers[0].animated || e.doc.layers[1].animated)
        e.addFrame()
        assertArrayEquals(before, seen(e))
        e.undo(); e.undo()
        assertNull(e.doc.anim); assertEquals(2, e.doc.layers.size); assertEquals(1, e.doc.cur)
        e.release()
    }

    @Test fun cadaCapaEsUnCuadro() {
        val e = load(layer("papel", flat(0xEEDDAA), locked = true), layer("1", art(1)), layer("2", art(2), opacity = .5f, visible = false),
            layer("3", art(3)), layer("sombra", flat(0x000000, a = 120), clip = true, blend = Blend.MULTIPLY), cur = 2)
        e.setProps(e.doc.layers[1].id) { it.name = "uno" }
        e.animate(AnimStart.LAYERS)
        assertEquals(3, e.count); assertEquals("se ve el de la capa activa", 1, e.at)
        assertEquals(listOf("papel", "Animación"), e.doc.layers.map { it.name })
        assertFalse(e.doc.layers[0].animated); assertTrue(e.doc.layers[1].animated); assertEquals(1, e.doc.cur)
        assertArrayEquals(bytes(art(1)), e.has(e.doc.layers[1], 0))
        // la opacidad entra en los píxeles, y lo recortado también
        val two = e.has(e.doc.layers[1], 1); val src = bytes(art(2))
        for (i in src.indices) assertTrue(abs((two[i].toInt() and 255) - (src[i].toInt() and 255) / 2f) <= 1.01f)
        val both = load(layer("3", art(3)), layer("sombra", flat(0x000000, a = 120), clip = true, blend = Blend.MULTIPLY))
        assertArrayEquals(bytes(both.readComposite(false)), e.has(e.doc.layers[1], 2))
        both.release()
        e.undo()
        assertEquals(listOf("papel", "uno", "2", "3", "sombra"), e.doc.layers.map { it.name }); assertEquals(2, e.doc.cur); assertNull(e.doc.anim)
        assertArrayEquals(bytes(art(2)), bytes(e.readLayer(e.doc.layers[2])))
        e.redo()
        assertEquals(3, e.count); assertArrayEquals(bytes(art(1)), e.has(e.doc.layers[1], 0))
        e.release()
        // sin ninguna capa libre no hay nada que hacer
        toasts.clear()
        val f = load(layer("a", art(1), locked = true))
        f.animate(AnimStart.LAYERS)
        assertNull(f.doc.anim); assertEquals(1, toasts.size); assertFalse(f.hist.canUndo)
        f.release()
    }

    @Test fun quitarLaAnimacionDejaLoQueSeVe() {
        val e = movie(3)
        e.showFrame(1)
        val now = seen(e)
        e.stopAnimating()
        assertNull(e.doc.anim); assertFalse(e.doc.layers.any { it.animated })
        assertArrayEquals(now, seen(e))
        e.addLayer(); assertFalse(e.doc.curLayer.animated); e.undo()
        e.undo()
        assertEquals(3, e.count); assertEquals(1, e.at)
        for (i in 0..2) assertArrayEquals(bytes(art(i)), e.has(e.doc.layers[1], i))
        e.redo()
        assertNull(e.doc.anim); assertArrayEquals(now, seen(e))
        e.release()
    }

    // ---------- el lienzo ----------

    /** Voltear, recortar o estirar el lienzo deja cada cuadro como si se hubiera estado viendo. */
    @Test fun lasOperacionesDelLienzoValenParaTodosLosCuadros() {
        val steps: List<Pair<String, (Engine) -> Unit>> = listOf(
            "voltear" to { e -> e.flipCanvas(true) },
            "voltear de cabeza" to { e -> e.flipCanvas(false) },
            "recortar" to { e -> e.resizeCanvas(100, 70, -22, -13, false) },
            "agrandar" to { e -> e.resizeCanvas(200, 180, 25, 31, false) },
            "recortar y agrandar" to { e -> e.resizeCanvas(90, 80, -30, -20, false); e.resizeCanvas(170, 130, 40, 25, false) },
            "varias" to { e -> e.flipCanvas(true); e.resizeCanvas(110, 90, -20, -10, false); e.flipCanvas(false); e.resizeCanvas(130, 120, 3, 9, false); e.flipCanvas(true) },
        )
        for ((name, f) in steps) {
            val e = movie(3)
            e.showFrame(1)
            val before = (0..2).map { e.look(it) }
            f(e)
            for (i in 0..2) {
                // lo mismo, en un dibujo común que tiene solo ese cuadro
                val one = load(layer("fondo", flat(0x3366CC, IRect(0, 60, W, H))), layer("tinta", art(i)))
                f(one)
                assertArrayEquals("$name, cuadro $i", bytes(one.readLayer(one.doc.layers[1])), e.has(e.doc.layers[1], i))
                e.showFrame(i)
                assertArrayEquals("$name, viendo el cuadro $i", bytes(one.readLayer(one.doc.layers[1])), bytes(e.readLayer(e.doc.layers[1])))
                one.release()
            }
            while (e.hist.undoLabel?.let { "ienzo" in it || "Recortar" in it } == true) e.undo()
            for (i in 0..2) assertArrayEquals("$name, deshecho: $i", before[i], e.look(i))
            e.release()
        }
    }

    @Test fun estirarElLienzoEstiraTodosLosCuadros() {
        for ((nw, nh) in listOf(320 to 240, 113 to 85, 60 to 45, 25 to 19, 200 to 60)) {
            // lo que toca los bordes y lo que no
            for (r in listOf(IRect(0, 0, W, H), IRect(0, 0, 90, H), IRect(31, 22, 120, 90), IRect(64, 0, W, 40))) {
                val e = load(layer("tinta", art(1, r)))
                e.animate(AnimStart.ACTIVE); e.addFrame()
                e.resizeCanvas(nw, nh, 0, 0, true)
                val one = load(layer("tinta", art(1, r)))
                one.resizeCanvas(nw, nh, 0, 0, true)
                val a = bytes(one.readLayer(one.doc.layers[0])); val b = e.has(e.doc.layers[0], 0)
                // achicar mucho promedia por otro camino: puede variar un poco
                val exact = nw * 2 >= W && nh * 2 >= H
                if (exact) assertTrue("$nw × $nh $r: ${far(a, b)}", far(a, b) <= 3)
                else { var sum = 0L; for (i in a.indices) sum += abs((a[i].toInt() and 255) - (b[i].toInt() and 255)); assertTrue("$nw × $nh $r: ${sum.toDouble() / a.size}", sum.toDouble() / a.size < 6) }
                e.undo()
                assertArrayEquals(bytes(art(1, r)), e.has(e.doc.layers[0], 0))
                e.release(); one.release()
            }
        }
    }

    @Test fun recortarDespuesDeVoltearYEstirarSigueEnSuLugar() {
        // un rectángulo conocido: se sabe dónde tiene que quedar
        val e = load(layer("tinta", flat(0xFF0000, IRect(40, 30, 80, 60))))
        e.animate(AnimStart.ACTIVE); e.addFrame()
        e.flipCanvas(true)                          // 80..120
        e.resizeCanvas(W * 2, H * 2, 0, 0, true)    // 160..240, 60..120
        e.resizeCanvas(100, 100, -190, -50, false)  // −30..50, 10..70 → 0..50
        val px = ByteBuffer.wrap(e.has(e.doc.layers[0], 0))
        assertEquals(255, at(px, 1, 40, 100)[3]); assertEquals(255, at(px, 48, 40, 100)[3]); assertEquals(0, at(px, 52, 40, 100)[3])
        assertEquals(0, at(px, 20, 7, 100)[3]); assertEquals(255, at(px, 20, 12, 100)[3]); assertEquals(255, at(px, 20, 67, 100)[3]); assertEquals(0, at(px, 20, 73, 100)[3])
        // lo que se cortó no vuelve al agrandar
        e.resizeCanvas(200, 100, 100, 0, false)
        val wide = ByteBuffer.wrap(e.has(e.doc.layers[0], 0))
        assertEquals(0, at(wide, 95, 40, 200)[3]); assertEquals(255, at(wide, 102, 40, 200)[3])
        e.release()
    }

    // ---------- combinar ----------

    @Test fun combinarCapasAnimadasEsCuadroPorCuadro() {
        fun ink(vararg c: Pair<Int, ByteBuffer>): (Engine, Layer) -> Unit = { e, l -> e.selectLayer(e.doc.layers.indexOf(l)); for ((i, px) in c) { e.showFrame(i); e.put(px) } }
        // (animada la de abajo, animada la de arriba)
        for ((lo, up) in listOf(true to true, true to false, false to true)) for (plain in listOf(true, false)) {
            val e = load(layer("fondo", flat(0x224466)), layer("abajo", if (lo) null else art(9), opacity = if (plain) 1f else .6f),
                layer("arriba", if (up) null else art(8), opacity = if (plain) 1f else .7f, blend = if (plain) Blend.NORMAL else Blend.MULTIPLY,
                    mask = if (plain) null else flat(0xFFFFFF, IRect(20, 0, 130, H))), cur = 1)
            e.animate(AnimStart.OVER); e.deleteLayer()
            repeat(3) { e.addFrame() }
            if (lo) { e.setAnimated(e.doc.layers[1].id, true); ink(0 to art(1), 1 to art(2))(e, e.doc.layers[1]) }
            if (up) { e.setAnimated(e.doc.layers[2].id, true); ink(1 to art(3), 2 to art(4))(e, e.doc.layers[2]) }
            val before = (0..3).map { e.look(it) }
            // con modos de mezcla el resultado puede verse distinto: tiene que ser el mismo que en un dibujo común con esas dos capas
            val pics = (0..3).map { i -> e.doc.layers.map { ByteBuffer.wrap(e.has(it, i)) } }
            fun direct(b: ByteBuffer) = directOf(b.array())
            val after = if (plain) before else pics.map { (_, a, b) ->
                val one = load(layer("fondo", flat(0x224466)), layer("abajo", direct(a), opacity = .6f), layer("arriba", direct(b), opacity = .7f, blend = Blend.MULTIPLY, mask = flat(0xFFFFFF, IRect(20, 0, 130, H))))
                one.mergeDown(); bytes(one.readComposite(true)).also { one.release() }
            }
            e.selectLayer(2); e.showFrame(1)
            val n = e.hist.size
            e.mergeDown()
            assertEquals(n + 1, e.hist.size); assertEquals(2, e.doc.layers.size); assertTrue(e.doc.layers[1].animated)
            for (i in 0..3) assertTrue("$lo $up $plain cuadro $i: ${far(after[i], e.look(i))}", far(after[i], e.look(i)) <= 1)
            e.showFrame(3); e.undo()
            assertEquals(3, e.doc.layers.size); assertEquals(1, e.at)
            for (i in 0..3) assertArrayEquals("deshecho, cuadro $i", before[i], e.look(i))
            e.redo()
            for (i in 0..3) assertTrue(far(after[i], e.look(i)) <= 1)
            e.release()
        }
    }

    @Test fun siElDibujoCambiaMientrasSeCombinaNoSeHace() {
        val e = movie(3)
        e.addLayer()
        val m = e.mergeBegin()!!
        m.step(0)
        e.showFrame(1); e.put(flat(0xFF0000))
        val n = e.hist.size
        assertFalse(m.valid)
        m.step(1); m.step(2); m.finish()
        assertEquals(n, e.hist.size); assertEquals(3, e.doc.layers.size)
        e.release()
    }

    // ---------- papel cebolla ----------

    @Test fun elPapelCebollaSeVePeroNoEsParteDelDibujo() {
        val e = load(layer("fondo", flat(0xFFFFFF)), layer("tinta", null))
        e.animate(AnimStart.ACTIVE)
        e.put(flat(0x000000, IRect(10, 10, 40, 40)))
        e.addFrame(); e.put(flat(0x000000, IRect(60, 10, 90, 40)))
        e.addFrame(); e.put(flat(0x000000, IRect(110, 10, 140, 40)))
        e.showFrame(1)
        e.onion = Onion(true, 1, 1, .5f)
        val px = ByteBuffer.wrap(seen(e))
        val prev = at(px, 20, 20); val next = at(px, 120, 20)
        assertTrue("el de antes, anaranjado: $prev", prev[0] > prev[2] + 40 && prev[0] < 255)
        assertTrue("el de después, azul: $next", next[2] > next[0] + 40)
        assertEquals("el que se dibuja, encima y sin teñir", listOf(0, 0, 0, 255), at(px, 70, 20))
        // no está en lo que se copia, se exporta, se guarda o se toma con el cuentagotas
        assertEquals(0xFFFFFF, e.pickAt(20f, 20f)); assertEquals(0, e.pickAt(70f, 20f))
        assertEquals(listOf(255, 255, 255, 255), at(e.readComposite(true), 20, 20))
        assertArrayEquals(e.look(1), bytes(e.readComposite(true)))
        val small = e.docThumb(W); assertEquals(listOf(255, 255, 255, 255), at(small.px, 20, 20))
        assertEquals(listOf(255, 255, 255, 255), at(e.docThumbRead(W).take()!!, 20, 20))
        // sin teñir, con su color
        e.onion = e.onion.copy(tint = false)
        at(ByteBuffer.wrap(seen(e)), 20, 20).let { assertTrue("$it", abs(it[0] - 127) <= 1 && it[0] == it[2]) }
        // el fondo y el video no se repiten; una capa oculta, tampoco
        e.setProps(e.doc.layers[1].id) { it.visible = false }
        assertEquals(listOf(255, 255, 255, 255), at(ByteBuffer.wrap(seen(e)), 20, 20))
        e.setProps(e.doc.layers[1].id) { it.visible = true }
        e.onion = e.onion.copy(on = false)
        assertArrayEquals(e.look(1), seen(e))
        e.release()
    }

    @Test fun elPapelCebollaSigueALosCuadros() {
        val e = movie(5)
        e.onion = Onion(true, 2, 2, .5f)
        /** Lo que se ve, hecho todo de nuevo. */
        fun fresh(): ByteArray { val o = e.onion; e.onion = o.copy(on = false); e.flushComposite(); e.onion = o; e.invalidate(); return seen(e) }
        for (i in intArrayOf(2, 0, 4, 3)) { e.showFrame(i); assertArrayEquals("cuadro $i", fresh(), seen(e)) }
        // cambia un cuadro de al lado, o cuál es
        e.showFrame(2); e.put(flat(0xFF0000)); e.showFrame(3); val a = seen(e); assertArrayEquals(fresh(), a)
        e.moveFrame(2, 0); val b = seen(e); assertNotEquals(a.toList(), b.toList()); assertArrayEquals(fresh(), b)
        e.undo(); assertArrayEquals(a, seen(e))
        // con una edición a medias y con un trazo también
        assertTrue(e.adjustBegin(AdjKind.INVERT)); e.flushComposite(); assertArrayEquals(fresh(), seen(e)); e.adjustEnd(false)
        assertArrayEquals(a, seen(e))
        e.release()
    }

    // ---------- reproducir ----------

    /** Corre la animación [ms] milisegundos y anota qué cuadro se ve en cada uno de los momentos [every]. */
    private fun run(e: Engine, ms: Int, every: Int): List<Int> {
        var t = 0L
        e.clock = { t }
        val out = TestTarget(64, 48)
        e.play()
        // preparar no cuenta
        var n = 0
        while (plays.lastOrNull()?.ready != 1f && n++ < 200) { e.frame(64, 48, out.fbo); t += 30_000_000L }
        val start = t
        val seen = ArrayList<Int>()
        for (i in 0..ms / every) { t = start - 30_000_000L + i * every * 1_000_000L; e.frame(64, 48, out.fbo); plays.lastOrNull()?.let { seen.add(it.at) } ?: break }
        out.release()
        return seen
    }

    private class TestTarget(val w: Int, val h: Int) {
        private val t = Tex(TestGL.gl, w, h)
        val fbo get() = t.fbo()
        fun read(): ByteBuffer = t.read()
        fun release() = t.release()
    }

    @Test fun cadaCuadroDuraLoSuyo() {
        val e = movie(3)
        e.holdFrame(1, 2); e.setSpeed(10, Loop.REPEAT)
        e.showFrame(0)
        val n = e.hist.size
        assertEquals(listOf(0, 1, 1, 2, 0, 1, 1, 2, 0), run(e, 800, 100).also { e.pause() })
        assertEquals("reproducir no es un paso", n, e.hist.size)
        // desde el que se ve
        plays.clear(); e.showFrame(2)
        assertEquals(listOf(2, 0, 1, 1, 2), run(e, 400, 100)); e.pause()
        assertNull(plays.last())
        plays.clear(); e.setSpeed(10, Loop.BOUNCE); e.showFrame(0)
        assertEquals(listOf(0, 1, 1, 2, 1, 1, 0, 1, 1, 2), run(e, 900, 100)); e.pause()
        plays.clear(); e.setSpeed(10, Loop.ONCE); e.showFrame(1)
        assertEquals("termina en el último y se detiene", listOf(1, 1, 2), run(e, 900, 100))
        assertFalse(e.playing); assertEquals(2, e.at)
        plays.clear()
        assertEquals("desde el último, empieza otra vez", listOf(0, 1, 1, 2), run(e, 900, 100))
        e.release()
    }

    @Test fun seVeLoQueTiene() {
        val e = movie(3)
        e.setSpeed(10, Loop.REPEAT); e.showFrame(0)
        e.view.s = .4f
        var t = 0L
        e.clock = { t }
        val shown = TestTarget(64, 48); val still = TestTarget(64, 48)
        e.play()
        while (plays.lastOrNull()?.ready != 1f) { e.frame(64, 48, shown.fbo); t += 30_000_000L }
        t -= 30_000_000L
        for (i in 0..2) {
            e.frame(64, 48, shown.fbo)
            val a = bytes(shown.read())
            e.pause(); assertEquals(i, e.at)
            e.frame(64, 48, still.fbo)
            val b = bytes(still.read())
            var sum = 0L; for (k in a.indices) sum += abs((a[k].toInt() and 255) - (b[k].toInt() and 255))
            assertTrue("cuadro $i: ${sum.toDouble() / a.size}", sum.toDouble() / a.size < 6)
            // seguir desde ahí
            e.play(); e.frame(64, 48, shown.fbo); t += 100_000_000L
        }
        e.release(); shown.release(); still.release()
    }

    @Test fun cualquierCambioLaDetieneYQuedaElCuadroQueSeVeia() {
        val e = movie(4)
        e.setSpeed(10, Loop.REPEAT); e.showFrame(0)
        run(e, 200, 100)
        assertTrue(e.playing); assertEquals(100L, e.nextIn)
        e.color = 0x00FF00; e.fillLayer()
        assertFalse(e.playing); assertEquals(2, e.at)
        assertEquals(listOf(0, 255, 0, 255), at(e.readLayer(e.doc.layers[1]), 3, 3))
        assertArrayEquals(bytes(art(1)), e.has(e.doc.layers[1], 1))
        // con un solo cuadro no hay nada que ver
        val f = load(layer("a", art(1))); f.animate(); toasts.clear(); f.play()
        assertFalse(f.playing); assertEquals(1, toasts.size)
        e.release(); f.release()
    }

    @Test fun soloSePreparaLoQueCambio() {
        val mem = MemGL(TestGL.gl)
        val e = movie(6, mem)
        e.setSpeed(10, Loop.REPEAT); e.showFrame(0)
        run(e, 100, 100); e.pause()
        var made = 0
        val boxes = e.boxes
        // cuenta los cuadros que hace: cada uno pide lo suyo
        plays.clear()
        e.showFrame(3); e.put(flat(0xFF0000)); e.showFrame(0)
        run(e, 0, 100)
        made = plays.count { it != null && it.ready < 1f }
        assertTrue("no los hace todos de nuevo ($made)", made <= 1)
        e.pause()
        assertSame(boxes, e.boxes)
        // si hace falta memoria para dibujar, se sueltan
        val used = mem.used
        e.trimMemory()
        assertTrue(mem.used < used)
        e.release()
        assertTrue("quedaron ${mem.textures} texturas", mem.textures <= 2)
    }

    @Test fun losCuadrosPreparadosEntranEnLaMemoriaQueHay() {
        val mem = MemGL(TestGL.gl)
        val e = movie(8, mem)
        e.setSpeed(10, Loop.REPEAT); e.showFrame(0); e.trimMemory()
        val each = W * H * 4L
        // con la mitad de la memoria, menos colores; con mucho menos, más chicos
        for ((budget, most) in listOf(each * 20 to each * 8, each * 5 to each * 4, each to each)) {
            e.frameMemory(0L, budget)
            e.trimMemory()
            val before = mem.used
            plays.clear()
            run(e, 0, 100)
            assertTrue(e.playing)
            assertTrue("$budget: ${mem.used - before}", mem.used - before <= most + 8 * W * 4)
            e.pause(); e.trimMemory()
        }
        // la GPU tiene menos de lo que se pensaba
        e.frameMemory(0L, each * 20)
        val used = mem.used
        plays.clear()
        mem.limit = used + each * 7
        run(e, 0, 100)
        assertTrue("${mem.denied}", mem.denied > 0); assertTrue(e.playing)
        e.pause()
        mem.limit = Long.MAX_VALUE
        e.release()
        assertTrue("quedaron ${mem.textures} texturas", mem.textures <= 2)
    }

    @Test fun conMenosColoresSeVeCasiIgual() {
        val e = load(layer("a", art(2)))
        val src = Tex(TestGL.gl, W, H); val dst = Tex(TestGL.gl, W, H, TexFmt.RGB565)
        // un degradado, donde más se notarían los escalones
        val b = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until H) for (x in 0 until W) { b.put((x * 255 / (W - 1)).toByte()); b.put((y * 255 / (H - 1)).toByte()); b.put(((x + y) * 255 / (W + H - 2)).toByte()); b.put(-1) }
        b.flip(); src.write(src.full, b)
        dst.target(); e.g.noBlend(); e.g.dither.use().let { e.g.sampler(it, "u_tex", 0, src); e.g.fullPass(it, dst) }
        val got = dst.read()
        // en promedio, de a bloques, es el mismo color
        for (y in 0 until H - 4 step 4) for (x in 0 until W - 4 step 4) for (c in 0..2) {
            var p = 0; var q = 0
            for (j in 0..3) for (i in 0..3) { p += at(got, x + i, y + j)[c]; q += at(b, x + i, y + j)[c] }
            assertTrue("$x $y $c: ${p / 16f} ${q / 16f}", abs(p - q) / 16f <= 3f)
        }
        src.release(); dst.release(); e.release()
    }

    // ---------- el video ----------

    private fun shots(n: Int, w: Int = 80, h: Int = 60): List<Box> = List(n) { MemBoxes().put(flat(0x100000 * (it + 1) + 0x20, IRect(0, 0, w, h), w = w, h = h), w, h) }

    @Test fun unVideoEnUnDibujoVacio() {
        val e = load(layer("Capa 1", null))
        e.addVideo("Video", shots(10), Place.of(0f, 0f, 160f, 120f, 80, 60), 24)
        assertEquals(10, e.count); assertEquals(24, e.doc.anim!!.fps); assertEquals(0, e.at)
        assertEquals(listOf("Video", "Capa 1"), e.doc.layers.map { it.name })
        val (v, l) = e.doc.layers
        assertTrue(v.video && v.locked && v.animated); assertTrue(l.animated && !l.video); assertSame(l, e.doc.curLayer)
        for (i in 0..9) { e.showFrame(i); assertEquals("cuadro $i", listOf(16 * (i + 1), 0, 32, 255), at(e.readLayer(v), 80, 60)); assertEquals(listOf(16 * (i + 1), 0, 32, 255), at(e.readLayer(v), 0, 0)) }
        // un cuadro nuevo repite el video (si no, quedaría sin nada que calcar)
        e.showFrame(3); e.addFrame()
        assertEquals(listOf(64, 0, 32, 255), at(e.readLayer(v), 80, 60)); assertEquals(11, e.count)
        e.put(art(1))
        // el video no se ve en el papel cebolla, y se puede exportar sin él
        e.onion = Onion(true, 1, 1, .5f); e.showFrame(5)
        assertEquals(listOf(80, 0, 32, 255), at(ByteBuffer.wrap(seen(e)), 2, 2))
        assertEquals(listOf(255, 255, 255, 255), at(e.readFrame(5, W, H, video = false), 80, 60))
        assertEquals(0, at(e.readFrame(5, 80, 60, paper = false, video = false), 40, 30, 80)[3])
        while (e.hist.canUndo) e.undo()
        assertNull(e.doc.anim); assertEquals(1, e.doc.layers.size); assertSame(l, e.doc.curLayer); assertFalse(l.animated)
        e.redo()
        assertEquals(10, e.count); assertSame(l, e.doc.curLayer)
        e.release()
    }

    @Test fun unVideoEnUnDibujoQueYaTieneAlgo() {
        val e = load(layer("fondo", art(1)), layer("sombra", art(2), clip = true), layer("arriba", art(3)), cur = 0)
        val over = Place.of(0f, 0f, 160f, 120f, 80, 60)
        e.addVideo("Video", shots(4), over, 12)
        assertEquals("encima de la activa y de lo que recorta", listOf("fondo", "sombra", "Video", "Capa 5", "arriba"), e.doc.layers.map { it.name })
        assertEquals(listOf(false, false, true, true, false), e.doc.layers.map { it.animated }); assertEquals(3, e.doc.cur)
        e.undo()
        assertEquals(3, e.doc.layers.size); assertEquals(0, e.doc.cur); assertNull(e.doc.anim)
        e.release()
        // en una animación: desde el cuadro que se ve, respetando cuánto dura cada uno
        val a = movie(3)
        a.holdFrame(1, 2); a.showFrame(1); a.setSpeed(8, Loop.REPEAT)
        a.addVideo("Video", shots(6), over, 24)
        assertEquals("los que faltan se agregan al final", 6, a.count); assertEquals(8, a.doc.anim!!.fps); assertEquals(1, a.at)
        assertEquals(listOf("fondo", "Video", "tinta"), a.doc.layers.map { it.name }); assertEquals(2, a.doc.cur)
        val v = a.doc.layers[1]
        assertTrue(a.has(v, 0).all { it.toInt() == 0 })
        // tiempos: el cuadro 1 dura dos, así que el 2 muestra la tercera imagen
        assertEquals(listOf(1, 3, 4, 5, 6), (1..5).map { at(ByteBuffer.wrap(a.has(v, it)), 80, 60)[0] / 16 })
        while (a.hist.canUndo) a.undo()
        while (a.hist.canRedo) a.redo()
        assertEquals(listOf(1, 3, 4, 5, 6), (1..5).map { at(ByteBuffer.wrap(a.has(v, it)), 80, 60)[0] / 16 })
        a.release()
    }

    @Test fun unVideoMasAnchoQueElLienzo() {
        // llenar el lienzo: sobra a los lados
        val e = load(layer("Capa 1", null))
        val box = MemBoxes().put(flat(0x00FF00, IRect(40, 0, 120, 45), w = 160, h = 45), 160, 45)
        e.addVideo("Video", listOf(box), Place(0f, 0f, 160f, 120f, 50f, 0f, 60f, 45f), 12)
        assertEquals(listOf(0, 255, 0, 255), at(e.readLayer(e.doc.layers[0]), 0, 0)); assertEquals(listOf(0, 255, 0, 255), at(e.readLayer(e.doc.layers[0]), 159, 119))
        // entero: con franjas
        val f = load(layer("Capa 1", null))
        f.addVideo("Video", listOf(MemBoxes().put(flat(0x00FF00, IRect(0, 0, 160, 45), w = 160, h = 45), 160, 45)), Place.of(0f, 37.5f, 160f, 45f, 160, 45), 12)
        val px = f.readLayer(f.doc.layers[0])
        assertEquals(0, at(px, 80, 36)[3]); assertEquals(255, at(px, 80, 60)[3]); assertEquals(0, at(px, 80, 83)[3])
        assertEquals("los lados tocan el borde: no se funden", 255, at(px, 0, 60)[3]); assertEquals(255, at(px, 159, 60)[3])
        e.release(); f.release()
    }

    // ---------- miniaturas ----------

    @Test fun lasMiniaturasSeHacenCuandoCambian() {
        val e = movie(4)
        e.showFrame(0)
        val ids = e.doc.anim!!.frames.map { it.id }
        fun wait() { val end = System.nanoTime() + 3_000_000_000L; while (e.thumbsPending && System.nanoTime() < end) { e.thumbs(); Thread.sleep(2) }; assertFalse(e.thumbsPending) }
        e.watchFrames(ids.take(3), emptyMap()); wait()
        assertEquals(ids.take(3).toSet(), frameThumbs.keys)
        assertEquals(160, frameThumbs[ids[0]]!!.w)
        val first = HashMap(frameThumbs)
        assertArrayEquals("con el papel y todas las capas", e.look(1), bytes(first[ids[1]]!!.px))
        // solo la del que cambió
        frameThumbs.clear(); e.put(flat(0xFF0000)); wait()
        assertEquals(setOf(ids[0]), frameThumbs.keys)
        // una capa fija cambia todas las que se ven
        frameThumbs.clear(); e.selectLayer(0); e.put(flat(0x00FF00)); wait()
        assertEquals(ids.take(3).toSet(), frameThumbs.keys)
        // las que la interfaz ya tiene no se repiten
        frameThumbs.clear(); e.watchFrames(ids, ids.take(3).associateWith { e.frameKey(it) }); wait()
        assertEquals(setOf(ids[3]), frameThumbs.keys)
        // pasar de cuadro no cambia ninguna
        frameThumbs.clear(); e.showFrame(2); wait()
        assertTrue(frameThumbs.isEmpty())
        e.release()
    }

    // ---------- abrir y guardar ----------

    @Test fun abrirUnaAnimacionPorPartes() {
        val e = Engine(TestGL.gl, listener)
        e.onion = Onion(on = false)
        e.beginDoc(W, H)
        e.loadFrames(listOf(1, 3, 2), 1, 15, Loop.BOUNCE)
        val boxes = MemBoxes()
        val cel = { i: Int -> Cel(boxes.put(art(i), W, H), Place.at(IRect(0, 0, W, H)), "texto $i") }
        val c = List(3) { cel(it) }
        e.appendLayer(layer("fondo", flat(0x3366CC)))
        e.appendLayer(layer("con todo", null, cels = mapOf(0 to c[0], 1 to c[1], 2 to c[2])))
        e.appendLayer(layer("con el que se ve aparte", art(5), source = "propio", cels = mapOf(0 to c[0], 1 to c[1])))
        e.appendLayer(layer("video", null, cels = emptyMap(), video = true, locked = true))
        e.finishDoc(1)
        val a = e.doc.anim!!
        assertEquals(listOf(1, 3, 2), a.frames.map { it.hold }); assertEquals(1, a.at); assertEquals(15, a.fps); assertEquals(Loop.BOUNCE, a.loop)
        val (fixed, all, own, video) = e.doc.layers
        assertFalse(fixed.animated); assertTrue(video.video)
        for (i in 0..2) assertArrayEquals(bytes(art(i)), e.has(all, i))
        assertEquals("texto 1", all.source); assertEquals("propio", own.source)
        assertArrayEquals(bytes(art(0)), e.has(own, 0)); assertArrayEquals("manda lo que vino aparte", bytes(art(5)), e.has(own, 1)); assertTrue(e.has(own, 2).all { it.toInt() == 0 })
        // lo que se guarda es lo mismo que se abrió, sin volver a leerlo
        val ids = a.frames.map { it.id }
        assertSame(c[1], e.celsOf(all)!![ids[1]]); assertSame(c[2], e.celsOf(all)!![ids[2]])
        assertNull(e.celsOf(fixed)); assertTrue(e.celsOf(video)!!.isEmpty())
        assertEquals("propio", e.celsOf(own)!![ids[1]]!!.source)
        e.showFrame(2); assertEquals("texto 2", all.source); assertNull(own.source)
        assertEquals(e.info().layers.map { it.animated }, listOf(false, true, true, true)); assertSame(e.doc.anim, e.info().anim)
        e.release()
    }

    @Test fun loQueEstaAMediasTambienSeGuarda() {
        val e = movie(2)
        val l = e.doc.layers[1]; val id = e.doc.anim!!.frame.id
        val before = e.celsOf(l)!![id]!!
        assertTrue(e.adjustBegin(AdjKind.HSB))
        assertSame("recién abierto no cambia nada", before, e.celsOf(l)!![id])
        e.adjustSet(AdjParams(.8f, FloatArray(4) { .3f })); e.flushComposite()
        val now = e.celsOf(l)!![id]!!
        assertNotEquals(before.version, now.version)
        assertArrayEquals(bytes(e.look(l).tex.read(now.place.rect)), bytes(now.box!!.read()!!))
        assertSame("no se guarda dos veces lo mismo", now, e.celsOf(l)!![id])
        e.adjustEnd(false)
        assertSame(before, e.celsOf(l)!![id])
        e.release()
    }

    @Test fun unCuadroDanadoSeVeVacioYNoSePierde() {
        val e = Engine(TestGL.gl, listener)
        e.beginDoc(W, H)
        e.loadFrames(listOf(1, 1), 0, 12, Loop.REPEAT)
        val bad = Cel(object : Box { override val w = W; override val h = H; override fun read(): ByteBuffer? = null }, Place.at(IRect(0, 0, W, H)))
        e.appendLayer(layer("a", null, cels = mapOf(1 to bad)))
        e.finishDoc(0)
        toasts.clear()
        e.showFrame(1); e.showFrame(0); e.trimMemory(); e.showFrame(1)
        assertEquals("se avisa una vez", 1, toasts.size)
        e.showFrame(0)
        assertSame(bad, e.celsOf(e.doc.layers[0])!![e.doc.anim!!.frames[1].id])
        e.release()
    }

    // ---------- memoria ----------

    @Test fun sinMemoriaParaPasarDeCuadroNoCambiaNada() {
        val mem = MemGL(TestGL.gl)
        val e = movie(4, mem)
        e.selectLayer(1); e.duplicateLayer()
        e.showFrame(2)
        val look = seen(e)
        e.hist.clear(); e.trimMemory()
        mem.limit = mem.used + W * H * 4L + 1000
        var failed = 0
        for (i in intArrayOf(0, 3, 1)) try { e.showFrame(i) } catch (x: GpuMemoryException) { failed++; e.recover(); assertEquals(2, e.at) }
        mem.limit = Long.MAX_VALUE
        if (failed == 3) assertArrayEquals(look, seen(e))
        assertTrue(failed > 0)
        for (i in 0..3) { e.showFrame(i); for (l in 1..2) assertArrayEquals("cuadro $i", bytes(art(i)), bytes(e.readLayer(e.doc.layers[l]))) }
        e.release()
        assertTrue("quedaron ${mem.textures} texturas", mem.textures <= 2)
    }

    @Test fun losCuadrosAManoTienenUnTope() {
        val mem = MemGL(TestGL.gl)
        val e = movie(12, mem)
        val each = W * H * 4L
        e.frameMemory(each * 3, each * 100)
        for (i in 0..11) e.showFrame(i)
        assertTrue(e.cels.bytes <= each * 3)
        // el papel cebolla usa más de los que entran a la vez
        e.frameMemory(each, each * 100); e.onion = Onion(true, 5, 5)
        e.showFrame(6); e.flushComposite()
        assertTrue(e.cels.bytes <= each)
        assertNotNull(e.docThumb(20))
        e.release()
        assertTrue("quedaron ${mem.textures} texturas", mem.textures <= 2)
    }
}
