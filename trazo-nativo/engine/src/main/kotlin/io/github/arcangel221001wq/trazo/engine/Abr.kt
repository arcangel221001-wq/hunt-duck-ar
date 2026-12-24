package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Pinceles de Photoshop (.abr). Lee las versiones 1 y 2 (Photoshop 6 y anteriores: una lista de puntas) y de la 6 a la 10
 * (Photoshop 7 en adelante, por secciones «8BIM»): las puntas muestreadas («samp»), los ajustes de cada pincel («desc»,
 * un descriptor de Photoshop), los patrones de textura («patt») y las carpetas («phry»).
 *
 * Las imágenes no se decodifican al leer: [Sample.alpha] y [Pattern.gray] lo hacen de a una (y achican mientras leen),
 * así un archivo con cientos de puntas grandes no llena la memoria. Lo que está fuera de lugar se salta: un pincel roto
 * no impide leer los demás ([File.skipped] cuenta los que se perdieron). Solo [Bad] sale de [read], y solo si el archivo
 * no es un .abr o no se puede leer nada.
 */
object Abr {
    /** Puntas de hasta 10 000 px por lado (Photoshop llega a 5000). */
    const val MAX_SAMPLE = 10_000
    const val MAX_PATTERN = 30_000
    /** Píxeles de un patrón o de uno de sus canales (un archivo dañado no puede pedir más). */
    const val MAX_PIXELS = 100_000_000L

    class Bad(msg: String) : Exception(msg)

    /** Una imagen gris (fila 0 arriba). */
    class Gray(val w: Int, val h: Int, val px: ByteArray)

    /** El tamaño de una imagen de [w] × [h] achicada (de a cuadros enteros) hasta que su lado mayor mida como mucho [maxSide]. */
    fun shrunk(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val f = max(1, (max(w, h) + maxSide - 1) / maxSide)
        return (w + f - 1) / f to (h + f - 1) / f
    }

    // ---------- lo que trae el archivo ----------

    /**
     * Un control de Photoshop (de qué depende un ajuste): 0 nada, 1 desvanecer en [steps] pasos, 2 presión, 3 inclinación,
     * 4 rueda del lápiz, 5 dirección inicial, 6 dirección, 7 giro inicial, 8 giro. [jitter] y [min]: 0..1.
     */
    class Dyn(val control: Int, val steps: Int, val jitter: Float, val min: Float) {
        companion object {
            const val OFF = 0; const val FADE = 1; const val PRESSURE = 2; const val TILT = 3; const val WHEEL = 4
            const val INITIAL_DIRECTION = 5; const val DIRECTION = 6; const val INITIAL_ROTATION = 7; const val ROTATION = 8
        }
    }

    enum class TipKind { ROUND, SAMPLED, BRISTLE, ERODIBLE }

    /**
     * La punta: redonda calculada (con [hardness]), una imagen ([sample]), cerdas o una que se gasta. [size] en px,
     * [angle] en grados (como en Photoshop: positivo es antihorario), [roundness] y [spacing] 0..1 (la separación, del
     * diámetro; [spacingOn] = false es «sin espaciado»). [shape]: la forma de las cerdas o de la punta que se gasta.
     */
    class Tip(val kind: TipKind, val size: Float, val angle: Float, val roundness: Float, val hardness: Float,
              val spacing: Float, val spacingOn: Boolean, val flipX: Boolean, val flipY: Boolean, val sample: String?,
              val name: String = "", val shape: Int = 0)

    /** La textura del pincel: el patrón [id], su escala (1 = 100 %), su profundidad (0..1) y cómo se mezcla. */
    class Texture(val id: String, val name: String, val scale: Float, val depth: Float, val invert: Boolean,
                  val brightness: Float, val contrast: Float, val mode: String, val eachTip: Boolean)

    /** Opciones de la herramienta guardadas con el pincel (no siempre vienen). [opacity], [flow]: 0..1. */
    class Tool(val kind: String, val opacity: Float, val flow: Float, val smoothing: Float?, val pressureSize: Boolean,
               val pressureOpacity: Boolean)

    /** Un pincel (un «preajuste» de Photoshop): la punta y todas sus dinámicas. null = esa parte está apagada. */
    class Preset(
        val name: String, val tip: Tip,
        val size: Dyn?, val minDiameter: Float, val angle: Dyn?, val roundness: Dyn?, val minRoundness: Float,
        val flipXJitter: Boolean, val flipYJitter: Boolean,
        val scatter: Dyn?, val bothAxes: Boolean, val count: Int, val countJitter: Float,
        val texture: Texture?, val dual: Boolean, val colorDynamics: Boolean,
        val opacity: Dyn?, val flow: Dyn?,
        val wetEdges: Boolean, val noise: Boolean, val buildUp: Boolean, val tool: Tool?,
    ) {
        /** Carpetas del panel de Photoshop donde está (de afuera hacia adentro). */
        var groups: List<String> = emptyList()
            internal set
    }

