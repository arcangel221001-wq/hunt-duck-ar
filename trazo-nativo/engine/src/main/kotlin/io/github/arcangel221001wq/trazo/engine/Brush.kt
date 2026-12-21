package io.github.arcangel221001wq.trazo.engine

import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.max
import kotlin.math.pow

/** Qué hace un pincel con sus estampas. */
enum class BrushKind { PAINT, ERASE, SMUDGE }

/**
 * Ajustes de un pincel (los mismos de la versión web): tamaño en px, opacidad del trazo, dureza de la punta,
 * flujo (cuánto acumula cada estampa), estabilización 0..100, presión → tamaño / opacidad, tamaño mínimo con poca presión,
 * separación entre estampas (fracción del diámetro) y variación al azar de la tinta.
 */
data class BrushSettings(
    var size: Float,
    var opacity: Float,
    var hardness: Float,
    var flow: Float,
    var smoothing: Float,
    var pressureSize: Boolean,
    var pressureOpacity: Boolean,
    var minSize: Float,
    var spacing: Float,
    var jitter: Float = 0f,
)

class BrushDef(val id: String, val name: String, val kind: BrushKind, val defaults: BrushSettings)

object Brushes {
    val all: List<BrushDef> = listOf(
        BrushDef("pincel", "Pincel", BrushKind.PAINT, BrushSettings(32f, 1f, .7f, .9f, 25f, true, false, .15f, .12f)),
        BrushDef("pluma", "Pluma G", BrushKind.PAINT, BrushSettings(9f, 1f, 1f, 1f, 40f, true, false, .06f, .1f)),
        BrushDef("lapiz", "Lápiz", BrushKind.PAINT, BrushSettings(5f, .9f, .8f, .55f, 20f, true, true, .3f, .12f, .35f)),
        BrushDef("rotulador", "Rotulador", BrushKind.PAINT, BrushSettings(22f, .55f, .96f, 1f, 20f, false, false, 1f, .1f)),
        BrushDef("aero", "Aerógrafo", BrushKind.PAINT, BrushSettings(120f, .7f, 0f, .3f, 10f, false, true, .3f, .15f)),
        BrushDef("borrador", "Borrador", BrushKind.ERASE, BrushSettings(44f, 1f, .9f, 1f, 10f, true, false, .3f, .1f)),
        BrushDef("dedo", "Dedo", BrushKind.SMUDGE, BrushSettings(44f, .7f, .4f, 1f, 10f, false, true, .3f, .06f)),
    )
    private val byId = all.associateBy { it.id }
    fun def(id: String) = byId[id] ?: all[0]
    fun isBrush(id: String) = id in byId
}

/**
 * Recibe cada estampa: centro (px del documento), radio y tinta t (0..1). Para pintar y borrar, el alfa de la estampa es
 * 1 − (1 − t)^separación (así el trazo acumula igual con cualquier separación); el dedo usa t × opacidad.
 */
fun interface DabSink { fun dab(x: Float, y: Float, r: Float, a: Float) }

/**
 * Convierte los puntos del lápiz en estampas, igual que la versión web: suavizado exponencial (ahora medido en tiempo,
 * para que se sienta igual a 60, 120 o 240 muestras por segundo), separación según el radio, presión con curva
 * (gamma) y, al soltar, el trazo alcanza la punta del lápiz.
 */
class StrokeGen(val b: BrushSettings, val gamma: Float = 1f, seed: Long = 1L) {
    private val rnd = java.util.Random(seed)
    private var smX = 0f; private var smY = 0f; private var smP = 0f
    private var lastX = 0f; private var lastY = 0f; private var lastP = 0f
    private var rawX = 0f; private var rawY = 0f; private var rawP = 0f
    private var hasRaw = false
    private var next = 0f
    private var lastT = 0L
    var length = 0f
        private set
    /** Dirección del último tramo (radianes). */
    var dir = 0f
        private set
    val x get() = smX
    val y get() = smY

