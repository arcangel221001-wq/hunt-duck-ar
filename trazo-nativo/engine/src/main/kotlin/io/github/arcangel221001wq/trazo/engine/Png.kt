package io.github.arcangel221001wq.trazo.engine

import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs

/**
 * Escribe imágenes PNG: rápido (los cuadros de una animación se guardan mientras se dibuja) y sin perder nada, porque al leerlo los
 * píxeles premultiplicados vuelven a ser los mismos.
 */
object Png {
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /**
     * Escribe [px] (RGBA premultiplicado de [w] × [h], fila 0 arriba) en [out], que queda abierto. [opaque]: no tiene transparencia (el
     * alfa no se guarda). [level]: cuánto comprimir, de 1 (lo más rápido) a 9.
     */
    fun write(out: OutputStream, px: ByteBuffer, w: Int, h: Int, opaque: Boolean = false, level: Int = 1) {
        val src = px.duplicate().also { it.rewind() }
        require(w > 0 && h > 0 && src.remaining() >= w * h * 4) { "$w × $h" }
        out.write(SIGNATURE)
        val head = ByteBuffer.allocate(13).putInt(w).putInt(h).put(8).put(if (opaque) 2 else 6).put(0).put(0).put(0)
        chunk(out, "IHDR", head.array(), 13)
        val n = if (opaque) 3 else 4
        val row = ByteArray(w * 4)
        // la fila (sin premultiplicar) y la de arriba, y las dos maneras de escribirla: como diferencia con el píxel de al lado o con el de arriba
        var now = ByteArray(w * n); var up = ByteArray(w * n)
        val bySide = ByteArray(w * n + 1).also { it[0] = 1 }
        val byUp = ByteArray(w * n + 1).also { it[0] = 2 }
        val def = Deflater(level)
        val buf = ByteArray(1 shl 15)
        fun drain() { while (true) { val k = def.deflate(buf); if (k <= 0) return; chunk(out, "IDAT", buf, k) } }
        try {
            for (y in 0 until h) {
                src.get(row)
                if (opaque) { var j = 0; for (i in row.indices step 4) { now[j++] = row[i]; now[j++] = row[i + 1]; now[j++] = row[i + 2] } }
                else straight(row, now)
                var side = 0; var above = 0
                for (i in now.indices) {
                    val v = now[i].toInt()
                    val a = v - (if (i >= n) now[i - n].toInt() else 0)
                    val b = v - up[i]
                    bySide[i + 1] = a.toByte(); byUp[i + 1] = b.toByte()
                    side += abs(a.toByte().toInt()); above += abs(b.toByte().toInt())
                }
                def.setInput(if (above < side) byUp else bySide)
                while (!def.needsInput()) { val k = def.deflate(buf); if (k <= 0) break; chunk(out, "IDAT", buf, k) }
                val t = up; up = now; now = t
            }
            def.finish()
            drain()
        } finally { def.end() }
        chunk(out, "IEND", buf, 0)
    }

    /** De premultiplicado a lo que se guarda en un PNG. */
    private fun straight(row: ByteArray, to: ByteArray) {
        for (i in row.indices step 4) {
            val a = row[i + 3].toInt() and 255
            if (a == 255) { to[i] = row[i]; to[i + 1] = row[i + 1]; to[i + 2] = row[i + 2] }
            else if (a == 0) { to[i] = 0; to[i + 1] = 0; to[i + 2] = 0 }
            else for (c in i until i + 3) to[c] = minOf(255, ((row[c].toInt() and 255) * 255 + a / 2) / a).toByte()
            to[i + 3] = a.toByte()
        }
    }

    private fun chunk(out: OutputStream, type: String, data: ByteArray, n: Int) {
        val t = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().also { it.update(t); it.update(data, 0, n) }.value.toInt()
        int(out, n); out.write(t); out.write(data, 0, n); int(out, crc)
    }

    private fun int(out: OutputStream, v: Int) { out.write(v ushr 24); out.write(v ushr 16); out.write(v ushr 8); out.write(v) }
}
