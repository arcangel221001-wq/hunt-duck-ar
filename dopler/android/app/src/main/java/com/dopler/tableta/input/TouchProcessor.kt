package com.dopler.tableta.input

import com.dopler.tableta.net.TouchContact
import com.dopler.tableta.net.TouchFrame
import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.TouchMode
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt

class TouchConfig(
    var mode: TouchMode = TouchMode.NAVIGATION,
    /** Interruptor del menú: enviar los dedos a la PC. Los gestos siguen funcionando. */
    var forward: Boolean = true,
    var gestures: Boolean = true,
    /** Ignorar los dedos mientras el lápiz está cerca y un rato después. */
    var penBlocks: Boolean = true,
    var penCooldownMs: Long = 400,
    /** Contactos más grandes que esto se toman como palma. */
    var maxFingerMm: Float = 20f,
    /** Ignorar toques que empiezan pegados al borde (mano que sostiene la tableta). */
    var edgeMarginMm: Float = 0f,
    var slopMm: Float = 3f,
    /** Duración máxima de un toque de 2 o 3 dedos (al de 4 se le da un poco más). */
    var tapMaxMs: Long = 300,
    /** Todos los dedos de un gesto deben apoyarse dentro de este tiempo. */
    var tapSpreadMs: Long = 200,
    /** Pantalla táctil: tiempo que se retiene un dedo quieto antes de enviarlo. */
    var holdMs: Long = 150,
    var longPressMs: Long = 550,
    /** Touchpad: milímetros de desplazamiento por muesca de rueda. */
    var scrollMmPerNotch: Float = 6f,
)

interface TouchOutput {
    fun touchFrame(frame: TouchFrame)
    /** Toque de [fingers] dedos; ([x], [y]) es el punto medio de los dedos (en píxeles de la vista). */
    fun tapGesture(fingers: Int, x: Float, y: Float)
    fun menuButton()
    fun mouseMove(dx: Float, dy: Float)
    fun mouseButton(button: Int, down: Boolean)
    fun scroll(vertical: Float, horizontal: Float)
    fun zoom(steps: Int)
}

/** Lo que se dibuja en la tableta para cada dedo. */
class FingerView(val x: Float, val y: Float, val state: Int, val sizePx: Float) {
    companion object {
        const val PENDING = 0
        const val SENT = 1
        const val REJECTED = 2
    }
}

/**
 * Decide qué hacer con cada dedo: rechazar palmas, reconocer toques de 2, 3 y
 * 4 dedos y, según el modo, enviar los dedos a la PC o mover el mouse.
 *
 * Un gesto de toques solo cuenta si: todos los dedos eran válidos (ni palma,
 * ni lápiz cerca, ni contacto cancelado por el sistema), se apoyaron casi a la
 * vez, no se movieron y todo duró poco. Si algo falla, no pasa nada: nunca se
 * deshace por accidente.
 */