    private val k get() = (b.smoothing / 100f * .93f).coerceIn(0f, .97f)

    fun pc(p: Float) = p.coerceIn(0f, 1f).pow(gamma)
    fun radius(p: Float) = max(.5f, b.size / 2f * (if (b.pressureSize) b.minSize + (1f - b.minSize) * pc(p) else 1f))

    /** Tinta de una estampa (sin el ajuste por separación, que depende de qué haga el pincel). */
    private fun ink(p: Float): Float {
        var t = b.flow * (if (b.pressureOpacity) pc(p) else 1f)
        if (b.jitter > 0f) t *= 1f - rnd.nextFloat() * b.jitter
        return t
    }

    private fun emit(sink: DabSink, x: Float, y: Float, p: Float, r0: Float) {
        var r = r0; var t = ink(p)
        if (r < .75f) { t *= r / .75f; r = .75f }
        sink.dab(x, y, r, t)
    }

    fun start(x: Float, y: Float, p: Float, tMs: Long, sink: DabSink) {
        smX = x; smY = y; smP = p; lastX = x; lastY = y; lastP = p
        hasRaw = false; lastT = tMs; length = 0f
        val r = radius(p)
        emit(sink, x, y, p, r)
        next = max(.4f, r * 2f * b.spacing)
    }

    fun add(x: Float, y: Float, p: Float, tMs: Long, sink: DabSink) {
        val dt = (tMs - lastT).coerceIn(1L, 50L).toFloat()
        lastT = tMs
        val kk = k.toDouble().pow((dt / 8.333f).toDouble()).toFloat()
        val kp = (k * .5f).toDouble().pow((dt / 8.333f).toDouble()).toFloat()
        smX += (x - smX) * (1f - kk); smY += (y - smY) * (1f - kk); smP += (p - smP) * (1f - kp)
        seg(smX, smY, smP, sink)
        rawX = x; rawY = y; rawP = p; hasRaw = true
    }

    private fun seg(cx: Float, cy: Float, cp: Float, sink: DabSink) {
        val dx = cx - lastX; val dy = cy - lastY; val dd = hypot(dx, dy)
        var t = next
        if (dd > .01f) dir = kotlin.math.atan2(dy, dx)
        while (t <= dd) {
            val u = t / dd
            val p = lastP + (cp - lastP) * u
            val r = radius(p)
            emit(sink, lastX + dx * u, lastY + dy * u, p, r)
            t += max(.4f, r * 2f * b.spacing)
        }
        next = t - dd; length += dd
        lastX = cx; lastY = cy; lastP = cp
    }

    /** Al soltar: el suavizado alcanza al lápiz (como «endStroke» en la web). */
    fun end(sink: DabSink) {
        if (!hasRaw) return
        var i = 0
        while (i < 40 && hypot(smX - rawX, smY - rawY) > .5f) {
            smX += (rawX - smX) * (1f - k); smY += (rawY - smY) * (1f - k); smP += (rawP - smP) * (1f - k * .5f)
            seg(smX, smY, smP, sink); i++
        }
    }

    /** Copia del estado para dibujar la predicción sin tocar el trazo real. */
    fun copy(): StrokeGen {
        val o = StrokeGen(b, gamma, 7L)
        o.smX = smX; o.smY = smY; o.smP = smP; o.lastX = lastX; o.lastY = lastY; o.lastP = lastP
        o.rawX = rawX; o.rawY = rawY; o.rawP = rawP; o.hasRaw = hasRaw; o.next = next; o.lastT = lastT; o.length = length
        return o
    }
}

/** Alfa de una estampa para pintar o borrar, a partir de su tinta. */
fun dabAlpha(t: Float, spacing: Float): Float = if (t >= .999f) 1f else 1f - (1f - min(t, 1f)).pow(max(spacing, .01f))
