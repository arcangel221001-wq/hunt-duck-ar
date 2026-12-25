package com.dopler.tableta

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import com.dopler.tableta.net.ConfigMsg
import com.dopler.tableta.net.Connection
import com.dopler.tableta.net.DeviceInfo
import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.ScreenStartMsg
import com.dopler.tableta.net.TokenStore
import com.dopler.tableta.net.Wire
import com.dopler.tableta.net.toHex
import com.dopler.tableta.screen.ScreenMirror
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * La pantalla de la PC de punta a punta: el programa real de la PC en modo
 * --simular manda su pantalla de prueba y la app la arma con ScreenMirror
 * (JPEG y bitmaps reales). Lo que se dibuja con el lápiz vuelve en la imagen.
 * Se ejecuta solo si DOPLER_SERVER apunta al ejecutable de la PC.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenEndToEndTest {
    private var proc: Process? = null
    private val lines = CopyOnWriteArrayList<String>()
    private var port = 0
    private lateinit var cfgDir: File

    private val tokens = object : TokenStore {
        override fun get(serverId: ByteArray): ByteArray? = null
        override fun put(serverId: ByteArray, token: ByteArray) {}
    }

    private val device = DeviceInfo(
        deviceId = ByteArray(16) { (0xB0 + it).toByte() },
        name = "Tableta de prueba",
        widthPx = 2560,
        heightPx = 1600,
        widthMm = 249f,
        heightMm = 155.6f,
        refreshHz = 120f,
        stylus = true,
    )

    @Before
    fun startServer() {
        val bin = System.getenv("DOPLER_SERVER")
        assumeTrue("DOPLER_SERVER no está definido: se omite la prueba de punta a punta", !bin.isNullOrBlank() && File(bin).canExecute())
        port = ServerSocket(0).use { it.localPort }
        cfgDir = Files.createTempDirectory("dopler-pantalla").toFile()
        val p = ProcessBuilder(
            bin, "--simular", "--sin-adb", "--puerto", port.toString(), "--nombre", "PC de prueba",
            "--config", File(cfgDir, "config.json").path,
        ).redirectErrorStream(true).start()
        proc = p
        thread(isDaemon = true) { p.inputStream.bufferedReader().forEachLine { lines += it } }
        val end = System.currentTimeMillis() + 15_000
        while (lines.none { "Esperando a la tableta" in it }) {
            if (System.currentTimeMillis() > end) fail("el programa de la PC no arrancó:\n" + lines.joinToString("\n"))
            Thread.sleep(20)
        }
    }

    @After
    fun stopServer() {
        proc?.destroy()
        proc?.waitFor(5, TimeUnit.SECONDS)
        if (::cfgDir.isInitialized) cfgDir.deleteRecursively()
    }

    private class Listener : Connection.Listener {
        val statuses = LinkedBlockingQueue<Connection.Status>()
        override fun onStatus(conn: Connection, status: Connection.Status) {
            statuses += status
        }

        fun connected(): Connection.Status.Connected {
            val end = System.currentTimeMillis() + 8000
            while (true) {
                val s = statuses.poll(maxOf(end - System.currentTimeMillis(), 1), TimeUnit.MILLISECONDS)
                    ?: throw AssertionError("no se conectó")
                if (s is Connection.Status.Connected) return s
                if (s is Connection.Status.Closed) throw AssertionError("se cerró: ${s.reason}")
            }
        }
    }

    private fun near(got: Int, want: Int, tol: Int) =
        listOf(16, 8, 0).all { s -> Math.abs((got ushr s and 0xFF) - (want ushr s and 0xFF)) <= tol }

    private fun luma(c: Int) = (299 * Color.red(c) + 587 * Color.green(c) + 114 * Color.blue(c)) / 1000

    @Test
    fun pcScreenArrivesAndShowsThePen() {
        val listener = Listener()
        val conn = Connection("127.0.0.1", port, device, tokens, listener)
        val mirror = ScreenMirror(threads = 3)
        val acks = AtomicInteger()
        val resyncs = AtomicInteger()
        mirror.callbacks = object : ScreenMirror.Callbacks {
            override fun ack(frame: Int) {
                acks.incrementAndGet()
                conn.ackScreen(frame)
            }

            override fun redraw() {}
            override fun status(code: Int, message: String) {}
            override fun resync() {
                resyncs.incrementAndGet()
            }
        }
        conn.screenSink = mirror
        conn.start()
        try {
            val c = listener.connected()
            assertTrue("la PC (simulada) debe anunciar que manda su pantalla", c.session.screen)
            conn.sendConfig(ConfigMsg(0))
            conn.startScreen(ScreenStartMsg(1280, 800, 120, 80))

            // El hilo de dibujo de la app, aquí a mano: 960×540 = la imagen que manda la PC.
            val out = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val area = RectF(0f, 0f, 960f, 540f)
            fun drawUntil(what: String, timeoutMs: Long = 6000, done: () -> Boolean) {
                val end = System.currentTimeMillis() + timeoutMs
                while (!done()) {
                    if (System.currentTimeMillis() > end) fail("$what (cuadros mostrados: ${mirror.framesShown})")
                    mirror.afterDraw(mirror.render(canvas, area, false, 1f))
                    Thread.sleep(4)
                }
            }

            // Con acuses, los cuadros siguen llegando (la PC solo deja 2 en camino).
            drawUntil("no llegaron cuadros suficientes") { mirror.framesShown >= 8 }
            assertEquals(Wire.METHOD_SIMULATED, mirror.method)
            // Un acuse por cada dibujo con cuadros nuevos: si llegaron dos juntos, uno solo
            // los cubre (la PC nunca deja más de 2 en camino).
            assertTrue("acuses: ${acks.get()} para ${mirror.framesShown} cuadros", acks.get() * 2 >= mirror.framesShown)
            val quadrants = listOf(Triple(20, 20, 0xE53935), Triple(940, 20, 0x43A047), Triple(20, 520, 0x1E88E5), Triple(940, 520, 0xFFFFFF))
            for ((x, y, want) in quadrants) {
                val got = out.getPixel(x, y)
                assertTrue("en $x,$y la tableta ve %08X y la PC tiene %06X".format(got, want), near(got, want, 16))
            }

            // Un trazo horizontal por el centro: la PC lo pinta y vuelve en la imagen.
            var idx = 1
            val y = Wire.FULL / 2
            conn.sendPen(listOf(PenSample(idx++, 0, Wire.FULL / 2, y, 0, 0, 0, Wire.PEN_IN_RANGE)))
            for (i in 0..24) {
                val x = Wire.FULL / 2 + i * 200
                conn.sendPen(listOf(PenSample(idx++, i * 4000, x, y, Wire.FULL / 2, 0, 0, Wire.PEN_IN_RANGE or Wire.PEN_CONTACT)))
                Thread.sleep(4)
            }
            conn.sendPen(listOf(PenSample(idx++, 120_000, Wire.FULL / 2 + 24 * 200, y, 0, 0, 0, Wire.PEN_IN_RANGE)))
            conn.sendPen(listOf(PenSample(idx, 130_000, Wire.FULL / 2 + 24 * 200, y, 0, 0, 0, 0)))
            drawUntil("el trazo no apareció en la imagen de la PC") { (478..510).minOf { luma(out.getPixel(it, 270)) } < 70 }
            assertEquals(0, resyncs.get())

            // Al dejar de pedirla, ya no llegan cuadros.
            conn.stopScreen()
            Thread.sleep(300)
            mirror.afterDraw(mirror.render(canvas, area, false, 1f))
            val shown = mirror.framesShown
            Thread.sleep(400)
            mirror.afterDraw(mirror.render(canvas, area, false, 1f))
            assertEquals(shown, mirror.framesShown)
        } finally {
            conn.close()
            mirror.close()
        }
        assertTrue(lines.joinToString("\n").contains("Conectada"))
        assertTrue(device.deviceId.toHex().isNotEmpty())
    }
}
