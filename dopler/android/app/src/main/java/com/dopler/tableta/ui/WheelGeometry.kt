package com.dopler.tableta.ui

import com.dopler.tableta.settings.Ring
import com.dopler.tableta.settings.SlotRef
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Medidas de la rueda (en píxeles) y qué hay en cada punto. Las ranuras se
 * cuentan desde arriba en el sentido del reloj; la 0 de cada anillo queda
 * centrada arriba.
 */
class WheelGeometry(val inner: Int, val outer: Int, scale: Float, density: Float) {
    private val k = scale * density

    /** Píxeles por cada «dp» de la rueda (ya con su tamaño). */
    val unit: Float get() = k

    /** El botón blanco del centro. */
    val rCenter = 34f * k
    /** Hasta aquí un toque cuenta como el centro (un poco más que el botón). */
    val innerFrom = 40f * k
    /** La línea blanca entre los anillos: el interior termina y el exterior empieza aquí. */
    val divider = 97f * k
    val innerTo = divider
    val outerFrom = divider
    val outerTo = 162f * k

    /** Fuera del anillo exterior todavía cuenta como su ranura (más fácil de atinar). */
    private val outerSlack = 30f * k

    /** Radio de todo lo que se dibuja (con la sombra). */
    val extent = outerTo + 14f * k

    sealed class Hit {
        object Center : Hit()
        object Outside : Hit()
        data class Slot(val ref: SlotRef) : Hit()
    }

    fun count(r: Ring) = if (r == Ring.INNER) inner else outer

    /** Ángulo del centro de una ranura: grados desde arriba, en el sentido del reloj. */
    fun angle(ref: SlotRef): Float = 360f / count(ref.ring) * ref.index

    /** Dónde empieza y termina el gris de cada anillo (sin huecos: el interior toca el centro). */
    fun bandFrom(r: Ring) = if (r == Ring.INNER) rCenter else divider

    fun bandTo(r: Ring) = if (r == Ring.INNER) divider else outerTo

    /** Radio medio del anillo (donde van los iconos). */
    fun mid(r: Ring) = (bandFrom(r) + bandTo(r)) / 2f

    fun thickness(r: Ring) = bandTo(r) - bandFrom(r)

    /** Centro de la ranura respecto del centro de la rueda (y hacia abajo). */
    fun slotCenter(ref: SlotRef): Pair<Float, Float> {
        val a = Math.toRadians((angle(ref) - 90f).toDouble())
        val r = mid(ref.ring)
        return (cos(a) * r).toFloat() to (sin(a) * r).toFloat()
    }

    /** Qué hay en (dx, dy) respecto del centro de la rueda. */
    fun hit(dx: Float, dy: Float): Hit {
        val d = hypot(dx, dy)
        val ring = when {
            d < innerFrom -> return Hit.Center // el botón del centro y su borde
            d < divider -> Ring.INNER
            d <= outerTo + outerSlack -> Ring.OUTER
            else -> return Hit.Outside
        }
        val n = count(ring)
        if (n <= 0) return Hit.Outside
        // atan2 con y hacia abajo: 0° a la derecha, 90° abajo. Se pasa a «desde arriba».
        val fromTop = (Math.toDegrees(atan2(dy, dx).toDouble()) + 90.0 + 360.0) % 360.0
        val seg = 360.0 / n
        val i = floor(((fromTop + seg / 2.0) % 360.0) / seg).toInt().coerceIn(0, n - 1)
        return Hit.Slot(SlotRef(ring, i))
    }
}
