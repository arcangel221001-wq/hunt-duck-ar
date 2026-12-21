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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.arcangel221001wq.trazo.engine.Blend
import io.github.arcangel221001wq.trazo.engine.DocInfo
import io.github.arcangel221001wq.trazo.engine.LayerInfo
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.Th
import io.github.arcangel221001wq.trazo.engine.AdjKind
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
        override fun exportPsd() {}
        override fun takePhoto() {}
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
        shot("01-galeria-vacia")
        rule.onNodeWithText("Lienzo nuevo").performClick()
        shot("01b-lienzo-nuevo", 2)
        rule.onNodeWithText("Cuadrado").performClick()
        rule.waitForIdle()
        // sin GPU, crear el dibujo se queda esperando al hilo de dibujo: se vuelve a la galería y se espera su lista
        m.screen = Screen.GALLERY
        rule.waitForIdle(); Thread.sleep(400); shadowOf(Looper.getMainLooper()).idle(); rule.waitForIdle()
        // obras de ejemplo (sin miniatura)
        m.gallery.clear()
        m.gallery.addAll(listOf(DrawingMeta("a", "Retrato", 2480, 3508, 1L, null), DrawingMeta("b", "Paisaje", 2960, 1848, 2L, null),
            DrawingMeta("c", "Bocetos", 2048, 2048, 3L, null), DrawingMeta("d", "Cómic", 1988, 3075, 4L, null), DrawingMeta("e", "Póster", 3840, 2160, 5L, null)))
        shot("01c-galeria")
        rule.onNodeWithText("Seleccionar").performClick()
        rule.onNodeWithText("Paisaje").performClick()
        shot("01d-galeria-seleccion")
        rule.onNodeWithText("Listo").performClick()

        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS; m.selectTool("paint")
        shot("02-lienzo")

        for (p in listOf("brushes", "layers", "colors", "adjust", "actions", "clip")) { m.studio.pop = p; shot("03-pop-$p"); m.studio.pop = null; rule.waitForIdle() }
        m.studio.pop = "colors"
        for (t in listOf("Clásico", "Armonía", "Valores", "Paletas", "Disco")) { rule.onNodeWithText(t).performClick(); shot("04-color-$t") }
        m.studio.pop = "actions"
        for (t in listOf("Lienzo", "Compartir", "Preferencias", "Ayuda", "Añadir")) { rule.onNodeWithText(t).performClick(); shot("05-acciones-$t") }
        m.studio.pop = "brushes"
        rule.onNodeWithText("Ajustes del pincel").performClick()
        shot("06-ajustes-pincel")
        m.studio.pop = "layers"
        rule.onAllNodesWithText("N", useUnmergedTree = true).onFirst().performClick()
        shot("07-capa-fusion")
        m.studio.pop = null; rule.waitForIdle()

        m.selectTool("select"); shot("08-seleccion")
        m.selectTool("transform"); rule.waitForIdle(); Thread.sleep(200); rule.waitForIdle()
        // la capa de prueba está vacía (no hay nada que transformar): se pone el estado a mano para ver las barras
        m.tool = "transform"; m.studio.xfQuad = floatArrayOf(600f, 400f, 1400f, 400f, 1400f, 1100f, 600f, 1100f); m.toast = null
        shot("09-transformar")
        m.say("Aviso arriba, sin tapar las barras"); shot("09b-aviso-con-barras"); m.toast = null
        m.studio.xfQuad = null; m.selectTool("paint")
        for (k in listOf(AdjKind.GAUSSIAN, AdjKind.HSB, AdjKind.CURVES, AdjKind.GRADIENT, AdjKind.BALANCE)) { m.studio.adjustStart(k); shot("10-ajuste-${k.name.lowercase()}") }
        m.studio.adjustFinish(false); m.selectTool("paint")

        for ((d, n) in listOf("text" to "11-texto", "canvas" to "12-lienzo-tamano", "guide" to "13-guia", "info" to "14-info", "pen" to "15-lapiz",
            "gest" to "16-gestos", "help" to "17-ayuda", "paper" to "18-papel", "new" to "19-nuevo")) {
            m.dialog = d; shot(n, 2); m.dialog = null; rule.waitForIdle()
        }

        // forma rápida en edición: un círculo dibujado a mano
        m.selectTool("pluma")
        val pts = (0..40).map { i -> val a = i / 40.0 * 2 * Math.PI; PenPoint((640 + 150 * cos(a)).toFloat(), (400 + 140 * sin(a)).toFloat(), .6f, i * 8L) }
        m.shapes.fromStroke("pluma", pts); m.shapes.strokeUp()
        shot("20-forma")
        m.shapes.discard()

        m.studio.hideUi = true; shot("21-sin-interfaz"); m.studio.hideUi = false
        Th.light = true; m.studio.pop = "layers"; shot("22-claro"); m.studio.pop = null; Th.light = false

        // la rueda de color de 4 dedos (con su animación de apertura)
        rule.mainClock.autoAdvance = false
        m.openWheel(500f, 350f)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1500)
        shot("23-rueda")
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
        shot("15-aviso")
        rule.onNodeWithText("Aviso de prueba", useUnmergedTree = true).assertExists()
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