    /** Una punta muestreada: [w] × [h], todavía sin decodificar. */
    class Sample internal constructor(val id: String, val w: Int, val h: Int, private val depth: Int, private val rle: Boolean,
                                       private val src: ByteBuffer, private val pos: Int, private val end: Int) {
        /**
         * El alfa (255 = tinta), achicado (promedio por cuadros) hasta que el lado mayor mida como mucho [maxSide]. Los
         * datos que faltan (archivo cortado) quedan vacíos.
         */
        fun alpha(maxSide: Int = 4096): Gray {
            val f = max(1, (max(w, h) + maxSide - 1) / maxSide)
            val ow = (w + f - 1) / f; val oh = (h + f - 1) / f
            // con decimales de 16 bits y puntas enormes, la suma de un cuadro no entra en un Int
            val sum = LongArray(ow * oh); val cnt = IntArray(ow * oh)
            val bpp = depth / 8
            val rowBytes = w * bpp
            val row = ByteArray(rowBytes)
            var maxV = 0
            val inp = In(src, pos, end)
            val rows = Rows(inp, h, rowBytes, rle)
            for (y in 0 until h) {
                rows.next(row)
                val o = (y / f) * ow
                for (x in 0 until w) {
                    val v = if (bpp == 1) row[x].toInt() and 255
                    else ((row[2 * x].toInt() and 255) shl 8) or (row[2 * x + 1].toInt() and 255)
                    if (v > maxV) maxV = v
                    val i = o + x / f
                    sum[i] += v; cnt[i]++
                }
            }
            // 16 bits: Photoshop usa 0..32768 (si hay valores más altos, es el rango entero)
            val k = if (bpp == 1) 1.0 else if (maxV > 32768) 255.0 / 65535.0 else 255.0 / 32768.0
            val px = ByteArray(ow * oh) { i -> if (cnt[i] == 0) 0 else (sum[i].toDouble() / cnt[i] * k + .5).toInt().coerceIn(0, 255).toByte() }
            return Gray(ow, oh, px)
        }
    }

    /** Un patrón (textura) con su nombre, todavía sin decodificar. [mode]: 1 gris, 2 indexado, 3 RGB, 4 CMYK. */
    class Pattern internal constructor(val id: String, val name: String, val w: Int, val h: Int, val mode: Int,
                                        private val palette: ByteArray?, private val channels: List<Channel>) {
        internal class Channel(val target: Int, val depth: Int, val rle: Boolean, val x: Int, val y: Int, val w: Int, val h: Int,
                               val src: ByteBuffer, val pos: Int, val end: Int)

        /** Lo claro del patrón (0..255), achicado hasta que el lado mayor mida como mucho [maxSide]. */
        fun gray(maxSide: Int = 1024): Gray {
            val f = max(1, (max(w, h) + maxSide - 1) / maxSide)
            val ow = (w + f - 1) / f; val oh = (h + f - 1) / f
            val cnt = IntArray(ow * oh)
            for (y in 0 until h) { val o = (y / f) * ow; for (x in 0 until w) cnt[o + x / f]++ }
            // la luz es lineal en R, G y B: cada canal suma con su peso, aunque lleguen por separado
            val wt = when (mode) { 3, 4 -> floatArrayOf(.299f, .587f, .114f, 0f); else -> floatArrayOf(1f) }
            val nc = when (mode) { 3 -> 3; 4 -> 4; else -> 1 }
            val lum = FloatArray(ow * oh)
            // CMYK: el negro multiplica (se guarda invertido: 255 = sin tinta, igual que C, M e Y)
            val black = if (mode == 4) FloatArray(ow * oh) else null
            val palLum = palette?.let { p -> FloatArray(256) { j -> .299f * (p[j * 3].toInt() and 255) + .587f * (p[j * 3 + 1].toInt() and 255) + .114f * (p[j * 3 + 2].toInt() and 255) } }
            val filled = BooleanArray(nc)
            for (c in channels) {
                if (c.target >= nc || filled[c.target]) continue
                filled[c.target] = true
                val bpv = c.depth / 8
                val row = ByteArray(c.w * bpv)
                val rows = Rows(In(c.src, c.pos, c.end), c.h, row.size, c.rle)
                val k = wt.getOrElse(c.target) { 0f }
                val toK = c.target == 3 && black != null
                for (yy in 0 until c.h) {
                    rows.next(row)
                    val y = c.y + yy
                    if (y < 0 || y >= h) continue
                    val o = (y / f) * ow
                    for (xx in 0 until c.w) {
                        val x = c.x + xx
                        if (x < 0 || x >= w) continue
                        val v = when (bpv) {
                            1 -> row[xx].toInt() and 255
                            2 -> ((((row[2 * xx].toInt() and 255) shl 8) or (row[2 * xx + 1].toInt() and 255)) * 2 + 257) / 514
                            else -> {
                                val bits = ((row[4 * xx].toInt() and 255) shl 24) or ((row[4 * xx + 1].toInt() and 255) shl 16) or
                                    ((row[4 * xx + 2].toInt() and 255) shl 8) or (row[4 * xx + 3].toInt() and 255)
                                (java.lang.Float.intBitsToFloat(bits) * 255f + .5f).toInt().coerceIn(0, 255)
                            }
                        }
                        val i = o + x / f
                        when {
                            toK -> black!![i] += v.toFloat()
                            palLum != null -> lum[i] += palLum[v]
                            else -> lum[i] += k * v
                        }
                    }
                }
            }
            // un canal de color que no vino cuenta como blanco
            for (c in 0 until min(nc, 3)) if (!filled[c]) { val k = wt.getOrElse(c) { 0f } * 255f; for (i in lum.indices) lum[i] += k * cnt[i] }
            val px = ByteArray(ow * oh) { i ->
                val n = max(1, cnt[i])
                var l = lum[i] / n
                if (black != null) l *= (if (filled[3]) black[i] / n else 255f) / 255f
                (l + .5f).toInt().coerceIn(0, 255).toByte()
            }
            return Gray(ow, oh, px)
        }
    }

