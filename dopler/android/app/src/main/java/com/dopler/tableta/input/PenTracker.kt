package com.dopler.tableta.input

import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.SideButton

/** Programa tareas diferidas (en Android, un Handler del hilo principal). */
interface Scheduler {
    fun schedule(delayMs: Long, task: Runnable)
    fun cancel(task: Runnable)
    fun nowNs(): Long
}

class PenConfig(
    var curve: PressureCurve = PressureCurve(),
    /** Presión mínima (0..1) para que cuente como contacto; 0 = la del sistema. */
    var activation: Float = 0f,
    var sideButton: SideButton = SideButton.BARREL,
    var sideChord: String = "",
    /** Modo borrador (desde el menú): la punta borra. */
    var eraserMode: Boolean = false,
)

interface PenOutput {
    /** Un lote por evento de Android (muestras históricas + la actual). */
    fun penSamples(samples: List<PenSample>)

    /** Botón lateral asignado a un atajo: se mantiene mientras se presiona. */
    fun penKeys(down: Boolean, chord: String)

    /** Estado para dibujar en la tableta (coordenadas en píxeles). */
    fun penLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean)
}

/**
 * Máquina de estados del lápiz. Convierte lo que da Android en muestras con
 * estado completo e índice consecutivo.
 *
 * Detalles importantes:
 *  - Android manda HOVER_EXIT justo antes de ACTION_DOWN, y ACTION_UP antes
 *    de volver a HOVER: la salida de rango se aplaza unos milisegundos para no
 *    hacer "salir y entrar" al lápiz en cada trazo.
 *  - El umbral de activación tiene histéresis para que un trazo suave no se
 *    corte ni aparezcan puntos sueltos al acercar el lápiz.
 */
