package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Un pincel de Photoshop pasado a Trazo: sus ajustes, la imagen de la punta (cuadrada, si es muestreada) y la del grano
 * (si usa una textura), y lo que Trazo no tiene y quedó aproximado ([approx]). [tipId] y [grainId] dicen qué imagen es
 * (dos pinceles con la misma punta y el mismo volteo tienen el mismo [tipId]).
 */
class AbrBrush(val name: String, val group: String, val kind: BrushKind, val settings: BrushSettings,
               val tip: Abr.Gray?, val grain: Abr.Gray?, val approx: Set<String>,
               val tipId: String? = null, val grainId: String? = null)

class AbrResult(val brushes: List<AbrBrush>, val skipped: Int)

/**
 * De Photoshop a Trazo. Lo que es igual: tamaño, separación, ángulo (Photoshop gira al revés), redondez, dureza, volteo de
 * la punta, presión → tamaño con su mínimo, variación de tamaño, giro al azar o siguiendo la dirección, dispersión y
 * cantidad, presión → opacidad o flujo, variación de tinta, textura (con su escala, profundidad, brillo, contraste e
 * inversión), opacidad, flujo y estabilización. Lo que no tiene igual se aproxima: «desvanecer» es el afilado del
 * final; la inclinación y la rueda del lápiz, la presión; las cerdas, la punta «Cerdas»; un pincel doble usa solo su punta
 * principal; el color dinámico y los bordes húmedos no se usan.
 */
object AbrConvert {
    /** Lado de las puntas: 256, o 512 si la imagen es grande (los detalles se ven mejor en tamaños grandes). */
    fun tipSide(w: Int, h: Int) = if (max(w, h) > 300) 512 else 256

    /** Lado mayor de los granos. */
    const val GRAIN_MAX = 1024

    /** El grupo de los pinceles sin carpeta: el nombre del archivo, sin la extensión. */
    fun groupName(fileName: String) =
        fileName.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim().take(40).ifEmpty { "Pinceles importados" }

    /** Todos los pinceles de [f], con sus imágenes (las repetidas, el mismo objeto). */
    fun convert(f: Abr.File, fileName: String, progress: (done: Int, total: Int) -> Unit = { _, _ -> }): AbrResult {
        val out = ArrayList<AbrBrush>()
        val tips = HashMap<String, Abr.Gray>(); val grains = HashMap<String, Abr.Gray>()
        val skipped = stream(f, fileName, progress) { b ->
            val t = b.tip?.also { tips[b.tipId!!] = it } ?: b.tipId?.let { tips[it] }
            val g = b.grain?.also { grains[b.grainId!!] = it } ?: b.grainId?.let { grains[it] }
            out += AbrBrush(b.name, b.group, b.kind, b.settings, t, g, b.approx, b.tipId, b.grainId)
        }
        return AbrResult(out, skipped)
    }

