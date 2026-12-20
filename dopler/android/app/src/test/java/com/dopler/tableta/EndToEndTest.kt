package com.dopler.tableta

import com.dopler.tableta.input.ActiveArea
import com.dopler.tableta.input.PenConfig
import com.dopler.tableta.input.PenOutput
import com.dopler.tableta.input.PenTracker
import com.dopler.tableta.net.Connection
import com.dopler.tableta.net.DeviceInfo
import com.dopler.tableta.net.Discovery
import com.dopler.tableta.net.FoundPc
import com.dopler.tableta.net.Monitor
import com.dopler.tableta.net.MouseMsg
import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.TokenStore
import com.dopler.tableta.net.TouchContact
import com.dopler.tableta.net.TouchFrame
import com.dopler.tableta.net.Wire
import com.dopler.tableta.net.toHex
import com.dopler.tableta.settings.AreaMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Prueba de punta a punta contra el programa real de la PC en modo
 * --simular. Se ejecuta solo si DOPLER_SERVER apunta al ejecutable:
 *
 *   (cd pc && go build -o /tmp/dopler ./cmd/dopler)
 *   DOPLER_SERVER=/tmp/dopler ./gradlew testDebugUnitTest
 */
class EndToEndTest {
    private var proc: Process? = null
    private val lines = CopyOnWriteArrayList<String>()
    private var port = 0
    private lateinit var cfgDir: File

    private val tokens = object : TokenStore {
        val map = HashMap<String, ByteArray>()
        override fun get(serverId: ByteArray) = synchronized(map) { map[serverId.toHex()] }
        override fun put(serverId: ByteArray, token: ByteArray) = synchronized(map) { map[serverId.toHex()] = token }
    }

    private val device = DeviceInfo(
        deviceId = ByteArray(16) { (0xA0 + it).toByte() },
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
        cfgDir = Files.createTempDirectory("dopler-e2e").toFile()
        val p = ProcessBuilder(
            bin, "--simular", "--sin-adb", "--puerto", port.toString(), "--nombre", "PC de prueba",
            "--config", File(cfgDir, "config.json").path,
        ).redirectErrorStream(true).start()
        proc = p
        thread(isDaemon = true) {
            p.inputStream.bufferedReader().forEachLine { lines += it }
        }
        waitLine(Regex("Esperando a la tableta"), 15_000)
    }

    @After
    fun stopServer() {
        proc?.destroy()
        proc?.waitFor(5, TimeUnit.SECONDS)
        if (::cfgDir.isInitialized) cfgDir.deleteRecursively()
    }