class TouchProcessor(
    private val area: ActiveArea,
    private val config: TouchConfig,
    private val out: TouchOutput,
) {
    private class Finger(val id: Int, val downNs: Long, val downX: Float, val downY: Float) {
        var x = downX
        var y = downY
        var prevX = downX
        var prevY = downY
        var sizeMm = 0f
        var sizePx = 0f
        var rejected = false
        var moved = false
        var slot = -1
    }

    private class Seq(val startNs: Long) {
        var maxGood = 0
        /** Suma de dónde se apoyaron los dedos válidos (para el centro del gesto). */
        var sumX = 0f
        var sumY = 0f
        var downs = 0
        var palmSeen = false
        var late = false
        var anyMoved = false
        var forwarding = false
        var everForwarded = false
        var button = false
        var consumed = false
        var tp = TP_NONE
        var refDist = 0f
        var refCx = 0f
        var refCy = 0f
        var scrollAccV = 0f
        var scrollAccH = 0f
    }

    var pxPerMm = 10f
    var viewWidth = 0
    var viewHeight = 0
    /** Botón de menú en pantalla (píxeles), o null. */
    var menuButton: FloatArray? = null

    private val fingers = LinkedHashMap<Int, Finger>()
    private var seq: Seq? = null
    private val slots = BooleanArray(Wire.MAX_TOUCHES)
    private val canceled = ArrayList<TouchContact>(4)
    private var frameIndex = 1
    private var penInRange = false
    private var lastPenNs = Long.MIN_VALUE / 2
    private var dirty = false

    val active: Boolean get() = fingers.isNotEmpty()

    // ------------------------------------------------------------------
    // Entradas (desde el hilo principal)

    fun down(id: Int, x: Float, y: Float, sizeMm: Float, timeNs: Long, palmTool: Boolean = false) {
        if (fingers.isEmpty()) seq = Seq(timeNs)
        val s = seq ?: return
        fingers[id]?.let { removeFinger(it, timeNs) }
        val f = Finger(id, timeNs, x, y)
        f.sizeMm = sizeMm
        f.sizePx = sizeMm * pxPerMm
        fingers[id] = f
        when {
            palmTool -> reject(f)
            config.penBlocks && penBlocking(timeNs) -> reject(f)
            sizeMm > config.maxFingerMm -> reject(f)
            inEdge(x, y) -> reject(f)
            else -> {
                val good = goodCount()
                if (good == 1 && fingers.size == 1 && onButton(x, y)) {
                    s.button = true
                } else {
                    s.button = false
                }
                if (good > s.maxGood) s.maxGood = good
                s.sumX += x
                s.sumY += y
                s.downs++
                if (good >= 2 && timeNs - s.startNs > config.tapSpreadMs * MS) s.late = true
                if (s.forwarding) {
                    assignSlot(f)
                    dirty = true
                }
            }
        }
        evaluate(timeNs)
        emitIfDirty(timeNs)
    }

    /** Actualiza un dedo; llamar a [frameDone] tras procesar todos los del evento. */
    fun move(id: Int, x: Float, y: Float, sizeMm: Float) {
        val f = fingers[id] ?: return
        f.x = x
        f.y = y
        f.sizeMm = sizeMm
        f.sizePx = sizeMm * pxPerMm
        if (!f.rejected && sizeMm > config.maxFingerMm) reject(f)
        if (!f.moved && hypot(x - f.downX, y - f.downY) > config.slopMm * pxPerMm) {
            f.moved = true
            if (!f.rejected) {
                seq?.anyMoved = true
                seq?.button = false
            }
        }
        if (f.slot >= 0) dirty = true
    }

    fun frameDone(timeNs: Long) {
        val s = seq
        if (s != null && config.mode == TouchMode.TOUCHPAD) touchpad(s, timeNs)
        evaluate(timeNs)
        emitIfDirty(timeNs)
        for (f in fingers.values) {
            f.prevX = f.x
            f.prevY = f.y
        }
    }

    fun up(id: Int, timeNs: Long, systemCanceled: Boolean = false) {
        val f = fingers[id] ?: return
        if (systemCanceled) reject(f) else maybeQuickTap(f, timeNs)
        removeFinger(f, timeNs)
        if (fingers.isEmpty()) {
            emitIfDirty(timeNs)
            endSequence(timeNs)
        } else {
            evaluate(timeNs)
            emitIfDirty(timeNs)
        }
    }

    /** ACTION_CANCEL: todo lo que estaba tocando se anula. */
    fun cancelAll(timeNs: Long) {
        for (f in fingers.values.toList()) {
            reject(f)
        }
        fingers.clear()
        emitIfDirty(timeNs)
        seq = null
    }

    /** Llamar con cada evento del lápiz. */
    fun penActivity(inRange: Boolean, timeNs: Long) {
        penInRange = inRange
        lastPenNs = timeNs
        if (!config.penBlocks || !inRange || fingers.isEmpty()) return
        var any = false
        for (f in fingers.values) {
            if (!f.rejected) {
                reject(f)
                any = true
            }
        }
        if (any) emitIfDirty(timeNs)
    }

    /** Transiciones por tiempo (dedos quietos). Llamar cada ~25 ms mientras haya dedos. */
    fun tick(timeNs: Long) {
        val s = seq ?: return
        if (config.mode == TouchMode.TOUCHPAD && s.tp == TP_NONE && !s.consumed && config.forward) {
            val good = goodFingers()
            if (good.size == 1 && s.maxGood == 1 && !s.anyMoved && !s.palmSeen &&
                timeNs - s.startNs > config.longPressMs * MS
            ) {
                out.mouseButton(Wire.BUTTON_RIGHT, true)
                out.mouseButton(Wire.BUTTON_RIGHT, false)
                s.consumed = true
            }
        }
        evaluate(timeNs)
        emitIfDirty(timeNs)
    }

    /** Suelta todo lo enviado a la PC (al abrir el menú o pausar la app). */
    fun releaseAll(timeNs: Long) = cancelAll(timeNs)

    fun snapshot(dst: MutableList<FingerView>) {
        dst.clear()
        for (f in fingers.values) {
            val st = when {
                f.rejected -> FingerView.REJECTED
                f.slot >= 0 -> FingerView.SENT
                else -> FingerView.PENDING
            }
            dst += FingerView(f.x, f.y, st, f.sizePx)
        }
    }

    // ------------------------------------------------------------------

    private fun penBlocking(timeNs: Long) = penInRange || timeNs - lastPenNs < config.penCooldownMs * MS

    private fun inEdge(x: Float, y: Float): Boolean {
        val m = config.edgeMarginMm * pxPerMm
        if (m <= 0f || viewWidth <= 0 || viewHeight <= 0) return false
        return x < m || y < m || x > viewWidth - m || y > viewHeight - m
    }

    private fun onButton(x: Float, y: Float): Boolean {
        val r = menuButton ?: return false
        return x >= r[0] && y >= r[1] && x <= r[2] && y <= r[3]
    }

    private fun goodCount(): Int = fingers.values.count { !it.rejected }
    private fun goodFingers(): List<Finger> = fingers.values.filter { !it.rejected }

    private fun reject(f: Finger) {
        if (f.rejected) return
        f.rejected = true
        seq?.let {
            it.palmSeen = true
            it.button = false
        }
        if (f.slot >= 0) {
            canceled += TouchContact(f.slot, Wire.TOUCH_CANCELED, area.nx(f.x), area.ny(f.y), sizeQmm(f))
            freeSlot(f)
            dirty = true
        }
    }

    private fun removeFinger(f: Finger, timeNs: Long) {
        fingers.remove(f.id)
        if (f.slot >= 0) {
            freeSlot(f)
            dirty = true
        }
    }

    private fun assignSlot(f: Finger): Boolean {
        for (i in slots.indices) {
            if (!slots[i]) {
                slots[i] = true
                f.slot = i
                return true
            }
        }
        return false
    }

    private fun freeSlot(f: Finger) {
        if (f.slot >= 0) slots[f.slot] = false
        f.slot = -1
    }

    private fun tapMaxNs(fingers: Int): Long = (config.tapMaxMs + if (fingers >= 4) 150 else 0) * MS

    private fun evaluate(timeNs: Long) {
        val s = seq ?: return
        if (!config.forward) {
            if (s.forwarding) stopForwarding(s)
            return
        }
        when (config.mode) {
            TouchMode.NAVIGATION -> {
                val good = goodFingers()
                if (!s.forwarding && good.size >= 2 &&
                    (s.anyMoved || timeNs - s.startNs > tapMaxNs(good.size))
                ) {
                    startForwarding(s, good)
                } else if (s.forwarding && good.size < 2) {
                    stopForwarding(s)
                }
            }
            TouchMode.TOUCHSCREEN -> {
                if (!s.forwarding && !s.button) {
                    val good = goodFingers()
                    if (good.isNotEmpty()) {
                        val elapsed = timeNs - s.startNs
                        val ready = s.anyMoved ||
                            (s.maxGood == 1 && elapsed > config.holdMs * MS) ||
                            elapsed > tapMaxNs(maxOf(2, s.maxGood))
                        if (ready) startForwarding(s, good)
                    }
                }
            }
            TouchMode.TOUCHPAD, TouchMode.GESTURES -> Unit
        }
    }

    private fun startForwarding(s: Seq, good: List<Finger>) {
        s.forwarding = true
        s.everForwarded = true
        // Primero donde se apoyaron los dedos y luego donde están, para que un
        // arrastre empiece donde empezó de verdad. Si un dedo ya recorrió mucho
        // (estaba ignorado), se usa su posición actual para no dar un salto.
        val replay = ArrayList<TouchContact>(good.size)
        val near = config.slopMm * pxPerMm * 3f
        for (f in good) {
            if (f.slot < 0 && !assignSlot(f)) continue
            val fresh = hypot(f.x - f.downX, f.y - f.downY) <= near
            val rx = if (fresh) f.downX else f.x
            val ry = if (fresh) f.downY else f.y
            replay += TouchContact(f.slot, 0, area.nx(rx), area.ny(ry), sizeQmm(f))
        }
        if (replay.isNotEmpty()) {
            out.touchFrame(TouchFrame(frameIndex++, 0, replay))
        }
        dirty = true
    }

    private fun stopForwarding(s: Seq) {
        s.forwarding = false
        for (f in fingers.values) {
            if (f.slot >= 0) {
                freeSlot(f)
                dirty = true
            }
        }
    }

    private fun emitIfDirty(timeNs: Long) {
        if (!dirty) return
        dirty = false
        val list = ArrayList<TouchContact>(fingers.size + canceled.size)
        list.addAll(canceled)
        canceled.clear()
        for (f in fingers.values) {
            if (f.slot >= 0 && !f.rejected) {
                list += TouchContact(f.slot, 0, area.nx(f.x), area.ny(f.y), sizeQmm(f))
            }
        }
        out.touchFrame(TouchFrame(frameIndex++, (timeNs / 1000).toInt(), list))
    }

    private fun sizeQmm(f: Finger): Int = (f.sizeMm * 4f).roundToInt().coerceIn(0, 255)

    private fun endSequence(timeNs: Long) {
        val s = seq ?: return
        seq = null
        val duration = timeNs - s.startNs
        if (s.button && !s.anyMoved && !s.palmSeen && duration < 800 * MS) {
            out.menuButton()
            return
        }
        if (s.palmSeen || s.anyMoved || s.everForwarded || s.consumed || s.tp != TP_NONE) return
        val n = s.maxGood
        if (n in 2..4 && !s.late && config.gestures && duration <= tapMaxNs(n)) {
            val k = s.downs.coerceAtLeast(1)
            out.tapGesture(n, s.sumX / k, s.sumY / k)
            return
        }
        if (n == 1 && config.forward && config.mode == TouchMode.TOUCHPAD && duration <= tapMaxNs(1)) {
            out.mouseButton(Wire.BUTTON_LEFT, true)
            out.mouseButton(Wire.BUTTON_LEFT, false)
        }
    }

    private fun flushQuickTap(f: Finger, timeNs: Long) {
        if (!assignSlot(f)) return
        out.touchFrame(TouchFrame(frameIndex++, (timeNs / 1000).toInt(), listOf(TouchContact(f.slot, 0, area.nx(f.downX), area.ny(f.downY), sizeQmm(f)))))
        freeSlot(f)
        out.touchFrame(TouchFrame(frameIndex++, (timeNs / 1000).toInt(), emptyList()))
    }

    /** Pantalla táctil: un toque rápido de un dedo se manda completo al levantarlo. */
    private fun maybeQuickTap(f: Finger, timeNs: Long) {
        val s = seq ?: return
        if (config.mode == TouchMode.TOUCHSCREEN && config.forward && !s.forwarding && !s.everForwarded &&
            !s.button && !f.rejected && !s.palmSeen && fingers.size == 1 && s.maxGood == 1 && !s.anyMoved
        ) {
            s.everForwarded = true
            flushQuickTap(f, timeNs)
        }
    }

    private fun touchpad(s: Seq, timeNs: Long) {
        if (!config.forward || s.consumed) return
        val good = goodFingers()
        when {
            good.size == 1 && s.maxGood == 1 -> {
                val f = good[0]
                if (s.tp == TP_NONE && f.moved) s.tp = TP_CURSOR
                if (s.tp == TP_CURSOR) {
                    val dx = f.x - f.prevX
                    val dy = f.y - f.prevY
                    if (dx != 0f || dy != 0f) out.mouseMove(dx, dy)
                }
            }
            good.size >= 2 -> {
                val a = good[0]
                val b = good[1]
                val cx = (a.x + b.x) / 2f
                val cy = (a.y + b.y) / 2f
                val dist = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f)
                if (s.tp == TP_NONE || s.tp == TP_CURSOR) {
                    // Sin movimiento todavía podría ser un toque de 2 dedos.
                    if (!s.anyMoved) return
                    s.tp = TP_TWO
                    s.refDist = dist
                    s.refCx = cx
                    s.refCy = cy
                    return
                }
                val notch = config.scrollMmPerNotch * pxPerMm
                if (s.tp == TP_TWO) {
                    val moved = hypot(cx - s.refCx, cy - s.refCy)
                    val ratio = abs(ln(dist / s.refDist))
                    if (ratio > 0.12f) {
                        s.tp = TP_ZOOM
                        s.refDist = dist
                    } else if (moved > config.slopMm * pxPerMm * 2) {
                        s.tp = TP_SCROLL
                        s.refCx = cx
                        s.refCy = cy
                    }
                    return
                }
                if (s.tp == TP_SCROLL) {
                    // Desplazamiento "natural": el contenido sigue a los dedos.
                    s.scrollAccV += (cy - s.refCy) / notch
                    s.scrollAccH += -(cx - s.refCx) / notch
                    s.refCx = cx
                    s.refCy = cy
                    val v = s.scrollAccV
                    val h = s.scrollAccH
                    if (abs(v) >= 0.1f || abs(h) >= 0.1f) {
                        out.scroll(v, h)
                        s.scrollAccV = 0f
                        s.scrollAccH = 0f
                    }
                } else if (s.tp == TP_ZOOM) {
                    val r = ln(dist / s.refDist)
                    val step = 0.15f
                    if (abs(r) >= step) {
                        val steps = (r / step).toInt()
                        out.zoom(steps)
                        s.refDist = (s.refDist * kotlin.math.exp(steps * step))
                    }
                }
            }
        }
    }

    companion object {
        private const val MS = 1_000_000L
        private const val TP_NONE = 0
        private const val TP_CURSOR = 1
        private const val TP_TWO = 2
        private const val TP_SCROLL = 3
        private const val TP_ZOOM = 4
    }
}