    /**
     * Pasa los pinceles de [f] de a uno a [out], sin guardarlos: cada imagen llega solo la primera vez que se usa (las
     * siguientes traen su [AbrBrush.tipId] o [AbrBrush.grainId] y la imagen en null), así un archivo con cientos de puntas
     * grandes no llena la memoria. Devuelve cuántos pinceles no se pudieron pasar.
     */
    fun stream(f: Abr.File, fileName: String, progress: (done: Int, total: Int) -> Unit = { _, _ -> }, out: (AbrBrush) -> Unit): Int {
        val base = groupName(fileName)
        val tipsSent = HashSet<String>()
        val grainsSent = HashSet<String>()
        val names = HashMap<String, HashSet<String>>()
        var skipped = f.skipped
        val total = f.presets.size
        for ((i, p) in f.presets.withIndex()) {
            progress(i, total)
            try {
                val group = p.groups.lastOrNull()?.trim()?.take(40)?.ifEmpty { null } ?: base
                val approx = LinkedHashSet<String>()
                val (kind, s) = settings(p, approx)
                var tipId: String? = null
                var tip: Abr.Gray? = null
                if (p.tip.kind == Abr.TipKind.SAMPLED) {
                    val sm = f.samples[p.tip.sample] ?: throw Abr.Bad("falta la punta")
                    tipId = "${sm.id}|${p.tip.flipX}|${p.tip.flipY}"
                    if (tipId !in tipsSent) {
                        val n = tipSide(sm.w, sm.h)
                        tip = tipImage(sm.alpha(n * 2), sm.w, sm.h, p.tip.flipX, p.tip.flipY)
                    }
                }
                var grainId: String? = null
                var grain: Abr.Gray? = null
                p.texture?.let { t ->
                    val pat = f.patterns[t.id]
                    if (pat == null) { approx += "textura"; return@let }
                    grainId = "${pat.id}|${t.invert}|${t.brightness}|${t.contrast}"
                    if (grainId !in grainsSent) grain = grainImage(pat, t).first
                    // el grano se repite cada (lado guardado × escala) px: lo mismo que el patrón original con su escala
                    val k = pat.w.toFloat() / Abr.shrunk(pat.w, pat.h, GRAIN_MAX).first
                    s.grainScale = (t.scale * k).fin(1f).coerceIn(.05f, 10f)
                }
                val set = names.getOrPut(group) { HashSet() }
                var name = p.name.trim().ifEmpty { p.tip.name.trim() }.ifEmpty { "Pincel ${i + 1}" }.take(56)
                if (name in set) { var n = 2; while ("$name $n" in set) n++; name = "$name $n" }
                out(AbrBrush(name, group, kind, s, tip, grain, approx, tipId, grainId))
                set += name
                tipId?.let { tipsSent += it }
                grainId?.let { grainsSent += it }
            } catch (x: Abr.Bad) {
                skipped++
            } catch (x: RuntimeException) {
                skipped++
            }
        }
        progress(total, total)
        return skipped
    }