    /** Lo leído: los pinceles (en el orden del archivo) y las imágenes que usan. */
    class File(val version: Int, val presets: List<Preset>, val samples: Map<String, Sample>, val patterns: Map<String, Pattern>,
               val skipped: Int)

    // ---------- lectura ----------

    /** Lee un .abr. [b]: el archivo entero (puede ser un archivo mapeado en memoria). */
    fun read(b: ByteBuffer): File {
        val buf = b.duplicate().order(ByteOrder.BIG_ENDIAN)
        buf.position(0)
        val inp = In(buf, 0, buf.limit())
        if (buf.limit() < 4) throw Bad("archivo vacío")
        val version = inp.u16()
        return when {
            version == 1 || version == 2 -> legacy(inp, version)
            // 6, 7, 9 y 10 son las que se conocen; otra versión con secciones «8BIM» se lee igual
            version in KNOWN || (version in 3..99 && sigAt(buf, 4, "8BIM")) -> sections(inp, version)
            else -> throw Bad("no es un archivo de pinceles (versión $version)")
        }
    }

    private val KNOWN = setOf(6, 7, 9, 10)

    private fun sigAt(b: ByteBuffer, at: Int, sig: String): Boolean =
        at >= 0 && at + 4 <= b.limit() && (0 until 4).all { (b.get(at + it).toInt() and 255) == sig[it].code }

    fun read(bytes: ByteArray): File = read(ByteBuffer.wrap(bytes))

    /** Los primeros bytes de un archivo ([head], al menos 8) parecen los de un .abr. */
    fun looksLike(head: ByteArray): Boolean {
        if (head.size < 8) return false
        fun u16(i: Int) = ((head[i].toInt() and 255) shl 8) or (head[i + 1].toInt() and 255)
        val v = u16(0)
        return when {
            // la cantidad y el tipo del primero (calculado o muestreado)
            v == 1 || v == 2 -> u16(2) in 1..5000 && u16(4) in 1..2
            // las demás: la versión, la subversión (cualquiera) y la primera sección
            else -> v in 3..99 && String(head, 4, 4, Charsets.ISO_8859_1) == "8BIM"
        }
    }