class PenTracker(
    private val area: ActiveArea,
    private val config: PenConfig,
    private val out: PenOutput,
    private val scheduler: Scheduler,
    var hoverExitDelayMs: Long = 80,
    var upLeaveDelayMs: Long = 250,
) {
    var inRange = false
        private set
    var contact = false
        private set

    private var nextIndex = 1
    private val batch = ArrayList<PenSample>(16)
    private var lastX = 0f
    private var lastY = 0f
    private var lastTiltX = 0
    private var lastTiltY = 0
    private var lastPressure = 0f
    private var buttons = 0
    private var eraserTool = false
    private var keysHeld = false
    private var heldChord = ""
    private var leaveScheduled = false

    private val leaveTask = Runnable {
        leaveScheduled = false
        leaveNow()
        flush()
    }

    /** Muestra de lápiz en el aire (hover) o tocando. */
    fun sample(
        systemContact: Boolean,
        x: Float,
        y: Float,
        pressure: Float,
        tiltX: Int,
        tiltY: Int,
        distance: Int,
        buttons: Int,
        eraserTool: Boolean,
        timeNs: Long,
    ) {
        cancelLeave()
        if (inRange && eraserTool != this.eraserTool) {
            // Cambio de punta: se sale y se vuelve a entrar con la otra.
            emitOut(timeNs, canceled = false)
        }
        this.eraserTool = eraserTool
        setButtons(buttons)
        val c = decideContact(systemContact, pressure)
        emit(x, y, c, pressure, tiltX, tiltY, if (c) 0 else distance, timeNs)
    }

    /** ACTION_UP: el lápiz deja de tocar pero sigue cerca. */
    fun up(x: Float, y: Float, tiltX: Int, tiltY: Int, buttons: Int, timeNs: Long) {
        cancelLeave()
        setButtons(buttons)
        emit(x, y, false, 0f, tiltX, tiltY, Wire.DISTANCE_UNKNOWN, timeNs)
        scheduleLeave(upLeaveDelayMs)
    }

    /** ACTION_HOVER_EXIT: puede ser que vaya a tocar; se espera un poco. */
    fun hoverExit() {
        if (!inRange || contact) return
        scheduleLeave(hoverExitDelayMs)
    }

    /** ACTION_CANCEL o FLAG_CANCELED: el trazo no era intencional. */
    fun cancel(timeNs: Long) {
        cancelLeave()
        if (!inRange) return
        emitOut(timeNs, canceled = true)
    }

    /** ACTION_BUTTON_PRESS / RELEASE: aplica el botón sin esperar al siguiente movimiento. */
    fun buttonsChanged(buttons: Int, timeNs: Long) {
        if (!inRange) {
            this.buttons = buttons
            return
        }
        val before = flags(contact)
        setButtons(buttons)
        if (flags(contact) != before) {
            emit(lastX, lastY, contact, lastPressure, lastTiltX, lastTiltY, if (contact) 0 else Wire.DISTANCE_UNKNOWN, timeNs)
        }
    }

    /** Saca el lápiz de rango ya (menú abierto, app en segundo plano...). */
    fun leaveNow() {
        cancelLeave()
        if (inRange) emitOut(scheduler.nowNs(), canceled = false)
        releaseKeys()
    }

    /** El modo borrador cambió desde el menú: aplicarlo de inmediato. */
    fun refresh() {
        if (!inRange) return
        val t = scheduler.nowNs()
        if ((flags(contact) and Wire.PEN_ERASER) != (batchLastFlags() and Wire.PEN_ERASER)) {
            emitOut(t, canceled = false)
            emit(lastX, lastY, contact, lastPressure, lastTiltX, lastTiltY, if (contact) 0 else Wire.DISTANCE_UNKNOWN, t)
            flush()
        }
    }

    /** Envía lo acumulado como un solo lote. */
    fun flush() {
        if (batch.isEmpty()) return
        var from = 0
        while (from < batch.size) {
            val to = minOf(from + Wire.MAX_PEN_BATCH, batch.size)
            out.penSamples(ArrayList(batch.subList(from, to)))
            from = to
        }
        batch.clear()
    }

    // ------------------------------------------------------------------

    private var lastSentFlags = 0

    private fun batchLastFlags(): Int = lastSentFlags

    private fun decideContact(systemContact: Boolean, pressure: Float): Boolean {
        if (!systemContact) return false
        val th = config.activation
        if (th <= 0f) return true
        // Histéresis: cuesta más empezar el trazo que mantenerlo.
        return if (contact) pressure >= th * 0.6f else pressure >= th
    }

    private fun primaryPressed() = buttons and BUTTON_PRIMARY != 0

    private fun flags(contact: Boolean): Int {
        var f = Wire.PEN_IN_RANGE
        if (contact) f = f or Wire.PEN_CONTACT
        val primary = primaryPressed()
        if (primary && config.sideButton == SideButton.BARREL) f = f or Wire.PEN_BARREL
        if (buttons and BUTTON_SECONDARY != 0) f = f or Wire.PEN_BARREL2
        if (eraserTool || config.eraserMode || (primary && config.sideButton == SideButton.ERASER)) f = f or Wire.PEN_ERASER
        return f
    }

    private fun setButtons(b: Int) {
        val wasPrimary = primaryPressed()
        buttons = b
        val isPrimary = primaryPressed()
        if (config.sideButton == SideButton.KEYS && config.sideChord.isNotBlank()) {
            if (isPrimary && !wasPrimary && !keysHeld) {
                keysHeld = true
                heldChord = config.sideChord
                out.penKeys(true, heldChord)
            } else if (!isPrimary && keysHeld) {
                releaseKeys()
            }
        } else if (keysHeld) {
            releaseKeys()
        }
    }

    private fun releaseKeys() {
        if (!keysHeld) return
        keysHeld = false
        out.penKeys(false, heldChord)
    }

    private fun emit(x: Float, y: Float, c: Boolean, pressure: Float, tiltX: Int, tiltY: Int, distance: Int, timeNs: Long) {
        val f = flags(c)
        batch += PenSample(
            index = nextIndex++,
            timeUs = (timeNs / 1000).toInt(),
            x = area.nx(x),
            y = area.ny(y),
            pressure = config.curve.toWire(pressure, c),
            tiltX = tiltX.coerceIn(-90, 90),
            tiltY = tiltY.coerceIn(-90, 90),
            flags = f,
            distance = distance.coerceIn(0, 255),
        )
        lastSentFlags = f
        inRange = true
        contact = c
        lastX = x
        lastY = y
        lastTiltX = tiltX
        lastTiltY = tiltY
        lastPressure = if (c) pressure else 0f
        out.penLocal(x, y, true, c, if (c) config.curve.apply(pressure) else 0f, f and Wire.PEN_ERASER != 0)
    }

    /** Muestra fuera de rango: la PC levanta (o cancela) el trazo y saca el lápiz. */
    private fun emitOut(timeNs: Long, canceled: Boolean) {
        val f = (if (canceled) Wire.PEN_CANCELED else 0) or (lastSentFlags and Wire.PEN_ERASER)
        batch += PenSample(
            index = nextIndex++,
            timeUs = (timeNs / 1000).toInt(),
            x = area.nx(lastX),
            y = area.ny(lastY),
            pressure = 0,
            tiltX = lastTiltX,
            tiltY = lastTiltY,
            flags = f,
            distance = Wire.DISTANCE_UNKNOWN,
        )
        lastSentFlags = f
        inRange = false
        contact = false
        lastPressure = 0f
        out.penLocal(lastX, lastY, false, false, 0f, false)
    }

    private fun scheduleLeave(delayMs: Long) {
        cancelLeave()
        leaveScheduled = true
        scheduler.schedule(delayMs, leaveTask)
    }

    private fun cancelLeave() {
        if (leaveScheduled) {
            leaveScheduled = false
            scheduler.cancel(leaveTask)
        }
    }

    companion object {
        const val BUTTON_PRIMARY = 1
        const val BUTTON_SECONDARY = 2
    }
}
