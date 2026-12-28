package io.github.arcangel221001wq.trazo

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.wheelPercent
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lo que hace fácil usar la app: los nombres de los botones, los deslizadores dentro de las listas, los menús y los campos. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class DetallesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    private fun rest() { repeat(3) { rule.waitForIdle(); m.settle() }; rule.waitForIdle() }
    private fun gallery() { rule.setContent { App(m, NoActions()) }; rest() }
    private fun canvas() {
        gallery()
        m.newDrawing(160, 120, 72f, 0xFFFFFF, "Prueba")
        m.waitFor("el lienzo") { rule.waitForIdle(); m.screen == Screen.CANVAS }
        m.rt.setSurface(fakeSurface(), 1280, 800)
        m.waitFor("el dibujo") { rule.waitForIdle(); m.doc != null }
        rest()
    }
    private fun tap(t: String) { rule.onAllNodesWithText(t).onFirst().performClick(); rest() }
    private fun color(): Int = m.rt.get { e -> val p = e.readLayer(e.doc.layers[0]); ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) }

    /** Los botones que son solo un dibujo dicen cómo se llaman al mantenerlos apretados, y así no hacen nada más. */
    @Test fun mantenerUnBotonDiceComoSeLlama() {
        canvas()
        val button = rule.onNodeWithContentDescription("Acciones")
        rule.onNodeWithText("Acciones").assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(700)
        rule.onNodeWithText("Acciones").assertIsDisplayed()
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Acciones").assertIsDisplayed()
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("Acciones").assertDoesNotExist()
        rule.mainClock.autoAdvance = true; rest()
        assertNull("mantenerlo no lo usa", m.studio.pop)
        button.performClick(); rest()
        assertEquals("actions", m.studio.pop)
    }

    /** Al deslizar una lista con el dedo sobre un deslizador, se mueve la lista y no el valor. */
    @Test fun bajarPorUnaListaNoCambiaLosValores() {
        canvas()
        m.openEditor("pluma"); rest(); tap("Trazo")
        val slider = rule.onNode(hasText("Espaciado", substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        fun now() = m.brush["pluma"]!!.spacing
        val before = now()
        slider.performTouchInput { swipe(center, center - Offset(6f, 160f), 200) }; rest()
        slider.performTouchInput { swipe(center, center + Offset(-6f, 160f), 200) }; rest()
        assertEquals(before, now(), 0f)
        slider.performTouchInput { swipe(center, center + Offset(160f, 6f), 200) }; rest()
        assertTrue("a los lados, sí: ${now()}", abs(now() - before) > .05f)
    }

    /** «Restablecer» deja el ajuste como al empezar, sin salir de él. */
    @Test fun restablecerUnAjuste() {
        canvas(); m.act { it.fillLayer(0xCC4444) }; rest()
        val s = m.studio
        s.adjustStart(AdjKind.HSB); rest()
        s.hsb[0] = 120f; s.hsb[1] = -.5f; s.adjustUpdate(); rest()
        tap("Restablecer")
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), s.hsb.copyOf(3), 0f)
        assertEquals("adjust", m.tool)
        tap("Aplicar"); assertEquals("paint", m.tool)
        assertEquals("sin mover nada, queda el mismo color", 0xCC4444, color())
        // y si se vuelve a mover, se aplica
        s.adjustStart(AdjKind.HSB); rest(); s.hsb[0] = 120f; s.adjustUpdate(); rest(); tap("Aplicar")
        assertFalse(color() == 0xCC4444)
    }

    /** Las opciones y el modo de una capa dicen de cuál son: pueden no ser los de la elegida. */
    @Test fun lasOpcionesDicenDeQueCapaSon() {
        canvas(); repeat(2) { m.act { it.addLayer() }; rest() }
        m.studio.pop = "layers"; rest()
        rule.onAllNodesWithText("Capa 3").assertCountEquals(1)
        rule.onNodeWithContentDescription("Opciones de la capa").performClick(); rest()
        val title = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        rule.onNode(hasText("Capa 3") and title).assertIsDisplayed()
        m.onLayer(m.doc!!.layers[0].id); rest()
        rule.onNode(hasText("Capa 3") and title).assertIsDisplayed()
    }

    /** El tamaño de la rueda: mientras no se elija uno, el más grande que se ve entero; uno elegido se respeta. */
    @Test fun elTamanoDeLaRueda() {
        canvas(); m.wheelTools.clear(); m.wheelTools.addAll(WHEEL_TOOLS)
        assertEquals(0, m.wheelSize)
        for ((w, h) in listOf(1280f to 800f, 1205f to 753f, 753f to 1205f, 1422f to 889f)) assertTrue("en $w × $h: ${m.wheelPercent(w, h)}", m.wheelPercent(w, h) in 80..96)
        assertEquals("donde sobra lugar, el normal", 100, m.wheelPercent(1800f, 1400f))
        assertEquals("donde no cabe ni chica, el normal", 100, m.wheelPercent(400f, 753f))
        val auto = m.wheelPercent(1280f, 800f)
        rule.mainClock.autoAdvance = false
        m.openWheel(1280f, 800f); rule.waitForIdle(); repeat(10) { rule.mainClock.advanceTimeByFrame() }; rule.mainClock.advanceTimeBy(1500)
        fun pinch(from: Float, to: Float) {
            rule.onAllNodes(isRoot()).onFirst().performTouchInput {
                down(0, Offset(1280f - from, 800f)); down(1, Offset(1280f + from, 800f)); moveTo(1, Offset(1280f + to, 800f)); up(1); up(0)
            }
            repeat(3) { rule.mainClock.advanceTimeByFrame() }
        }
        pinch(200f, 208f); assertEquals("apoyar dos dedos no es elegir", 0, m.wheelSize)
        pinch(200f, 280f); assertEquals("se agranda desde el tamaño que se ve", (auto * 1.2f / 5).roundToInt() * 5, m.wheelSize)
        m.wheelAt = null; rule.mainClock.autoAdvance = true; rest()
        val chosen = m.wheelSize
        assertEquals("se respeta", chosen, m.wheelPercent(1205f, 753f))
        m.studio.fourFinger = "full"; m.wheelTools.removeAt(0)
        m.dialog = "gest"; rest(); rule.onNodeWithText("$chosen %").assertIsDisplayed()
        tap("Restablecer")
        assertEquals(0, m.wheelSize); assertEquals("wheel", m.studio.fourFinger); assertEquals(WHEEL_TOOLS, m.wheelTools.toList())
        rule.onNodeWithText("$auto %").assertIsDisplayed()
    }

    /** La rueda de color se abre donde se tocó, pero entera: junto a un borde se corre lo que haga falta. */
    @Test fun laRuedaSeVeEnteraEnLasEsquinas() {
        canvas()
        val w = rule.activity.window.decorView.width; val h = rule.activity.window.decorView.height
        fun border(x: Float, y: Float): List<Int> {
            rule.mainClock.autoAdvance = false
            m.openWheel(x, y); rule.waitForIdle()
            repeat(10) { rule.mainClock.advanceTimeByFrame() }; rule.mainClock.advanceTimeBy(1500)
            val p = rule.runOnUiThread { rule.activity.picture() }
            m.wheelAt = null
            repeat(10) { rule.mainClock.advanceTimeByFrame() }; rule.mainClock.autoAdvance = true; rest()
            // una franja junto a cada borde
            return (0 until h step 3).flatMap { listOf(p.getPixel(6, it), p.getPixel(w - 7, it)) } + (0 until w step 3).flatMap { listOf(p.getPixel(it, 6), p.getPixel(it, h - 7)) }
        }
        val center = border(w / 2f, h / 2f)
        for ((x, y) in listOf(0f to 0f, w - 1f to 0f, 0f to h - 1f, w - 1f to h - 1f)) assertEquals("en $x, $y nada llega al borde", center, border(x, y))
    }

    /** La ayuda va por temas: se abre en el primero, y tocar un tema lo muestra o lo esconde. */
    @Test fun laAyudaVaPorTemas() {
        gallery(); m.dialog = "help"; rest()
        val pen = hasText("S Pen: dibuja con presión", substring = true); val layers = hasText("Desliza una capa a la izquierda", substring = true)
        rule.onNode(pen).assertIsDisplayed(); rule.onNode(layers).assertDoesNotExist()
        tap("S Pen, dedos y la mano"); rule.onNode(pen).assertDoesNotExist()
        val topic = rule.onNodeWithText("Capas")
        assertTrue(SemanticsActions.Expand in topic.fetchSemanticsNode().config)
        tap("Capas"); rule.onNode(layers).assertExists()
        assertTrue(SemanticsActions.Collapse in topic.fetchSemanticsNode().config)
    }

    /** Todo el recuadro de un campo sirve para empezar a escribir, también su borde. */
    @Test fun elBordeDeUnCampoTambienSeToca() {
        canvas(); m.dialog = "renameDoc"; rest()
        val field = rule.onNode(hasSetTextAction())
        assertFalse(field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true)
        field.performTouchInput { click(Offset(width - 5f, 5f)) }; rest()
        assertTrue(field.fetchSemanticsNode().config[SemanticsProperties.Focused])
    }

    /** Un menú sale junto a su botón: si está en el centro de la ventana, centrado con él. */
    @Test fun elMenuSaleJuntoASuBoton() {
        gallery()
        fun menu(): Pair<Int, Int> { val v = windows().last(); return (v.layoutParams as WindowManager.LayoutParams).x to v.width }
        val w = rule.activity.window.decorView.width
        tap("Nuevo dibujo"); val (x, long) = menu()
        assertEquals("centrado", w / 2f, x + long / 2f, 4f)
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(40f, 1500f)) }; rest()
        rule.onNodeWithTag("new").performClick(); rest()
        val (x2, long2) = menu()
        val b = rule.onNodeWithTag("new").fetchSemanticsNode().boundsInRoot
        assertTrue("al lado del «+»: ${x2 + long2} y $b", x2 + long2 <= w && abs(x2 + long2 - b.right) <= 24 * m.dp)
    }

    /** Con la letra grande y la ventana angosta, lo que empieza y lo que termina quedan a la vista aunque el resto se deslice. */
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi", fontScale = 1.3f) fun loPrincipalNoSeEsconde() {
        canvas(); m.goHome(); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY && m.gallery.isNotEmpty() }; rest()
        val w = rule.activity.window.decorView.width
        fun whole(n: androidx.compose.ui.semantics.SemanticsNode) = n.boundsInRoot.right <= w && n.boundsInRoot.width >= n.size.width - 1
        assertTrue("«+»", whole(rule.onNodeWithTag("new").fetchSemanticsNode()))
        tap("Seleccionar"); assertTrue("«Listo»", whole(rule.onNodeWithText("Listo").fetchSemanticsNode()))
        tap("Listo"); rule.onNodeWithTag("new").performClick(); rest(); tap("Tamaño personalizado…")
        // lo primero que se ve son las medidas
        val wide = rule.onNodeWithContentDescription("Ancho").fetchSemanticsNode().boundsInRoot
        assertTrue("$wide", wide.top < 260 * m.dp && wide.height > 60)
    }
}
