package io.github.arcangel221001wq.trazo.engine

import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Escribe un GIF animado de [w] × [h] en [out], que queda abierto. [forever]: vuelve a empezar solo. [clear]: tiene partes transparentes; si
 * no, de cada cuadro se guarda solo lo que cambió. Cada cuadro tiene sus propios colores (hasta 255): si no alcanzan, se eligen los que más
 * se parecen y se mezclan de a puntos.
 */
class Gif(private val out: OutputStream, private val w: Int, private val h: Int, forever: Boolean, private val clear: Boolean) {
    /** Lo que se vio por última vez (0xRRGGBB, o [NONE]): así se sabe qué cambió. */
    private var last: IntArray? = null
    private var now = IntArray(w * h)
    /** El cuadro que espera: su duración se conoce cuando llega uno distinto. */
    private var held: Held? = null
    private class Held(val area: IRect, val colors: IntArray, val dots: ByteArray, var cs: Int)

    init {
        require(w in 1..65535 && h in 1..65535)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        two(w); two(h); out.write(0x70); out.write(0); out.write(0)
        if (forever) { out.write(byteArrayOf(0x21, 0xFF.toByte(), 11)); out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII)); out.write(byteArrayOf(3, 1, 0, 0, 0)) }
    }

    /** Agrega un cuadro que se ve por [cs] centésimas de segundo. [px]: RGBA premultiplicado, la fila 0 arriba. */
    fun add(px: ByteBuffer, cs: Int) {
        if (cs <= 0) return
        val src = px.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN).also { it.rewind() }.asIntBuffer()
        for (i in now.indices) {
            val v = src.get(i); val a = v ushr 24
            now[i] = if (a < 128) NONE else if (a == 255) (v and 255 shl 16) or (v and 0xFF00) or (v ushr 16 and 255)
                else (min(255, (v and 255) * 255 / a) shl 16) or (min(255, (v ushr 8 and 255) * 255 / a) shl 8) or min(255, (v ushr 16 and 255) * 255 / a)
        }
        val was = last
        val area = changed(was)
        val wait = held
        if (area.empty && wait != null) { wait.cs += cs; return }
        wait?.let(::write)
        // siempre hay un cuadro: si no hay nada que ver, un punto transparente
        held = pick(if (area.empty) IRect(0, 0, 1, 1) else area, if (clear) null else was).let { (c, d, r) -> Held(r, c, d, cs) }
        val t = was ?: IntArray(w * h)
        last = now; now = t
    }

    fun finish() { held?.let(::write); held = null; out.write(0x3B); out.flush() }

    /** Dónde hay algo que escribir: lo que es distinto de [was] o, si hay transparencias, todo lo que se ve (nada, si es igual). */
    private fun changed(was: IntArray?): IRect {
        if (was != null && now.contentEquals(was)) return IRect.EMPTY
        var x0 = w; var y0 = h; var x1 = 0; var y1 = 0
        for (y in 0 until h) for (x in 0 until w) {
            val c = now[y * w + x]
            if (if (clear || was == null) c != NONE else c != was[y * w + x]) { if (x < x0) x0 = x; if (x >= x1) x1 = x + 1; if (y < y0) y0 = y; y1 = y + 1 }
        }
        // cambió, y ya no queda nada a la vista
        return if (x1 <= x0) IRect(0, 0, 1, 1) else IRect(x0, y0, x1, y1)
    }

    // ---------- los colores ----------

    /** Los colores de [r] y cuál va en cada punto. Lo que no cambió desde [was] queda transparente, y se sigue viendo lo de antes. */
    private fun pick(r: IRect, was: IntArray?): Triple<IntArray, ByteArray, IRect> {
        val n = r.w * r.h
        val c = IntArray(n)
        for (y in 0 until r.h) for (x in 0 until r.w) { val i = (r.y0 + y) * w + r.x0 + x; c[y * r.w + x] = if (was != null && now[i] == was[i]) NONE else now[i] }
        val dots = ByteArray(n)
        // si son pocos, van todos tal cual
        val exact = HashMap<Int, Int>()
        for (v in c) if (v != NONE && v !in exact) { exact[v] = exact.size; if (exact.size > MOST) break }
        if (exact.size <= MOST) {
            var k = NONE; var d = 0
            for (i in 0 until n) { val v = c[i]; if (v == NONE) { dots[i] = CLEAR; continue }; if (v != k) { k = v; d = exact[v]!! }; dots[i] = d.toByte() }
            val all = IntArray(exact.size); for ((v, i) in exact) all[i] = v
            return Triple(all, dots, r)
        }
        val all = Palette.of(c, MOST)
        val near = Nearest(all)
        // lo que le falta (o le sobra) a cada punto se reparte entre los que siguen, yendo y viniendo para que no se marquen líneas
        var a = IntArray((r.w + 2) * 3); var b = IntArray((r.w + 2) * 3)
        for (y in 0 until r.h) {
            val step = if (y and 1 == 0) 1 else -1
            var x = if (step > 0) 0 else r.w - 1
            b.fill(0)
            while (x in 0 until r.w) {
                val i = y * r.w + x; val v = c[i]; val e = (x + 1) * 3
                if (v == NONE) dots[i] = CLEAR else {
                    val cr = ((v shr 16 and 255) + (a[e] shr 4)).coerceIn(0, 255); val cg = ((v shr 8 and 255) + (a[e + 1] shr 4)).coerceIn(0, 255); val cb = ((v and 255) + (a[e + 2] shr 4)).coerceIn(0, 255)
                    val k = near.of(cr, cg, cb); val p = all[k]
                    dots[i] = k.toByte()
                    // (tres cuartos del error: con todo, los colores planos se ensucian)
                    val f = 3 * step
                    for (j in 0 until 3) {
                        val d = (when (j) { 0 -> cr - (p shr 16 and 255); 1 -> cg - (p shr 8 and 255); else -> cb - (p and 255) }) * 3 / 4
                        a[e + f + j] += d * 7; b[e - f + j] += d * 3; b[e + j] += d * 5; b[e + f + j] += d
                    }
                }
                x += step
            }
            val t = a; a = b; b = t
        }
        return Triple(all, dots, r)
    }

    /** El color más parecido de [all] (se recuerda lo que ya se buscó). */
    private class Nearest(private val all: IntArray) {
        private val seen = ShortArray(1 shl 18) { -1 }
        fun of(r: Int, g: Int, b: Int): Int {
            val key = (r shr 2 shl 12) or (g shr 2 shl 6) or (b shr 2)
            val s = seen[key].toInt()
            if (s >= 0) return s
            var best = 0; var far = Int.MAX_VALUE
            for (i in all.indices) { val d = Palette.far(all[i], r, g, b); if (d < far) { far = d; best = i } }
            seen[key] = best.toShort()
            return best
        }
    }

    // ---------- el archivo ----------

    private fun two(v: Int) { out.write(v and 255); out.write(v shr 8 and 255) }

    private fun write(f: Held) {
        var bits = 1
        while (1 shl bits < f.colors.size + 1) bits++
        val clearAt = (1 shl bits) - 1
        // cuánto dura; qué queda debajo del que sigue: lo mismo o, si hay transparencias, nada
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, ((if (clear) 2 else 1) shl 2 or 1).toByte()))
        two(min(65535, f.cs)); out.write(clearAt); out.write(0)
        out.write(0x2C); two(f.area.x0); two(f.area.y0); two(f.area.w); two(f.area.h); out.write(0x80 or (bits - 1))
        for (i in 0 until (1 shl bits)) { val c = if (i < f.colors.size) f.colors[i] else 0; out.write(c shr 16); out.write(c shr 8); out.write(c) }
        val least = max(2, bits)
        out.write(least)
        for (i in f.dots.indices) if (f.dots[i] == CLEAR) f.dots[i] = clearAt.toByte()
        Lzw(out).run { write(f.dots, least) }
        out.write(0)
    }

    /** La compresión de los GIF: cada secuencia nueva de puntos se guarda en una tabla, y después se nombra con un solo número. */
    private class Lzw(private val out: OutputStream) {
        private val block = ByteArray(255); private var used = 0
        private var acc = 0; private var have = 0
        private fun byte(v: Int) { block[used++] = v.toByte(); if (used == 255) flush() }
        private fun flush() { if (used > 0) { out.write(used); out.write(block, 0, used); used = 0 } }
        private fun code(v: Int, size: Int) { acc = acc or (v shl have); have += size; while (have >= 8) { byte(acc and 255); acc = acc ushr 8; have -= 8 } }

        fun write(px: ByteArray, least: Int) {
            val reset = 1 shl least; val end = reset + 1
            // una secuencia es otra que ya está más un punto: se la busca por las dos cosas
            val keys = IntArray(SLOTS) { -1 }; val codes = ShortArray(SLOTS)
            var size = least + 1; var next = end + 1
            code(reset, size)
            var cur = px[0].toInt() and 255
            for (i in 1 until px.size) {
                val p = px[i].toInt() and 255
                val key = cur shl 8 or p
                var s = (key * -1640531527) ushr 19
                while (keys[s] != key && keys[s] != -1) s = s + 1 and SLOTS - 1
                if (keys[s] == key) { cur = codes[s].toInt(); continue }
                code(cur, size)
                if (next < 4096) {
                    keys[s] = key; codes[s] = next.toShort()
                    if (next == 1 shl size) size++
                    next++
                } else {
                    code(reset, size)
                    keys.fill(-1); size = least + 1; next = end + 1
                }
                cur = p
            }
            code(cur, size); code(end, size)
            if (have > 0) byte(acc and 255)
            flush()
        }
        private companion object { const val SLOTS = 1 shl 13 }
    }

    companion object {
        /** Transparente. */
        private const val NONE = -1
        /** Los colores que entran en un cuadro: 256, menos el transparente. */
        private const val MOST = 255
        private const val CLEAR: Byte = -1

        /**
         * Cuánto dura cada cuadro, en centésimas de segundo: [ticks] tiempos cada uno, a [fps] por segundo. Un GIF no puede guardar 1/12 de
         * segundo justo: lo que falta en uno se suma en otro, y al final dura lo mismo. Los que durarían menos de 2 centésimas quedan en 0 (se
         * saltan): los programas los mostrarían en cámara lenta.
         */
        fun times(ticks: List<Int>, fps: Int): IntArray {
            var t = 0L; var said = 0
            return IntArray(ticks.size) { i ->
                t += ticks[i]
                val end = ((t * 200 + fps) / (2 * fps)).toInt()
                if (end - said < 2) 0 else (end - said).also { said = end }
            }
        }
    }
}

