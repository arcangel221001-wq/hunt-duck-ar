package io.github.arcangel221001wq.trazo.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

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
    /** Grano (0..1) y su escala (1 = el tamaño de su imagen: el papel de Trazo mide 256 px). */
    var grain: Float = 0f,
    var grainScale: Float = 1f,
    /** Punta elíptica: redondez (1 = círculo) y ángulo en grados. */
    var roundness: Float = 1f,
    var angle: Float = 0f,
    /** Forma de la punta: "" = redonda (con su dureza); si no, una imagen (las de fábrica de [Tips] o «img:…»). */
    var tip: String = "",
    /** La punta gira con la dirección del trazo. */
    var follow: Boolean = false,
    /** Giro al azar de cada estampa (1 = hasta ±180°). */
    var rotJitter: Float = 0f,
    /** Dispersión: cuánto se aparta cada estampa del camino (1 = hasta 3 radios a cada lado). */
    var scatter: Float = 0f,
    /** Variación del tamaño al azar (1 = de nada al tamaño entero). */
    var sizeJitter: Float = 0f,
    /** Estampas en cada paso (1..8; con dispersión hacen un rociado). */
    var count: Int = 1,
    /** Afilado al empezar y al terminar el trazo (0..1; con 1 la punta mide 6 tamaños + 30 px). */
    var taperIn: Float = 0f,
    var taperOut: Float = 0f,
    /** Grano propio (una imagen «img:…» que sube la app, p. ej. la textura de un pincel de Photoshop); "" = el papel. */
    var grainImg: String = "",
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
        // más pinceles (los usa la biblioteca por grupos; cualquiera sirve para pintar, difuminar o borrar)
        BrushDef("grafito", "Grafito blando", BrushKind.PAINT, BrushSettings(9f, .95f, .75f, .5f, 15f, true, true, .35f, .1f, .2f, grain = .65f, grainScale = .6f)),
        BrushDef("carbon", "Carboncillo", BrushKind.PAINT, BrushSettings(26f, 1f, .55f, .6f, 10f, true, true, .45f, .1f, .25f, grain = .9f, grainScale = 1.2f)),
        BrushDef("tecnico", "Lápiz técnico", BrushKind.PAINT, BrushSettings(3.5f, 1f, 1f, .8f, 25f, false, true, 1f, .08f)),
        BrushDef("tinta", "Tinta seca", BrushKind.PAINT, BrushSettings(11f, 1f, .95f, 1f, 30f, true, false, .15f, .08f, grain = .35f, grainScale = .8f)),
        BrushDef("fina", "Punta fina", BrushKind.PAINT, BrushSettings(4f, 1f, 1f, 1f, 35f, false, false, 1f, .08f)),
        BrushDef("estudio", "Pluma de estudio", BrushKind.PAINT, BrushSettings(13f, 1f, 1f, 1f, 65f, true, false, .1f, .08f)),
        BrushDef("plano", "Pincel plano", BrushKind.PAINT, BrushSettings(42f, 1f, .85f, .85f, 20f, true, false, .35f, .06f, roundness = .25f, angle = 40f)),
        BrushDef("gouache", "Gouache", BrushKind.PAINT, BrushSettings(48f, .95f, .8f, .75f, 15f, true, true, .4f, .08f, .15f, grain = .3f, grainScale = 1.5f)),
        BrushDef("oleo", "Óleo", BrushKind.PAINT, BrushSettings(56f, 1f, .85f, .9f, 12f, true, false, .5f, .07f, grain = .5f, grainScale = 2f, roundness = .7f, angle = 20f)),
        BrushDef("acuarela", "Acuarela", BrushKind.PAINT, BrushSettings(70f, .55f, .15f, .22f, 15f, true, true, .45f, .1f, .2f, grain = .3f, grainScale = 2.5f)),
        BrushDef("aeroduro", "Aerógrafo duro", BrushKind.PAINT, BrushSettings(60f, .8f, .75f, .35f, 10f, false, true, .3f, .12f)),
        BrushDef("nube", "Nube", BrushKind.PAINT, BrushSettings(220f, .6f, 0f, .12f, 8f, false, true, .3f, .2f, .3f, grain = .45f, grainScale = 3f)),
        BrushDef("caligrafia", "Caligrafía", BrushKind.PAINT, BrushSettings(22f, 1f, 1f, 1f, 40f, true, false, .2f, .05f, roundness = .18f, angle = 35f)),
        BrushDef("monolinea", "Monolínea", BrushKind.PAINT, BrushSettings(10f, 1f, 1f, 1f, 45f, false, false, 1f, .06f)),
        BrushDef("tiza", "Tiza", BrushKind.PAINT, BrushSettings(30f, 1f, .6f, .85f, 10f, true, false, .5f, .1f, .2f, grain = 1f, grainScale = .9f)),
        BrushDef("crayon", "Crayón", BrushKind.PAINT, BrushSettings(18f, 1f, .7f, .8f, 10f, true, true, .55f, .08f, .15f, grain = .8f, grainScale = .7f)),
        BrushDef("suave", "Borrador suave", BrushKind.ERASE, BrushSettings(90f, 1f, 0f, .35f, 8f, false, true, .3f, .15f)),
        // con forma de punta, dispersión y afilado
        BrushDef("afilada", "Pluma afilada", BrushKind.PAINT, BrushSettings(12f, 1f, 1f, 1f, 45f, true, false, .2f, .06f, taperIn = .35f, taperOut = .45f)),
        BrushDef("follaje", "Follaje", BrushKind.PAINT, BrushSettings(42f, 1f, 1f, 1f, 10f, true, false, .45f, .45f, .25f, tip = "hoja",
            rotJitter = .5f, scatter = .55f, sizeJitter = .5f, count = 3)),
        BrushDef("salpicar", "Salpicaduras", BrushKind.PAINT, BrushSettings(64f, 1f, 1f, 1f, 5f, true, false, .35f, .7f, .3f, tip = "salpic",
            rotJitter = 1f, scatter = .8f, sizeJitter = .6f, count = 2)),
        BrushDef("seco", "Pincel seco", BrushKind.PAINT, BrushSettings(56f, .95f, 1f, .6f, 15f, true, true, .55f, .04f, .15f, grain = .25f,
            grainScale = 1.2f, tip = "cerdas", follow = true, taperOut = .2f)),
        BrushDef("estrellas", "Estrellas", BrushKind.PAINT, BrushSettings(30f, 1f, 1f, 1f, 5f, true, false, .4f, 1.3f, tip = "estrella",
            rotJitter = 1f, scatter = .9f, sizeJitter = .7f)),
        BrushDef("tizagruesa", "Tiza gruesa", BrushKind.PAINT, BrushSettings(36f, 1f, 1f, .4f, 10f, true, true, .5f, .18f, .2f, grain = .5f,
            tip = "tiza", rotJitter = 1f)),
    )

    /** Grupos de la biblioteca de pinceles (nombre, ids). */
    val sets: List<Pair<String, List<String>>> = listOf(
        "Bocetos" to listOf("lapiz", "grafito", "carbon", "tecnico"),
        "Entintado" to listOf("pluma", "afilada", "tinta", "fina", "estudio"),
        "Pintura" to listOf("pincel", "plano", "gouache", "oleo", "acuarela"),
        "Aerógrafos" to listOf("aero", "aeroduro", "nube"),
        "Caligrafía" to listOf("caligrafia", "rotulador", "monolinea"),
        "Texturas" to listOf("tiza", "crayon", "tizagruesa", "seco"),
        "Efectos" to listOf("follaje", "salpicar", "estrellas"),
        "Borrar y difuminar" to listOf("borrador", "suave", "dedo"),
    )
    private val byId = all.associateBy { it.id }

    /** Pinceles que creó la persona (los pone la app; se leen desde el hilo de dibujo). */
    @Volatile private var custom: Map<String, BrushDef> = emptyMap()
    fun setCustom(defs: List<BrushDef>) { custom = defs.associateBy { it.id } }
    fun isCustom(id: String) = id in custom

    fun def(id: String) = byId[id] ?: custom[id] ?: all[0]
    fun isBrush(id: String) = id in byId || id in custom
}

