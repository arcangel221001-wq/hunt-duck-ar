package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random
import javax.imageio.ImageIO

/** Los PNG que escribe la app los lee cualquiera, y no pierden nada. */
class PngTest {
    private fun write(px: ByteBuffer, w: Int, h: Int, opaque: Boolean = false, level: Int = 1) =
        ByteArrayOutputStream().also { Png.write(it, px, w, h, opaque, level) }.toByteArray()

    /** Lo lee otro programa y lo premultiplica como Android: vuelven a ser los mismos píxeles. */
    private fun read(png: ByteArray, w: Int, h: Int): ByteArray {
        val im = ImageIO.read(ByteArrayInputStream(png))!!
        assertEquals(w, im.width); assertEquals(h, im.height)
        val out = ByteArray(w * h * 4)
        val r = im.raster; val n = r.numBands; val p = IntArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            r.getPixel(x, y, p)
            val a = if (n == 4) p[3] else 255
            for (c in 0..2) out[(y * w + x) * 4 + c] = ((p[c] * a + 127) / 255).toByte()
            out[(y * w + x) * 4 + 3] = a.toByte()
        }
        return out
    }

    private fun some(w: Int, h: Int, seed: Long, opaque: Boolean = false): ByteBuffer {
        val r = Random(seed)
        val b = ByteBuffer.allocateDirect(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val a = if (opaque) 255 else when ((x / 5 + y / 3) % 4) { 0 -> 0; 1 -> 255; else -> r.nextInt(256) }
            repeat(3) { b.put((if (a == 0) 0 else if ((x / 5) % 2 == 0) a * 3 / 4 else r.nextInt(a + 1)).toByte()) }
            b.put(a.toByte())
        }
        b.flip(); return b
    }

    private fun bytes(b: ByteBuffer) = ByteArray(b.capacity()).also { b.duplicate().also { d -> d.rewind() }.get(it) }

    @Test fun vuelvenLosMismosPixeles() {
        for ((w, h) in listOf(1 to 1, 1 to 40, 37 to 1, 64 to 48, 301 to 199)) for (level in listOf(1, 6)) {
            val px = some(w, h, (w * h).toLong())
            assertArrayEquals("$w × $h", bytes(px), read(write(px, w, h, level = level), w, h))
        }
    }

    /** Todos los valores premultiplicados que puede haber. */
    @Test fun niUnoSolo() {
        val b = ByteBuffer.allocateDirect(256 * 256 * 4)
        for (a in 0..255) for (v in 0..255) { val p = minOf(v, a).toByte(); b.put(p); b.put(p); b.put((a - minOf(v, a)).toByte()); b.put(a.toByte()) }
        b.flip()
        assertArrayEquals(bytes(b), read(write(b, 256, 256), 256, 256))
    }

    @Test fun sinTransparencia() {
        val px = some(90, 70, 5, opaque = true)
        val png = write(px, 90, 70, opaque = true)
        assertArrayEquals(bytes(px), read(png, 90, 70))
        assertTrue(png.size < write(px, 90, 70).size)
    }

    /** Lo que se dibuja (líneas y manchas en un cuadro casi vacío) ocupa poco. */
    @Test fun unDibujoOcupaPoco() {
        val w = 800; val h = 600
        val b = ByteBuffer.allocateDirect(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val d = Math.abs(Math.hypot(x - 400.0, y - 300.0) - 200)
            val a = (255 * (4.0 - d).coerceIn(0.0, 1.0)).toInt()
            b.put((a * 40 / 255).toByte()); b.put((a * 60 / 255).toByte()); b.put((a * 90 / 255).toByte()); b.put(a.toByte())
        }
        b.flip()
        val size = write(b, w, h).size
        assertTrue("$size", size < 60_000)
        assertArrayEquals(bytes(b), read(write(b, w, h), w, h))
    }
}