/** Elige los colores que mejor representan a muchos. */
internal object Palette {
    /** Qué tan distinto es [c] de ([r], [g], [b]): el ojo nota más los cambios de verde. */
    fun far(c: Int, r: Int, g: Int, b: Int): Int { val x = (c shr 16 and 255) - r; val y = (c shr 8 and 255) - g; val z = (c and 255) - b; return 3 * x * x + 6 * y * y + 2 * z * z }

    /** Un grupo de colores parecidos: del lugar [from] al [to] de la lista. */
    private class Group(val from: Int, val to: Int) { var spread = 0.0; var axis = 0; var cut = -1 }

    /** Hasta [most] colores para los de [px] (los negativos no cuentan). Se parte una y otra vez el grupo de colores más disparejo. */
    fun of(px: IntArray, most: Int): IntArray {
        // los colores, juntados de a 8 parecidos por lado: cuántos puntos hay de cada uno, y su promedio
        val n = IntArray(1 shl 15); val sum = Array(3) { LongArray(1 shl 15) }
        for (v in px) if (v >= 0) {
            val r = v shr 16 and 255; val g = v shr 8 and 255; val b = v and 255
            val k = (r shr 3 shl 10) or (g shr 3 shl 5) or (b shr 3)
            n[k]++; sum[0][k] += r.toLong(); sum[1][k] += g.toLong(); sum[2][k] += b.toLong()
        }
        var at = n.indices.filter { n[it] > 0 }.toIntArray()
        fun mean(j: Int, k: Int) = sum[j][k].toDouble() / n[k]
        /** Cómo conviene partir [g]: el eje y el lugar donde las dos mitades quedan más parejas. */
        fun study(g: Group) {
            if (g.to - g.from < 2) return
            for (j in 0 until 3) {
                val s = at.copyOfRange(g.from, g.to).sortedBy { mean(j, it) }
                var count = 0.0; var total = 0.0; var square = 0.0
                for (k in s) { val m = mean(j, k); count += n[k]; total += m * n[k]; square += m * m * n[k] }
                var c = 0.0; var t = 0.0
                for (i in 0 until s.size - 1) {
                    c += n[s[i]]; t += mean(j, s[i]) * n[s[i]]
                    // lo que baja la diferencia con el promedio si se corta aquí
                    val gain = (t * t / c + (total - t) * (total - t) / (count - c) - total * total / count) * WEIGHT[j]
                    if (gain > g.spread) { g.spread = gain; g.axis = j; g.cut = i + 1 }
                }
            }
        }
        val groups = ArrayList<Group>()
        groups.add(Group(0, at.size).also(::study))
        while (groups.size < most) {
            val g = groups.maxBy { it.spread }
            if (g.cut < 0) break
            val s = at.copyOfRange(g.from, g.to).sortedBy { mean(g.axis, it) }
            for (i in s.indices) at[g.from + i] = s[i]
            groups.remove(g)
            groups.add(Group(g.from, g.from + g.cut).also(::study)); groups.add(Group(g.from + g.cut, g.to).also(::study))
        }
        return IntArray(groups.size) { i ->
            val g = groups[i]; var c = 0L; val t = LongArray(3)
            for (x in g.from until g.to) { val k = at[x]; c += n[k]; for (j in 0 until 3) t[j] += sum[j][k] }
            ((t[0] + c / 2) / c shl 16 or ((t[1] + c / 2) / c shl 8) or ((t[2] + c / 2) / c)).toInt()
        }
    }
    private val WEIGHT = doubleArrayOf(3.0, 6.0, 2.0)
}
