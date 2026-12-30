package io.github.arcangel221001wq.trazo.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.sin

/** El GIF que se exporta, leído con otro programa (el lector de Java). */
class GifTest {
    private fun read(b: ByteArray) = GifFrames.read(b)

    private fun image(w: Int, h: Int, f: (Int, Int) -> Int): ByteBuffer = ByteBuffer.allocateDirect(w * h * 4).also { b ->
        for (y in 0 until h) for (x in 0 until w) {
            val c = f(x, y); val a = c ushr 24
            for (s in listOf(16, 8, 0)) b.put(((c shr s and 255) * a / 255).toByte()); b.put(a.toByte())
        }
        b.rewind()
    }
    private fun solid(c: Int) = c or (255 shl 24)
    private fun gif(w: Int, h: Int, forever: Boolean = true, clear: Boolean = false, f: Gif.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { o -> Gif(o, w, h, forever, clear).run { f(); finish() } }.toByteArray()

    /** Con pocos colores, sale idéntico: lo que se mueve, lo que aparece y lo que vuelve a ser como antes. */
    @Test fun pocosColoresIdentico() {
        val w = 97; val h = 61
        fun f(i: Int) = image(w, h) { x, y -> solid(if (x in i * 9..i * 9 + 14 && y in 10..30) 0xCC2200 + i else if ((x + y) % 7 == 0) 0x223344 else 0xFFFFFF) }
        val g = read(gif(w, h) { for (i in 0 until 9) add(f(i), 8) })
        assertEquals(listOf(w, h, 9), listOf(g.w, g.h, g.shots.size)); assertTrue(g.forever)
        for (i in 0 until 9) { val b = f(i); assertArrayEquals("cuadro $i", IntArray(w * h) { k -> (255 shl 24) or ((b.get(k * 4).toInt() and 255) shl 16) or ((b.get(k * 4 + 1).toInt() and 255) shl 8) or (b.get(k * 4 + 2).toInt() and 255) }, g.shots[i].px) }
        assertEquals(List(9) { 8 }, g.shots.map { it.cs })
    }

    /** De 1 a 256 colores, y tamaños en que la tabla de secuencias se llena varias veces. */
    @Test fun todasLasCantidadesDeColores() {
        val r = Random(5)
        for (n in listOf(1, 2, 3, 4, 5, 8, 9, 15, 16, 17, 31, 32, 33, 64, 65, 127, 128, 129, 254, 255)) {
            val colors = IntArray(n) { it * 65793 / 2 + it * 7 shl 0 and 0xFFFFFF }.distinct().toIntArray()
            val w = 150; val h = 120
            val px = IntArray(w * h) { solid(colors[if (it < colors.size) it else if (r.nextInt(3) == 0) r.nextInt(colors.size) else it / 900 % colors.size]) }
            val g = read(gif(w, h) { add(image(w, h) { x, y -> px[y * w + x] }, 5) })
            assertArrayEquals("$n colores", px, g.shots.single().px)
        }
    }

    /** Muchos colores: se ve parecido (en promedio, casi igual), y lo que no cambia no se mueve. */
    @Test fun muchosColores() {
        val w = 160; val h = 100
        fun f(i: Int, x: Int, y: Int): Int {
            if (x < 40) return solid((x * 6 shl 16) or (y * 2 shl 8) or 90)
            val a = (sin(x * .05 + i * .4) * 60 + 128).toInt(); val b = (sin(y * .07 - i * .3) * 60 + 128).toInt()
            return solid((a shl 16) or (b shl 8) or ((a + b) / 2))
        }
        val bytes = gif(w, h) { for (i in 0 until 4) add(image(w, h) { x, y -> f(i, x, y) }, 10) }
        val g = read(bytes)
        assertEquals(4, g.shots.size)
        for (i in 0 until 4) {
            // de a cuadros de 8 × 8, que es como lo ve el ojo
            for (by in 0 until h / 8) for (bx in 0 until w / 8) for (s in listOf(16, 8, 0)) {
                var a = 0; var b = 0
                for (y in 0 until 8) for (x in 0 until 8) { a += f(i, bx * 8 + x, by * 8 + y) shr s and 255; b += g.shots[i].px[(by * 8 + y) * w + bx * 8 + x] shr s and 255 }
                assertTrue("cuadro $i en $bx,$by: ${a / 64} y ${b / 64}", abs(a - b) / 64 <= 7)
            }
        }
        for (y in 0 until h) for (x in 0 until 40) assertEquals("lo quieto", g.shots[0].px[y * w + x], g.shots[3].px[y * w + x])
    }

    /** Sin papel: lo transparente queda transparente, también donde en el cuadro de antes había algo. */
    @Test fun conTransparencia() {
        val w = 50; val h = 40
        fun f(i: Int) = image(w, h) { x, y -> if (x in i * 10 until i * 10 + 12 && y in 5..20) solid(0x3366CC) else if (x == 0) (100 shl 24) or 0xFF0000 else if (x == 1) (200 shl 24) or 0xFF8040 else 0 }
        val g = read(gif(w, h, clear = true) { for (i in 0 until 3) add(f(i), 10); add(image(w, h) { _, _ -> 0 }, 20) })
        assertEquals(4, g.shots.size)
        for (i in 0 until 3) for (y in 0 until h) for (x in 0 until w) {
            val want = if (x in i * 10 until i * 10 + 12 && y in 5..20) solid(0x3366CC) else if (x == 1) null else 0
            val got = g.shots[i].px[y * w + x]
            if (want == null) assertTrue("medio transparente: entero, con su color", got ushr 24 == 255 && abs((got shr 16 and 255) - 255) < 3 && abs((got shr 8 and 255) - 128) < 3) else assertEquals("cuadro $i, $x $y", want, got)
        }
        assertTrue("al final, nada", g.shots[3].px.all { it == 0 })
    }

    /** Lo que se repite no ocupa: se suma lo que dura. Y una sola vez es una sola vez. */
    @Test fun losCuadrosIgualesSeJuntan() {
        val a = image(30, 20) { x, _ -> solid(x * 5) }; val b = image(30, 20) { x, y -> solid(if (x == 3 && y == 4) 0xFF0000 else x * 5) }
        val g = read(gif(30, 20, forever = false) { add(a, 8); add(a, 8); add(a, 9); add(b, 8); add(b, 0); add(a, 25) })
        assertEquals(listOf(25, 8, 25), g.shots.map { it.cs }); assertTrue(!g.forever)
        assertArrayEquals(g.shots[0].px, g.shots[2].px); assertEquals(solid(0xFF0000), g.shots[1].px[4 * 30 + 3])
    }

    @Test fun losTiemposSuman() {
        for (fps in 1..60) for (hold in listOf(listOf(1), listOf(1, 2, 1, 5), List(100) { 1 })) {
            val t = Gif.times(hold, fps)
            assertTrue("$fps: ${t.toList()}", t.all { it == 0 || it >= 2 })
            assertTrue("$fps: dura ${t.sum()}", abs(t.sum() - hold.sum() * 100.0 / fps) <= if (fps > 50) 2.0 else .51)
            if (fps <= 40) assertTrue("no se salta ninguno a $fps", t.all { it > 0 })
        }
        assertEquals(listOf(8, 9, 8, 8, 9, 8), Gif.times(List(6) { 1 }, 12).toList())
    }
}