    /** Versiones 1 y 2: la cantidad de pinceles y cada uno con su tipo (1 calculado, 2 muestreado), su largo y sus datos. */
    private fun legacy(inp: In, version: Int): File {
        val count = inp.u16()
        val presets = ArrayList<Preset>()
        val samples = LinkedHashMap<String, Sample>()
        var skipped = 0
        for (i in 0 until count) {
            if (inp.pos + 6 > inp.end) { skipped += count - i; break }
            val type = inp.u16()
            val size = inp.u32()
            val end = inp.pos + size
            if (end > inp.end) {
                // archivo cortado: si ni el primero entra, no es un .abr
                if (presets.isEmpty() && i == 0) throw Bad("pincel fuera del archivo")
                skipped += count - i; break
            }
            val e = inp.sub(end.toInt())
            try {
                when (type) {
                    1 -> {
                        e.skip(4)
                        val spacing = e.u16(); val diameter = e.u16(); val roundness = e.u16(); val angle = e.i16(); val hardness = e.u16()
                        presets += plain("", Tip(TipKind.ROUND, diameter.toFloat(), angle.toFloat(), roundness / 100f, hardness / 100f,
                            spacing / 100f, spacing != 0, false, false, null))
                    }
                    2 -> {
                        e.skip(4)
                        val spacing = e.u16()
                        val name = if (version == 2) e.utf16() else ""
                        e.skip(1 + 8)
                        val id = "brush-${i + 1}"
                        val s = sampleAt(e, id)
                        samples[id] = s
                        presets += plain(name, Tip(TipKind.SAMPLED, max(s.w, s.h).toFloat(), 0f, 1f, 1f, spacing / 100f, spacing != 0,
                            false, false, id, name))
                    }
                    else -> {
                        if (i == 0) throw Bad("tipo de pincel $type")
                        skipped++
                    }
                }
            } catch (x: Bad) {
                if (i == 0 && presets.isEmpty() && type != 1 && type != 2) throw x
                skipped++
            } catch (x: RuntimeException) {
                skipped++
            }
            inp.pos = end.toInt()
        }
        if (presets.isEmpty() && count > 0) throw Bad("no se pudo leer ningún pincel")
        return File(version, presets, samples, emptyMap(), skipped)
    }

    /** Un pincel sin dinámicas (versiones viejas, o un .abr sin la sección de ajustes). */
    private fun plain(name: String, tip: Tip) = Preset(name, tip, null, 0f, null, null, .25f, false, false, null, false, 1, 0f,
        null, false, false, null, null, false, false, false, null)

    /** Versiones 6 a 10: la subversión (1 o 2) y secciones «8BIM» + tipo + largo. */
    private fun sections(inp: In, version: Int): File {
        val minor = inp.u16()
        // cada muestra trae antes de su imagen 10 bytes (subversión 1) o 264 (2); con otra subversión se prueban las dos
        val knownMinor = minor == 1 || minor == 2
        var head = if (minor == 1) 10 else 264
        val samples = LinkedHashMap<String, Sample>()
        val patterns = LinkedHashMap<String, Pattern>()
        var descs: List<Any?>? = null
        var hierarchy: List<Any?>? = null
        var skipped = 0
        var anySection = false
        while (inp.pos + 12 <= inp.end) {
            val sig = inp.sig()
            if (sig != "8BIM") { if (!anySection) throw Bad("no es un archivo de pinceles"); break }
            anySection = true
            val type = inp.sig()
            val size = inp.u32()
            val end = min(inp.pos.toLong() + size, inp.end.toLong()).toInt()
            val sec = inp.sub(end)
            try {
                when (type) {
                    "samp" -> while (sec.pos + 4 <= end) {
                        var len = sec.u32()
                        while (len % 4 != 0L) len++
                        val bEnd = min(sec.pos.toLong() + len, end.toLong()).toInt()
                        try {
                            val e = sec.sub(bEnd)
                            val id = e.pascal()
                            val at = e.pos
                            samples[id] = try {
                                e.skip(head); sampleAt(e, id)
                            } catch (x: Exception) {
                                if (knownMinor) throw x
                                // la otra forma; si con esa sale, las siguientes también la usan
                                val other = if (head == 10) 264 else 10
                                e.pos = at; e.skip(other)
                                sampleAt(e, id).also { head = other }
                            }
                        } catch (x: Bad) { skipped++ } catch (x: RuntimeException) { skipped++ }
                        sec.pos = bEnd
                    }
                    "desc" -> {
                        if (sec.u32() != 16L) throw Bad("versión del descriptor")
                        descs = DescReader(sec).descriptor(0).list("Brsh")
                    }
                    "patt" -> while (sec.pos + 4 <= end) {
                        var len = sec.u32()
                        while (len % 4 != 0L) len++
                        val pEnd = min(sec.pos.toLong() + len, end.toLong()).toInt()
                        try { pattern(sec.sub(pEnd))?.let { patterns[it.id] = it } } catch (x: Bad) { } catch (x: RuntimeException) { }
                        sec.pos = pEnd
                    }
                    "phry" -> {
                        if (sec.u32() != 16L) throw Bad("versión del descriptor")
                        hierarchy = DescReader(sec).descriptor(0).list("hierarchy")
                    }
                }
            } catch (x: Bad) {
                if (type == "desc") descs = null
            } catch (x: RuntimeException) {
                if (type == "desc") descs = null
            }
            // la siguiente sección empieza alineada a 4 bytes; algunos archivos no rellenan: se busca su firma cerca
            inp.pos = end
            if (!sigAt(inp.b, inp.pos, "8BIM")) {
                val near = (inp.pos..min(inp.end - 4, inp.pos + 16)).firstOrNull { sigAt(inp.b, it, "8BIM") }
                inp.pos = near ?: min((inp.pos + 3) and 3.inv(), inp.end)
            }
        }
        if (!anySection) throw Bad("no es un archivo de pinceles")

        val presets = ArrayList<Preset>()
        val byIndex = ArrayList<Preset?>()
        val d = descs
        if (d != null) {
            for (o in d) {
                val p = (o as? Desc)?.let { runCatching { preset(it) }.getOrNull() }
                // una punta que no está en el archivo: ese pincel no se puede usar
                val ok = p != null && (p.tip.sample == null || p.tip.sample in samples)
                if (ok) presets += p!! else skipped++
                byIndex += if (ok) p else null
            }
        } else {
            // sin ajustes (o ilegibles): cada punta, con lo de Photoshop por omisión
            for (s in samples.values) presets += plain("", Tip(TipKind.SAMPLED, max(s.w, s.h).toFloat(), 0f, 1f, 1f, .25f, true,
                false, false, s.id))
        }
        hierarchy?.let { h ->
            val open = ArrayList<String>()
            var i = 0
            for (item in h) {
                val g = item as? Desc ?: continue
                when (g.cls) {
                    "Grup" -> open += (g.str("Nm  ") ?: "").trim()
                    "groupEnd" -> if (open.isNotEmpty()) open.removeAt(open.size - 1)
                    "preset" -> { byIndex.getOrNull(i)?.groups = open.filter { it.isNotEmpty() }; i++ }
                }
            }
        }
        if (presets.isEmpty() && skipped > 0) throw Bad("no se pudo leer ningún pincel")
        return File(version, presets, samples, patterns, skipped)
    }

