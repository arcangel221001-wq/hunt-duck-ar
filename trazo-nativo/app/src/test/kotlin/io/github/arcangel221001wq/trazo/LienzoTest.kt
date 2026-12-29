package io.github.arcangel221001wq.trazo

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Rect
import io.github.arcangel221001wq.trazo.engine.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * El lienzo con el motor de verdad: lo que llega a la pantalla (lápiz, dedos, palma) entra como eventos de Android y se mira qué
 * quedó pintado, elegido o movido.
 */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class LienzoTest {
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }
    private lateinit var v: CanvasView

    @Before fun open() {
        m.dp = 1f
        m.newDrawing(W, H, 72f, 0xFFFFFF, "Prueba")
        m.waitFor("la pantalla del lienzo") { m.screen == Screen.CANVAS }
        m.rt.setSurface(fakeSurface(), 400, 300)
        m.waitFor("el lienzo") { m.doc?.name == "Prueba" }
        v = CanvasView(RuntimeEnvironment.getApplication(), m)
        // de entrada: el lápiz ya se usó (el dedo mueve la vista)
        m.penSeenNow = true
        m.setBrush("pluma") { it.size = 6f; it.pressureSize = false; it.pressureOpacity = false }
        m.selectTool("pluma")
        m.setColor(0xFF0000)
        m.settle()
    }

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    // ---------- los dedos y el lápiz ----------

    private class P(val id: Int, val tool: Int, var x: Float, var y: Float) { var size = 8f; var p = 1f }
    private val down = ArrayList<P>()
    private var t0 = 0L

    private fun send(action: Int, flags: Int = 0, buttons: Int = 0) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) t0 = now
        val props = Array(down.size) { i -> MotionEvent.PointerProperties().also { it.id = down[i].id; it.toolType = down[i].tool } }
        val coords = Array(down.size) { i ->
            MotionEvent.PointerCoords().also { val q = down[i]; it.x = q.x; it.y = q.y; it.pressure = q.p; it.touchMajor = q.size; it.touchMinor = q.size }
        }
        val pen = down.any { it.tool == MotionEvent.TOOL_TYPE_STYLUS }
        val e = MotionEvent.obtain(t0, now, action, down.size, props, coords, 0, buttons, 1f, 1f, 0, 0,
            if (pen) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, flags)
        v.onTouchEvent(e)
        e.recycle()
        m.settle()
    }

    private fun press(id: Int, at: Pair<Float, Float>, tool: Int = MotionEvent.TOOL_TYPE_FINGER, buttons: Int = 0, size: Float = 8f) {
        down.add(P(id, tool, at.first, at.second).also { it.size = size })
        val i = down.size - 1
        send(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), buttons = buttons)
    }
    /** Cada paso lleva 10 ms, como un lápiz de 100 muestras por segundo. */
    private fun move(vararg to: Pair<Int, Pair<Float, Float>>, ms: Long = 10) {
        m.later(ms)
        for ((id, at) in to) down.first { it.id == id }.let { it.x = at.first; it.y = at.second }
        send(MotionEvent.ACTION_MOVE)
    }
    private fun lift(id: Int, canceled: Boolean = false) {
        val i = down.indexOfFirst { it.id == id }
        send(if (down.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            if (canceled) MotionEvent.FLAG_CANCELED else 0)
        down.removeAt(i)
    }
    private fun line(a: Pair<Float, Float>, b: Pair<Float, Float>, n: Int = 12, f: (Pair<Float, Float>) -> Unit) {
        for (i in 1..n) f(a.first + (b.first - a.first) * i / n to a.second + (b.second - a.second) * i / n)
    }
    private val pen = MotionEvent.TOOL_TYPE_STYLUS
    /** Un trazo de lápiz de [a] a [b] (px del dibujo). */
    private fun stroke(a: Pair<Float, Float>, b: Pair<Float, Float>, tool: Int = pen) {
        press(0, at(a), tool); line(at(a), at(b)) { move(0 to it) }; lift(0)
    }

    // ---------- mirar ----------

    /** Un punto del dibujo, en la pantalla. */
    private fun at(p: Pair<Float, Float>) = m.studio.toScreen(P2(p.first.toDouble(), p.second.toDouble()))
    private fun at(x: Int, y: Int) = at(x.toFloat() to y.toFloat())
    /** Cuántos px de pantalla mide un px del dibujo. */
    private fun zoom() = m.eng!!.screenM.let { hypot(it.a, it.b) }
    /** El color (0xRRGGBB) del píxel de la capa activa, o −1 si es transparente. */
    private fun px(x: Int, y: Int): Int = m.rt.get { e ->
        val b = e.readLayer(e.doc.layers[e.doc.cur]); val i = (y * e.doc.w + x) * 4
        fun c(k: Int) = b.get(i + k).toInt() and 255
        if (c(3) == 0) -1 else (c(0) shl 16) or (c(1) shl 8) or c(2)
    }
    /** El color que se ve (con lo que está a medias), o −1 si ahí no hay nada. */
    private fun seen(x: Int, y: Int): Int = m.rt.get { e ->
        val b = e.readComposite(false); val i = (y * e.doc.w + x) * 4
        fun c(k: Int) = b.get(i + k).toInt() and 255
        if (c(3) == 0) -1 else (c(0) shl 16) or (c(1) shl 8) or c(2)
    }
    private fun blank() = m.rt.get { e -> val b = e.readLayer(e.doc.layers[e.doc.cur]); (0 until b.limit() / 4).all { b.get(it * 4 + 3).toInt() == 0 } }
    private fun undos() = m.rt.get { it.info().undoLabel }

    // ---------- pintar ----------

    @Test fun elLapizPinta() {
        stroke(20f to 60f, 140f to 60f)
        assertEquals(0xFF0000, px(80, 60)); assertEquals(-1, px(80, 20))
        assertEquals("el color queda en los recientes", 0xFF0000, m.recent.first())
        m.undo(); m.settle(); assertTrue(blank())
        m.redo(); m.settle(); assertEquals(0xFF0000, px(80, 60))
        assertFalse(m.penDown)
    }

    @Test fun laGomaDelLapizBorra() {
        stroke(20f to 60f, 140f to 60f)
        m.setBrush("borrador") { it.size = 20f; it.pressureSize = false; it.pressureOpacity = false; it.hardness = 1f; it.opacity = 1f; it.flow = 1f }
        stroke(80f to 40f, 80f to 80f, MotionEvent.TOOL_TYPE_ERASER)
        assertEquals(-1, px(80, 60)); assertEquals(0xFF0000, px(40, 60))
        assertEquals("sigue la herramienta de antes", "paint", m.tool)
    }

    /** El sistema avisa que ese contacto no contaba: como si no hubiera pasado. */
    @Test fun unTrazoCanceladoNoQueda() {
        press(0, at(20, 60), pen); line(at(20, 60), at(140, 60)) { move(0 to it) }
        lift(0, canceled = true)
        assertTrue(blank()); assertNull(undos())
        press(0, at(20, 60), pen); line(at(20, 60), at(140, 60)) { move(0 to it) }
        send(MotionEvent.ACTION_CANCEL); down.clear()
        assertTrue(blank()); assertNull(undos())
        // y se sigue pudiendo pintar
        stroke(20f to 60f, 140f to 60f)
        assertEquals(0xFF0000, px(80, 60))
    }

    @Test fun conElDedoSePintaHastaQueSeUsaElLapiz() {
        m.penSeenNow = false
        stroke(20f to 60f, 140f to 60f, MotionEvent.TOOL_TYPE_FINGER)
        assertEquals(0xFF0000, px(80, 60))
        stroke(20f to 20f, 140f to 20f)
        assertTrue(m.penSeenNow)
        val before = m.viewZoom
        press(0, 100f to 100f); move(0 to (160f to 130f)); lift(0)
        assertEquals("el dedo ya no pinta: mueve la vista", before, m.viewZoom, 0f)
        assertEquals(-1, px(80, 100))
    }

    /** Dos dedos casi a la vez: el trazo que alcanzó a empezar el primero no queda. */
    @Test fun unSegundoDedoNoDejaUnaMancha() {
        m.finger = "draw"
        press(0, 150f to 150f); move(0 to (152f to 150f)); press(1, 250f to 150f)
        move(0 to (140f to 150f), 1 to (262f to 150f)); move(0 to (120f to 150f), 1 to (282f to 150f))
        lift(1); lift(0)
        assertTrue(blank()); assertNull(undos())
        assertTrue("y se hizo zoom", m.viewZoom > 1f)
    }

    // ---------- la palma ----------

    @Test fun laPalmaNoPintaNiMueve() {
        m.finger = "draw"
        press(0, at(80, 60), size = 60f); move(0 to at(100, 70)); lift(0)
        assertTrue(blank())
        // una palma que se va apoyando: empieza chica y crece
        press(0, at(80, 60)); move(0 to at(90, 60)); move(0 to at(100, 60))
        down[0].size = 120f
        move(0 to at(104, 60)); lift(0)
        assertTrue(blank()); assertNull(undos())
        // un dedo que aprieta fuerte crece menos: sigue pintando
        press(0, at(30, 60)); down[0].size = 60f; line(at(30, 60), at(120, 60)) { move(0 to it) }; lift(0)
        assertEquals(0xFF0000, px(80, 60))
        m.palmReject = false
        press(0, at(30, 100), size = 60f); line(at(30, 100), at(120, 100)) { move(0 to it) }; lift(0)
        assertEquals("si no se quiere, no se ignora", 0xFF0000, px(80, 100))
    }

    @Test fun conElLapizApoyadoLosDedosNoCuentan() {
        val z = m.viewZoom
        press(5, 200f to 200f, size = 60f)
        press(0, at(20, 60), pen)
        line(at(20, 60), at(80, 60)) { move(0 to it) }
        press(6, 300f to 200f)
        line(at(80, 60), at(140, 60)) { move(0 to it, 6 to (300f to 230f)) }
        lift(0); lift(6); lift(5)
        assertEquals(0xFF0000, px(30, 60)); assertEquals(0xFF0000, px(130, 60))
        assertEquals(z, m.viewZoom, 0f)
        assertEquals("un solo paso para deshacer", listOf("Pluma G", null), listOf(undos(), run { m.undo(); m.settle(); undos() }))
    }

    // ---------- gestos ----------

    private fun tap(n: Int) {
        for (i in 0 until n) press(i, 100f + 60 * i to 150f)
        m.later(60)
        for (i in n - 1 downTo 0) lift(i)
    }

    @Test fun losToquesDeshacenRehacenYAbrenLaRueda() {
        stroke(20f to 60f, 140f to 60f)
        tap(2); assertTrue("dos dedos: deshacer", blank())
        tap(3); assertFalse("tres dedos: rehacer", blank())
        tap(4); assertNotNull("cuatro dedos: la rueda", m.wheelAt)
        m.wheelAt = null
        m.studio.fourFinger = "full"
        tap(4); assertTrue(m.studio.hideUi)
        tap(4); assertFalse(m.studio.hideUi)
    }

    @Test fun mantenerDosDedosDeshaceSeguido() {
        for (y in listOf(20, 40, 60, 80)) stroke(20f to y.toFloat(), 140f to y.toFloat())
        press(0, 100f to 150f); press(1, 200f to 150f)
        m.later(590); assertEquals("Pluma G", undos()); assertFalse(blank())
        m.later(20 + 3 * 140)
        assertTrue(blank())
        lift(1); lift(0)
        assertNull("al soltar no se deshace otra vez", undos())
    }

    @Test fun pellizcarHaceZoomYGira() {
        val z = m.viewZoom
        press(0, 150f to 150f); press(1, 250f to 150f)
        for (i in 1..10) move(0 to (150f - 5 * i to 150f), 1 to (250f + 5 * i to 150f))
        assertEquals(z * 2, m.viewZoom, z * .01f)
        for (i in 1..10) move(0 to (100f to 150f - 10 * i), 1 to (300f to 150f + 10 * i))
        assertTrue("gira: ${m.viewRot}", abs(m.viewRot) > .3f)
        lift(1); lift(0)
        // el dedo que queda sigue moviendo la vista, sin saltos
        press(0, 150f to 150f); press(1, 250f to 150f); move(0 to (150f to 160f), 1 to (250f to 160f)); lift(1)
        val a = at(0, 0); move(0 to (150f to 180f)); val b = at(0, 0)
        assertEquals(0f, b.first - a.first, .5f); assertEquals(20f, b.second - a.second, .5f)
        lift(0)
    }

    @Test fun pellizcoRapidoMuestraTodo() {
        val z = m.viewZoom
        press(0, 100f to 150f); press(1, 300f to 150f)
        for (i in 1..5) move(0 to (100f - 15 * i to 150f), 1 to (300f + 15 * i to 150f), ms = 60)
        lift(1); lift(0)
        assertTrue(m.viewZoom > z * 1.5f)
        press(0, 100f to 150f); press(1, 300f to 150f)
        for (i in 1..5) move(0 to (100f + 18 * i to 150f), 1 to (300f - 18 * i to 150f), ms = 20)
        lift(1); lift(0)
        assertEquals(z, m.viewZoom, z * .01f)
    }

    @Test fun mantenerElDedoTomaUnColor() {
        m.act { it.fillLayer(0x3366CC) }; m.settle()
        press(0, at(80, 60)); m.later(500)
        assertNotNull("sale la lupa", m.studio.loupe); assertEquals(0x3366CC, m.color)
        move(0 to at(90, 60)); lift(0)
        assertNull(m.studio.loupe)
        assertEquals(0x3366CC, m.color); assertEquals("paint", m.tool)
        assertEquals("queda en los recientes", 0x3366CC, m.recent.first())
        // apagado en Preferencias, no hace nada
        m.studio.holdPick = false; m.setColor(0xFF0000)
        press(0, at(80, 60)); m.later(600); assertNull(m.studio.loupe); lift(0)
        assertEquals(0xFF0000, m.color)
    }

    /** Si el dedo que toma el color resulta ser la palma, el color no cambia. */
    @Test fun unCuentagotasCanceladoDevuelveElColor() {
        m.act { it.fillLayer(0x3366CC) }; m.settle()
        press(0, at(80, 60)); m.later(500); assertEquals(0x3366CC, m.color)
        lift(0, canceled = true)
        assertNull(m.studio.loupe); assertEquals(0xFF0000, m.color)
    }

    @Test fun elBotonDelLapizTomaUnColor() {
        m.act { it.fillLayer(0x3366CC) }; m.settle()
        press(0, at(80, 60), pen, buttons = MotionEvent.BUTTON_STYLUS_PRIMARY)
        assertNotNull(m.studio.loupe)
        lift(0)
        assertEquals(0x3366CC, m.color); assertEquals("paint", m.tool); assertNull(m.studio.loupe)
        m.choosePenButton("none"); m.setColor(0xFF0000)
        press(0, at(20, 60), pen, buttons = MotionEvent.BUTTON_STYLUS_PRIMARY); line(at(20, 60), at(140, 60)) { move(0 to it) }; lift(0)
        assertEquals("sin el botón, pinta", 0xFF0000, px(80, 60))
    }

    // ---------- el botón del lápiz ----------

    private val button = MotionEvent.BUTTON_STYLUS_PRIMARY
    /** Un trazo de lápiz con el botón apretado. */
    private fun held(a: Pair<Float, Float>, b: Pair<Float, Float>, tool: Int = pen) {
        press(0, at(a), tool, buttons = button); line(at(a), at(b)) { move(0 to it) }; lift(0)
    }
    private fun view() = m.rt.get { e -> Triple(e.view.x, e.view.y, e.view.s) }

    /** Borrar, difuminar, mover la vista o nada, mientras se aprieta: la herramienta sigue siendo la misma. */
    @Test fun loQueElBotonHaceMientrasSeAprieta() {
        m.setBrush(m.eraseId) { it.size = 20f; it.pressureSize = false; it.pressureOpacity = false }
        stroke(20f to 60f, 140f to 60f)
        m.choosePenButton("tmp"); held(60f to 60f, 100f to 60f)
        assertEquals("borra", -1, px(80, 60)); assertEquals(0xFF0000, px(30, 60)); assertEquals("paint", m.tool)
        m.undo(); m.settle(); assertEquals("se deshace de una vez", 0xFF0000, px(80, 60))

        m.setBrush(m.smudgeId) { it.size = 20f; it.pressureSize = false; it.pressureOpacity = false }
        assertEquals(-1, px(80, 66)); m.setColor(0x0000FF); m.choosePenButton("smudge"); held(80f to 60f, 80f to 90f)
        val c = px(80, 66); assertTrue("arrastra el rojo que ya estaba, y no el color elegido: ${c.toString(16)}", c != -1 && c shr 16 > 200 && c and 0xFFFF == 0)
        assertEquals("paint", m.tool); m.undo(); m.settle(); assertEquals(-1, px(80, 66))

        val v = view(); val last = undos(); m.choosePenButton("pan"); held(60f to 60f, 100f to 60f)
        assertTrue("mueve la vista", view().first - v.first > 20 * zoom()); assertEquals(v.third, view().third)
        assertEquals("y no dibuja", last, undos())

        m.choosePenButton("none"); m.setColor(0x00FF00); held(20f to 90f, 140f to 90f)
        assertEquals("como sin apretarlo", 0x00FF00, px(80, 90))
        // la goma del otro lado del lápiz borra, y con el botón también se puede mover la vista
        press(0, at(60, 90), MotionEvent.TOOL_TYPE_ERASER, buttons = button); line(at(60, 90), at(100, 90)) { move(0 to it) }; lift(0)
        assertEquals(-1, px(80, 90))
    }

    /** Lo que se hace de una vez, al apretarlo: ese toque no dibuja. */
    @Test fun loQueElBotonHaceDeUnaVez() {
        stroke(20f to 60f, 140f to 60f); stroke(20f to 90f, 140f to 90f)
        fun touch(id: String) { m.toast = null; m.choosePenButton(id); held(20f to 30f, 140f to 30f); assertEquals("$id no dibuja", -1, px(80, 30)); assertFalse(m.penDown) }
        touch("undo"); assertEquals(-1, px(80, 90)); assertEquals("uno por toque", 0xFF0000, px(80, 60))
        touch("redo"); assertEquals(0xFF0000, px(80, 90))
        m.setBg(0x0000FF); touch("swap"); assertEquals(0x0000FF to 0xFF0000, m.color to m.bgColor); assertEquals("Colores intercambiados", m.toast)
        touch("erase"); assertEquals("erase" to "Borrador", m.tool to m.toast)
        touch("erase"); assertEquals("paint" to "Pincel", m.tool to m.toast)
        for ((id, p) in listOf("brushes" to "brushes", "side" to "layers")) {
            touch(id); assertEquals(p, m.studio.pop); touch(id); assertNull(m.studio.pop)
            m.studio.hideUi = true; touch(id); assertEquals("se ve, aunque la interfaz estuviera oculta", false to p, m.studio.hideUi to m.studio.pop); m.studio.pop = null
        }
        val v = view(); m.rt.get { it.view.pan(70f, 30f); it.view.s *= 2 }; assertNotEquals(v, view()); touch("fit"); assertEquals(v, view())
        // el menú radial es de la otra versión: aquí, la rueda, en la punta
        for (id in listOf("color", "radial")) { touch(id); assertEquals(at(20, 30), m.wheelAt); m.wheelAt = null }
    }

    /** Sin tocar la pantalla, el botón también sirve: lo de una vez se hace ahí mismo, y lo que dura espera al toque. */
    @Test fun elBotonSinTocarLaPantalla() {
        stroke(20f to 60f, 140f to 60f)
        for (id in listOf("pick", "tmp", "smudge", "pan", "none")) { m.choosePenButton(id); assertFalse(id, m.penAir(50f, 40f)) }
        m.choosePenButton("color"); assertTrue(m.penAir(50f, 40f)); assertEquals(50f to 40f, m.wheelAt)
        // con la rueda abierta, solo la cierra
        m.choosePenButton("undo"); assertFalse(m.penAir(50f, 40f)); m.choosePenButton("color"); assertTrue(m.penAir(70f, 40f)); assertNull(m.wheelAt)
        m.choosePenButton("undo")
        // con un cuadro abierto, fuera del lienzo, o a mitad de un trazo, nada
        m.dialog = "pen"; assertFalse(m.penAir(50f, 40f)); m.dialog = null
        press(0, at(20, 90), pen); assertFalse(m.penAir(50f, 40f)); lift(0)
        m.screen = Screen.GALLERY; assertFalse(m.penAir(50f, 40f)); m.screen = Screen.CANVAS
        m.busy = "Exportando…"; assertFalse(m.penAir(50f, 40f)); m.busy = null
        m.settle(); assertEquals(0xFF0000, px(80, 60))
        m.undo(); m.settle(); assertTrue(m.penAir(50f, 40f)); m.settle(); assertTrue(blank())
    }

    /** Un apretón hace una sola cosa: si no se toca la pantalla, al soltarlo; si se toca, en ese toque, que no dibuja. */
    @Test fun unApretonHaceUnaSolaCosa() {
        for (y in listOf(30f, 60f, 90f)) stroke(20f to y, 140f to y)
        m.choosePenButton("undo")
        val (x, y) = at(80, 20); var t = SystemClock.uptimeMillis()
        fun air(buttons: Int) { t += 100; m.penKey.air(penEvent(MotionEvent.ACTION_HOVER_MOVE, Tip(x, y, t), buttons), press = { _, click, a, b -> if (click) m.penAir(a, b) }) { true }; m.settle() }
        // los números de Samsung, hasta el lienzo
        fun touch() { for (a in listOf(211, 213, 212)) { t += 20; m.penKey.touch(penEvent(a, Tip(x, y, t), button, down = t)) { v.onTouchEvent(it) }; m.settle() } }
        air(0); air(button); assertEquals("todavía no", 0xFF0000, px(80, 90))
        touch(); assertEquals("lo hace el toque", -1, px(80, 90)); assertEquals("y no dibuja", -1, px(80, 20))
        air(button); air(0); assertEquals("al soltarlo no se repite", 0xFF0000, px(80, 60))
        air(button); air(0); assertEquals("sin tocar", -1, px(80, 60)); assertEquals(0xFF0000, px(80, 30))
        touch(); touch(); assertTrue(blank())
    }

    /** Al licuar, borrar devuelve lo que se toca a como estaba. */
    @Test fun borrarConElBotonAlLicuar() {
        liquify(LiquifyBrush(size = 60f, strength = 1f)); m.choosePenButton("tmp")
        val a0 = area(); stroke(95f to 50f, 125f to 50f); val a1 = area(); assertNotEquals(a0, a1)
        repeat(4) { press(0, at(110, 50), pen, buttons = button); still(400); lift(0) }
        assertEquals(LiquifyMode.PUSH, m.studio.liq.mode); assertTrue("${area()} de $a0 (y $a1)", abs(area() - a0) < abs(a1 - a0) * .1f)
    }

    @Test fun tresDedosFrotandoBorranYBajandoAbrenCopiar() {
        stroke(20f to 60f, 140f to 60f)
        for (i in 0..2) press(i, 100f + 40 * i to 150f)
        for (dx in listOf(40f, -10f, 40f, -10f)) move(*Array(3) { it to (100f + 40 * it + dx to 150f) }, ms = 50)
        for (i in 2 downTo 0) lift(i)
        assertTrue(blank())
        tap(2); assertFalse(blank())
        for (i in 0..2) press(i, 100f + 40 * i to 150f)
        for (dy in listOf(30f, 60f, 90f)) move(*Array(3) { it to (100f + 40 * it to 150f + dy) })
        for (i in 2 downTo 0) lift(i)
        assertEquals("clip", m.studio.pop); assertFalse(blank())
    }

    // ---------- formas ----------

    @Test fun dejarElLapizQuietoHaceUnaForma() {
        press(0, at(20, 60), pen)
        // una línea un poco torcida
        line(at(20, 60), at(140, 62), 20) { move(0 to (it.first to it.second + if (it.first.toInt() % 2 == 0) 1f else -1f)) }
        m.later(600)
        assertTrue(m.shapes.ownsStroke)
        lift(0)
        assertEquals("line", m.shapes.geo?.kind); assertEquals("qs", m.shapes.mode)
        assertNull("todavía no está en la capa", undos())
        m.shapes.commit(); m.settle()
        assertEquals(0xFF0000, px(80, 61)); assertEquals("Forma", undos()); assertNull(m.shapes.geo)
        // apagadas, no
        m.quickShapes = false
        press(0, at(20, 100), pen); line(at(20, 100), at(140, 100)) { move(0 to it) }; m.later(600); lift(0)
        assertNull(m.shapes.geo); assertEquals(0xFF0000, px(80, 100))
    }

    @Test fun lasHerramientasDeFormas() {
        m.shWidth = 4f
        m.selectTool("frect")
        stroke(20f to 20f, 100f to 80f)
        assertNotNull(m.shapes.geo)
        // cambiar de herramienta la aplica
        m.selectTool("paint"); m.settle()
        assertEquals(0xFF0000, px(60, 20)); assertEquals(0xFF0000, px(20, 50)); assertEquals(-1, px(60, 50))
        m.shFill = true
        m.selectTool("fell"); stroke(110f to 20f, 150f to 60f); m.selectTool("paint"); m.settle()
        assertEquals("rellena", 0xFF0000, px(130, 40))
    }

    /** En una capa donde no se puede pintar no queda una forma «en edición» que no se ve. */
    @Test fun unaFormaEnUnaCapaBloqueadaNoQueda() {
        m.act { e -> e.setProps(e.doc.layers[0].id) { it.locked = true } }; m.settle()
        m.selectTool("frect")
        stroke(20f to 20f, 100f to 80f)
        assertNull(m.shapes.geo); assertFalse(m.shapes.ownsStroke)
        assertNotNull("y se dice por qué", m.toast)
        assertTrue(blank())
    }

    @Test fun vertices() {
        m.selectTool("vertices")
        for (p in listOf(20 to 20, 100 to 20, 100 to 80)) { press(0, at(p.first, p.second), pen); lift(0); m.later(500) }
        assertEquals(3, m.shapes.geo?.p?.size)
        // tocar el primero cierra
        press(0, at(20, 20), pen); lift(0)
        assertEquals("poly", m.shapes.geo?.t)
        m.undo(); assertEquals("pl", m.shapes.geo?.t)
        m.selectTool("paint"); m.settle()
        assertEquals(0xFF0000, px(60, 20)); assertEquals(0xFF0000, px(100, 50))
        assertEquals("un paso", null, run { m.undo(); m.settle(); undos() })
    }

    // ---------- relleno ----------

    @Test fun elBoteRellena() {
        m.shWidth = 4f; m.selectTool("frect"); stroke(20f to 20f, 100f to 80f)
        m.setColor(0x00AA00)
        m.selectTool("cubeta")
        press(0, at(60, 50), pen); lift(0)
        assertEquals(0x00AA00, px(60, 50)); assertEquals(-1, px(130, 100))
    }

    // ---------- seleccionar ----------

    private fun hasSel(): Boolean { m.settle(); return m.studio.hasSel }

    @Test fun seleccionarYPintarSoloAdentro() {
        m.selectTool("select"); m.studio.setSelKind("rect")
        stroke(40f to 40f, 100f to 80f)
        assertTrue(hasSel())
        m.selectTool("paint")
        stroke(10f to 60f, 150f to 60f)
        assertEquals(0xFF0000, px(70, 60)); assertEquals(-1, px(20, 60)); assertEquals(-1, px(130, 60))
        m.studio.deselect(); assertFalse(hasSel())
    }

    @Test fun elLazoPorVerticesSigueALaVista() {
        m.selectTool("select"); m.studio.setSelKind("free")
        press(0, at(40, 40), pen); lift(0); press(0, at(100, 40), pen); lift(0)
        assertEquals(2, m.studio.selPts.size); assertFalse(hasSel())
        // se mueve la vista a la mitad: los puntos ya puestos se quedan en su lugar del dibujo
        press(0, 100f to 100f); move(0 to (130f to 90f)); move(0 to (150f to 80f)); lift(0)
        press(0, at(100, 80), pen); lift(0)
        press(0, at(40, 80), pen); lift(0)
        assertEquals(4, m.studio.selPts.size)
        press(0, at(40, 40), pen); lift(0)
        assertTrue("tocar el primero cierra", hasSel()); assertEquals(0, m.studio.selPts.size)
        m.selectTool("paint"); m.studio.fillSel(); m.settle()
        assertEquals(0xFF0000, px(45, 45)); assertEquals(0xFF0000, px(95, 75)); assertEquals(-1, px(30, 60)); assertEquals(-1, px(110, 60))
    }

    @Test fun laSeleccionAutomatica() {
        m.shWidth = 4f; m.shFill = true; m.selectTool("frect"); stroke(20f to 20f, 100f to 80f)
        m.selectTool("select"); m.studio.setSelKind("auto")
        press(0, at(60, 50), pen); lift(0)
        assertTrue(hasSel())
        m.selectTool("paint"); m.setColor(0x0000FF); m.studio.fillSel(); m.settle()
        assertEquals(0x0000FF, px(60, 50)); assertEquals(-1, px(130, 100))
    }

    // ---------- transformar ----------

    @Test fun transformarMueveEscalaYGira() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(20f to 20f, 60f to 50f)
        m.selectTool("transform"); m.settle()
        val q0 = m.studio.xfQuad!!.copyOf()
        press(0, at(40, 35), pen); line(at(40, 35), at(90, 75)) { move(0 to it) }; lift(0)
        val q1 = m.studio.xfQuad!!
        for (i in 0 until 4) { assertEquals(q0[i * 2] + 50, q1[i * 2], .7f); assertEquals(q0[i * 2 + 1] + 40, q1[i * 2 + 1], .7f) }
        m.selectTool("paint"); m.settle()
        assertEquals(-1, px(30, 30)); assertEquals(0xFF0000, px(90, 75))
        assertNull(m.studio.xfQuad)
        m.undo(); m.settle(); assertEquals(0xFF0000, px(30, 30))
        // escalar desde la esquina de abajo a la derecha (uniforme)
        m.selectTool("transform"); m.settle()
        val a = m.studio.xfQuad!!.copyOf()
        press(0, at(a[4] to a[5]), pen); line(at(a[4] to a[5]), at(a[4] + 40 to a[5] + 30)) { move(0 to it) }; lift(0)
        val b = m.studio.xfQuad!!
        assertEquals("la opuesta no se mueve", a[0], b[0], .01f)
        val k = (b[2] - b[0]) / (a[2] - a[0])
        assertEquals("sin deformar", k, (b[7] - b[1]) / (a[7] - a[1]), .001f); assertTrue(k > 1.6f)
        // «Cancelar» la deja como estaba
        m.studio.transformFinish(false); m.selectTool("paint"); m.settle()
        assertEquals(0xFF0000, px(30, 30)); assertEquals(-1, px(90, 75))
    }

    /** Las asas de algo pequeño se separan de él: hay lugar para moverlo desde el medio y cada una se puede tocar. */
    @Test fun loPequenoSePuedeMoverYEscalar() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(70f to 50f, 76f to 54f)
        m.selectTool("transform"); m.settle()
        val s = m.studio
        val q0 = s.xfQuad!!.copyOf()
        fun knobs(q: FloatArray) = TransformGeom.handles(q, m.eng!!.screenM, m.dp, s.turnSide(q)).let { h -> List(9) { h[it * 2] to h[it * 2 + 1] } }
        fun d(a: Pair<Float, Float>, b: Pair<Float, Float>) = hypot(a.first - b.first, a.second - b.second)
        val h = knobs(q0)
        for (i in 0 until 9) for (j in 0 until i) assertTrue("las asas $i y $j están encimadas", d(h[i], h[j]) > 30f)
        val mid = at((q0[0] + q0[4]) / 2 to (q0[1] + q0[5]) / 2)
        // moverlo desde el medio, tomándolo a un lado: el asa del borde está al alcance, pero el medio queda más cerca
        val from = mid.first + 18f to mid.second
        press(0, from, pen); line(from, from.first + 40f to from.second + 20f) { move(0 to it) }; lift(0)
        val z = zoom(); val q1 = s.xfQuad!!.copyOf()
        for (i in 0 until 4) { assertEquals("se mueve sin cambiar de tamaño", q0[i * 2] + 40f / z, q1[i * 2], .1f); assertEquals(q0[i * 2 + 1] + 20f / z, q1[i * 2 + 1], .1f) }
        // agrandarlo desde la esquina de abajo a la derecha: la opuesta se queda quieta
        val c = knobs(q1)[2]
        press(0, c, pen); line(c, c.first + 30f to c.second + 20f) { move(0 to it) }; lift(0)
        val q2 = s.xfQuad!!
        assertEquals(q1[0], q2[0], .1f); assertEquals(q1[1], q2[1], .1f)
        assertTrue("crece", q2[2] - q2[0] > (q1[2] - q1[0]) * 1.5f)
        assertEquals("sin deformar", (q1[2] - q1[0]) / (q1[7] - q1[1]), (q2[2] - q2[0]) / (q2[7] - q2[1]), .05f)
    }

    /** Tomar un asa un poco al lado no hace saltar la esquina hasta el lápiz, y algo delgado no crece de golpe. */
    @Test fun lasAsasNoSaltan() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(30f to 58f, 110f to 62f)
        m.selectTool("transform"); m.settle()
        val s = m.studio; val z = zoom()
        fun drag(i: Int, off: Float, dx: Float, dy: Float): Pair<FloatArray, FloatArray> {
            val q0 = s.xfQuad!!.copyOf()
            val a = TransformGeom.handles(q0, m.eng!!.screenM, m.dp, s.turnSide(q0)).let { it[i * 2] + off to it[i * 2 + 1] + off }
            press(0, a, pen); line(a, a.first + dx to a.second + dy) { move(0 to it) }; lift(0)
            return q0 to s.xfQuad!!.copyOf()
        }
        // la esquina se corre lo mismo que el lápiz, aunque se la tome a 12 px
        s.setXfMode("free")
        val (a0, a1) = drag(2, 12f, 20f, 8f)
        assertEquals(a0[4] + 20f / z, a1[4], .2f); assertEquals(a0[5] + 8f / z, a1[5], .2f)
        s.setQuad(a0); m.settle()
        // el borde de la derecha, igual
        val (b0, b1) = drag(5, 10f, 16f, 0f)
        assertEquals(b0[2] + 16f / z, b1[2], .2f); assertEquals("solo cambia el ancho", b0[5], b1[5], .2f)
        s.setQuad(a0); m.settle()
        // uniforme: bajar 10 px la esquina de una franja delgada la agranda apenas
        s.setXfMode("uniform")
        val (c0, c1) = drag(2, 0f, 0f, 10f)
        val k = (c1[2] - c1[0]) / (c0[2] - c0[0])
        assertTrue("creció $k veces", k > 1f && k < 1.1f)
    }

    /** Una forma recién hecha y muy pequeña también se puede mover: sus nodos no la cubren entera. */
    @Test fun unaFormaPequenaSeMueve() {
        m.shWidth = 2f; m.selectTool("frect"); stroke(70f to 50f, 82f to 60f)
        val g0 = m.shapes.geo!!
        val mid = at(76f to 55f)
        press(0, mid, pen); line(mid, mid.first + 30f to mid.second + 20f) { move(0 to it) }; lift(0)
        val g1 = m.shapes.geo!!; val z = zoom()
        for (i in g0.p.indices) { assertEquals(g0.p[i].x + 30 / z, g1.p[i].x, .1); assertEquals(g0.p[i].y + 20 / z, g1.p[i].y, .1) }
        // y desde un nodo se cambia
        val c = at(g1.p[2].x.toFloat() to g1.p[2].y.toFloat()).let { it.first + 6f to it.second + 6f }
        press(0, c, pen); line(c, c.first + 20f to c.second + 10f) { move(0 to it) }; lift(0)
        assertNotEquals(g1.p[2], m.shapes.geo!!.p[2]); assertEquals("los demás no se mueven todos", g1.p[0].x, m.shapes.geo!!.p[0].x, .01)
    }

    /** Lo que ocupa todo el alto dejaba el asa de girar fuera de la vista: sale por el primer borde donde se pueda tocar, y ahí gira. */
    @Test fun elAsaDeGirarSaleDondeSeVe() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(60f to 3f, 100f to H - 3f)
        m.selectTool("transform"); m.settle()
        val s = m.studio
        val q = s.xfQuad!!.copyOf()
        fun knob(side: Int) = TransformGeom.handles(q, m.eng!!.screenM, m.dp, side).let { it[16] to it[17] }
        assertEquals("sin saber qué tapan las barras, arriba", 0, s.turnSide(q))
        s.areaW = 400f; s.areaH = 300f
        assertTrue(knob(0).second < 0); assertTrue(knob(2).second > 300)
        assertEquals("a la derecha", 1, s.turnSide(q))
        // girar un cuarto de vuelta con ella: mientras tanto no cambia de borde
        val mid = at((q[0] + q[4]) / 2 to (q[1] + q[5]) / 2); val r = knob(1).first - mid.first
        press(0, knob(1), pen)
        for (i in 1..18) { val a = Math.toRadians(i * 5.0); move(0 to (mid.first + r * cos(a).toFloat() to mid.second + r * sin(a).toFloat())); assertEquals(1, s.turnSide(s.xfQuad!!)) }
        lift(0)
        val t = s.xfQuad!!
        assertEquals("el borde de arriba quedó a la derecha", t[0], t[2], .5f); assertEquals(q[2] - q[0], t[3] - t[1], .5f)
        assertEquals("y ahora sí se ve arriba (que mira a la derecha)", 0, s.turnSide(t))
        // si ahí hay una barra, en otro borde; con la interfaz oculta no hay barras
        s.setQuad(q); m.settle()
        s.actionBar = knob(1).let { (x, y) -> Rect(x - 20, y - 20, x + 20, y + 20) }
        assertEquals("a la izquierda", 3, s.turnSide(q))
        s.hideUi = true; assertEquals(1, s.turnSide(q)); s.hideUi = false
        // y si no se ve en ninguno, arriba
        s.modeBar = knob(3).let { (x, y) -> Rect(x - 20, y - 20, x + 20, y + 20) }
        assertEquals(0, s.turnSide(q))
    }

    /** Distorsionar hasta cruzar las esquinas no se puede dibujar: se queda en la última forma buena. */
    @Test fun distorsionarNoSeCruza() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(40f to 40f, 100f to 90f)
        m.studio.setXfMode("distort")
        m.selectTool("transform"); m.settle()
        val q = m.studio.xfQuad!!.copyOf()
        press(0, at(q[0] to q[1]), pen); line(at(q[0] to q[1]), at(150f to 115f), 30) { move(0 to it) }; lift(0)
        assertTrue(Homography.convex(m.studio.xfQuad!!))
        m.selectTool("paint"); m.settle()
        assertNull("sin errores", m.toast)
    }

    @Test fun transformarUnaCapaVaciaVuelveAPintar() {
        m.selectTool("transform"); m.settle()
        assertEquals("paint", m.tool); assertNull(m.studio.xfQuad); assertNotNull(m.toast)
    }

    /** Otra operación en medio de una transformación la aplica y la herramienta vuelve a pintar (no queda un cuadro que no hace nada). */
    @Test fun otraOperacionCierraLaTransformacion() {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(20f to 20f, 60f to 50f)
        m.selectTool("transform"); m.settle(); assertNotNull(m.studio.xfQuad)
        m.act { it.flipCanvas(true) }; m.settle()
        assertEquals("paint", m.tool); assertNull(m.studio.xfQuad)
        assertEquals(0xFF0000, px(W - 40, 35)); assertEquals(-1, px(40, 35))
    }

    // ---------- licuar ----------

    /** Un rectángulo rojo de (20, 20) a (100, 80), y la herramienta de licuar lista. */
    private fun liquify(b: LiquifyBrush) {
        m.shWidth = 2f; m.shFill = true; m.selectTool("frect"); stroke(20f to 20f, 100f to 80f)
        m.studio.setLiquify(b)
        m.selectTool("liquify"); m.settle()
        assertEquals("liquify", m.tool); assertTrue(m.studio.liqReady)
    }
    /** Cuántos píxeles pintados se ven. */
    private fun area(): Int = m.rt.get { e -> val b = e.readComposite(false); (0 until b.limit() / 4).count { b.get(it * 4 + 3).toInt() and 255 > 127 } }

    /** Pasan [ms] con el lápiz quieto, cuadro por cuadro. */
    private fun still(ms: Int) = repeat(ms / 16) { m.later(16) }

    @Test fun licuarEmpujaConElLapizYSeAplica() {
        liquify(LiquifyBrush(size = 60f, strength = 1f))
        stroke(95f to 50f, 125f to 50f)
        assertEquals("se ve empujado", 0xFF0000, seen(115, 50)); assertEquals("en la capa, todavía no", -1, px(115, 50))
        assertTrue(m.doc!!.canUndo)
        m.selectTool("paint"); m.settle()
        assertFalse(m.studio.liqReady)
        assertEquals(0xFF0000, px(115, 50)); assertEquals(-1, px(115, 75)); assertEquals("Licuar", undos())
        m.undo(); m.settle(); assertEquals(-1, px(115, 50)); assertEquals(0xFF0000, px(95, 50))
        // la próxima vez el pincel es el mismo, pero no se empieza licuando
        assertEquals(60f, m.prefF("liqS", 0f), 0f); assertEquals("push", m.pref("liqM", "")); assertEquals("paint", Tools.atStart("liquify"))
    }

    /** Menos al empujar, el efecto sigue con el lápiz quieto, y termina al levantarlo. */
    @Test fun licuarSigueConElLapizQuieto() {
        liquify(LiquifyBrush(LiquifyMode.BLOAT, 70f, 1f))
        val a0 = area()
        // cerca del borde de la derecha, que se va hacia afuera
        press(0, at(85, 50), pen)
        still(300); val a1 = area()
        still(300); val a2 = area()
        lift(0); val a3 = area()
        still(300)
        assertTrue("$a0 $a1 $a2", a1 > a0 + 20 && a2 > a1 + 20)
        assertEquals("al levantarlo termina", a3, area())
        // empujar, no
        m.studio.setLiquify(m.studio.liq.copy(mode = LiquifyMode.PUSH))
        press(0, at(40, 20), pen); still(300); lift(0)
        assertEquals(a3, area())
        // y si lo que se apoyó era la palma, como si nada
        m.studio.setLiquify(m.studio.liq.copy(mode = LiquifyMode.PINCH))
        press(0, at(85, 50), pen); still(300); assertTrue(area() < a3)
        send(MotionEvent.ACTION_CANCEL); down.clear(); still(200)
        assertEquals(a3, area())
    }

    @Test fun licuandoLosDosDedosDeshacenUnTrazoYLaGomaRestaura() {
        liquify(LiquifyBrush(size = 60f, strength = 1f))
        val a0 = area()
        stroke(95f to 50f, 125f to 50f); val a1 = area()
        stroke(60f to 75f, 60f to 100f); val a2 = area()
        assertTrue(a1 != a0 && a2 != a1)
        fun tap(n: Int) { for (i in 0 until n) press(i, 150f + 60 * i to 150f); for (i in n - 1 downTo 0) lift(i) }
        tap(2); assertEquals("se deshace el último trazo", a1, area()); assertEquals("liquify", m.tool)
        tap(2); assertEquals(a0, area()); assertFalse(m.doc!!.canUndo)
        tap(2); assertEquals("nada más que deshacer aquí", a0, area())
        tap(3); assertEquals(a1, area())
        // la goma, sin cambiar de modo, devuelve la forma
        repeat(4) { press(0, at(110, 50), MotionEvent.TOOL_TYPE_ERASER); still(400); lift(0) }
        assertEquals(LiquifyMode.PUSH, m.studio.liq.mode)
        assertTrue("${area()} de $a0 (y $a1)", abs(area() - a0) < abs(a1 - a0) * .1f)
        // «Restablecer», y también se deshace
        val a3 = area()
        m.studio.liquifyReset(); m.settle(); assertEquals(a0, area())
        m.undo(); m.settle(); assertEquals(a3, area())
        // la ✕ sale sin aplicar
        m.studio.liquifyFinish(false); m.selectTool("paint"); m.settle()
        assertEquals(a0, area()); assertEquals("Forma", undos())
    }

    @Test fun licuarSeCierraBien() {
        // una capa vacía no se puede licuar
        m.selectTool("liquify"); m.settle()
        assertEquals("paint", m.tool); assertFalse(m.studio.liqReady); assertNotNull(m.toast)
        // otra operación en medio la aplica, y se vuelve a pintar
        liquify(LiquifyBrush(size = 60f, strength = 1f))
        stroke(95f to 50f, 125f to 50f)
        m.act { it.flipCanvas(true) }; m.settle()
        assertEquals("paint", m.tool); assertFalse(m.studio.liqReady)
        assertEquals(0xFF0000, px(W - 1 - 115, 50))
        // el cuentagotas también, y al terminar se vuelve a pintar
        m.selectTool("liquify"); m.settle(); assertTrue(m.studio.liqReady)
        m.selectTool("gotero"); m.settle(); assertFalse(m.studio.liqReady)
        press(0, at(120, 50), pen); lift(0); m.settle()
        assertEquals("paint", m.tool)
        // sin memoria para empezar, avisa y no queda a medias
        m.selectTool("liquify"); m.selectTool("transform"); m.settle()
        assertEquals("transform", m.tool); assertNotNull(m.studio.xfQuad); assertFalse(m.studio.liqReady)
    }

    // ---------- ajustes ----------

    @Test fun unAjusteSeMueveConElLapizYSeAplica() {
        m.act { it.fillLayer(0x808080) }; m.settle()
        m.studio.adjustStart(AdjKind.OPACITY); m.settle()
        assertEquals("adjust", m.tool); assertEquals(1f, m.studio.adjAmount, 0f)
        press(0, 300f to 150f, pen); line(300f to 150f, 180f to 150f) { move(0 to it) }; lift(0)
        assertEquals(.5f, m.studio.adjAmount, .02f)
        m.selectTool("paint"); m.settle()
        assertEquals(.5f, m.rt.get { e -> (e.readLayer(e.doc.layers[0]).get(3).toInt() and 255) / 255f }, .03f)
        m.undo(); m.settle(); assertEquals(0x808080, px(10, 10))
    }

    /** El cuentagotas en medio de un ajuste lo aplica, y al terminar se vuelve a pintar (antes quedaba una barra que no hacía nada). */
    @Test fun elCuentagotasEnMedioDeUnAjuste() {
        m.act { it.fillLayer(0x808080) }; m.settle()
        m.studio.adjustStart(AdjKind.INVERT); m.settle()
        m.selectTool("gotero"); m.settle()
        press(0, at(80, 60), pen); lift(0); m.settle()
        assertEquals("paint", m.tool); assertNull(m.studio.adjKind)
        assertEquals(0x7F7F7F, m.color)
    }

    // ---------- arrastrar el color ----------

    @Test fun soltarElColorRellena() {
        m.shWidth = 4f; m.selectTool("frect"); stroke(20f to 20f, 100f to 80f)
        m.selectTool("paint"); m.setColor(0x00AA00)
        val (x, y) = at(60, 50)
        m.studio.dropAt(x, y, false); m.studio.dropThresholdTo(12f); m.settle()
        assertEquals("se ve", 0x00AA00, seen(60, 50)); assertEquals("pero no está en la capa", -1, px(60, 50))
        m.studio.dropCancel(); m.settle()
        assertEquals("se arrepintió", -1, seen(60, 50))
        m.studio.dropAt(x, y, true); m.settle()
        assertEquals(0x00AA00, px(60, 50)); assertEquals(-1, px(130, 100))
        assertEquals("la próxima vez se rellena igual", 12f, m.prefF("dropT", 0f), 0f)
    }

    // ---------- la vista ----------

    @Test fun laRuedaDelRatonHaceZoomDondeEsta() {
        val before = m.studio.toDoc(120f, 90f)
        val pp = arrayOf(MotionEvent.PointerProperties().also { it.id = 0; it.toolType = MotionEvent.TOOL_TYPE_MOUSE })
        val pc = arrayOf(MotionEvent.PointerCoords().also { it.x = 120f; it.y = 90f; it.setAxisValue(MotionEvent.AXIS_VSCROLL, 1f) })
        val now = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, pp, pc, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0)
        val z = m.viewZoom
        v.onGenericMotionEvent(e); e.recycle(); m.settle()
        assertEquals(z * 1.15f, m.viewZoom, .001f)
        val after = m.studio.toDoc(120f, 90f)
        assertEquals(0.0, hypot(after.x - before.x, after.y - before.y), .05)
    }

    private companion object { const val W = 160; const val H = 120 }
}