/**
 * Recibe cada estampa: centro (px del documento), radio, tinta t (0..1) y giro de la punta (radianes). Para pintar y
 * borrar, el alfa de la estampa es 1 − (1 − t)^separación (así el trazo acumula igual con cualquier separación); el dedo
 * usa t × opacidad.
 */
fun interface DabSink { fun dab(x: Float, y: Float, r: Float, a: Float, rot: Float) }

/** Números al azar que se pueden copiar: la predicción y la cola del afilado siguen la misma serie que el trazo. */
class Rng(seed: Long) {
    private var s = seed xor 0x5DEECE66DL
    fun copy(): Rng { val r = Rng(0L); r.s = s; return r }
    /** 0 ≤ x < 1 (SplitMix64). */
    fun nextFloat(): Float {
        s += -0x61c8864680b583ebL
        var z = s
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 40).toFloat() / 16777216f
    }
}

/**
 * Convierte los puntos del lápiz en estampas, igual que la versión web: suavizado exponencial (medido en tiempo, para
 * que se sienta igual a 60, 120 o 240 muestras por segundo), separación según el radio, presión con curva (gamma) y, al
 * soltar, el trazo alcanza la punta del lápiz. Además: dispersión, variación de tamaño, varias estampas por paso, giro de
 * la punta (fijo, con el trazo o al azar) y afilado.
 *
 * Afilado: el del principio se sabe mientras se dibuja. El del final, en las formas, sale del largo total [total]; en un
 * trazo a mano, el último tramo se guarda (y se ve como provisional, igual que la predicción) hasta soltar el lápiz, y
 * ahí se pinta afilado. [ends]: largo mínimo de cada punta (formas «en punta»).
 */
