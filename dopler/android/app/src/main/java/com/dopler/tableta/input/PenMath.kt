package com.dopler.tableta.input

import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.AreaMode
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Inclinación: Android da AXIS_TILT (0 = vertical, π/2 = acostado) y
 * AXIS_ORIENTATION (hacia dónde apunta la punta: 0 arriba, -π/2 izquierda,
 * π/2 derecha). La PC (Windows Ink, Wacom, W3C) espera tiltX/tiltY en grados:
 * positivo cuando el extremo de arriba del lápiz se inclina hacia +X (derecha)
 * o hacia +Y (hacia el usuario).
 */
object Tilt {
    private const val HALF_PI = (PI / 2).toFloat()

    fun x(tilt: Float, orientation: Float): Int {
        if (tilt.isNaN() || orientation.isNaN()) return 0
        val t = tilt.coerceIn(0f, HALF_PI)
        return deg(atan2(-sin(orientation) * sin(t), cos(t)))
    }

    fun y(tilt: Float, orientation: Float): Int {
        if (tilt.isNaN() || orientation.isNaN()) return 0
        val t = tilt.coerceIn(0f, HALF_PI)
        return deg(atan2(cos(orientation) * sin(t), cos(t)))
    }

    private fun deg(rad: Float): Int = Math.toDegrees(rad.toDouble()).roundToInt().coerceIn(-90, 90)
}

/**
 * Curva de presión: p' = ((p - min) / (max - min))^gamma. Con contacto la
 * presión nunca baja de [MIN_CONTACT] (≈ 1/1024), porque algunos programas
 * toman presión 0 como "sin contacto".
 */
class PressureCurve(val min: Float = 0f, val max: Float = 1f, val gamma: Float = 1f) {
    fun apply(p: Float): Float {
        if (p.isNaN()) return 0f
        val span = (max - min).coerceAtLeast(0.02f)
        val v = ((p - min) / span).coerceIn(0f, 1f)
        return if (gamma == 1f) v else v.pow(gamma)
    }

    fun toWire(p: Float, contact: Boolean): Int {
        if (!contact) return 0
        return (apply(p) * Wire.FULL).roundToInt().coerceIn(MIN_CONTACT, Wire.FULL)
    }

    companion object {
        const val MIN_CONTACT = 64

        /** sensibilidad -1 (firme) .. 0 (lineal) .. 1 (suave) → gamma. */
        fun gammaFor(sensitivity: Float): Float = 2f.pow(-1.5f * sensitivity.coerceIn(-1f, 1f))
    }
}

/**
 * Zona activa de la tableta en píxeles y su conversión a coordenadas
 * normalizadas 0..65535. Fuera de la zona, el punto se pega al borde.
 */
class ActiveArea {
    var left = 0f
        private set
    var top = 0f
        private set
    var width = 1f
        private set
    var height = 1f
        private set

    fun update(viewW: Int, viewH: Int, mode: AreaMode, targetAspect: Float) {
        var w = viewW.toFloat().coerceAtLeast(2f)
        var h = viewH.toFloat().coerceAtLeast(2f)
        var l = 0f
        var t = 0f
        if (mode == AreaMode.KEEP_ASPECT && targetAspect > 0f && targetAspect.isFinite()) {
            val viewAspect = w / h
            if (viewAspect > targetAspect) {
                val nw = h * targetAspect
                l = (w - nw) / 2f
                w = nw
            } else {
                val nh = w / targetAspect
                t = (h - nh) / 2f
                h = nh
            }
        }
        left = l
        top = t
        width = w
        height = h
    }

    fun nx(x: Float): Int = norm((x - left) / (width - 1f))
    fun ny(y: Float): Int = norm((y - top) / (height - 1f))

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= left + width && y >= top && y <= top + height

    private fun norm(u: Float): Int {
        if (u.isNaN()) return 0
        return (u.coerceIn(0f, 1f) * Wire.FULL).roundToInt()
    }
}
