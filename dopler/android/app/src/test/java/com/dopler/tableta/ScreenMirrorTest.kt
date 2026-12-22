package com.dopler.tableta

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.dopler.tableta.net.ScreenFormat
import com.dopler.tableta.net.ScreenFrameMsg
import com.dopler.tableta.net.ScreenStatus
import com.dopler.tableta.net.ScreenTile
import com.dopler.tableta.net.Wire
import com.dopler.tableta.screen.ScreenMirror
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * La pantalla de la PC en la tableta, con bitmaps y JPEG reales: arma los
 * cuadros en orden, cambia de transmisión, escala a la zona activa y manda el
 * acuse solo después de mostrar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenMirrorTest {
    private class Recorder : ScreenMirror.Callbacks {
        val acks = CopyOnWriteArrayList<Int>()
        val statuses = CopyOnWriteArrayList<Pair<Int, String>>()
        val resyncs = AtomicInteger()
        val redraws = AtomicInteger()
        override fun ack(frame: Int) {
            acks += frame
        }

        override fun redraw() {
            redraws.incrementAndGet()
        }

        override fun status(code: Int, message: String) {
            statuses += code to message
        }

        override fun resync() {
            resyncs.incrementAndGet()
        }
    }

    private val mirror = ScreenMirror(threads = 3)
    private val rec = Recorder().also { mirror.callbacks = it }

    @After
    fun close() = mirror.close()

    private fun jpeg(w: Int, h: Int, color: Int): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        b.eraseColor(color)
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 95, out)
        return out.toByteArray()
    }

    private fun solid(color: Int) = ByteArray(4) { (color ushr (8 * it)).toByte() }

    private fun tileJ(stream: Int, frame: Int, x: Int, y: Int, w: Int, h: Int, color: Int) =
        ScreenTile.of(stream, frame, x, y, w, h, Wire.TILE_JPEG, jpeg(w, h, color))

    private fun tileS(stream: Int, frame: Int, x: Int, y: Int, w: Int, h: Int, color: Int) =
        ScreenTile.of(stream, frame, x, y, w, h, Wire.TILE_SOLID, solid(color))

    private fun send(stream: Int, frame: Int, vararg tiles: ScreenTile, cursor: Boolean = false) {
        for (t in tiles) mirror.onScreenTile(t)
        mirror.onScreenFrame(ScreenFrameMsg(stream, frame, tiles.size, 10, 10, if (cursor) Wire.FRAME_CURSOR_VISIBLE else 0))
    }

    /** Dibuja como el hilo de dibujo hasta que se aplique [frame]. */
    private fun renderUntil(canvas: Canvas, area: RectF, frame: Int) {
        val end = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < end) {
            val shown = mirror.render(canvas, area, true, 1f)
            mirror.afterDraw(shown)
            if (shown == frame) return
            Thread.sleep(3)
        }
        fail("el cuadro $frame no se mostró")
    }

    private fun near(got: Int, want: Int, tol: Int = 10): Boolean =
        listOf(16, 8, 0).all { s -> Math.abs((got ushr s and 0xFF) - (want ushr s and 0xFF)) <= tol }

    private fun assertColor(b: Bitmap, x: Int, y: Int, want: Int, tol: Int = 10) {
        val got = b.getPixel(x, y)
        assertTrue("en $x,$y se ve %08X y debía ser %08X".format(got, want), near(got, want, tol))
    }

    @Test
    fun assemblesFramesAndAcksAfterShowing() {
        val out = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val area = RectF(0f, 0f, 600f, 300f)
        mirror.onScreenFormat(ScreenFormat(7, 600, 300, 256, 1, Wire.METHOD_DXGI, 0, 0, 600, 300))
        send(
            7, 1,
            tileJ(7, 1, 0, 0, 256, 256, Color.RED),
            tileS(7, 1, 256, 0, 256, 256, Color.GREEN),
            tileS(7, 1, 512, 0, 88, 256, Color.BLUE),
            tileJ(7, 1, 0, 256, 256, 44, Color.WHITE),
            tileS(7, 1, 256, 256, 256, 44, Color.YELLOW),
            tileJ(7, 1, 512, 256, 88, 44, Color.CYAN),
        )
        assertFalse(mirror.hasImage)
        renderUntil(canvas, area, 1)
        assertTrue(mirror.hasImage)
        assertEquals(Wire.METHOD_DXGI, mirror.method)
        assertColor(out, 100, 100, Color.RED)
        assertColor(out, 300, 100, Color.GREEN, 0)
        assertColor(out, 590, 10, Color.BLUE, 0)
        assertColor(out, 100, 290, Color.WHITE)
        assertColor(out, 300, 290, Color.YELLOW, 0)
        assertColor(out, 550, 280, Color.CYAN)
        assertEquals(listOf(1), rec.acks.toList())

        // Un pedazo dentro de un mosaico (como manda la PC) y uno que cruza dos.
        send(7, 2, tileJ(7, 2, 288, 32, 32, 32, Color.BLACK), tileS(7, 2, 250, 100, 20, 10, Color.MAGENTA))
        renderUntil(canvas, area, 2)
        assertColor(out, 300, 45, Color.BLACK)
        assertColor(out, 400, 100, Color.GREEN, 0)
        assertColor(out, 252, 105, Color.MAGENTA, 0)
        assertColor(out, 265, 105, Color.MAGENTA, 0)
        assertColor(out, 100, 100, Color.RED)
        assertEquals(listOf(1, 2), rec.acks.toList())

        // Un cuadro sin mosaicos (solo se movió el cursor) también se confirma.
        send(7, 3)
        renderUntil(canvas, area, 3)
        assertEquals(3, mirror.framesShown)
        assertEquals(0, rec.resyncs.get())
    }

    @Test
    fun newStreamReplacesTheOldOneAndScalesToTheArea() {
        val out = Bitmap.createBitmap(400, 220, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        mirror.onScreenFormat(ScreenFormat(1, 100, 100, 256, 1, 0, 0, 0, 100, 100))
        send(1, 1, tileS(1, 1, 0, 0, 100, 100, Color.RED))
        // Llega otra transmisión antes de dibujar: la vieja ya no se muestra.
        mirror.onScreenFormat(ScreenFormat(2, 200, 100, 256, 2, 0, 1920, 0, 400, 200))
        send(2, 5, tileJ(2, 5, 0, 0, 200, 100, Color.BLUE))
        renderUntil(canvas, RectF(0f, 10f, 400f, 210f), 5)
        assertEquals(listOf(5), rec.acks.toList())
        assertColor(out, 5, 15, Color.BLUE)
        assertColor(out, 395, 205, Color.BLUE)
        assertColor(out, 200, 2, Color.TRANSPARENT, 0) // fuera de la zona no se dibuja
    }

    @Test
    fun brokenTilesAskForAFullImage() {
        val out = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val area = RectF(0f, 0f, 64f, 64f)
        mirror.onScreenFormat(ScreenFormat(3, 64, 64, 256, 1, 0, 0, 0, 64, 64))
        send(3, 1, tileS(3, 1, 0, 0, 64, 64, Color.GREEN))
        renderUntil(canvas, area, 1)
        // Un JPEG roto no detiene la imagen: se confirma y se pide todo de nuevo.
        send(3, 2, ScreenTile.of(3, 2, 0, 0, 32, 32, Wire.TILE_JPEG, byteArrayOf(1, 2, 3, 4)))
        renderUntil(canvas, area, 2)
        assertTrue(rec.resyncs.get() >= 1)
        assertColor(out, 10, 10, Color.GREEN, 0)
        // Un cuadro al que le faltan mosaicos se descarta y también pide todo.
        val before = rec.resyncs.get()
        mirror.onScreenTile(tileS(3, 3, 0, 0, 8, 8, Color.RED))
        mirror.onScreenFrame(ScreenFrameMsg(3, 3, 2, 0, 0, 0))
        assertTrue(rec.resyncs.get() > before)
        assertEquals(ScreenMirror.NONE, mirror.render(canvas, area, true, 1f))
    }

    @Test
    fun clearRemovesTheImageAndStatusIsForwarded() {
        val out = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val area = RectF(0f, 0f, 32f, 32f)
        mirror.onScreenFormat(ScreenFormat(4, 32, 32, 256, 1, 0, 0, 0, 32, 32))
        send(4, 1, tileS(4, 1, 0, 0, 32, 32, Color.GREEN))
        renderUntil(canvas, area, 1)
        mirror.clear()
        assertFalse(mirror.hasImage)
        out.eraseColor(Color.BLACK)
        mirror.afterDraw(mirror.render(canvas, area, true, 1f))
        assertColor(out, 16, 16, Color.BLACK, 0)
        // Lo que llegue de la transmisión anterior al borrado se ignora.
        send(4, 2, tileS(4, 2, 0, 0, 32, 32, Color.RED))
        assertEquals(ScreenMirror.NONE, mirror.render(canvas, area, true, 1f))

        mirror.onScreenStatus(ScreenStatus(Wire.SCREEN_PAUSED, "La pantalla de la PC está bloqueada"))
        assertEquals(listOf(Wire.SCREEN_PAUSED to "La pantalla de la PC está bloqueada"), rec.statuses.toList())
    }

    @Test
    fun reconnectingShowsTheNewImageEvenBeforeTheClearIsDrawn() {
        val out = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val area = RectF(0f, 0f, 64f, 32f)
        mirror.onScreenFormat(ScreenFormat(1, 32, 32, 256, 1, 0, 0, 0, 32, 32))
        send(1, 1, tileS(1, 1, 0, 0, 32, 32, Color.GREEN))
        renderUntil(canvas, area, 1)
        // Se cae la conexión y vuelve (otra PC o la misma reiniciada: el número
        // de transmisión se repite) antes de que el hilo de dibujo vea el borrado.
        mirror.clear()
        send(1, 2, tileS(1, 2, 0, 0, 32, 32, Color.RED)) // de la conexión vieja: se ignora
        mirror.onScreenFormat(ScreenFormat(1, 64, 32, 256, 1, 0, 0, 0, 64, 32))
        send(1, 1, tileS(1, 1, 0, 0, 64, 32, Color.BLUE))
        renderUntil(canvas, area, 1)
        assertTrue(mirror.hasImage)
        assertColor(out, 5, 5, Color.BLUE, 0)
        assertColor(out, 60, 28, Color.BLUE, 0) // con el tamaño nuevo, no el viejo
        assertEquals(listOf(1, 1), rec.acks.toList())
    }

    @Test
    fun drawsThePcCursorWhenThePenIsAway() {
        val out = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val area = RectF(0f, 0f, 100f, 100f)
        mirror.onScreenFormat(ScreenFormat(5, 100, 100, 256, 1, 0, 0, 0, 100, 100))
        send(5, 1, tileS(5, 1, 0, 0, 100, 100, Color.BLUE), cursor = true)
        renderUntil(canvas, area, 1)
        // La flecha (blanca con borde negro) empieza en el punto del cursor (10,10).
        assertColor(out, 12, 20, Color.WHITE, 40)
        out.eraseColor(Color.BLACK)
        mirror.afterDraw(mirror.render(canvas, area, false, 1f)) // con el lápiz cerca, sin flecha
        assertColor(out, 12, 20, Color.BLUE, 0)
    }
}