    /** Límites, bits, compresión y el lugar de los datos de una punta. */
    private fun sampleAt(e: In, id: String): Sample {
        val top = e.i32(); val left = e.i32(); val bottom = e.i32(); val right = e.i32()
        val h = bottom.toLong() - top; val w = right.toLong() - left
        if (w <= 0 || h <= 0 || w > MAX_SAMPLE || h > MAX_SAMPLE) throw Bad("tamaño de punta")
        val depth = e.i16()
        val comp = e.u8()
        if (depth != 8 && depth != 16) throw Bad("bits de la punta")
        if (comp != 0 && comp != 1) throw Bad("compresión de la punta")
        val rowBytes = w * depth / 8
        // crudo: todos los datos; RLE: al menos el largo de cada fila
        val need = if (comp == 0) h * rowBytes else h * 2
        if (e.pos + need > e.end) throw Bad("datos de la punta")
        return Sample(id, w.toInt(), h.toInt(), depth, comp == 1, e.b, e.pos, e.end)
    }

    /** Un patrón: el mismo formato que en los PSD (versión 1, modo, nombre, id y una lista de canales). */
    private fun pattern(e: In): Pattern? {
        if (e.u32() != 1L) throw Bad("versión del patrón")
        val mode = e.i32()
        e.skip(4) // alto y ancho (los de verdad vienen más abajo)
        val name = e.utf16()
        val id = e.pascal()
        var palette: ByteArray? = null
        if (mode == 2) {
            palette = e.bytes(256 * 3)
            // algunos programas dejan 4 bytes más después de la paleta
            if (e.pos + 4 <= e.end && e.b.getInt(e.pos) != 3) e.skip(4)
        }
        if (mode != 1 && mode != 2 && mode != 3 && mode != 4 && mode != 8) throw Bad("modo del patrón $mode")
        if (e.u32() != 3L) throw Bad("versión de los canales")
        e.skip(4)
        val top = e.i32(); val left = e.i32(); val bottom = e.i32(); val right = e.i32()
        val count = e.i32()
        val wl = right.toLong() - left; val hl = bottom.toLong() - top
        if (wl <= 0 || hl <= 0 || wl > MAX_PATTERN || hl > MAX_PATTERN || wl * hl > MAX_PIXELS || count < 0 || count > 64)
            throw Bad("tamaño del patrón")
        val w = wl.toInt(); val h = hl.toInt()
        val color = when (mode) { 3 -> 3; 4 -> 4; else -> 1 }
        val channels = ArrayList<Pattern.Channel>()
        var ch = 0
        var i = 0
        while (i < count + 2 && e.pos + 4 <= e.end) {
            i++
            if (e.u32() == 0L) continue
            val len = e.u32()
            if (len == 0L) continue
            if (len < 23 || e.pos + len > e.end) throw Bad("canal del patrón")
            val cEnd = (e.pos + len).toInt()
            val depth1 = e.i32()
            val ct = e.i32(); val cl = e.i32(); val cb = e.i32(); val cr = e.i32()
            val depth2 = e.u16()
            val comp = e.u8()
            val depth = if (depth2 == 8 || depth2 == 16 || depth2 == 32) depth2 else depth1
            val target = if (ch < color) ch else -1
            ch++
            val cw = cr.toLong() - cl; val chh = cb.toLong() - ct
            if (target >= 0 && (depth == 8 || depth == 16 || depth == 32) && (comp == 0 || comp == 1) &&
                cw in 1..MAX_PATTERN && chh in 1..MAX_PATTERN && cw * chh <= MAX_PIXELS &&
                cl.toLong() - left in -MAX_PATTERN..MAX_PATTERN && ct.toLong() - top in -MAX_PATTERN..MAX_PATTERN) {
                channels += Pattern.Channel(target, depth, comp == 1, cl - left, ct - top, cw.toInt(), chh.toInt(), e.b, e.pos, cEnd)
            }
            e.pos = cEnd
        }
        if (channels.isEmpty()) return null
        return Pattern(id, name, w, h, if (mode == 8) 1 else mode, palette, channels)
    }

