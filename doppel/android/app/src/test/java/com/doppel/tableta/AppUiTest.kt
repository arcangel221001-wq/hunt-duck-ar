package com.doppel.tableta

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.doppel.tableta.net.Frames
import com.doppel.tableta.net.Wire
import com.doppel.tableta.ui.MainActivity
import com.doppel.tableta.ui.MenuEditorActivity
import com.doppel.tableta.ui.PenTestActivity
import com.doppel.tableta.ui.SettingsActivity
import com.doppel.tableta.ui.TabletActivity
import com.doppel.tableta.settings.Ring
import com.doppel.tableta.settings.SlotRef
import com.doppel.tableta.settings.Wheels
import com.doppel.tableta.ui.UsbCable
import com.doppel.tableta.ui.WheelEditorActivity
import com.doppel.tableta.ui.WheelGeometry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Pruebas de las pantallas con Robolectric: abren cada actividad, mandan
 * eventos de lápiz y de dedos como los de Android, y (si DOPPEL_SERVER apunta
 * al programa de la PC) comprueban que lleguen a la PC simulada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-mdpi")
class AppUiTest {
    private var proc: Process? = null
    private val lines = CopyOnWriteArrayList<String>()

    @Before
    fun pauseFrames() {
        // Sin esto, Robolectric dibuja los cuadros al instante y una animación
        // infinita (el indicador de «Buscando…») no termina nunca.
        ShadowChoreographer.setPaused(true)
        FreshCompose.install()
    }

    @After
    fun stopServer() {
        FreshCompose.uninstall()
        proc?.destroy()
        proc?.waitFor(5, TimeUnit.SECONDS)
    }

    /** Abre la actividad, ejecuta [block] y la cierra pase lo que pase. */
    private fun <T : Activity> launch(cls: Class<T>, intent: Intent? = null, block: (ActivityController<T>) -> Unit) {
        val ctl = if (intent == null) Robolectric.buildActivity(cls) else Robolectric.buildActivity(cls, intent)
        ctl.setup()
        try {
            block(ctl)
        } finally {
            runCatching { ctl.pause() }
            runCatching { ctl.stop() }
            runCatching { ctl.destroy() }
        }
    }

    private fun idle(ms: Long = 0) = FreshCompose.idle(ms)