class StrokeGen(val b: BrushSettings, val gamma: Float = 1f, seed: Long = 1L, total: Float = -1f, ends: Float = 0f,
                tail: Boolean = true) {
    private var rnd = Rng(seed)
    private var smX = 0f; private var smY = 0f; private var smP = 0f
    private var lastX = 0f; private var lastY = 0f; private var lastP = 0f
    private var rawX = 0f; private var rawY = 0f; private var rawP = 0f
    private var hasRaw = false
    private var next = 0f
    private var lastT = 0L
    /** Largo que ya recorrieron las estampas. */
    private var walked = 0f
    /** Largo del trazo en px (con lo que todavía se guarda para afilar el final). */
    var length = 0f
        private set
    /** Dirección del último tramo (radianes). */
    var dir = 0f
        private set
    val x get() = smX
    val y get() = smY

    private val k get() = (b.smoothing / 100f * .93f).coerceIn(0f, .97f)
    private val rot0 = Math.toRadians(b.angle.toDouble()).toFloat()
    private val unit = b.size * 6f + 30f
    private val inLen = max(b.taperIn.coerceIn(0f, 1f) * unit, ends)
    private val outLen = max(b.taperOut.coerceIn(0f, 1f) * unit, ends)
    private var total = total
    /** Trazo a mano con afilado al final: se guarda el último tramo (x, y, presión, largo). */
    private val holds = tail && total < 0f && outLen > 0f
    private var held = FloatArray(4 * 32)
    private var heldN = 0
    /** Hay un tramo guardado que todavía no se pintó de verdad. */
    val hasHeld get() = heldN > 0
    /** Con «seguir el trazo», la primera estampa espera a que se sepa hacia dónde va el trazo. */
    private var firstPending = false

    fun pc(p: Float) = p.coerceIn(0f, 1f).pow(gamma)
    fun radius(p: Float) = max(.5f, b.size / 2f * (if (b.pressureSize) b.minSize + (1f - b.minSize) * pc(p) else 1f))

    /** Cuánto mide la punta (0..1) a [s] px del principio. */
    private fun taper(s: Float): Float {
        var f = 1f
        if (inLen > 0f && s < inLen) f = s / inLen
        val tt = total
        if (tt >= 0f && outLen > 0f && tt - s < outLen) f = min(f, (tt - s) / outLen)
        return f.coerceIn(0f, 1f)
    }

    /** Tinta de una estampa (sin el ajuste por separación, que depende de qué haga el pincel). */
    private fun ink(p: Float): Float {
        var t = b.flow * (if (b.pressureOpacity) pc(p) else 1f)
        if (b.jitter > 0f) t *= 1f - rnd.nextFloat() * b.jitter
        return t
    }

    private fun emit(sink: DabSink, x: Float, y: Float, p: Float, r0: Float) {
        val n = b.count.coerceIn(1, 8)
        for (j in 0 until n) {
            var r = r0
            if (b.sizeJitter > 0f) r *= 1f - rnd.nextFloat() * b.sizeJitter.coerceIn(0f, 1f)
            var t = ink(p)
            if (r < .75f) { t *= r / .75f; r = .75f }
            var px = x; var py = y
            if (b.scatter > 0f) {
                // sobre todo a lo ancho del trazo, un poco a lo largo
                val sc = b.scatter.coerceIn(0f, 1f) * r0 * 3f
                val a = rnd.nextFloat() * 2f - 1f; val c = (rnd.nextFloat() * 2f - 1f) * .4f
                val ux = cos(dir); val uy = sin(dir)
                px += (-uy * a + ux * c) * sc; py += (ux * a + uy * c) * sc
            }
            var rot = rot0
            if (b.follow) rot += dir
            if (b.rotJitter > 0f) rot += (rnd.nextFloat() * 2f - 1f) * b.rotJitter.coerceIn(0f, 1f) * PI.toFloat()
            sink.dab(px, py, r, t, rot)
        }
    }

    fun start(x: Float, y: Float, p: Float, tMs: Long, sink: DabSink) {
        smX = x; smY = y; smP = p; lastX = x; lastY = y; lastP = p
        hasRaw = false; lastT = tMs; walked = 0f; length = 0f; heldN = 0
        if (b.follow) { firstPending = true; next = 0f; return }
        val r = radius(p) * taper(0f)
        emit(sink, x, y, p, r)
        next = max(.4f, r * 2f * b.spacing)
    }

    fun add(x: Float, y: Float, p: Float, tMs: Long, sink: DabSink) {
        val dt = (tMs - lastT).coerceIn(1L, 50L).toFloat()
        lastT = tMs
        val kk = k.toDouble().pow((dt / 8.333f).toDouble()).toFloat()
        val kp = (k * .5f).toDouble().pow((dt / 8.333f).toDouble()).toFloat()
        smX += (x - smX) * (1f - kk); smY += (y - smY) * (1f - kk); smP += (p - smP) * (1f - kp)
        if (holds) hold(smX, smY, smP, sink) else seg(smX, smY, smP, sink)
        rawX = x; rawY = y; rawP = p; hasRaw = true
    }

    /** Guarda un punto del final; pinta los que ya quedaron lejos de la punta (esos no se afilan). */
    private fun hold(x: Float, y: Float, p: Float, sink: DabSink, release: Boolean = true) {
        val px = if (heldN > 0) held[heldN * 4 - 4] else lastX
        val py = if (heldN > 0) held[heldN * 4 - 3] else lastY
        length += hypot(x - px, y - py)
        if (heldN * 4 + 4 > held.size) held = held.copyOf(held.size * 2)
        held[heldN * 4] = x; held[heldN * 4 + 1] = y; held[heldN * 4 + 2] = p; held[heldN * 4 + 3] = length; heldN++
        if (!release) return
        var j = 0
        while (j < heldN && length - held[j * 4 + 3] > outLen) { seg(held[j * 4], held[j * 4 + 1], held[j * 4 + 2], sink); j++ }
        if (j > 0) { System.arraycopy(held, j * 4, held, 0, (heldN - j) * 4); heldN -= j }
    }

    /** Pinta lo guardado: en una copia es la cola provisional; al soltar, el final ya afilado. */
    fun walkHeld(sink: DabSink) {
        for (j in 0 until heldN) seg(held[j * 4], held[j * 4 + 1], held[j * 4 + 2], sink)
        heldN = 0
    }

    private fun seg(cx: Float, cy: Float, cp: Float, sink: DabSink) {
        val dx = cx - lastX; val dy = cy - lastY; val dd = hypot(dx, dy)
        if (firstPending) {
            // hasta que el lápiz se mueva un poco no se sabe la dirección (el tramo se junta con el siguiente)
            if (dd < 1.5f) return
            firstPending = false
        }
        var t = next
        if (dd > .01f) dir = atan2(dy, dx)
        while (t <= dd) {
            val u = t / dd
            val p = lastP + (cp - lastP) * u
            val r = radius(p) * taper(walked + t)
            emit(sink, lastX + dx * u, lastY + dy * u, p, r)
            t += max(.4f, r * 2f * b.spacing)
        }
        next = t - dd; walked += dd
        if (!holds) length = walked
        lastX = cx; lastY = cy; lastP = cp
    }

    /** Al soltar: el suavizado alcanza al lápiz (como «endStroke» en la web) y se pinta el final afilado. */
    fun end(sink: DabSink) {
        if (hasRaw) {
            var i = 0
            while (i < 40 && hypot(smX - rawX, smY - rawY) > .5f) {
                smX += (rawX - smX) * (1f - k); smY += (rawY - smY) * (1f - k); smP += (rawP - smP) * (1f - k * .5f)
                if (holds) hold(smX, smY, smP, sink, release = false) else seg(smX, smY, smP, sink)
                i++
            }
        }
        if (holds) { total = length; walkHeld(sink) }
        if (firstPending) {
            // un toque sin moverse: una estampa con el ángulo de la punta
            firstPending = false
            emit(sink, lastX, lastY, lastP, radius(lastP) * taper(0f))
        }
    }

    /** Copia del estado para dibujar la predicción (y la cola guardada) sin tocar el trazo real. */
    fun copy(): StrokeGen {
        val o = StrokeGen(b, gamma, 7L, -1f, 0f, tail = false)
        o.rnd = rnd.copy()
        o.smX = smX; o.smY = smY; o.smP = smP; o.lastX = lastX; o.lastY = lastY; o.lastP = lastP
        o.rawX = rawX; o.rawY = rawY; o.rawP = rawP; o.hasRaw = hasRaw; o.next = next; o.lastT = lastT
        o.walked = walked; o.length = walked; o.dir = dir
        o.held = held.copyOf(); o.heldN = heldN; o.firstPending = firstPending
        return o
    }
}

/** Alfa de una estampa para pintar o borrar, a partir de su tinta. */
fun dabAlpha(t: Float, spacing: Float): Float = if (t >= .999f) 1f else 1f - (1f - min(t, 1f)).pow(max(spacing, .01f))
