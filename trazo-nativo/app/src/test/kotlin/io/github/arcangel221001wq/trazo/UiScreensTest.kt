package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.arcangel221001wq.trazo.engine.Blend
import io.github.arcangel221001wq.trazo.engine.DocInfo
import io.github.arcangel221001wq.trazo.engine.LayerInfo
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

/**
 * Compone cada pantalla de la app en la JVM (sin GPU: el lienzo queda vacío) y guarda capturas en build/ui-shots.
 * Sirve para ver la interfaz sin un dispositivo y para atrapar errores al componer.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class UiScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val out = File("build/ui-shots").also { it.mkdirs() }

    private val noAct = object : Actions {
        override fun openImage(asLayer: Boolean) {}
        override fun openProject() {}
        override fun saveProject() {}
        override fun shareImage() {}
        override fun exportImage(jpg: Boolean) {}
        override fun applyFullscreen(on: Boolean) {}
    }

    /** Las ventanas abiertas (la actividad, diálogos y menús), en orden. */
    private fun windows(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val f = wmg.javaClass.getDeclaredField("mViews"); f.isAccessible = true
        @Suppress("UNCHECKED_CAST") return ArrayList(f.get(wmg) as List<View>)
    }

    /** Dibuja la actividad y encima cada ventana (diálogo o menú) en su lugar, y guarda el PNG. */
    private fun shot(name: String, windowsExpected: Int = 1) {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        val main = rule.activity.window.decorView
        val ws = windows().filter { it.isShown && it.width > 0 }
        assertTrue("$name: se esperaban $windowsExpected ventanas y hay ${ws.size}", ws.size >= windowsExpected)
        val bm = Bitmap.createBitmap(main.width, main.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        rule.runOnUiThread {
            main.draw(c)
            for (v in ws) {
                if (v === main) continue
                val lp = v.layoutParams as? WindowManager.LayoutParams ?: continue
                if ((lp.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) c.drawColor(Color.argb((lp.dimAmount * 255).toInt(), 0, 0, 0))
                val hg = lp.gravity and Gravity.HORIZONTAL_GRAVITY_MASK; val vg = lp.gravity and Gravity.VERTICAL_GRAVITY_MASK
                val x = (if (hg == Gravity.CENTER_HORIZONTAL) (main.width - v.width) / 2 else 0) + lp.x
                val y = (if (vg == Gravity.CENTER_VERTICAL) (main.height - v.height) / 2 else 0) + lp.y
                c.save(); c.translate(x.toFloat(), y.toFloat()); v.draw(c); c.restore()
            }
        }
        FileOutputStream(File(out, "$name.png")).use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun model(): AppModel {
        val m = AppModel(RuntimeEnvironment.getApplication())
        // sin GPU en la prueba: el hilo de dibujo no arranca; se espera el aviso y se quita
        val t0 = System.currentTimeMillis()
        while (m.rt.failed == null && System.currentTimeMillis() - t0 < 5000) Thread.sleep(20)
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        m.glError = null
        return m
    }

    private fun fakeDoc(): DocInfo {
        fun l(id: Int, name: String, vis: Boolean = true, blend: Blend = Blend.NORMAL, op: Float = 1f, clip: Boolean = false) =
            LayerInfo(id, name, op, vis, blend, false, clip, false, true, 1)
        return DocInfo("prueba", "Retrato", 2480, 3508, 300f, 0xFFFFFF, true,
            listOf(l(1, "Fondo"), l(2, "Boceto", op = .45f), l(3, "Tinta", blend = Blend.of("multiply")), l(4, "Color", clip = true), l(5, "Luces", vis = false)),
            2, true, false, "Pincel", null, .35f, 0f, false, 1)
    }

    @Test
    fun pantallas() {
        val m = model()
        rule.setContent { App(m, noAct) }
        shot("01-galeria")

        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS; m.selectTool("pincel")
        shot("02-lienzo")

        rule.onNodeWithText("Archivo").performClick()
        shot("03-menu-archivo", 2)
        rule.onNodeWithText("Nuevo…").performClick()
        shot("04-dialogo-nuevo", 2)
        m.dialog = null

        for ((d, n) in listOf("pen" to "05-lapiz", "gest" to "06-gestos", "export" to "07-exportar", "help" to "08-ayuda", "paper" to "09-papel")) {
            m.dialog = d; shot(n, 2); m.dialog = null; rule.waitForIdle()
        }

        m.sideTab = "brushes"; shot("10-panel-pinceles"); m.sideTab = "layers"
        m.colorOpen = false; shot("10-color-plegado"); m.colorOpen = true

        for (t in listOf("cubeta", "frect", "vertices", "mano")) { m.selectTool(t); shot("11-opciones-$t") }

        // forma rápida en edición: un círculo dibujado a mano
        m.selectTool("pluma")
        val pts = (0..40).map { i -> val a = i / 40.0 * 2 * Math.PI; PenPoint((640 + 150 * cos(a)).toFloat(), (400 + 140 * sin(a)).toFloat(), .6f, i * 8L) }
        m.shapes.fromStroke("pluma", pts); m.shapes.strokeUp()
        shot("12-forma")
        m.shapes.discard()

        m.say("Guardado"); shot("13-aviso")

        // la rueda de color de 4 dedos (con su animación de apertura)
        rule.mainClock.autoAdvance = false
        m.openWheel(500f, 350f)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        shot("14-rueda")
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun avisoYRueda() {
        val m = model()
        rule.setContent { App(m, noAct) }
        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS
        rule.waitForIdle()
        m.say("Aviso de prueba")
        rule.waitForIdle()
        rule.onNodeWithText("Aviso de prueba").assertExists()
        shot("15-aviso")
        rule.mainClock.autoAdvance = false
        m.openWheel(500f, 350f)
        rule.waitForIdle()
        repeat(10) { rule.mainClock.advanceTimeByFrame() }
        rule.mainClock.advanceTimeBy(1500)
        shot("16-rueda")
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun iconos() {
        // todos los íconos se pueden leer (un error de sintaxis en un trazo haría caer la app al mostrarlo)
        for (n in io.github.arcangel221001wq.trazo.ui.Ic.paths.keys) assertTrue(n, io.github.arcangel221001wq.trazo.ui.Ic.path(n) != null)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun vertical() {
        val m = model()
        rule.setContent { App(m, noAct) }
        shot("20-galeria-vertical")
        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS
        shot("21-lienzo-vertical")
    }
}