    /** Los ajustes de Trazo para el pincel [p] (sin las imágenes); lo que no tiene igual se anota en [approx]. */
    fun settings(p: Abr.Preset, approx: MutableSet<String> = HashSet()): Pair<BrushKind, BrushSettings> {
        val t = p.tip
        var size = t.size.takeIf { it.isFinite() && it > 0f } ?: 30f
        if (size > 500f) { approx += "tamaño"; size = 500f }
        val spacing = (if (t.spacingOn) t.spacing else .25f).takeIf { it.isFinite() }?.coerceIn(.01f, 10f) ?: .25f
        val s = BrushSettings(size = size.coerceAtLeast(1f), opacity = 1f, hardness = 1f, flow = 1f, smoothing = 15f,
            pressureSize = false, pressureOpacity = false, minSize = 1f, spacing = spacing)
        // Photoshop mide el ángulo al revés (positivo es antihorario); de -180 a 180
        val a = if (t.angle.isFinite()) -t.angle else 0f
        s.angle = ((a + 180f) % 360f + 360f) % 360f - 180f
        s.roundness = t.roundness.takeIf { it.isFinite() }?.coerceIn(.05f, 1f) ?: 1f
        when (t.kind) {
            Abr.TipKind.ROUND -> s.hardness = t.hardness.coerceIn(0f, 1f)
            Abr.TipKind.SAMPLED -> {}
            Abr.TipKind.BRISTLE -> { s.tip = "cerdas"; s.follow = true; approx += "cerdas" }
            Abr.TipKind.ERODIBLE -> { s.tip = if (t.shape == 3) "sq" else ""; s.hardness = t.hardness.coerceIn(0f, 1f); approx += "punta que se gasta" }
        }
        var kind = BrushKind.PAINT
        // forma: tamaño, giro, redondez
        p.size?.let { d ->
            when (d.control) {
                Abr.Dyn.PRESSURE, Abr.Dyn.TILT, Abr.Dyn.WHEEL -> {
                    s.pressureSize = true; s.minSize = p.minDiameter.coerceIn(0f, 1f)
                    if (d.control != Abr.Dyn.PRESSURE) approx += "inclinación"
                }
                Abr.Dyn.FADE -> { s.taperOut = fadeTaper(d.steps, spacing, size); approx += "desvanecer" }
            }
            s.sizeJitter = d.jitter.coerceIn(0f, 1f)
        }
        p.angle?.let { d ->
            when (d.control) {
                Abr.Dyn.DIRECTION, Abr.Dyn.INITIAL_DIRECTION -> s.follow = true
                Abr.Dyn.TILT, Abr.Dyn.WHEEL, Abr.Dyn.ROTATION, Abr.Dyn.INITIAL_ROTATION -> approx += "giro del lápiz"
            }
            s.rotJitter = d.jitter.coerceIn(0f, 1f)
        }
        if (p.roundness?.let { it.jitter > 0f || it.control != Abr.Dyn.OFF } == true) approx += "redondez variable"
        if (p.flipXJitter || p.flipYJitter) approx += "volteo al azar"
        // dispersión: Photoshop aparta hasta su % del diámetro; en Trazo, 1 = hasta 3 radios (1,5 diámetros)
        p.scatter?.let { d -> s.scatter = (d.jitter / 1.5f).coerceIn(0f, 1f) }
        s.count = p.count.coerceIn(1, 8)
        // transferencia: opacidad y flujo
        val op = p.opacity; val fl = p.flow
        if (op?.control == Abr.Dyn.PRESSURE || fl?.control == Abr.Dyn.PRESSURE ||
            op?.control == Abr.Dyn.TILT || fl?.control == Abr.Dyn.TILT) s.pressureOpacity = true
        s.jitter = max(op?.jitter ?: 0f, fl?.jitter ?: 0f).coerceIn(0f, 1f)
        // textura: profundidad → grano (la escala la pone quien tiene el patrón)
        p.texture?.let { tx ->
            val soft = tx.mode in setOf("Mltp", "Drkn", "Ovrl", "CDdg", "Nrml")
            s.grain = (tx.depth.coerceIn(0f, 1f) * (if (soft) .6f else .85f)).coerceIn(0f, 1f)
            s.grainScale = tx.scale.fin(1f).coerceIn(.05f, 10f)
        }
        var flowPs = 1f
        p.tool?.let { to ->
            s.opacity = to.opacity.coerceIn(.01f, 1f)
            flowPs = to.flow.coerceIn(.01f, 1f)
            to.smoothing?.let { s.smoothing = it.coerceIn(0f, 100f) }
            if (to.pressureSize && !s.pressureSize) { s.pressureSize = true; s.minSize = p.minDiameter.coerceIn(0f, 1f) }
            if (to.pressureOpacity) s.pressureOpacity = true
            when (to.kind) { "smudge" -> kind = BrushKind.SMUDGE; "mixer" -> approx += "mezclador" }
        }
        // Photoshop pone el flujo en cada estampa; la punta redonda de Trazo lo reparte en el diámetro (igual con
        // cualquier separación), así que se convierte para que cada estampa deje lo mismo
        s.flow = if (s.tip.isEmpty() && t.kind != Abr.TipKind.SAMPLED && flowPs < 1f) (1f - (1f - flowPs).pow(1f / spacing)).coerceIn(.01f, 1f)
        else flowPs
        if (p.dual) approx += "pincel doble"
        if (p.colorDynamics) approx += "color dinámico"
        if (p.wetEdges) approx += "bordes húmedos"
        if (p.buildUp) approx += "aerógrafo"
        if (p.noise) approx += "ruido"
        return kind to BrushJsonLimits.clamp(s)
    }

    /** «Desvanecer» en [steps] estampas: el afilado del final que mide más o menos lo mismo. */
    private fun fadeTaper(steps: Int, spacing: Float, size: Float): Float {
        val len = steps.coerceIn(1, 9999) * spacing * size
        return (len / (size * 6f + 30f)).coerceIn(.05f, 1f)
    }

