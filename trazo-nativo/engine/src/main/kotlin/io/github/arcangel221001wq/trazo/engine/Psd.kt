package io.github.arcangel221001wq.trazo.engine

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.text.Normalizer

/**
 * Una capa para el PSD. Los píxeles se piden de a una capa (RGBA premultiplicado, fila 0 arriba, w×h×4) para no
 * tener todas en memoria; [solid] es una capa de un solo color (el color de fondo).
 */
class PsdLayer(
    val name: String, val opacity: Float, val visible: Boolean, val blend: Blend, val clip: Boolean, val lockAlpha: Boolean,
    val pixels: (() -> ByteBuffer?)? = null, val solid: Int? = null, val mask: (() -> ByteBuffer?)? = null, val maskOn: Boolean = true,
)

/**
 * Escribe un PSD (Photoshop, versión 1, RGB de 8 bits) con sus capas: nombre, opacidad, visibilidad, modo de fusión,
 * máscara de recorte, bloqueo alfa y máscara de capa; más la imagen combinada y la resolución. Los canales van con RLE
 * (PackBits) y recortados al contenido de cada capa.
 */
object Psd {
    fun write(out: OutputStream, w: Int, h: Int, dpi: Float, layers: List<PsdLayer>, composite: () -> ByteBuffer, tmp: File) {
        class Ch(val id: Int, val len: Long)
        class Rec(val l: PsdLayer, val top: Int, val left: Int, val bottom: Int, val right: Int, val chs: List<Ch>, val hasMask: Boolean)
        val recs = ArrayList<Rec>()
        // 1) los datos de los canales, capa por capa, a un archivo temporal (los tamaños van antes, en los registros)
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 1 shl 16)).use { d ->
            for (l in layers) {
                val px = l.pixels?.invoke()
                val solid = l.solid
                var x0 = 0; var y0 = 0; var x1 = 0; var y1 = 0
                if (solid != null) { x1 = w; y1 = h }
                else if (px != null) bounds(px, w, h)?.let { b -> x0 = b[0]; y0 = b[1]; x1 = b[2]; y1 = b[3] }
                val rw = x1 - x0; val rh = y1 - y0
                val chs = ArrayList<Ch>()
                for (c in intArrayOf(-1, 0, 1, 2)) {
                    if (rw <= 0 || rh <= 0) { d.writeShort(0); chs += Ch(c, 2); continue }
                    d.writeShort(1)
                    val len = rle(d, rh, rw) { y, row ->
                        if (solid != null) {
                            val v = if (c == -1) 255 else (solid shr (16 - 8 * c)) and 255
                            row.fill(v.toByte(), 0, rw)
                        } else channelRow(px!!, w, x0, y0 + y, rw, c, row)
                    }
                    chs += Ch(c, 2 + len)
                }
                val mk = l.mask?.invoke()
                if (mk != null) {
                    d.writeShort(1)
                    val len = rle(d, h, w) { y, row -> for (x in 0 until w) row[x] = mk.get((y * w + x) * 4 + 3) }
                    chs += Ch(-2, 2 + len)
                }
                recs += Rec(l, y0, x0, y1, x1, chs, mk != null)
            }
        }
        // 2) los registros de las capas
        val recBytes = java.io.ByteArrayOutputStream()
        DataOutputStream(recBytes).use { r ->
            for (rec in recs) {
                val l = rec.l
                r.writeInt(rec.top); r.writeInt(rec.left); r.writeInt(rec.bottom); r.writeInt(rec.right)
                r.writeShort(rec.chs.size)
                for (c in rec.chs) { r.writeShort(c.id); r.writeInt(c.len.toInt()) }
                r.writeBytes("8BIM"); r.writeBytes(blendKey(l.blend))
                r.writeByte((l.opacity.coerceIn(0f, 1f) * 255f + .5f).toInt())
                r.writeByte(if (l.clip) 1 else 0)
                r.writeByte((if (l.lockAlpha) 1 else 0) or (if (!l.visible) 2 else 0) or 8)
                r.writeByte(0)
                val extra = java.io.ByteArrayOutputStream()
                DataOutputStream(extra).use { x ->
                    if (rec.hasMask) {
                        x.writeInt(20)
                        x.writeInt(0); x.writeInt(0); x.writeInt(h); x.writeInt(w)
                        x.writeByte(0); x.writeByte(if (l.maskOn) 0 else 2); x.writeShort(0)
                    } else x.writeInt(0)
                    x.writeInt(0) // rangos de fusión
                    val n = asciiName(l.name)
                    x.writeByte(n.size); x.write(n)
                    var pad = (1 + n.size) % 4; if (pad != 0) pad = 4 - pad
                    repeat(pad) { x.writeByte(0) }
                    // el nombre completo (con acentos)
                    val u = l.name.take(255)
                    x.writeBytes("8BIM"); x.writeBytes("luni"); x.writeInt(4 + 2 * u.length); x.writeInt(u.length)
                    for (ch in u) x.writeChar(ch.code)
                }
                r.writeInt(extra.size()); extra.writeTo(r)
            }
        }
        val chanLen = tmp.length()
        var infoLen = 2L + recBytes.size() + chanLen
        val infoPad = ((4 - infoLen % 4) % 4).toInt()
        infoLen += infoPad

        val o = DataOutputStream(out)
        // cabecera
        o.writeBytes("8BPS"); o.writeShort(1); repeat(6) { o.writeByte(0) }
        o.writeShort(3); o.writeInt(h); o.writeInt(w); o.writeShort(8); o.writeShort(3)
        // modo de color: nada
        o.writeInt(0)
        // recursos: la resolución (ppp)
        o.writeInt(28)
        o.writeBytes("8BIM"); o.writeShort(0x03ED); o.writeShort(0); o.writeInt(16)
        val fixed = (dpi.coerceIn(1f, 30000f) * 65536f).toInt()
        o.writeInt(fixed); o.writeShort(1); o.writeShort(1); o.writeInt(fixed); o.writeShort(1); o.writeShort(1)
        // capas y máscaras
        o.writeInt((4 + infoLen + 4).toInt())
        o.writeInt(infoLen.toInt())
        o.writeShort(recs.size)
        recBytes.writeTo(o)
        BufferedInputStream(FileInputStream(tmp), 1 shl 16).use { it.copyTo(o, 1 shl 16) }
        repeat(infoPad) { o.writeByte(0) }
        o.writeInt(0) // máscara global
        // imagen combinada (sobre blanco si no hay papel)
        val comp = composite()
        o.writeShort(1)
        val row = ByteArray(w); val enc = ByteArray(w + w / 128 + 4)
        for (c in 0..2) for (y in 0 until h) { compRow(comp, w, y, c, row); o.writeShort(packBits(row, w, enc)) }
        for (c in 0..2) for (y in 0 until h) { compRow(comp, w, y, c, row); o.write(enc, 0, packBits(row, w, enc)) }
        o.flush()
    }

    fun blendKey(b: Blend) = when (b) {
        Blend.NORMAL -> "norm"; Blend.MULTIPLY -> "mul "; Blend.SCREEN -> "scrn"; Blend.OVERLAY -> "over"; Blend.DARKEN -> "dark"
        Blend.LIGHTEN -> "lite"; Blend.DODGE -> "div "; Blend.BURN -> "idiv"; Blend.SOFT -> "sLit"; Blend.HARD -> "hLit"
        Blend.DIFFERENCE -> "diff"; Blend.EXCLUSION -> "smud"; Blend.HUE -> "hue "; Blend.SATURATION -> "sat "; Blend.COLOR -> "colr"
        Blend.LUMINOSITY -> "lum "
    }

    /** Nombre en ASCII para el campo viejo (sin acentos); el completo va en «luni». */
    private fun asciiName(s: String): ByteArray {
        val t = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        return t.map { if (it.code in 32..126) it.code.toByte() else '_'.code.toByte() }.take(255).toByteArray()
    }

    /** Rectángulo con alfa > 0: x0, y0, x1, y1 (o null si la capa está vacía). */
    fun bounds(px: ByteBuffer, w: Int, h: Int): IntArray? {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) {
            var any = false
            val base = y * w * 4 + 3
            for (x in 0 until w) if (px.get(base + x * 4).toInt() != 0) { any = true; if (x < x0) x0 = x; break }
            if (!any) continue
            for (x in w - 1 downTo 0) if (px.get(base + x * 4).toInt() != 0) { if (x > x1) x1 = x; break }
            if (y < y0) y0 = y
            y1 = y
        }
        return if (x1 < 0) null else intArrayOf(x0, y0, x1 + 1, y1 + 1)
    }

    /** Una fila de un canal de capa, sin premultiplicar (c = -1 es el alfa). */
    private fun channelRow(px: ByteBuffer, w: Int, x0: Int, y: Int, n: Int, c: Int, row: ByteArray) {
        var i = (y * w + x0) * 4
        if (c == -1) { for (x in 0 until n) { row[x] = px.get(i + 3); i += 4 }; return }
        for (x in 0 until n) {
            val a = px.get(i + 3).toInt() and 255
            row[x] = if (a == 0) 0 else if (a == 255) px.get(i + c) else (((px.get(i + c).toInt() and 255) * 255 + a / 2) / a).coerceAtMost(255).toByte()
            i += 4
        }
    }

    /** Una fila de la imagen combinada sobre blanco. */
    private fun compRow(px: ByteBuffer, w: Int, y: Int, c: Int, row: ByteArray) {
        var i = y * w * 4
        for (x in 0 until w) {
            val a = px.get(i + 3).toInt() and 255
            row[x] = ((px.get(i + c).toInt() and 255) + 255 - a).coerceIn(0, 255).toByte()
            i += 4
        }
    }

    /** Escribe un canal con RLE: primero el largo de cada fila y después las filas. Devuelve los bytes escritos. */
    private inline fun rle(d: DataOutputStream, rows: Int, cols: Int, get: (Int, ByteArray) -> Unit): Long {
        val row = ByteArray(cols); val enc = ByteArray(cols + cols / 128 + 4)
        for (y in 0 until rows) { get(y, row); d.writeShort(packBits(row, cols, enc)) }
        var total = 2L * rows
        for (y in 0 until rows) { get(y, row); val n = packBits(row, cols, enc); d.write(enc, 0, n); total += n }
        return total
    }

    /** PackBits: tiradas de bytes iguales (2..128) y tramos literales (1..128). */
    fun packBits(src: ByteArray, n: Int, out: ByteArray): Int {
        var i = 0; var o = 0
        while (i < n) {
            var run = 1
            while (i + run < n && run < 128 && src[i + run] == src[i]) run++
            if (run >= 2) {
                out[o++] = (1 - run).toByte(); out[o++] = src[i]; i += run
            } else {
                val start = i; var lit = 0
                while (i < n && lit < 128) {
                    if (i + 2 < n && src[i] == src[i + 1] && src[i] == src[i + 2]) break
                    i++; lit++
                }
                out[o++] = (lit - 1).toByte()
                System.arraycopy(src, start, out, o, lit); o += lit
            }
        }
        return o
    }

    /** Lo contrario de [packBits] (para las pruebas). */
    fun unpackBits(src: ByteArray, off: Int, len: Int, out: ByteArray, n: Int) {
        var i = off; var o = 0
        while (i < off + len && o < n) {
            val h = src[i++].toInt()
            if (h >= 0) { System.arraycopy(src, i, out, o, h + 1); i += h + 1; o += h + 1 }
            else if (h != -128) { val v = src[i++]; repeat(1 - h) { out[o++] = v } }
        }
    }
}
