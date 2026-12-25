package com.dopler.tableta.input

import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.dopler.tableta.net.MouseMsg
import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.TouchFrame
import com.dopler.tableta.net.Wire
import kotlin.math.roundToInt

/**
 * Recibe los MotionEvent de Android (en el hilo principal, sin agrupar por
 * cuadro) y los reparte: lápiz → [PenTracker], dedos → [TouchProcessor].
 */
class InputController(
    private val view: View,
    private val area: ActiveArea,
    penConfig: PenConfig,
    touchConfig: TouchConfig,
    private val listener: Listener,
) : PenOutput, TouchOutput {

    interface Listener {
        fun sendPen(samples: List<PenSample>)
        fun sendTouch(frame: TouchFrame)
        fun sendKeys(action: Int, chord: String)
        fun sendMouse(m: MouseMsg)
        /** Toque de [fingers] dedos centrado en ([x], [y]) (píxeles de la vista). */
        fun onTapGesture(fingers: Int, x: Float, y: Float)
        fun onMenuButton()
        fun onPenLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean)
        fun onFingers(fingers: List<FingerView>)
        /** Píxeles de la PC por píxel de la tableta (modo touchpad). */
        fun mouseScale(): Float
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scheduler = object : Scheduler {
        override fun schedule(delayMs: Long, task: Runnable) {
            handler.postDelayed(task, delayMs)
        }

        override fun cancel(task: Runnable) {
            handler.removeCallbacks(task)
        }

        override fun nowNs(): Long = SystemClock.uptimeMillis() * 1_000_000L
    }

    val pen = PenTracker(area, penConfig, this, scheduler)
    val touch = TouchProcessor(area, touchConfig, this)
    var tiltEnabled = true
    var pxPerMm = 10f
        private set

    private class DevCaps(val tilt: Boolean, val orientation: Boolean, val distanceMax: Float)

    private val devCaps = HashMap<Int, DevCaps>()
    private val fingerViews = ArrayList<FingerView>()
    private var tickPosted = false
    private val tickTask = object : Runnable {
        override fun run() {
            tickPosted = false
            touch.tick(scheduler.nowNs())
            publishFingers()
            if (touch.active) postTick()
        }
    }

    fun setGeometry(viewW: Int, viewH: Int, pxPerMm: Float) {
        this.pxPerMm = pxPerMm
        touch.pxPerMm = pxPerMm
        touch.viewWidth = viewW
        touch.viewHeight = viewH
    }

    /** Pide a Android que entregue el lápiz y los dedos apenas llegan. */
    fun requestUnbuffered() {
        if (Build.VERSION.SDK_INT >= 30) view.requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
    }

    // ------------------------------------------------------------------

    fun onTouchEvent(ev: MotionEvent): Boolean {
        view.requestUnbufferedDispatch(ev)
        var action = ev.actionMasked
        var samsungButton = false
        if (action in SPEN_ACTION_DOWN..SPEN_ACTION_CANCEL) {
            // Galaxy Note antiguos: con el botón del S Pen apretado mandan 211..214.
            samsungButton = true
            action -= SPEN_ACTION_DOWN
        }
        val actionIndex = ev.actionIndex
        val canceled = ev.flags and FLAG_CANCELED != 0
        val t = timeNs(ev)
        var fingerSeen = false
        var penSeen = false
        for (i in 0 until ev.pointerCount) {
            when (ev.getToolType(i)) {
                MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> {
                    if (penSeen) continue // un solo lápiz
                    penSeen = true
                    handlePen(ev, i, action, i == actionIndex, samsungButton, canceled, t)
                }
                MotionEvent.TOOL_TYPE_MOUSE -> Unit
                else -> {
                    fingerSeen = true
                    handleFinger(ev, i, action, i == actionIndex, canceled, t)
                }
            }
        }
        if (penSeen) pen.flush()
        if (fingerSeen) {
            if (action == MotionEvent.ACTION_CANCEL) touch.cancelAll(t) else touch.frameDone(t)
            publishFingers()
            if (touch.active) postTick()
        }
        return true
    }

    fun onGenericMotionEvent(ev: MotionEvent): Boolean {
        if (!ev.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return false
        val tool = ev.getToolType(0)
        if (tool != MotionEvent.TOOL_TYPE_STYLUS && tool != MotionEvent.TOOL_TYPE_ERASER) return false
        val eraser = tool == MotionEvent.TOOL_TYPE_ERASER
        val t = timeNs(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                val b = buttons(ev, false)
                for (h in 0 until ev.historySize) penSample(ev, 0, h, false, b, eraser)
                penSample(ev, 0, -1, false, b, eraser)
            }
            MotionEvent.ACTION_HOVER_EXIT -> pen.hoverExit()
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> pen.buttonsChanged(buttons(ev, false), t)
            else -> return false
        }
        pen.flush()
        return true
    }

    /** Suelta todo (menú abierto, ventana sin foco, app en pausa). */
    fun suspend() {
        pen.leaveNow()
        pen.flush()
        touch.releaseAll(scheduler.nowNs())
        publishFingers()
    }

    // ------------------------------------------------------------------

    private fun handlePen(ev: MotionEvent, i: Int, action: Int, isActionPointer: Boolean, samsung: Boolean, canceled: Boolean, t: Long) {
        val eraser = ev.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER
        val b = buttons(ev, samsung)
        when (action) {
            MotionEvent.ACTION_DOWN -> penSample(ev, i, -1, true, b, eraser)
            MotionEvent.ACTION_MOVE -> {
                for (h in 0 until ev.historySize) penSample(ev, i, h, true, b, eraser)
                penSample(ev, i, -1, true, b, eraser)
            }
            MotionEvent.ACTION_POINTER_DOWN -> penSample(ev, i, -1, true, b, eraser)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (action == MotionEvent.ACTION_POINTER_UP && !isActionPointer) {
                    penSample(ev, i, -1, true, b, eraser)
                } else if (canceled) {
                    pen.cancel(t)
                } else {
                    pen.up(ev.getX(i), ev.getY(i), tiltX(ev, i, -1), tiltY(ev, i, -1), b, t)
                }
            }
            MotionEvent.ACTION_CANCEL -> pen.cancel(t)
        }
    }

    private fun handleFinger(ev: MotionEvent, i: Int, action: Int, isActionPointer: Boolean, canceled: Boolean, t: Long) {
        val id = ev.getPointerId(i)
        val x = ev.getX(i)
        val y = ev.getY(i)
        val size = ev.getTouchMajor(i) / pxPerMm
        when (action) {
            MotionEvent.ACTION_DOWN -> touch.down(id, x, y, size, t, isPalm(ev, i))
            MotionEvent.ACTION_POINTER_DOWN ->
                if (isActionPointer) touch.down(id, x, y, size, t, isPalm(ev, i)) else touch.move(id, x, y, size)
            MotionEvent.ACTION_MOVE -> touch.move(id, x, y, size)
            MotionEvent.ACTION_UP -> {
                touch.move(id, x, y, size)
                touch.up(id, t, canceled)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                touch.move(id, x, y, size)
                if (isActionPointer) touch.up(id, t, canceled)
            }
        }
    }

    private fun capsFor(ev: MotionEvent): DevCaps = devCaps.getOrPut(ev.deviceId) {
        val dev = ev.device
        DevCaps(
            tilt = dev?.getMotionRange(MotionEvent.AXIS_TILT) != null,
            orientation = dev?.getMotionRange(MotionEvent.AXIS_ORIENTATION) != null,
            distanceMax = dev?.getMotionRange(MotionEvent.AXIS_DISTANCE)?.max ?: 0f,
        )
    }

    private fun axis(ev: MotionEvent, axis: Int, i: Int, h: Int): Float =
        if (h < 0) ev.getAxisValue(axis, i) else ev.getHistoricalAxisValue(axis, i, h)

    private fun tiltX(ev: MotionEvent, i: Int, h: Int): Int {
        val c = capsFor(ev)
        if (!tiltEnabled || !c.tilt) return 0
        return Tilt.x(axis(ev, MotionEvent.AXIS_TILT, i, h), if (c.orientation) axis(ev, MotionEvent.AXIS_ORIENTATION, i, h) else 0f)
    }

    private fun tiltY(ev: MotionEvent, i: Int, h: Int): Int {
        val c = capsFor(ev)
        if (!tiltEnabled || !c.tilt) return 0
        return Tilt.y(axis(ev, MotionEvent.AXIS_TILT, i, h), if (c.orientation) axis(ev, MotionEvent.AXIS_ORIENTATION, i, h) else 0f)
    }

    private fun penSample(ev: MotionEvent, i: Int, h: Int, contact: Boolean, buttons: Int, eraser: Boolean) {
        val c = capsFor(ev)
        val x: Float
        val y: Float
        val p: Float
        val t: Long
        if (h < 0) {
            x = ev.getX(i)
            y = ev.getY(i)
            p = ev.getPressure(i)
            t = timeNs(ev)
        } else {
            x = ev.getHistoricalX(i, h)
            y = ev.getHistoricalY(i, h)
            p = ev.getHistoricalPressure(i, h)
            t = histTimeNs(ev, h)
        }
        val dist = if (c.distanceMax > 0f) {
            val d = axis(ev, MotionEvent.AXIS_DISTANCE, i, h)
            if (d.isNaN()) Wire.DISTANCE_UNKNOWN else (d / c.distanceMax * 254f).roundToInt().coerceIn(0, 254)
        } else {
            Wire.DISTANCE_UNKNOWN
        }
        pen.sample(contact, x, y, p, tiltX(ev, i, h), tiltY(ev, i, h), dist, buttons, eraser, t)
    }

    private fun buttons(ev: MotionEvent, samsung: Boolean): Int {
        val bs = ev.buttonState
        var b = 0
        // El S Pen reporta BUTTON_STYLUS_PRIMARY; algunos Samsung antiguos, BUTTON_SECONDARY.
        if (samsung || bs and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_SECONDARY) != 0) b = b or PenTracker.BUTTON_PRIMARY
        if (bs and (MotionEvent.BUTTON_STYLUS_SECONDARY or MotionEvent.BUTTON_TERTIARY) != 0) b = b or PenTracker.BUTTON_SECONDARY
        return b
    }

    private fun timeNs(ev: MotionEvent): Long =
        if (Build.VERSION.SDK_INT >= 34) ev.eventTimeNanos else ev.eventTime * 1_000_000L

    private fun histTimeNs(ev: MotionEvent, h: Int): Long =
        if (Build.VERSION.SDK_INT >= 34) ev.getHistoricalEventTimeNanos(h) else ev.getHistoricalEventTime(h) * 1_000_000L

    private fun postTick() {
        if (tickPosted) return
        tickPosted = true
        handler.postDelayed(tickTask, 25)
    }

    private fun publishFingers() {
        touch.snapshot(fingerViews)
        listener.onFingers(ArrayList(fingerViews))
    }

    // ------------------------------------------------------------------
    // Salidas

    override fun penSamples(samples: List<PenSample>) = listener.sendPen(samples)

    override fun penKeys(down: Boolean, chord: String) =
        listener.sendKeys(if (down) Wire.KEYS_DOWN else Wire.KEYS_UP, chord)

    override fun penLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean) {
        touch.penActivity(inRange, scheduler.nowNs())
        listener.onPenLocal(x, y, inRange, contact, pressure, eraser)
    }

    override fun touchFrame(frame: TouchFrame) = listener.sendTouch(frame)
    override fun tapGesture(fingers: Int, x: Float, y: Float) = listener.onTapGesture(fingers, x, y)
    override fun menuButton() = listener.onMenuButton()

    override fun mouseMove(dx: Float, dy: Float) {
        val s = listener.mouseScale()
        listener.sendMouse(MouseMsg(Wire.MOUSE_MOVE, a = dx * s, b = dy * s))
    }

    override fun mouseButton(button: Int, down: Boolean) =
        listener.sendMouse(MouseMsg(Wire.MOUSE_BUTTON, button, if (down) 1 else 0))

    override fun scroll(vertical: Float, horizontal: Float) =
        listener.sendMouse(MouseMsg(Wire.MOUSE_SCROLL, a = vertical, b = horizontal))

    override fun zoom(steps: Int) {
        // Ctrl (o Cmd) + rueda: zoom en casi todos los programas.
        listener.sendKeys(Wire.KEYS_DOWN, "mod")
        listener.sendMouse(MouseMsg(Wire.MOUSE_SCROLL, a = steps.toFloat()))
        listener.sendKeys(Wire.KEYS_UP, "mod")
    }

    companion object {
        const val FLAG_CANCELED = 0x20          // MotionEvent.FLAG_CANCELED (API 33)
        const val TOOL_TYPE_PALM = 5            // MotionEvent.TOOL_TYPE_PALM (API 33)
        const val SPEN_ACTION_DOWN = 211
        const val SPEN_ACTION_CANCEL = 214

        /** TOOL_TYPE_PALM está oculto en el SDK, pero algunos equipos lo mandan. */
        @SuppressLint("WrongConstant")
        fun isPalm(ev: MotionEvent, i: Int): Boolean = ev.getToolType(i) == TOOL_TYPE_PALM
    }
}
