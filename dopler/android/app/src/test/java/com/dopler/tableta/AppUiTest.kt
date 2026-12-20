package com.dopler.tableta

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.dopler.tableta.ui.MainActivity
import com.dopler.tableta.ui.MenuEditorActivity
import com.dopler.tableta.ui.PenTestActivity
import com.dopler.tableta.ui.SettingsActivity
import com.dopler.tableta.ui.TabletActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Pruebas de las pantallas con Robolectric: abren cada actividad, mandan
 * eventos de lápiz y de dedos como los de Android, y (si DOPLER_SERVER apunta
 * al programa de la PC) comprueban que lleguen a la PC simulada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-mdpi")
class AppUiTest {
    private var proc: Process? = null
    private val lines = CopyOnWriteArrayList<String>()

    @Before
    fun pauseFrames() {
        // Sin esto, Robolectric dibuja los cuadros al instante y una animación
        // infinita (el indicador de «Buscando…») no termina nunca.
        ShadowChoreographer.setPaused(true)
    }

    @After
    fun stopServer() {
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

    private fun idle(ms: Long = 0) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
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
            assertEquals("4 dedos → Menú rápido", a.lastGesture)

            // Una palma (contacto enorme) con otro dedo no es un gesto.
            idle(200)
            val down = SystemClock.uptimeMillis()
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_DOWN, listOf(300f to 300f), down, down, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(300f to 300f, 500f to 300f), down, down + 20, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), listOf(300f to 300f, 500f to 300f), down, down + 80, majorPx = 400f))
            a.dispatchTouchEvent(fingerEvent(MotionEvent.ACTION_UP, listOf(300f to 300f), down, down + 90, majorPx = 400f))
            idle(120)
            assertEquals("4 dedos → Menú rápido", a.lastGesture)
        }
    }

    // ------------------------------------------------------------------
    // Sesión real contra la PC simulada

    private fun startServer(): Int {
        val bin = System.getenv("DOPLER_SERVER")
        assumeTrue("DOPLER_SERVER no está definido: se omite la sesión con la PC", !bin.isNullOrBlank() && File(bin).canExecute())
        val port = ServerSocket(0).use { it.localPort }
        val cfg = Files.createTempDirectory("dopler-ui").toFile().apply { deleteOnExit() }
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

    @Test
    fun tabletSessionSendsPenTouchAndShortcuts() {
        val port = startServer()
        val ctx = ApplicationProvider.getApplicationContext<DoplerApp>()
        val intent: Intent = TabletActivity.intent(ctx, "127.0.0.1", port, "PC de prueba")
        launch(TabletActivity::class.java, intent) { ctl ->
            val a = ctl.get()
            val end = System.currentTimeMillis() + 10_000
            while (!a.ui.connected && System.currentTimeMillis() < end) {
                idle(10)
                Thread.sleep(10)
            }
            assertTrue("la tableta no se conectó:\n" + lines.joinToString("\n"), a.ui.connected)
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

            // 4 dedos abren el menú rápido (en la tableta; no se manda nada a la PC).
            idle(200)
            tap(4) { a.dispatchTouchEvent(it) }
            idle(50)
            assertTrue("el menú no se abrió con 4 dedos", a.ui.menuOpen)

            mark = lines.size
            ctl.pause().stop()
            waitLine(Regex("Desconectada «"), from = mark)
        }
    }
}
