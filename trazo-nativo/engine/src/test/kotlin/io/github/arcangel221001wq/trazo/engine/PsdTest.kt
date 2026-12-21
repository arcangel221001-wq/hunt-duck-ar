package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PsdTest {
    private fun buf(w: Int, h: Int, f: (Int, Int) -> IntArray): ByteBuffer {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        for (y in 0 until h) for (x in 0 until w) { val p = f(x, y); for (k in 0..3) b.put(p[k].toByte()) }
        b.position(0); return b
    }

    @Test fun packBitsIdaYVuelta() {
        val r = java.util.Random(7)
        for (n in listOf(1, 2, 3, 127, 128, 129, 300, 1000)) for (kind in 0..3) {
            val src = ByteArray(n) { i -> when (kind) { 0 -> 5; 1 -> r.nextInt(256).toByte().toInt(); 2 -> (i / 7) % 3; else -> if (i % 50 < 25) 0 else r.nextInt(3) }.toByte() }
            val enc = ByteArray(n + n / 128 + 4)
            val len = Psd.packBits(src, n, enc)
            val back = ByteArray(n)
            Psd.unpackBits(enc, 0, len, back, n)
            assertArrayEquals("n=$n tipo=$kind", src, back)
        }
    }

    @Test fun psdConCapas() {
        val w = 40; val h = 30
        // capa 1: un cuadrado rojo al 50 % (premultiplicado) en 10..20 × 5..15
        val l1 = buf(w, h) { x, y -> if (x in 10 until 20 && y in 5 until 15) intArrayOf(128, 0, 0, 128) else intArrayOf(0, 0, 0, 0) }
        // capa 2: vacía
        val l2 = buf(w, h) { _, _ -> intArrayOf(0, 0, 0, 0) }
        val mask = buf(w, h) { x, _ -> val v = if (x < 20) 255 else 0; intArrayOf(v, v, v, v) }
        val comp = buf(w, h) { x, y -> if (x in 10 until 20 && y in 5 until 15) intArrayOf(255, 127, 127, 255) else intArrayOf(255, 255, 255, 255) }
        val layers = listOf(
            PsdLayer("Color de fondo", 1f, true, Blend.NORMAL, false, false, solid = 0xFFFFFF),
            PsdLayer("Capa ñandú", .5f, true, Blend.MULTIPLY, false, true, pixels = { l1 }, mask = { mask }, maskOn = false),
            PsdLayer("Vacía", 1f, false, Blend.SCREEN, true, false, pixels = { l2 }),
        )
        val tmp = File.createTempFile("psd", ".tmp")
        val out = ByteArrayOutputStream()
        Psd.write(out, w, h, 300f, layers, { comp }, tmp)
        tmp.delete()
        val bytes = out.toByteArray()
        File("build/test-out").mkdirs(); File("build/test-out/prueba.psd").writeBytes(bytes)

        val d = DataInputStream(bytes.inputStream())
        fun str(n: Int) = String(ByteArray(n).also { d.readFully(it) }, Charsets.ISO_8859_1)
        assertEquals("8BPS", str(4)); assertEquals(1, d.readShort().toInt()); d.skipBytes(6)
        assertEquals(3, d.readShort().toInt()); assertEquals(h, d.readInt()); assertEquals(w, d.readInt())
        assertEquals(8, d.readShort().toInt()); assertEquals(3, d.readShort().toInt())
        assertEquals(0, d.readInt())
        val resLen = d.readInt(); assertEquals("8BIM", str(4)); assertEquals(0x03ED, d.readShort().toInt()); d.skipBytes(resLen - 6)
        val lmLen = d.readInt()
        val infoLen = d.readInt()
        assertTrue(infoLen % 2 == 0 && lmLen == infoLen + 8)
        val info = ByteArray(infoLen).also { d.readFully(it) }
        assertEquals(0, d.readInt()) // máscara global
        val top = d
        run {
        val d = DataInputStream(info.inputStream())
        fun str(n: Int) = String(ByteArray(n).also { d.readFully(it) }, Charsets.ISO_8859_1)
        assertEquals(3, d.readShort().toInt())
        class R(val t: Int, val l: Int, val b: Int, val r: Int, val chs: List<Pair<Int, Int>>, val key: String, val op: Int, val clip: Int, val flags: Int, val name: String)
        val recs = ArrayList<R>()
        repeat(3) {
            val t = d.readInt(); val l = d.readInt(); val b = d.readInt(); val r = d.readInt()
            val n = d.readShort().toInt()
            val chs = (0 until n).map { d.readShort().toInt() to d.readInt() }
            assertEquals("8BIM", str(4)); val key = str(4)
            val op = d.readUnsignedByte(); val clip = d.readUnsignedByte(); val flags = d.readUnsignedByte(); d.readByte()
            val extra = d.readInt()
            val x = ByteArray(extra).also { d.readFully(it) }
            val xd = DataInputStream(x.inputStream())
            val ml = xd.readInt(); xd.skipBytes(ml); val bl = xd.readInt(); xd.skipBytes(bl)
            val pl = xd.readUnsignedByte(); xd.skipBytes(pl); var pad = (1 + pl) % 4; if (pad != 0) pad = 4 - pad; xd.skipBytes(pad)
            assertEquals("8BIM", String(ByteArray(4).also { xd.readFully(it) })); assertEquals("luni", String(ByteArray(4).also { xd.readFully(it) }))
            xd.readInt(); val cnt = xd.readInt()
            val name = String(CharArray(cnt) { xd.readChar() })
            recs += R(t, l, b, r, chs, key, op, clip, flags, name)
        }
        assertEquals(listOf("Color de fondo", "Capa ñandú", "Vacía"), recs.map { it.name })
        assertEquals(listOf("norm", "mul ", "scrn"), recs.map { it.key })
        assertEquals(128, recs[1].op); assertEquals(1, recs[2].clip)
        assertEquals(1, recs[1].flags and 1); assertEquals(2, recs[2].flags and 2); assertEquals(0, recs[1].flags and 2)
        assertEquals(listOf(5, 10, 15, 20), recs[1].let { listOf(it.t, it.l, it.b, it.r) })
        assertEquals(listOf(-1, 0, 1, 2, -2), recs[1].chs.map { it.first })
        // los canales de la capa 1: rojo sin premultiplicar = 255, alfa = 128
        for ((ri, rec) in recs.withIndex()) {
            for ((id, len) in rec.chs) {
                val data = ByteArray(len).also { d.readFully(it) }
                if (ri != 1) continue
                val comp0 = ((data[0].toInt() and 255) shl 8) or (data[1].toInt() and 255)
                assertEquals(1, comp0)
                val rows = if (id == -2) h else rec.b - rec.t; val cols = if (id == -2) w else rec.r - rec.l
                var off = 2 + rows * 2
                val row = ByteArray(cols)
                for (y in 0 until rows) {
                    val n = ((data[2 + y * 2].toInt() and 255) shl 8) or (data[3 + y * 2].toInt() and 255)
                    Psd.unpackBits(data, off, n, row, cols); off += n
                    val want = when (id) { -1 -> 128; 0 -> 255; -2 -> -1; else -> 0 }
                    if (id == -2) for (x in 0 until cols) assertEquals(if (x < 20) 255 else 0, row[x].toInt() and 255)
                    else for (x in 0 until cols) assertEquals("canal $id", want, row[x].toInt() and 255)
                }
            }
        }
        }
        val d2 = top
        // imagen combinada
        assertEquals(1, d2.readShort().toInt())
        val counts = IntArray(3 * h) { d2.readShort().toInt() and 0xFFFF }
        val rest = d2.readBytes()
        var off = 0
        val row = ByteArray(w)
        for (c in 0..2) for (y in 0 until h) {
            Psd.unpackBits(rest, off, counts[c * h + y], row, w); off += counts[c * h + y]
            val inSq = y in 5 until 15
            for (x in 0 until w) {
                val want = if (inSq && x in 10 until 20) (if (c == 0) 255 else 127) else 255
                assertEquals(want, row[x].toInt() and 255)
            }
        }
        assertEquals(rest.size, off)
    }
}