    private fun waitLine(re: Regex, timeoutMs: Long = 5000, from: Int = 0): MatchResult {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            for (i in from until lines.size) re.find(lines[i])?.let { return it }
            Thread.sleep(20)
        }
        throw AssertionError("no apareció «${re.pattern}» en la salida del servidor:\n" + lines.joinToString("\n"))
    }

    private class Recorder : Connection.Listener {
        val statuses = LinkedBlockingQueue<Connection.Status>()
        val stats = LinkedBlockingQueue<Boolean>()
        val screens = LinkedBlockingQueue<List<Monitor>>()
        override fun onStatus(conn: Connection, status: Connection.Status) {
            statuses += status
        }

        override fun onStats(conn: Connection, rttUs: Int, udp: Boolean) {
            stats += udp
        }

        override fun onScreens(conn: Connection, selected: Int, monitors: List<Monitor>) {
            screens += monitors
        }

        inline fun <reified T : Connection.Status> next(timeoutMs: Long = 8000): T {
            val end = System.currentTimeMillis() + timeoutMs
            while (true) {
                val left = end - System.currentTimeMillis()
                val s = statuses.poll(maxOf(left, 1), TimeUnit.MILLISECONDS)
                    ?: throw AssertionError("no llegó ${T::class.simpleName}")
                if (s is T) return s
                if (s is Connection.Status.Closed) throw AssertionError("se cerró: ${s.reason}")
            }
        }
    }

    private fun lanAddress(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address }?.hostAddress

    /** Dibuja un trazo corto con el mismo PenTracker que usa la app. */
    private fun drawStroke(conn: Connection) {
        val sched = FakeScheduler()
        val area = ActiveArea().apply { update(2561, 1601, AreaMode.FULL, 0f) }
        val out = object : PenOutput {
            override fun penSamples(samples: List<PenSample>) = conn.sendPen(samples)
            override fun penKeys(down: Boolean, chord: String) = conn.sendKeys(if (down) Wire.KEYS_DOWN else Wire.KEYS_UP, chord)
            override fun penLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean) {}
        }
        val pen = PenTracker(area, PenConfig(), out, sched)
        pen.sample(false, 1280f, 800f, 0f, 10, -5, 20, 0, false, sched.now)
        pen.flush()
        for (i in 0..20) {
            pen.sample(true, 1280f + i * 10, 800f, 0.5f, 10, -5, 0, 0, false, sched.now)
            pen.flush()
            Thread.sleep(4)
        }
        pen.up(1480f, 800f, 10, -5, 0, sched.now)
        pen.flush()
        Thread.sleep(150) // con el lápiz quieto en el aire, la app manda "sigo aquí"
        pen.leaveNow()
        pen.flush()
    }

    @Test
    fun usbSessionWithoutPin() {
        val rec = Recorder()
        val conn = Connection("127.0.0.1", port, device, tokens, rec)
        conn.start()
        val c = rec.next<Connection.Status.Connected>()
        assertTrue("por 127.0.0.1 la PC lo trata como cable USB", c.session.local)
        assertFalse(c.session.udpOffered)
        assertEquals("PC de prueba", c.session.serverName)
        assertTrue(c.session.monitors.isNotEmpty())

        val mark = lines.size
        conn.sendConfig(com.dopler.tableta.net.ConfigMsg(0))
        drawStroke(conn)
        waitLine(Regex("\\[sim] lápiz entra 960,540"), from = mark)
        waitLine(Regex("\\[sim] lápiz baja 960,540 p=0\\.50 incl=10,-5"), from = mark)
        waitLine(Regex("\\[sim] lápiz mueve"), from = mark)
        waitLine(Regex("\\[sim] lápiz sube"), from = mark)
        waitLine(Regex("\\[sim] lápiz sale"), from = mark)

        conn.sendKeys(Wire.KEYS_TAP, "mod+shift+z")
        waitLine(Regex("\\[sim] teclas ↓Ctrl ↓Shift ↓Z ↑Z ↑Shift ↑Ctrl|\\[sim] teclas ↓Shift ↓Meta ↓Z"), from = mark)

        conn.sendTouch(TouchFrame(1, 0, listOf(TouchContact(0, 0, 0, 0, 30), TouchContact(1, 0, Wire.FULL, Wire.FULL, 30))))
        conn.sendTouch(TouchFrame(2, 0, emptyList()))
        waitLine(Regex("\\[sim] táctil 0:baja@0,0 1:baja@1919,1079"), from = mark)
        waitLine(Regex("\\[sim] táctil 0:sube@0,0 1:sube@1919,1079"), from = mark)

        conn.sendMouse(MouseMsg(Wire.MOUSE_SCROLL, a = 1.5f, b = -0.5f))
        waitLine(Regex("\\[sim] mouse rueda v=\\+1\\.50 h=-0\\.50"), from = mark)

        // El ping mide la ida y vuelta.
        assertNotNull(rec.stats.poll(3, TimeUnit.SECONDS))
        assertTrue(conn.rttUs > 0)

        conn.close()
        val closed = rec.next<Connection.Status.Closed>()
        assertTrue(closed.userInitiated)
        waitLine(Regex("se desconectó"), from = mark)
    }

    @Test
    fun closeIsAlwaysUserInitiated() {
        // La PC cierra en cuanto recibe BYE; aunque el hilo lector vea ese cierre
        // primero, debe contar como «Desconectado» por el usuario y sin reintento.
        repeat(20) { i ->
            val rec = Recorder()
            val conn = Connection("127.0.0.1", port, device, tokens, rec)
            conn.start()
            rec.next<Connection.Status.Connected>()
            conn.close()
            val closed = rec.next<Connection.Status.Closed>()
            assertTrue("intento $i: ${closed.reason}", closed.userInitiated && !closed.retry)
        }
    }

    @Test
    fun wifiPairingUdpAndToken() {
        val ip = lanAddress()
        assumeTrue("sin dirección de red local", ip != null)

        // 1) PIN equivocado y luego el correcto.
        val rec = Recorder()
        val conn = Connection(ip!!, port, device, tokens, rec)
        conn.start()
        val need = rec.next<Connection.Status.NeedPin>()
        assertEquals(3, need.attemptsLeft)
        assertEquals("PC de prueba", need.serverName)
        val m = waitLine(Regex("PIN en la tableta:\\s+(\\d{3}) (\\d{3})"))
        val pin = m.groupValues[1] + m.groupValues[2]
        conn.submitPin(if (pin == "000000") "111111" else "000000")
        val retry = rec.next<Connection.Status.NeedPin>()
        assertEquals(2, retry.attemptsLeft)
        assertNotNull(retry.error)
        conn.submitPin(pin)
        val c = rec.next<Connection.Status.Connected>()
        assertFalse(c.session.local)
        assertTrue(c.session.udpOffered)

        // 2) La PC confirma el UDP y el trazo llega por ahí.
        val end = System.currentTimeMillis() + 5000
        while (!conn.udpActive && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("la PC no confirmó UDP", conn.udpActive)
        val mark = lines.size
        drawStroke(conn)
        waitLine(Regex("\\[sim] lápiz baja"), from = mark)
        waitLine(Regex("\\[sim] lápiz sale"), from = mark)
        conn.close()
        rec.next<Connection.Status.Closed>()

        // 3) La segunda vez entra con el token, sin PIN.
        val rec2 = Recorder()
        val conn2 = Connection(ip, port, device, tokens, rec2)
        conn2.start()
        val first = rec2.statuses.poll(8, TimeUnit.SECONDS)
        val status = if (first is Connection.Status.Connecting) rec2.statuses.poll(8, TimeUnit.SECONDS) else first
        assertTrue("debía conectar sin pedir PIN, llegó $status", status is Connection.Status.Connected)

        // 4) Otra tableta toma el control: la primera se entera y no reintenta.
        val other = DeviceInfo(ByteArray(16) { 7 }, "Otra", 100, 100, 10f, 10f, 60f, false)
        val rec3 = Recorder()
        val conn3 = Connection("127.0.0.1", port, other, tokens, rec3)
        conn3.start()
        rec3.next<Connection.Status.Connected>()
        val kicked = rec2.next<Connection.Status.Closed>()
        assertFalse("no debe reintentar si otra tableta tomó el control", kicked.retry)
        assertTrue(kicked.reason, kicked.reason.contains("Otra tableta"))
        conn3.close()
    }

    @Test
    fun discoveryFindsServerAndUsbProbe() {
        val found = LinkedBlockingQueue<List<FoundPc>>()
        // La PC responde en el puerto de descubrimiento estándar.
        val d = Discovery({ found += it }, usbPort = port)
        d.start()
        try {
            val end = System.currentTimeMillis() + 8000
            var usb = false
            var wifi = false
            while (System.currentTimeMillis() < end && !(usb && wifi)) {
                val list = found.poll(500, TimeUnit.MILLISECONDS) ?: continue
                usb = usb || list.any { it.usb && it.name == "PC de prueba" }
                wifi = wifi || list.any { !it.usb && it.name == "PC de prueba" && it.port == port }
            }
            assertTrue("no se detectó la PC por el cable (127.0.0.1)", usb)
            assertTrue("no respondió al descubrimiento por difusión", wifi)
        } finally {
            d.stop()
        }
    }
}