    /** Deja pasar [ms] en cuadros de 16 ms, para que las animaciones avancen como en la pantalla. */
    private fun frames(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            idle(step)
            left -= step
        }
    }

    // ------------------------------------------------------------------
    // Eventos sintéticos

    private fun stylus(action: Int, x: Float, y: Float, pressure: Float, down: Long, t: Long, buttons: Int = 0): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                size = 0.01f
                touchMajor = 2f
                touchMinor = 2f
            },
        )
        return MotionEvent.obtain(down, t, action, 1, props, coords, 0, buttons, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
    }

    private fun fingerEvent(action: Int, pts: List<Pair<Float, Float>>, down: Long, t: Long, majorPx: Float = 50f): MotionEvent {
        val props = Array(pts.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = Array(pts.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = pts[i].first
                y = pts[i].second
                pressure = 1f
                size = 0.1f
                touchMajor = majorPx
                touchMinor = majorPx
            }
        }
        return MotionEvent.obtain(down, t, action, pts.size, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    /** Toque rápido con [n] dedos: se apoyan uno tras otro y se levantan. */
    private fun tap(n: Int, dispatch: (MotionEvent) -> Unit) {
        val pts = (0 until n).map { 400f + it * 120f to 420f + (it % 2) * 40f }
        val down = SystemClock.uptimeMillis()
        var t = down
        dispatch(fingerEvent(MotionEvent.ACTION_DOWN, pts.take(1), down, t))
        for (i in 1 until n) {
            t += 15
            dispatch(fingerEvent(MotionEvent.ACTION_POINTER_DOWN or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), pts.take(i + 1), down, t))
        }
        t += 60
        dispatch(fingerEvent(MotionEvent.ACTION_MOVE, pts, down, t))
        for (i in n - 1 downTo 1) {
            t += 10
            dispatch(fingerEvent(MotionEvent.ACTION_POINTER_UP or (i shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), pts.take(i + 1), down, t))
        }
        t += 10
        dispatch(fingerEvent(MotionEvent.ACTION_UP, pts.take(1), down, t))
        idle(t - SystemClock.uptimeMillis() + 30)
    }

    /** Toque de un dedo en (x, y). */
    private fun fingerTap(x: Float, y: Float, dispatch: (MotionEvent) -> Unit) {
        val down = SystemClock.uptimeMillis()
        dispatch(fingerEvent(MotionEvent.ACTION_DOWN, listOf(x to y), down, down))
        frames(64)
        dispatch(fingerEvent(MotionEvent.ACTION_UP, listOf(x to y), down, SystemClock.uptimeMillis()))
        frames(32)
    }

    /** Trazo con el lápiz: acercarse, apoyar, mover con presión y levantar. */
    private fun stroke(cx: Float, cy: Float, touch: (MotionEvent) -> Unit, generic: (MotionEvent) -> Unit) {
        var t = SystemClock.uptimeMillis()
        generic(stylus(MotionEvent.ACTION_HOVER_ENTER, cx - 20, cy, 0f, t, t))
        t += 8
        generic(stylus(MotionEvent.ACTION_HOVER_MOVE, cx - 10, cy, 0f, t, t))
        t += 8
        // Android manda HOVER_EXIT justo antes de DOWN.
        generic(stylus(MotionEvent.ACTION_HOVER_EXIT, cx, cy, 0f, t, t))
        val down = t
        touch(stylus(MotionEvent.ACTION_DOWN, cx, cy, 0.5f, down, t))
        for (k in 1..5) {
            t += 8
            touch(stylus(MotionEvent.ACTION_MOVE, cx + k * 10, cy, 0.5f + k * 0.05f, down, t))
        }
        t += 8
        touch(stylus(MotionEvent.ACTION_UP, cx + 50, cy, 0f, down, t))
        idle(t - SystemClock.uptimeMillis() + 20)
    }

    // ------------------------------------------------------------------

    @Test
    fun screensOpenWithoutErrors() {
        launch(MainActivity::class.java) {
            idle(100)
            val main = it.get()
            assertFalse("los consejos no deben salir enseguida", main.showTips)
            // Sin ninguna PC, a los pocos segundos aparecen los consejos de «¿No aparece tu PC?».
            idle(MainActivity.TIPS_AFTER_MS + 2500)
            assertTrue("faltan los consejos tras buscar sin éxito", main.showTips || main.foundCount > 0)
        }
        launch(SettingsActivity::class.java) { idle(100) }
        launch(MenuEditorActivity::class.java) { idle(100) }
        launch(WheelEditorActivity::class.java) { frames(500) }
    }

    /** Lo que hace la PC por adb al conectar el cable: am start -n <AppComponent> --ez <AppUSBExtra> true. */
    @Test
    fun pcOpensTheAppThroughTheCable() {
        val ctx = ApplicationProvider.getApplicationContext<DoppelApp>()
        val cn = ComponentName.unflattenFromString("com.doppel.tableta/.ui.MainActivity")!! // = server.AppComponent
        assertEquals(ctx.packageName, cn.packageName)
        assertEquals(MainActivity::class.java.name, cn.className)
        assertEquals("com.doppel.tableta.USB", MainActivity.EXTRA_USB) // = server.AppUSBExtra
        val intent = Intent().setComponent(cn).putExtra(MainActivity.EXTRA_USB, true)
        launch(MainActivity::class.java, Intent(intent)) { ctl ->
            idle(50)
            val next = shadowOf(ctl.get()).nextStartedActivity
            assertEquals(TabletActivity::class.java.name, next?.component?.className)
            assertEquals("127.0.0.1", next.getStringExtra(TabletActivity.EXTRA_HOST))
            // Con la app ya abierta llega como intent nuevo (SINGLE_TOP).
            ctl.newIntent(Intent(intent))
            idle(50)
            assertEquals(TabletActivity::class.java.name, shadowOf(ctl.get()).nextStartedActivity?.component?.className)
        }
        // Abierta de nuevo desde «Recientes» con aquel intent: no se reconecta sola.
        launch(MainActivity::class.java, Intent(intent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)) { ctl ->
            idle(50)
            assertNull(shadowOf(ctl.get()).nextStartedActivity)
        }
        // Con «Conectarse sola por cable» apagado, solo se muestra el inicio.
        ctx.settings.autoUsb = false
        try {
            launch(MainActivity::class.java, Intent(intent)) { ctl ->
                idle(50)
                assertNull(shadowOf(ctl.get()).nextStartedActivity)
            }
        } finally {
            ctx.settings.autoUsb = true
        }
    }

    /** Con el cable listo (adb reverse), la app se conecta sola, una vez. */
    @Test
    fun cableFoundConnectsOnce() {
        val ss = runCatching { ServerSocket(Wire.DEFAULT_PORT, 50, InetAddress.getByName("127.0.0.1")) }.getOrNull()
        assumeTrue("el puerto ${Wire.DEFAULT_PORT} está ocupado", ss != null)
        ss!!
        // El saludo de una PC con Doppel: firma, versión, id, nombre, sistema, versión del programa, reto.
        val name = "PC por cable".toByteArray()
        val ver = "1.1.0".toByteArray()
        val hello = Wire.MAGIC.toByteArray() + byteArrayOf(Wire.VERSION.toByte(), 0) + ByteArray(16) { 7 } +
            byteArrayOf(name.size.toByte(), 0) + name + byteArrayOf(Wire.OS_WINDOWS.toByte()) +
            byteArrayOf(ver.size.toByte(), 0) + ver + ByteArray(32)
        val frame = Frames.frame(Wire.MSG_SERVER_HELLO, hello)
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching { c.use { it.getOutputStream().write(frame) } }
            }
        }
        try {
            launch(MainActivity::class.java) { ctl ->
                var next: Intent? = null
                val end = System.currentTimeMillis() + 6000
                while (next == null && System.currentTimeMillis() < end) {
                    idle(20)
                    Thread.sleep(20)
                    next = shadowOf(ctl.get()).nextStartedActivity
                }
                assertEquals("no se conectó sola por el cable", TabletActivity::class.java.name, next?.component?.className)
                assertEquals("127.0.0.1", next!!.getStringExtra(TabletActivity.EXTRA_HOST))
                // Al volver (p. ej. tras «Desconectar») con el cable puesto, no se reconecta sola.
                ctl.pause()
                ctl.resume()
                val until = System.currentTimeMillis() + 2500
                while (System.currentTimeMillis() < until) {
                    idle(20)
                    Thread.sleep(20)
                    assertNull("se volvió a conectar sola", shadowOf(ctl.get()).nextStartedActivity)
                }
            }
        } finally {
            ss.close()
        }
    }

    @Test
    fun penTestRecognizesStrokeAndGestures() {
        launch(PenTestActivity::class.java) { ctl ->
            val a = ctl.get()
            idle(100)
            stroke(640f, 400f, { a.dispatchTouchEvent(it) }, { a.dispatchGenericMotionEvent(it) })
            idle(800) // fin del trazo + espera de rechazo de palma
            tap(2) { a.dispatchTouchEvent(it) }
            assertEquals("2 dedos → Deshacer", a.lastGesture)
            idle(200)
            tap(3) { a.dispatchTouchEvent(it) }
            assertEquals("3 dedos → Rehacer", a.lastGesture)
            idle(200)
            tap(4) { a.dispatchTouchEvent(it) }
            assertEquals("4 dedos → Rueda de herramientas", a.lastGesture)

            // Una palma (contacto enorme) con otro dedo no es un gesto.
            idle(200)
            val down = SystemClock.uptimeMillis()
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_DOWN, listOf(300f to 300f), down, down, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(300f to 300f, 500f to 300f), down, down + 20, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(300f to 300f, 500f to 300f), down, down + 80, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_UP, listOf(300f to 300f), down, down + 90, majorPx = 400f))
            idle(120)
            assertEquals("4 dedos → Rueda de herramientas", a.lastGesture)
        }
    }

    // ------------------------------------------------------------------
    // Sesión real contra la PC simulada

    private fun startServer(port: Int = ServerSocket(0).use { it.localPort }): Int {
        val bin = System.getenv("DOPPEL_SERVER")
        assumeTrue("DOPPEL_SERVER no está definido: se omite la sesión con la PC", !bin.isNullOrBlank() && File(bin).canExecute())
        val cfg = Files.createTempDirectory("doppel-ui").toFile().apply { deleteOnExit() }
        val p = ProcessBuilder(
            bin, "--simular", "--sin-adb", "--puerto", port.toString(), "--nombre", "PC de prueba",
            "--config", File(cfg, "config.json").path,
        ).redirectErrorStream(true).start()
        proc = p
        thread(isDaemon = true) { p.inputStream.bufferedReader().forEachLine { lines += it } }
        waitLine(Regex("Esperando a la tableta"), 15_000)
        return port
    }

    private fun waitLine(re: Regex, timeoutMs: Long = 5000, from: Int = 0): MatchResult {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            for (i in from until lines.size) re.find(lines[i])?.let { return it }
            idle(5)
            Thread.sleep(10)
        }
        throw AssertionError("no apareció «${re.pattern}» en la salida de la PC:\n" + lines.joinToString("\n"))
    }

    private fun waitUntil(timeoutMs: Long, what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!ok()) {
            if (System.currentTimeMillis() > end) throw AssertionError("$what\n" + lines.joinToString("\n"))
            idle(10)
            Thread.sleep(10)
        }
    }

    /**
     * Conectada por la red (con PIN, como por Wi-Fi); al enchufar el cable se
     * pasa sola a él (menos retraso).
     */
    @Test
    fun pluggingTheCableSwitchesFromWifi() {
        assumeTrue("el puerto ${Wire.DEFAULT_PORT} está ocupado", runCatching { ServerSocket(Wire.DEFAULT_PORT).close() }.isSuccess)
        // Una IP de esta máquina en la red (no 127.x): la PC la trata como Wi-Fi.
        val lan = NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
        assumeTrue("esta máquina no tiene una IP de red", lan != null)
        val port = startServer(Wire.DEFAULT_PORT)
        val ctx = ApplicationProvider.getApplicationContext<DoppelApp>()
        launch(TabletActivity::class.java, TabletActivity.intent(ctx, lan!!, port, "PC de prueba")) { ctl ->
            val a = ctl.get()
            // Por la red la PC pide el PIN que muestra en su ventana.
            waitUntil(10_000, "no pidió el PIN por la red") { a.ui.pin != null }
            val pin = waitLine(Regex("PIN en la tableta:\\s+(\\d{3}) (\\d{3})"))
            a.submitPin(pin.groupValues[1] + pin.groupValues[2])
            waitUntil(10_000, "no se conectó por la red") { a.ui.connected }
            waitLine(Regex("Conectada «.+» por Wi-Fi/red"))
            assertEquals(lan, a.currentHost)
            val mark = lines.size
            // Android avisa que se conectó el cable USB.
            @Suppress("DEPRECATION")
            ctx.sendStickyBroadcast(Intent(UsbCable.ACTION_USB_STATE).putExtra(UsbCable.EXTRA_CONNECTED, true))
            waitUntil(10_000, "no se pasó al cable") { a.currentHost == "127.0.0.1" && a.ui.connected }
            waitLine(Regex("Desconectada «.+»"), from = mark)
            waitLine(Regex("Conectada «.+» por cable USB"), from = mark)
        }
    }

    @Test
    fun tabletSessionSendsPenTouchAndShortcuts() {
        val port = startServer()
        val ctx = ApplicationProvider.getApplicationContext<DoppelApp>()
        val intent: Intent = TabletActivity.intent(ctx, "127.0.0.1", port, "PC de prueba")
        assertFalse("la prueba gratis aún no empieza", ctx.license.trial.started)
        launch(TabletActivity::class.java, intent) { ctl ->
            val a = ctl.get()
            val end = System.currentTimeMillis() + 10_000
            while (!a.ui.connected && System.currentTimeMillis() < end) {
                idle(10)
                Thread.sleep(10)
            }
            assertTrue("la tableta no se conectó:\n" + lines.joinToString("\n"), a.ui.connected)
            assertTrue("la prueba gratis empieza con la primera conexión", ctx.license.trial.started)
            waitLine(Regex("Conectada «.+» por (USB|cable)"))
            idle(100)

            // Lápiz en el centro de la tableta → centro del monitor simulado (1920×1080).
            var mark = lines.size
            stroke(640f, 400f, { a.dispatchTouchEvent(it) }, { a.dispatchGenericMotionEvent(it) })
            waitLine(Regex("lápiz baja 9[3-9]\\d,5\\d\\d p=0\\.50"), from = mark)
            waitLine(Regex("lápiz mueve 1\\d{3},5\\d\\d p=0\\.7"), from = mark)
            waitLine(Regex("lápiz sube"), from = mark)
            idle(800)
            waitLine(Regex("lápiz sale"), from = mark)

            // 2 dedos = deshacer (Ctrl+Z), 3 dedos = rehacer (Ctrl+Shift+Z en el perfil de Photoshop).
            mark = lines.size
            tap(2) { a.dispatchTouchEvent(it) }
            waitLine(Regex("teclas ↓Ctrl ↓Z ↑Z ↑Ctrl"), from = mark)
            idle(200)
            mark = lines.size
            tap(3) { a.dispatchTouchEvent(it) }
            waitLine(Regex("teclas ↓Ctrl ↓Shift ↓Z ↑Z ↑Shift ↑Ctrl"), from = mark)

            // Dos dedos que se mueven (pellizco) van a la PC como toque, para el zoom del lienzo.
            idle(200)
            mark = lines.size
            val down = SystemClock.uptimeMillis()
            var t = down
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_DOWN, listOf(500f to 400f), down, t))
            t += 10
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(500f to 400f, 700f to 400f), down, t))
            for (k in 1..8) {
                t += 16
                a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_MOVE, listOf(500f - k * 12 to 400f, 700f + k * 12 to 400f), down, t))
            }
            t += 16
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(404f to 400f, 796f to 400f), down, t))
            t += 10
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_UP, listOf(404f to 400f), down, t))
            idle(t - SystemClock.uptimeMillis() + 30)
            waitLine(Regex("táctil \\d:baja"), from = mark)
            waitLine(Regex("táctil \\d:sube"), from = mark)

            // 4 dedos abren la rueda de herramientas donde estaban los dedos (en la tableta).
            idle(200)
            mark = lines.size
            tap(4) { a.dispatchTouchEvent(it) }
            frames(450)
            assertTrue("la rueda no se abrió con 4 dedos", a.ui.wheelOpen)
            assertFalse("el menú de botones no debe abrirse", a.ui.menuOpen)
            val at = a.ui.wheelAt
            // Los dedos de tap(4) están en x 400…760, y 420…460: su centro es (580, 440).
            assertTrue("la rueda no está donde estaban los dedos: $at", at != null && abs(at.x - 580f) < 1f && abs(at.y - 440f) < 1f)

            // Tocar el pincel (anillo interior, arriba) manda su tecla (B en Photoshop) y cierra la rueda.
            val g = WheelGeometry(Wheels.INNER, Wheels.OUTER, 1f, 1f) // mdpi: 1 dp = 1 px
            fingerTap(580f, 440f - g.mid(Ring.INNER)) { a.dispatchTouchEvent(it) }
            waitLine(Regex("teclas ↓B ↑B"), from = mark)
            frames(300)
            assertFalse("la rueda no se cerró al elegir", a.ui.wheelOpen)

            // Mantener presionado un icono abre su editor; Atrás lo cierra y luego cierra la rueda.
            mark = lines.size
            tap(4) { a.dispatchTouchEvent(it) }
            frames(450)
            assertTrue("la rueda no se abrió otra vez", a.ui.wheelOpen)
            val ox = 580f
            val oy = 440f - g.mid(Ring.OUTER)
            val held = SystemClock.uptimeMillis()
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_DOWN, listOf(ox to oy), held, held))
            waitUntil(5000, "mantener presionado no abrió el editor de la ranura") { a.ui.wheelEdit != null }
            assertEquals(SlotRef(Ring.OUTER, 0), a.ui.wheelEdit)
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_UP, listOf(ox to oy), held, SystemClock.uptimeMillis()))
            frames(200)
            assertEquals("soltar el dedo no debe cerrar el editor", SlotRef(Ring.OUTER, 0), a.ui.wheelEdit)
            assertTrue(a.ui.wheelOpen)
            a.onBackPressedDispatcher.onBackPressed()
            frames(100)
            assertNull("Atrás no cerró el editor", a.ui.wheelEdit)
            assertTrue("Atrás debe cerrar primero solo el editor", a.ui.wheelOpen)
            a.onBackPressedDispatcher.onBackPressed()
            frames(300)
            assertFalse("Atrás no cerró la rueda", a.ui.wheelOpen)
            // Nada de esto (los 4 dedos, el dedo sobre la rueda) llegó a la PC como toque o teclas.
            Thread.sleep(300)
            idle(50)
            val leaked = lines.drop(mark).filter { "táctil" in it || "teclas" in it }
            assertTrue("la rueda dejó pasar toques a la PC: $leaked", leaked.isEmpty())

            mark = lines.size
            ctl.pause().stop()
            waitLine(Regex("Desconectada «"), from = mark)
        }
    }
}