    // ---------- ajustes de cada pincel ----------

    private fun dyn(d: Desc?): Dyn? = d?.let { Dyn(it.int("bVTy", 0), it.int("fStp", 25), it.pct("jitter", 0f), it.pct("Mnm ", 0f)) }

    private fun tipOf(d: Desc): Tip {
        val size = d.num("Dmtr")?.toFloat() ?: 30f
        val angle = d.num("Angl")?.toFloat() ?: 0f
        val roundness = d.pct("Rndn", 1f)
        val spacing = d.pct("Spcn", .25f)
        val spacingOn = d.bool("Intr", true)
        val fx = d.bool("flipX"); val fy = d.bool("flipY")
        return when (d.cls) {
            "sampledBrush" -> Tip(TipKind.SAMPLED, size, angle, roundness, 1f, spacing, spacingOn, fx, fy,
                d.str("sampledData") ?: throw Bad("punta sin imagen"), d.str("Nm  ") ?: "")
            "dBrush" -> Tip(TipKind.BRISTLE, size, angle, 1f, 1f, spacing, spacingOn, fx, fy, null, "", d.int("Shp ", 0))
            "dTips" -> Tip(TipKind.ERODIBLE, size, angle, 1f, d.pct("dtipsHardness", 1f), spacing, spacingOn, fx, fy, null, "",
                d.int("dtipsType", 0))
            // la calculada y cualquier otra que tenga diámetro: redonda
            else -> Tip(TipKind.ROUND, size, angle, roundness, d.pct("Hrdn", 1f), spacing, spacingOn, fx, fy, null)
        }
    }

    private fun preset(d: Desc): Preset {
        val tip = tipOf(d.obj("Brsh") ?: throw Bad("pincel sin punta"))
        val shape = d.bool("useTipDynamics")
        val scatter = d.bool("useScatter")
        val tex = d.obj("Txtr")
        val texture = if (d.bool("useTexture") && tex != null) Texture(
            tex.str("Idnt") ?: "", tex.str("Nm  ") ?: "", d.pct("textureScale", 1f), d.pct("textureDepth", 1f), d.bool("InvT"),
            d.num("textureBrightness")?.toFloat() ?: 0f, d.num("textureContrast")?.toFloat() ?: 0f,
            (d["textureBlendMode"] as? String)?.substringAfter('.') ?: "Mltp", d.bool("TxtC")) else null
        val paint = d.bool("usePaintDynamics")
        val dual = d.obj("dualBrush")?.bool("useDualBrush") == true
        val to = d.obj("toolOptions")
        val tool = to?.let {
            val kind = when (it.cls) { "MixB" -> "mixer"; "SmTl" -> "smudge"; else -> "brush" }
            Tool(kind, (it.num("Opct") ?: 100.0).toFloat() / 100f, (it.num("flow") ?: 100.0).toFloat() / 100f,
                if (it.bool("smoothing")) (it.num("smoothingValue") ?: 10.0).toFloat() else null,
                it.bool("usePressureOverridesSize"), it.bool("usePressureOverridesOpacity"))
        }
        return Preset(
            name = d.str("Nm  ") ?: "", tip = tip,
            size = if (shape) dyn(d.obj("szVr")) ?: Dyn(0, 25, 0f, 0f) else null,
            minDiameter = if (shape) d.pct("minimumDiameter", 0f) else 0f,
            angle = if (shape) dyn(d.obj("angleDynamics")) else null,
            roundness = if (shape) dyn(d.obj("roundnessDynamics")) else null,
            minRoundness = d.pct("minimumRoundness", .25f),
            flipXJitter = shape && d.bool("flipX"), flipYJitter = shape && d.bool("flipY"),
            // la dispersión es el «jitter» de su control; si no está, la de la separación del pincel (convertidores viejos)
            scatter = if (scatter) (dyn(d.obj("scatterDynamics")) ?: Dyn(0, 25, 0f, 0f)).let { sd ->
                val alt = d.pct("Spcn", 0f)
                if (sd.jitter <= 0f && alt > 0f) Dyn(sd.control, sd.steps, alt, sd.min) else sd
            } else null,
            bothAxes = scatter && d.bool("bothAxes"),
            count = if (scatter) (d.num("Cnt ") ?: 1.0).toInt().coerceIn(1, 16) else 1,
            countJitter = if (scatter) dyn(d.obj("countDynamics"))?.jitter ?: 0f else 0f,
            texture = texture, dual = dual, colorDynamics = d.bool("useColorDynamics"),
            opacity = if (paint) dyn(d.obj("opVr")) else null, flow = if (paint) dyn(d.obj("prVr")) else null,
            wetEdges = d.bool("Wtdg"), noise = d.bool("Nose"), buildUp = d.bool("Rpt "), tool = tool,
        )
    }