    /**
     * La punta de Trazo: la imagen de Photoshop (con su tamaño original [w] × [h], que [a] puede traer achicado) centrada en
     * un cuadrado, con su lado mayor de borde a borde menos 1 px, y volteada como pide el pincel.
     */
    fun tipImage(a: Abr.Gray, w: Int, h: Int, flipX: Boolean, flipY: Boolean): Abr.Gray {
        val n = tipSide(w, h)
        val inner = n - 2
        // px de la imagen (achicada) por px de la punta
        val k = max(a.w, a.h).toFloat() / inner
        val dw = a.w / k; val dh = a.h / k
        val ox = (n - dw) / 2f; val oy = (n - dh) / 2f
        val out = ByteArray(n * n)
        fun at(x: Int, y: Int): Int {
            if (x < 0 || y < 0 || x >= a.w || y >= a.h) return 0
            val sx = if (flipX) a.w - 1 - x else x
            val sy = if (flipY) a.h - 1 - y else y
            return a.px[sy * a.w + sx].toInt() and 255
        }
        for (ty in 1 until n - 1) for (tx in 1 until n - 1) {
            val fx0 = (tx - ox) * k; val fy0 = (ty - oy) * k
            val v: Float
            if (k >= 1f) {
                // achicar: el promedio de lo que cubre el píxel
                val ix0 = floor(fx0).toInt(); val iy0 = floor(fy0).toInt()
                val ix1 = max(ix0 + 1, ceil(fx0 + k).toInt()); val iy1 = max(iy0 + 1, ceil(fy0 + k).toInt())
                var acc = 0; var c = 0
                for (yy in iy0 until iy1) for (xx in ix0 until ix1) { acc += at(xx, yy); c++ }
                v = acc.toFloat() / c
            } else {
                // agrandar: bilineal
                val fx = fx0 + k * .5f - .5f; val fy = fy0 + k * .5f - .5f
                val ix = floor(fx).toInt(); val iy = floor(fy).toInt(); val ux = fx - ix; val uy = fy - iy
                v = at(ix, iy) * (1 - ux) * (1 - uy) + at(ix + 1, iy) * ux * (1 - uy) + at(ix, iy + 1) * (1 - ux) * uy + at(ix + 1, iy + 1) * ux * uy
            }
            out[ty * n + tx] = (v + .5f).toInt().coerceIn(0, 255).toByte()
        }
        return Abr.Gray(n, n, out)
    }

    /**
     * El grano de un patrón: lo claro deja pasar la tinta y lo oscuro la frena, con el brillo y el contraste de la textura
     * (aproximados) y la inversión. Devuelve la imagen y cuánto se achicó (lado original / lado guardado).
     */
    fun grainImage(p: Abr.Pattern, t: Abr.Texture): Pair<Abr.Gray, Float> {
        val g = p.gray(GRAIN_MAX)
        val c = (1f + t.contrast / 100f).fin(1f).coerceIn(.2f, 3f)
        val b = t.brightness.fin(0f).coerceIn(-150f, 150f)
        val px = ByteArray(g.px.size) { i ->
            var v = ((g.px[i].toInt() and 255) - 128f) * c + 128f + b
            if (t.invert) v = 255f - v
            (v + .5f).toInt().coerceIn(0, 255).toByte()
        }
        return Abr.Gray(g.w, g.h, px) to p.w.toFloat() / g.w
    }
}

/** [d] si no es un número (NaN o infinito: un archivo dañado). */
internal fun Float.fin(d: Float) = if (isFinite()) this else d

/** Los rangos de los ajustes (los mismos que la app usa al leer un pincel de un archivo); lo que no es un número, lo de siempre. */
object BrushJsonLimits {
    fun clamp(b: BrushSettings): BrushSettings {
        b.size = b.size.fin(30f).coerceIn(1f, 500f); b.opacity = b.opacity.fin(1f).coerceIn(0f, 1f)
        b.hardness = b.hardness.fin(1f).coerceIn(0f, 1f); b.flow = b.flow.fin(1f).coerceIn(.01f, 1f)
        b.smoothing = b.smoothing.fin(15f).coerceIn(0f, 100f); b.spacing = b.spacing.fin(.25f).coerceIn(.01f, 10f)
        b.minSize = b.minSize.fin(.15f).coerceIn(0f, 1f); b.jitter = b.jitter.fin(0f).coerceIn(0f, 1f)
        b.grain = b.grain.fin(0f).coerceIn(0f, 1f); b.grainScale = b.grainScale.fin(1f).coerceIn(.05f, 10f)
        b.roundness = b.roundness.fin(1f).coerceIn(.05f, 1f); b.angle = b.angle.fin(0f).coerceIn(-360f, 360f)
        b.rotJitter = b.rotJitter.fin(0f).coerceIn(0f, 1f); b.scatter = b.scatter.fin(0f).coerceIn(0f, 1f)
        b.sizeJitter = b.sizeJitter.fin(0f).coerceIn(0f, 1f); b.count = b.count.coerceIn(1, 8)
        b.taperIn = b.taperIn.fin(0f).coerceIn(0f, 1f); b.taperOut = b.taperOut.fin(0f).coerceIn(0f, 1f)
        if (b.tip.length > 40) b.tip = ""
        if (b.grainImg.length > 40) b.grainImg = ""
        return b
    }
}
