package com.dopler.tableta

import com.dopler.tableta.input.ActiveArea
import com.dopler.tableta.input.TouchConfig
import com.dopler.tableta.input.TouchOutput
import com.dopler.tableta.input.TouchProcessor
import com.dopler.tableta.net.TouchFrame
import com.dopler.tableta.settings.AreaMode
import com.dopler.tableta.settings.TouchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchProcessorTest {
    private val area = ActiveArea().apply { update(1001, 801, AreaMode.FULL, 0f) }
    private val cfg = TouchConfig()
    private val ev = ArrayList<String>()
    private val frames = ArrayList<TouchFrame>()
    private var tapAt: Pair<Float, Float>? = null
    private val out = object : TouchOutput {
        override fun touchFrame(frame: TouchFrame) {
            frames += frame
            ev += "frame[" + frame.contacts.joinToString(" ") { "${it.id}${if (it.canceled) "x" else ""}" } + "]"
        }

        override fun tapGesture(fingers: Int, x: Float, y: Float) {
            ev += "tap$fingers"
            tapAt = x to y
        }

        override fun menuButton() {
            ev += "menu"
        }

        override fun mouseMove(dx: Float, dy: Float) {
            ev += "move"
        }

        override fun mouseButton(button: Int, down: Boolean) {
            ev += "btn$button" + if (down) "↓" else "↑"
        }

        override fun scroll(vertical: Float, horizontal: Float) {
            ev += "scroll"
        }

        override fun zoom(steps: Int) {
            ev += "zoom"
        }
    }
    private val tp = TouchProcessor(area, cfg, out).apply {
        pxPerMm = 10f
        viewWidth = 1001
        viewHeight = 801
    }
    private var t = 1_000_000_000L
    private fun ms(v: Long) {
        t += v * 1_000_000
    }

    private fun down(id: Int, x: Float, y: Float, size: Float = 8f) = tp.down(id, x, y, size, t)
    private fun move(id: Int, x: Float, y: Float, size: Float = 8f) {
        tp.move(id, x, y, size)
        tp.frameDone(t)
    }

    private fun up(id: Int, canceled: Boolean = false) = tp.up(id, t, canceled)

    private fun tap(n: Int, holdMs: Long = 80) {
        for (i in 0 until n) down(i, 200f + i * 100f, 300f)
        ms(holdMs)
        for (i in 0 until n) up(i)
    }

    @Test
    fun twoThreeFourFingerTaps() {
        tap(2)
        ms(500)
        tap(3)
        ms(500)
        tap(4, holdMs = 250)
        assertEquals(listOf("tap2", "tap3", "tap4"), ev)
    }

    @Test
    fun fourFingerTapReportsWhereTheFingersWere() {
        // La rueda se abre entre los dedos: el punto medio de los cuatro.
        down(0, 100f, 400f)
        down(1, 200f, 300f)
        down(2, 300f, 300f)
        down(3, 400f, 400f)
        ms(120)
        for (i in 0 until 4) up(i)
        assertEquals(listOf("tap4"), ev)
        assertEquals(250f to 350f, tapAt)
    }

    @Test
    fun slowTapIsIgnored() {
        tap(2, holdMs = 320)
        // Dedos quietos pasado el tiempo de toque: se envían a la PC (navegación).
        assertTrue("tap2" !in ev)
    }

    @Test
    fun singleFingerDoesNothingInNavigation() {
        down(0, 100f, 100f)
        move(0, 300f, 300f)
        ms(50)
        up(0)
        assertEquals(emptyList<String>(), ev)
    }

    @Test
    fun pinchIsForwardedNotTapped() {
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        ms(30)
        move(0, 250f, 400f)
        move(1, 550f, 400f)
        ms(30)
        up(0)
        up(1)
        // Primero se reproducen los puntos de apoyo, luego el movimiento; al
        // quedar un solo dedo se suelta (en navegación nunca va un dedo solo).
        assertEquals(listOf("frame[0 1]", "frame[0 1]", "frame[0 1]", "frame[]"), ev.take(4))
        assertTrue(ev.none { it.startsWith("tap") })
        assertEquals("frame[]", ev.last())
    }

    @Test
    fun palmBlocksGesture() {
        down(0, 300f, 400f, size = 35f) // palma
        down(1, 500f, 400f)
        ms(60)
        up(0)
        up(1)
        assertEquals(emptyList<String>(), ev)
    }

    @Test
    fun palmGrowingAfterDownIsRejected() {
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        move(0, 301f, 400f, size = 30f)
        ms(40)
        up(0)
        up(1)
        assertEquals(emptyList<String>(), ev)
    }

    @Test
    fun penBlocksTouchesAndCooldown() {
        tp.penActivity(true, t)
        tap(2)
        assertEquals(emptyList<String>(), ev)
        tp.penActivity(false, t)
        ms(200)
        tap(2)
        assertEquals("dentro de la espera tras el lápiz", emptyList<String>(), ev)
        ms(500)
        tap(2)
        assertEquals(listOf("tap2"), ev)
    }

    @Test
    fun penArrivingCancelsForwardedFingers() {
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        move(0, 200f, 400f)
        move(1, 600f, 400f)
        ev.clear()
        tp.penActivity(true, t)
        assertEquals(listOf("frame[0x 1x]"), ev)
        ms(10)
        up(0)
        up(1)
        assertEquals(listOf("frame[0x 1x]"), ev)
    }

    @Test
    fun systemCanceledPointerIsPalm() {
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        ms(50)
        up(0, canceled = true)
        up(1)
        assertEquals(emptyList<String>(), ev)
    }

    @Test
    fun lateSecondFingerIsNotAGesture() {
        down(0, 300f, 400f)
        ms(250)
        down(1, 500f, 400f)
        ms(30)
        up(0)
        up(1)
        assertTrue(ev.none { it.startsWith("tap") })
    }

    @Test
    fun forwardingOffKeepsGestures() {
        cfg.forward = false
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        move(0, 100f, 400f)
        up(0)
        up(1)
        assertEquals(emptyList<String>(), ev)
        tap(2)
        assertEquals(listOf("tap2"), ev)
    }

    @Test
    fun touchscreenQuickTapAndHold() {
        cfg.mode = TouchMode.TOUCHSCREEN
        down(0, 300f, 400f)
        ms(60)
        up(0)
        assertEquals(listOf("frame[0]", "frame[]"), ev)
        ev.clear()
        down(0, 300f, 400f)
        ms(100)
        tp.tick(t)
        assertEquals(emptyList<String>(), ev)
        ms(100)
        tp.tick(t)
        assertEquals(listOf("frame[0]", "frame[0]"), ev)
        up(0)
        assertEquals("frame[]", ev.last())
    }

    @Test
    fun touchscreenDragStartsAtDownPoint() {
        cfg.mode = TouchMode.TOUCHSCREEN
        down(0, 300f, 400f)
        move(0, 360f, 400f)
        assertEquals(2, frames.size)
        assertEquals(area.nx(300f), frames[0].contacts[0].x)
        assertEquals(area.nx(360f), frames[1].contacts[0].x)
    }

    @Test
    fun touchscreenTwoFingerTapStillUndoes() {
        cfg.mode = TouchMode.TOUCHSCREEN
        tap(2)
        assertEquals(listOf("tap2"), ev)
    }

    @Test
    fun touchpad() {
        cfg.mode = TouchMode.TOUCHPAD
        down(0, 300f, 400f)
        ms(50)
        up(0)
        assertEquals(listOf("btn1↓", "btn1↑"), ev)
        ev.clear()

        down(0, 300f, 400f)
        move(0, 360f, 400f)
        move(0, 380f, 410f)
        up(0)
        assertEquals(listOf("move", "move"), ev)
        ev.clear()

        down(0, 300f, 400f)
        ms(600)
        tp.tick(t)
        up(0)
        assertEquals(listOf("btn2↓", "btn2↑"), ev)
        ev.clear()

        down(0, 300f, 400f)
        down(1, 400f, 400f)
        for (i in 1..10) {
            tp.move(0, 300f, 400f + i * 20f, 8f)
            tp.move(1, 400f, 400f + i * 20f, 8f)
            tp.frameDone(t)
        }
        up(0)
        up(1)
        assertTrue(ev.isNotEmpty() && ev.all { it == "scroll" })
        ev.clear()

        tap(2)
        assertEquals(listOf("tap2"), ev)
    }

    @Test
    fun menuButtonTap() {
        tp.menuButton = floatArrayOf(0f, 0f, 100f, 100f)
        down(0, 50f, 50f)
        ms(80)
        up(0)
        assertEquals(listOf("menu"), ev)
        ev.clear()
        // Un arrastre que empieza en el botón no lo abre.
        down(0, 50f, 50f)
        move(0, 200f, 50f)
        up(0)
        assertEquals(emptyList<String>(), ev)
    }

    @Test
    fun frameIndicesIncrease() {
        down(0, 300f, 400f)
        down(1, 500f, 400f)
        repeat(5) {
            move(0, 300f - it * 30f, 400f)
            move(1, 500f + it * 30f, 400f)
        }
        up(0)
        up(1)
        val idx = frames.map { it.index }
        assertEquals(idx.sorted(), idx)
        assertEquals(idx.toSet().size, idx.size)
    }
}