    // ---------- descriptores de Photoshop ----------

    /** Un valor con unidad («#Prc» por ciento, «#Ang» grados, «#Pxl» píxeles…). */
    class Units(val unit: String, val v: Double)

    /** Un descriptor: su clase y sus valores (Desc, listas, números, textos, Units, enumerados «tipo.valor»). */
    class Desc(val cls: String, val items: Map<String, Any?>) {
        operator fun get(k: String) = items[k]
        fun obj(k: String) = items[k] as? Desc
        fun list(k: String) = items[k] as? List<*>
        fun str(k: String) = items[k] as? String
        fun bool(k: String, d: Boolean = false) = items[k] as? Boolean ?: d
        fun num(k: String): Double? = when (val v = items[k]) {
            is Units -> v.v; is Double -> v; is Int -> v.toDouble(); is Long -> v.toDouble(); else -> null
        }
        fun int(k: String, d: Int) = num(k)?.toInt() ?: d
        /** Un porcentaje como fracción (25 % → 0,25); los que llegan sin unidad también se toman como por ciento. */
        fun pct(k: String, d: Float): Float = num(k)?.let { (it / 100.0).toFloat() }?.takeIf { !it.isNaN() } ?: d
    }

    private class DescReader(val inp: In) {
        private var nodes = 0

        fun descriptor(depth: Int): Desc {
            inp.utf16()
            val cls = inp.idOrKey()
            val n = inp.i32()
            if (n < 0 || n > 1_000_000) throw Bad("descriptor")
            val m = LinkedHashMap<String, Any?>()
            for (i in 0 until n) {
                val key = inp.idOrKey()
                m[key] = value(inp.sig(), depth + 1)
            }
            return Desc(cls, m)
        }

        private fun value(type: String, depth: Int): Any? {
            if (depth > 100) throw Bad("descriptor anidado")
            if (++nodes > 5_000_000) throw Bad("descriptor enorme")
            return when (type) {
                "Objc", "GlbO" -> descriptor(depth)
                "VlLs" -> {
                    val n = inp.i32()
                    if (n < 0 || n > inp.end - inp.pos) throw Bad("lista")
                    val l = ArrayList<Any?>(min(n, 4096))
                    for (i in 0 until n) l += value(inp.sig(), depth + 1)
                    l
                }
                "doub" -> inp.f64()
                "UntF" -> Units(inp.sig(), inp.f64())
                "UnFl" -> Units(inp.sig(), inp.f32().toDouble())
                "TEXT" -> inp.utf16()
                "enum" -> { val t = inp.idOrKey(); "$t.${inp.idOrKey()}" }
                "long" -> inp.i32()
                "comp" -> inp.i64()
                "bool" -> inp.u8() != 0
                "type", "GlbC" -> { inp.utf16(); inp.idOrKey() }
                "alis", "tdta", "Pth " -> { inp.skip(inp.len()); null }
                "obj " -> { reference(); null }
                "ObAr" -> { objectArray(); null }
                else -> throw Bad("tipo de valor $type")
            }
        }

        private fun cls() { inp.utf16(); inp.idOrKey() }

        private fun reference() {
            val n = inp.i32()
            if (n < 0 || n > 10_000) throw Bad("referencia")
            for (i in 0 until n) {
                when (val t = inp.sig()) {
                    "prop" -> { cls(); inp.idOrKey() }
                    "Clss" -> cls()
                    "Enmr" -> { cls(); inp.idOrKey(); inp.idOrKey() }
                    "rele" -> { cls(); inp.skip(4) }
                    "Idnt", "indx" -> inp.skip(4)
                    "name" -> { cls(); inp.utf16() }
                    else -> throw Bad("referencia $t")
                }
            }
        }

