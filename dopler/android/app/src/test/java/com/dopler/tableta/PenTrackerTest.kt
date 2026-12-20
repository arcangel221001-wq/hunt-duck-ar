package com.dopler.tableta

import com.dopler.tableta.input.ActiveArea
import com.dopler.tableta.input.PenConfig
import com.dopler.tableta.input.PenOutput
import com.dopler.tableta.input.PenTracker
import com.dopler.tableta.input.PressureCurve
import com.dopler.tableta.input.Scheduler
import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.AreaMode
import com.dopler.tableta.settings.SideButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeScheduler : Scheduler {
    var now = 1_000_000_000L
    private val tasks = ArrayList<Pair<Long, Runnable>>()

    override fun schedule(delayMs: Long, task: Runnable) {
        tasks += (now + delayMs * 1_000_000) to task
    }

    override fun cancel(task: Runnable) {
        tasks.removeAll { it.second === task }
    }

    override fun nowNs(): Long = now

    fun advance(ms: Long) {
        val until = now + ms * 1_000_000
        while (true) {
            val next = tasks.filter { it.first <= until }.minByOrNull { it.first } ?: break
            tasks.remove(next)
            now = next.first
            next.second.run()
        }
        now = until
    }
}

class PenTrackerTest {
    private val sched = FakeScheduler()
    private val area = ActiveArea().apply { update(1001, 801, AreaMode.FULL, 0f) }
    private val cfg = PenConfig()
    private val batches = ArrayList<List<PenSample>>()
    private val keys = ArrayList<String>()
    private val out = object : PenOutput {
        override fun penSamples(samples: List<PenSample>) {
            batches += samples
        }

        override fun penKeys(down: Boolean, chord: String) {
            keys += (if (down) "↓" else "↑") + chord
        }

        override fun penLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean) {}
    }
    private val pen = PenTracker(area, cfg, out, sched)

    private val all get() = batches.flatten()
    private fun flags() = all.map { it.flags }

    private fun hover(x: Float = 500f, y: Float = 400f, buttons: Int = 0, eraser: Boolean = false) {
        pen.sample(false, x, y, 0f, 0, 0, 10, buttons, eraser, sched.now)
        pen.flush()
    }

    private fun touch(p: Float, x: Float = 500f, y: Float = 400f, buttons: Int = 0) {
        pen.sample(true, x, y, p, 5, -5, 0, buttons, false, sched.now)
        pen.flush()
    }

    private val R = Wire.PEN_IN_RANGE
    private val C = Wire.PEN_CONTACT

    @Test
    fun strokeAndDelayedLeave() {
        hover()
        sched.advance(5)
        touch(0.5f)
        touch(0.6f, 510f)
        pen.up(510f, 400f, 0, 0, 0, sched.now)
        pen.flush()
        assertEquals(listOf(R, R or C, R or C, R), flags())
        sched.advance(200)
        assertEquals("no debe salir antes de tiempo", 4, all.size)
        sched.advance(100)
        assertEquals(listOf(R, R or C, R or C, R, 0), flags())
        // índices consecutivos
        val idx = all.map { it.index }
        assertEquals((idx.first() until idx.first() + idx.size).toList(), idx)
        // coordenadas normalizadas
        assertEquals(32768, all[0].x)
        assertEquals(32768, all[0].y)
    }

    @Test
    fun hoverExitBeforeDownDoesNotLeave() {
        hover()
        pen.hoverExit()
        sched.advance(20)
        touch(0.4f)
        sched.advance(500)
        assertEquals(listOf(R, R or C), flags())
        assertTrue(pen.inRange)
    }

    @Test
    fun hoverExitLeavesAfterDelay() {
        hover()
        pen.hoverExit()
        sched.advance(50)
        assertEquals(1, all.size)
        sched.advance(40)
        assertEquals(listOf(R, 0), flags())
        assertFalse(pen.inRange)
    }

    @Test
    fun hoverAfterUpCancelsLeave() {
        touch(0.5f)
        pen.up(500f, 400f, 0, 0, 0, sched.now)
        pen.flush()
        sched.advance(100)
        hover(505f)
        sched.advance(1000)
        assertEquals(listOf(R or C, R, R), flags())
    }

    @Test
    fun activationThresholdWithHysteresis() {
        cfg.activation = 0.1f
        touch(0.05f)
        touch(0.12f)
        touch(0.07f) // por encima de 0.06: sigue
        touch(0.05f) // por debajo: se levanta
        assertEquals(listOf(R, R or C, R or C, R), flags())
    }

    @Test
    fun pressureCurveAndFloor() {
        touch(0f)
        assertEquals(PressureCurve.MIN_CONTACT, all.last().pressure)
        touch(1f)
        assertEquals(Wire.FULL, all.last().pressure)
        hover()
        assertEquals(0, all.last().pressure)
        cfg.curve = PressureCurve(0f, 0.5f, 1f)
        touch(0.25f)
        assertEquals(32768, all.last().pressure)
    }

    @Test
    fun sideButtonMappings() {
        hover(buttons = PenTracker.BUTTON_PRIMARY)
        assertEquals(R or Wire.PEN_BARREL, all.last().flags)

        cfg.sideButton = SideButton.ERASER
        hover(buttons = PenTracker.BUTTON_PRIMARY)
        assertEquals(R or Wire.PEN_ERASER, all.last().flags)

        cfg.sideButton = SideButton.KEYS
        cfg.sideChord = "espacio"
        hover(buttons = 0)
        hover(buttons = PenTracker.BUTTON_PRIMARY)
        assertEquals(R, all.last().flags)
        hover(buttons = PenTracker.BUTTON_PRIMARY)
        hover(buttons = 0)
        assertEquals(listOf("↓espacio", "↑espacio"), keys)

        // Si el lápiz se va con el botón apretado, el atajo se suelta.
        hover(buttons = PenTracker.BUTTON_PRIMARY)
        pen.leaveNow()
        pen.flush()
        assertEquals(listOf("↓espacio", "↑espacio", "↓espacio", "↑espacio"), keys)
    }

    @Test
    fun buttonPressWhileHoveringIsSentImmediately() {
        hover()
        pen.buttonsChanged(PenTracker.BUTTON_PRIMARY, sched.now)
        pen.flush()
        assertEquals(listOf(R, R or Wire.PEN_BARREL), flags())
        pen.buttonsChanged(PenTracker.BUTTON_PRIMARY, sched.now)
        pen.flush()
        assertEquals(2, all.size)
    }

    @Test
    fun cancelMarksStroke() {
        touch(0.5f)
        pen.cancel(sched.now)
        pen.flush()
        assertEquals(listOf(R or C, Wire.PEN_CANCELED), flags())
        assertFalse(pen.inRange)
    }

    @Test
    fun eraserTipSwitchLeavesAndReenters() {
        hover()
        hover(eraser = true)
        assertEquals(listOf(R, 0, R or Wire.PEN_ERASER), flags())
        pen.leaveNow()
        pen.flush()
        // La salida conserva la punta con la que se entró.
        assertEquals(Wire.PEN_ERASER, all.last().flags)
    }

    @Test
    fun eraserModeFromMenu() {
        hover()
        cfg.eraserMode = true
        pen.refresh()
        assertEquals(R or Wire.PEN_ERASER, all.last().flags)
        touch(0.5f)
        assertEquals(R or C or Wire.PEN_ERASER, all.last().flags)
    }

    @Test
    fun outsideAreaIsClamped() {
        hover(-50f, 2000f)
        assertEquals(0, all.last().x)
        assertEquals(Wire.FULL, all.last().y)
    }

    @Test
    fun bigBatchesAreSplit() {
        repeat(150) { pen.sample(true, it.toFloat(), 1f, 0.5f, 0, 0, 0, 0, false, sched.now) }
        pen.flush()
        assertEquals(listOf(64, 64, 22), batches.map { it.size })
    }
}
