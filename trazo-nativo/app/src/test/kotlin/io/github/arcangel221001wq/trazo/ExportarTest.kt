package io.github.arcangel221001wq.trazo

import android.os.Looper
import io.github.arcangel221001wq.trazo.engine.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** Exportar una animación: qué cuadros van, cuánto dura cada uno y qué se ve en ellos, en los tres formatos. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class ExportarTest {
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }
    private val f get() = m.film

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    private fun color(i: Int) = 0x300000 * (i + 1) + 0x40
    private val OPAQUE = 255 shl 24
    /** Una animación de [n] cuadros con un rectángulo de cada color a la izquierda; a la derecha queda el papel. */
    private fun movie(n: Int, paper: Boolean = true) {
        m.newDrawing(80, 60, 72f, 0xFFFFFF, "Mi película"); m.waitFor("el dibujo") { m.screen == Screen.CANVAS && m.busy == null }
        m.rt.setSurface(fakeSurface(), 800, 600); m.waitFor("el dibujo") { m.doc != null }
        m.act { e ->
            e.animate(AnimStart.ACTIVE)
            for (i in 0 until n) { if (i > 0) e.addFrame(); e.selectRect(0f, 0f, 40f, 60f, SelMode.REPLACE); e.fillLayer(color(i)); e.selectNone() }
            if (!paper) e.setPaper(0xFFFFFF, false)
            e.showFrame(0)
        }
        m.waitFor("la animación") { f.anim?.frames?.size == n }
    }

    private class Shot(val left: Int, val right: Int, val ticks: Int)
    /** Anota lo que le dan, en vez de hacer un video. */
    private inner class Tape(val w: Int, val h: Int, val fps: Int, val gate: (Int) -> Unit = {}) : FilmFile {
        val shots = ArrayList<Shot>(); var done = false; var closed = false
        override fun add(px: ByteBuffer, ticks: Int) {
            assertEquals(w * h * 4, px.remaining()); gate(shots.size)
            fun at(x: Int) = ((h / 2) * w + x).let { k -> px.asIntBuffer().get(k) }.let { v -> val b = ByteBuffer.allocate(4).order(px.order()).putInt(0, v); if (b.get(3).toInt() == 0) -1 else (b.get(0).toInt() and 255 shl 16) or (b.get(1).toInt() and 255 shl 8) or (b.get(2).toInt() and 255) }
            shots.add(Shot(at(w / 4), at(w * 3 / 4), ticks))
        }
        override fun finish() { done = true }
        override fun close() { closed = true }
    }

    /** Lo escribe en el hilo del disco, como la app. */
    private fun write(way: FilmWay): File {
        val out = File(RuntimeEnvironment.getApplication().cacheDir, "x" + way.kind.ext); var end: Result<Unit>? = null
        val w = Work(m, "Exportando…")
        m.onDisk({ m.store.writeFilm(out, way, w) }) { end = it }
        m.waitFor("que se escriba") { end != null }; m.busy = null
        end!!.getOrThrow(); assertNull(m.busyStop)
        return out
    }

    @Test fun elVideoLlevaCadaCuadroLoQueDura() {
        movie(4); m.act { e -> e.holdFrame(1, 3); e.setSpeed(8, Loop.REPEAT); e.showFrame(2) }; m.settle()
        var tape: Tape? = null; m.store.video = { _, w, h, fps -> Tape(w, h, fps).also { tape = it } }
        write(FilmWay(FilmKind.VIDEO, 160, 120, true, 1))
        assertEquals(List(4) { color(it) }, tape!!.shots.map { it.left }); assertEquals(listOf(1, 3, 1, 1), tape!!.shots.map { it.ticks }); assertEquals(8, tape!!.fps)
        assertTrue("con el papel", tape!!.shots.all { it.right == 0xFFFFFF }); assertTrue(tape!!.done && tape!!.closed)
        assertEquals("sigue en el cuadro que se veía", 2, f.at)
        // de ida y vuelta, y dos veces
        m.act { it.setSpeed(8, Loop.BOUNCE) }; m.settle(); write(FilmWay(FilmKind.VIDEO, 160, 120, true, 2))
        val turn = listOf(0, 1, 2, 3, 2, 1)
        assertEquals((turn + turn).map { color(it) }, tape!!.shots.map { it.left }); assertEquals(listOf(1, 3, 1, 1, 1, 3), tape!!.shots.map { it.ticks }.take(6))
    }

    @Test fun conElVideoDeAbajoOSinEl() {
        movie(3)
        val v = PaintedVideo(80, 60, 3000)
        f.offer(v, "x", m.doc); m.waitFor("el video") { f.clip?.shown != null }; f.clip!!.end(250); f.choose(true); m.waitFor("que se inserte") { m.busy == null && m.doc!!.layers.any { it.video } }
        var tape: Tape? = null; m.store.video = { _, w, h, fps -> Tape(w, h, fps).also { tape = it } }
        write(FilmWay(FilmKind.VIDEO, 80, 60, true, 1)); assertEquals(listOf(0, 2, 4), tape!!.shots.map { PaintedVideo.which(it.right) })
        write(FilmWay(FilmKind.VIDEO, 80, 60, false, 1)); assertEquals(List(3) { 0xFFFFFF }, tape!!.shots.map { it.right }); assertEquals(List(3) { color(it) }, tape!!.shots.map { it.left })
    }

    @Test fun elGif() {
        movie(3); m.act { e -> e.holdFrame(1, 4) }; m.settle()
        val g = GifFrames.read(write(FilmWay(FilmKind.GIF, 40, 30, true, 1)).readBytes())
        assertEquals(3, g.shots.size); assertEquals(40 to 30, g.w to g.h); assertTrue("vuelve a empezar solo", g.forever)
        assertEquals("seis tiempos, a doce por segundo", listOf(8, 34, 8), g.shots.map { it.cs })
        for (i in 0..2) { assertEquals(color(i) or OPAQUE, g.shots[i].px[15 * 40 + 10]); assertEquals(-1, g.shots[i].px[15 * 40 + 30]) }
        m.act { it.setSpeed(12, Loop.ONCE) }; m.settle()
        assertFalse(GifFrames.read(write(FilmWay(FilmKind.GIF, 40, 30, true, 1)).readBytes()).forever)
    }

    /** Una imagen por tiempo: lo que dura dos va dos veces. Con el papel oculto, transparentes. */
    @Test fun losCuadrosEnUnZip() {
        movie(3, paper = false); m.act { e -> e.holdFrame(2, 2) }; m.settle()
        ZipFile(write(FilmWay(FilmKind.FRAMES, 80, 60, true, 1))).use { z ->
            val l = z.entries().toList()
            assertEquals(listOf("cuadro-0001.png", "cuadro-0002.png", "cuadro-0003.png", "cuadro-0004.png"), l.map { it.name })
            val im = l.map { readImage(z.getInputStream(it).readBytes()) }
            assertEquals(listOf(0, 1, 2, 2).map { color(it) or OPAQUE }, im.map { it.at(20, 30) }); assertTrue(im.all { it.at(60, 30) == 0 && it.w == 80 })
        }
    }

    @Test fun cancelarOFallarNoDejaNada() {
        movie(6)
        val here = CountDownLatch(1); val go = CountDownLatch(1); var tape: Tape? = null
        m.store.video = { _, w, h, fps -> Tape(w, h, fps) { if (it == 2) { here.countDown(); go.await(8, TimeUnit.SECONDS) } }.also { tape = it } }
        var end: Result<*>? = null; val w = Work(m, "Exportando…")
        m.onDisk({ m.store.filmForShare("x", FilmWay(FilmKind.VIDEO, 80, 60, true, 1), w) }) { end = it }
        assertTrue(here.await(8, TimeUnit.SECONDS)); shadowOf(Looper.getMainLooper()).idle(); assertEquals("Exportando… 33 %", m.busy)
        m.busyStop!!(); assertEquals("Cancelando…", m.busy); go.countDown(); m.waitFor("que termine") { end != null }
        assertTrue(end!!.exceptionOrNull() is Stopped); assertFalse(tape!!.done); assertTrue(tape!!.closed); assertEquals(3, tape!!.shots.size)
        assertEquals(0, File(RuntimeEnvironment.getApplication().cacheDir, "share").list()!!.size)
        // y si algo falla, llega el error
        m.store.video = { _, w0, h0, fps -> Tape(w0, h0, fps) { if (it == 1) throw IOException("se llenó") } }
        end = null; m.onDisk({ m.store.filmForShare("x", FilmWay(FilmKind.VIDEO, 80, 60, true, 1), Work(m, "y")) }) { end = it }; m.waitFor("que falle") { end != null }
        assertEquals("se llenó", end!!.exceptionOrNull()!!.message); m.busy = null; m.busyStop = null
    }

    @Test fun losTamanosQueSeOfrecen() {
        assertEquals(listOf(1920 to 1080, 1280 to 720, 720 to 405, 480 to 270), FilmKind.GIF.sizes(1920, 1080)); assertEquals(720 to 405, FilmKind.GIF.usual(FilmKind.GIF.sizes(1920, 1080)))
        assertEquals("los videos, pares", listOf(1920 to 1080, 1280 to 720, 720 to 404, 480 to 270), FilmKind.VIDEO.sizes(1920, 1080).map { (w, h) -> w to if (h == 406) 404 else h })
        assertEquals(4096 to 3072, FilmKind.FRAMES.usual(FilmKind.FRAMES.sizes(4096, 3072))); assertEquals(1920 to 1440, FilmKind.VIDEO.usual(FilmKind.VIDEO.sizes(4096, 3072)))
        assertEquals("uno chico no se agranda", listOf(300 to 200), FilmKind.GIF.sizes(300, 200)); assertEquals(300 to 200, FilmKind.GIF.usual(listOf(300 to 200)))
    }
}