        private fun objectArray() {
            inp.skip(4); inp.utf16(); inp.idOrKey()
            val n = inp.i32()
            if (n < 0 || n > 100_000) throw Bad("lista de objetos")
            for (i in 0 until n) {
                inp.idOrKey(); inp.skip(8)
                val c = inp.i32()
                if (c < 0) throw Bad("lista de objetos")
                inp.skip(c * 8)
            }
        }
    }

    // ---------- bytes ----------

    /** Filas de una imagen, crudas o en RLE (PackBits; primero el largo de cada fila en 2 bytes). */
    private class Rows(inp: In, private val h: Int, private val rowBytes: Int, rle: Boolean) {
        private val end = inp.end
        private val d: ByteBuffer = inp.b.duplicate()
        private val lens = if (rle) IntArray(h) { if (inp.pos + 2 <= inp.end) inp.u16() else 0 } else null
        private var p = inp.pos.toLong()
        private var y = 0
        private var rleBuf = ByteArray(0)

        /** La fila siguiente en [row] (lo que falta en el archivo queda en 0). */
        fun next(row: ByteArray) {
            java.util.Arrays.fill(row, 0.toByte())
            val lens = lens
            if (lens == null) {
                val n = min(rowBytes.toLong(), max(0L, end.toLong() - p)).toInt()
                if (n > 0) { d.position(p.toInt()); d.get(row, 0, n) }
                p += rowBytes
                return
            }
            val len = if (y < h) lens[y] else 0
            y++
            val n = min(len.toLong(), max(0L, end.toLong() - p)).toInt()
            if (n <= 0) { p += len; return }
            if (rleBuf.size < n) rleBuf = ByteArray(max(n, rleBuf.size * 2))
            val src = rleBuf
            d.position(p.toInt()); d.get(src, 0, n)
            p += len
            var i = 0
            var x = 0
            while (i < n && x < rowBytes) {
                val hd = src[i++].toInt() and 255
                if (hd > 128) {
                    if (i >= n) break
                    val v = src[i++]
                    val k = min(257 - hd, rowBytes - x)
                    java.util.Arrays.fill(row, x, x + k, v)
                    x += k
                } else if (hd < 128) {
                    val k = minOf(hd + 1, rowBytes - x, n - i)
                    System.arraycopy(src, i, row, x, k)
                    i += k; x += k
                }
            }
        }
    }

    /** Lectura big-endian con límites: leer fuera de [end] es un [Bad], nunca un cuelgue. */
    internal class In(val b: ByteBuffer, var pos: Int, val end: Int) {
        fun sub(e: Int) = In(b, pos, min(e, end))
        private fun need(n: Long) { if (n < 0 || pos + n > end) throw Bad("datos fuera del archivo") }
        fun u8(): Int { need(1); return b.get(pos++).toInt() and 255 }
        fun u16(): Int { need(2); val v = b.getShort(pos).toInt() and 0xFFFF; pos += 2; return v }
        fun i16(): Int { need(2); val v = b.getShort(pos).toInt(); pos += 2; return v }
        fun i32(): Int { need(4); val v = b.getInt(pos); pos += 4; return v }
        fun u32(): Long = i32().toLong() and 0xFFFFFFFFL
        fun i64(): Long { need(8); val v = b.getLong(pos); pos += 8; return v }
        fun f32(): Float { need(4); val v = b.getFloat(pos); pos += 4; return v }
        fun f64(): Double { need(8); val v = b.getDouble(pos); pos += 8; return v }
        fun skip(n: Int) { need(n.toLong()); pos += n }
        fun bytes(n: Int): ByteArray { need(n.toLong()); val a = ByteArray(n); val d = b.duplicate(); d.position(pos); d.get(a); pos += n; return a }
        /** Un largo (4 bytes) que entra en lo que queda. */
        fun len(): Int { val n = i32(); if (n < 0 || pos + n.toLong() > end) throw Bad("largo"); return n }
        fun ascii(n: Int): String {
            need(n.toLong())
            val s = CharArray(n) { (b.get(pos + it).toInt() and 255).toChar() }
            pos += n
            return String(s)
        }
        fun sig() = ascii(4)
        fun pascal() = ascii(u8())
        /** Una clave: 4 letras si el largo es 0; si no, ese texto. */
        fun idOrKey(): String { val n = i32(); if (n < 0 || n > 100_000) throw Bad("clave"); return ascii(if (n == 0) 4 else n) }
        /** Texto UTF-16 con su largo (en letras) adelante; sin el 0 del final. */
        fun utf16(): String {
            val n = i32()
            if (n < 0 || pos + 2L * n > end) throw Bad("texto")
            val c = CharArray(n) { b.getChar(pos + 2 * it) }
            pos += 2 * n
            var k = n
            while (k > 0 && c[k - 1] == '\u0000') k--
            return String(c, 0, k)
        }
    }
}
