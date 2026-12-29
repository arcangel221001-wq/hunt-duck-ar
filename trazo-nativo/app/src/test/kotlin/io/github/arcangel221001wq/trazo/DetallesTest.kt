package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.gl.Shown
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.ClearOfFade
import io.github.arcangel221001wq.trazo.ui.Th
import io.github.arcangel221001wq.trazo.ui.renderText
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
    private val gpu = MesaGpu()
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), gpu) }

    @After fun close() { Th.light = false; m.settle(); m.close(); m.rt.join(5000) }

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
        canvas(); m.dialog = "canvas"; rest()
        val field = rule.onNodeWithContentDescription("Alto en píxeles")
        assertFalse(field.focused())
        field.performTouchInput { click(Offset(width - 5f, 5f)) }; rest()
        assertTrue(field.focused())
    }

    /** Tono, saturación y brillo siguen al color aunque cambie por otro lado (el código, el historial, el cuentagotas). */
    @Test fun losValoresSiguenAlColor() {
        canvas(); m.setPref("colTab", "value"); m.studio.pop = "colors"; rest()
        val hex = rule.onNodeWithContentDescription("Código hexadecimal del color")
        hex.performClick(); rest(); type(hex, "FF5A36")
        for (t in listOf("11°", "79 %", "100 %", "255", "90", "54")) rule.onNodeWithText(t).assertIsDisplayed()
        // un gris no tiene tono: se queda el de antes, y vuelve con la saturación
        m.setColor(0x808080); rest()
        for (t in listOf("11°", "0 %", "50 %")) rule.onNodeWithText(t).assertIsDisplayed()
        tap("Clásico"); m.setColor(0x0000FF); rest()
        rule.onNodeWithText("240°").assertIsDisplayed()
    }

    /** «Agregar texto» muestra lo escrito donde va a quedar: pegado a la izquierda, al centro o a la derecha de todo el recuadro. */
    @Test fun elTextoSeVeAlineado() {
        canvas(); m.dialog = "text"; rest()
        val field = rule.onNodeWithContentDescription("El texto")
        field.performTextInput("Hola"); rest()
        val wide = field.fetchSemanticsNode().size.width
        for ((name, at) in listOf("Izquierda" to 0f, "Centro" to .5f, "Derecha" to 1f)) {
            tap(name)
            val l = mutableListOf<TextLayoutResult>()
            field.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(l)
            val free = l[0].size.width - (l[0].getLineRight(0) - l[0].getLineLeft(0))
            assertTrue("$name: el texto usa todo el ancho (${l[0].size.width} de $wide)", l[0].size.width > wide * .9f)
            assertEquals(name, free * at, l[0].getLineLeft(0), 2f)
        }
    }

    /** …y con la letra con la que se va a dibujar, también la condensada, la negrita y la cursiva. */
    @Test fun elTextoSeVeConSuLetra() {
        canvas(); m.dialog = "text"; rest()
        val field = rule.onNodeWithContentDescription("El texto")
        field.performTextInput("Milímetro"); rest()
        /** Cuánto mide de ancho, en el cuadro y en el dibujo. */
        fun wide(font: String, bold: Boolean = false, italic: Boolean = false): Pair<Float, Float> {
            val l = mutableListOf<TextLayoutResult>()
            field.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(l)
            val bm = renderText("Milímetro", 1200, 200, 100f, font, bold, italic, "left", 0); val px = IntArray(1200 * 200); bm.getPixels(px, 0, 1200, 0, 0, 1200, 200)
            val xs = px.indices.filter { px[it] ushr 24 > 60 }.map { it % 1200 }
            return (l[0].getLineRight(0) - l[0].getLineLeft(0)) / l[0].layoutInput.style.fontSize.value / l[0].layoutInput.density.density to (xs.max() - xs.min()) / 100f
        }
        val sans = wide("sans")
        /** Lo ancho que es al lado de la común, igual en el cuadro que en el dibujo. */
        fun check(name: String, now: Pair<Float, Float>) {
            val a = now.first / sans.first
            assertEquals(name, now.second / sans.second, a, .05f); assertTrue("$name es otra letra: $a", abs(a - 1) > .02f)
        }
        for ((name, k) in listOf("Condensada" to "cond", "Serif" to "serif", "Mono" to "mono", "Manuscrita" to "hand")) { tap(name); check(name, wide(k)) }
        tap("Sans"); tap("Negrita"); check("Negrita", wide("sans", bold = true))
    }

    /** Con la interfaz clara, lo que rodea al papel también es claro, y sigue así si la GPU se reinicia. */
    @Test fun alrededorDelPapelSigueALaInterfaz() {
        canvas()
        fun stage() = m.rt.get { it.workspace }
        for ((light, rgb) in listOf(false to 0x17181B, true to 0xD9DADF, false to 0x17181B, true to 0xD9DADF)) { Th.light = light; rest(); assertEquals(rgb, stage()) }
        gpu.shows = { gpu.shows = { Shown.OK }; Shown.LOST }
        m.rt.post { it.redraw() }; m.waitFor("el motor nuevo") { gpu.starts.get() == 2 }; rest()
        assertEquals(0xD9DADF, stage())
    }

    private fun SemanticsNodeInteraction.focused() = fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true
    /** Lo elegido en un campo: lo que se escriba lo reemplaza. */
    private fun SemanticsNodeInteraction.chosen() = fetchSemanticsNode().config.let { c -> c[SemanticsProperties.EditableText].text.substring(c[SemanticsProperties.TextSelectionRange].min, c[SemanticsProperties.TextSelectionRange].max) }
    /** Lo que mandaría un teclado: las letras y la tecla ✓. */
    private fun type(field: SemanticsNodeInteraction, t: String) { field.performTextInput(t); rest(); field.performImeAction(); rest() }

    /** Cambiar un nombre es escribirlo: el cuadro se abre con el cursor puesto y todo elegido, y la tecla ✓ lo guarda. */
    @Test fun unNombreSeEscribeDeUnaVez() {
        canvas(); m.dialog = "renameDoc"; rest(); rule.mainClock.advanceTimeBy(1000); rest()
        val field = rule.onNode(hasSetTextAction())
        assertTrue(field.focused()); assertEquals("Prueba", field.chosen())
        // sin nada escrito no se cierra ni cambia
        field.performTextInput(" "); rest(); field.performImeAction(); rest()
        assertEquals("renameDoc", m.dialog); assertEquals("Prueba", m.doc!!.name)
        field.performTextReplacement(""); rest(); type(field, "Retrato")
        assertNull(m.dialog); m.waitFor("el nombre") { rule.waitForIdle(); m.doc!!.name == "Retrato" }
    }

    /** Al tocar un número queda todo elegido (se escribe encima), y la tecla ✓ termina de escribir. */
    @Test fun unNumeroSeEscribeEncima() {
        canvas(); m.dialog = "canvas"; rest()
        val field = rule.onNodeWithContentDescription("Ancho en píxeles")
        field.performClick(); rest()
        assertEquals("160", field.chosen())
        type(field, "320")
        assertEquals("320", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertFalse("sigue escribiendo", field.focused()); assertEquals("canvas", m.dialog)
        m.dialog = null; rest()
        // un código de color a medias no queda ahí como si fuera el del color
        m.setPref("colTab", "value"); m.setColor(0x24242A); m.studio.pop = "colors"; rest()
        val hex = rule.onNodeWithContentDescription("Código hexadecimal del color")
        hex.performClick(); rest(); assertEquals("24242A", hex.chosen())
        type(hex, "ff")
        assertEquals("24242A", hex.fetchSemanticsNode().config[SemanticsProperties.EditableText].text); assertEquals(0x24242A, m.color)
        hex.performClick(); rest(); type(hex, "ff5a36"); assertEquals(0xFF5A36, m.color)
    }

    /** Con el teclado abierto, un cuadro se achica (y no se corre): los botones de abajo quedan a la vista. */
    @Test fun elTecladoNoTapaLosBotonesDeUnCuadro() {
        gallery()
        for (d in listOf("new", "help")) {
            m.dialog = d; rest()
            val adjust = (windows().last().layoutParams as WindowManager.LayoutParams).softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            @Suppress("DEPRECATION") assertEquals(d, WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE, adjust)
            m.dialog = null; rest()
        }
    }

    /** Lo que se trae a la vista queda separado del borde que se desvanece; lo que ya se ve entero, donde está. */
    @Test fun loQueSeTraeALaVistaNoQuedaDesvanecido() {
        val s = ClearOfFade(28f)
        assertEquals("se ve entero", 0f, s.calculateScrollDistance(250f, 45f, 300f), 0f)
        assertEquals("estaba más abajo", 63f, s.calculateScrollDistance(290f, 45f, 300f), 0f)
        assertEquals("estaba más arriba", -38f, s.calculateScrollDistance(-10f, 45f, 300f), 0f)
        assertEquals("en una lista muy baja, en el medio", 42.5f, s.calculateScrollDistance(60f, 45f, 80f), 0f)
        assertEquals("no cabe: así se ve lo más que se puede", 0f, s.calculateScrollDistance(-10f, 100f, 80f), 0f)
    }

    /** El código de un color se escribe en un panel: con el teclado abierto, el panel queda arriba de él, abierto o fijo, y al cerrarlo vuelve. */
    @Test fun elTecladoNoTapaLoQueSeEscribe() {
        canvas(); m.setPref("colTab", "value")
        val root = rule.activity.window.decorView; val end = root.height - 800
        fun keys(px: Int) {
            rule.runOnUiThread { root.dispatchApplyWindowInsets(WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px)).setVisible(WindowInsetsCompat.Type.ime(), px > 0).build().toWindowInsets()!!) }
            rest()
        }
        fun field() = rule.onNodeWithContentDescription("Código hexadecimal del color")
        fun bottom() = field().fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        m.studio.pop = "colors"; rest(); field().performClick(); rest()
        keys(800); assertTrue("${bottom()} de $end", bottom() <= end && field().fetchSemanticsNode().boundsInRoot.height > 60)
        keys(0); m.studio.pop = null; rest()
        m.studio.pin("colors", true); m.studio.place("colors", 700f, 290f, 340f, 500f); rest()
        val at = bottom(); assertTrue("abajo de todo: $at", at > end)
        keys(800); assertEquals("si no se escribe en él, no se mueve", at, bottom(), .5f)
        field().performClick(); rest(); assertTrue("${bottom()} de $end", bottom() <= end)
        keys(0); assertEquals("vuelve a su lugar", at, bottom(), .5f)
    }

    /** Lo que hace el botón del lápiz se elige en «Ajustes del S Pen», y ahí mismo se ve si la tableta avisa al apretarlo. */
    @Test fun elBotonDelLapizSeEligeYSePrueba() {
        gallery(); m.dialog = "pen"; rest()
        rule.onNodeWithText("Botón del lápiz").assertIsDisplayed()
        rule.onNodeWithText("Cuentagotas").assertIsSelected()
        for (a in (PenActions.held + PenActions.once).reversed()) {
            rule.onNodeWithText(a.name).assertIsNotSelected(); tap(a.name)
            rule.onNodeWithText(a.name).assertIsSelected(); assertEquals(a.id, m.penButton)
        }
        val names = (PenActions.held + PenActions.once).map { it.name }
        fun chosen() = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }.filter { it in names }
        assertEquals("una sola", listOf("Cuentagotas"), chosen())
        // el menú radial es de la otra versión: aquí se ve elegido lo que hace en su lugar
        m.choosePenButton("radial"); rest(); assertEquals(listOf("Rueda de color"), chosen())
        val ask = "Para probarlo, apriétalo y toca aquí con el lápiz"; val works = "Funciona: Trazo nota cuando aprietas el botón"
        var t = 0L
        fun pen(action: Int, buttons: Int) {
            val at = rule.onNodeWithTag("pen-test").fetchSemanticsNode().boundsInWindow.center
            t += 100; val e = penEvent(action, Tip(at.x, at.y, t), buttons)
            rule.runOnUiThread { windows().last().let { w -> if (action > 200) w.dispatchGenericMotionEvent(e) else w.dispatchTouchEvent(e) } }; rest()
        }
        rule.onNodeWithTag("pen-test").performScrollTo(); rest()
        pen(MotionEvent.ACTION_DOWN, 0); pen(MotionEvent.ACTION_UP, 0); rule.onNodeWithText(ask).assertIsDisplayed()
        // la ventana del cuadro es otra: también le llegan los números de Samsung
        pen(211, MotionEvent.BUTTON_STYLUS_PRIMARY); assertTrue(m.penKey.on); rule.onNodeWithText(works).assertIsDisplayed()
        pen(212, 0); assertFalse(m.penKey.on); rule.onNodeWithText(works).assertIsDisplayed()
        // la próxima vez se vuelve a probar
        m.dialog = null; rest(); m.dialog = "pen"; rest(); rule.onNodeWithTag("pen-test").performScrollTo(); rest(); rule.onNodeWithText(ask).assertIsDisplayed()
    }

    /** Con un teclado se ve en qué botón se está, también en los que tienen su propio borde, elegidos o no. */
    @Test fun conUnTecladoSeVeDondeSeEsta() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        gallery(); m.dialog = "pen"; rest()
        for (name in listOf("Borrar", "Cuentagotas", "Listo")) {
            val node = rule.onNodeWithText(name)
            /** Cuántos renglones, de arriba abajo, son una raya de lado a lado con el color del marco. */
            fun lines(): Int {
                val r = node.fetchSemanticsNode().boundsInWindow; val v = windows().last()
                val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); rule.runOnUiThread { v.draw(Canvas(b)) }
                return (r.top.roundToInt() until r.bottom.roundToInt()).count { y -> (r.left.roundToInt() + 30 until r.right.roundToInt() - 30).all { x -> b.getPixel(x, y) == Th.ink.toArgb() } }
            }
            assertEquals(name, 0, lines()); node.requestFocus(); rest(); node.assertIsFocused(); assertEquals("$name: 2 dp arriba y 2 abajo", 8, lines())
        }
    }

    /** En pantalla completa, los cuadros y los menús tampoco muestran las barras del sistema: si no, todo lo de atrás salta. */
    @Test fun enPantallaCompletaNadaMuestraLasBarras() {
        gallery()
        fun hides(v: View) = v.rootWindowInsets.let { it == null || !it.isVisible(WindowInsets.Type.statusBars()) } || @Suppress("DEPRECATION") (v.systemUiVisibility and View.SYSTEM_UI_FLAG_FULLSCREEN) != 0
        m.dialog = "about"; rest(); assertFalse("sin pantalla completa, nada cambia", hides(windows().last())); m.dialog = null; rest()
        m.fullscreen = true; rest()
        m.dialog = "about"; rest(); assertTrue("un cuadro", hides(windows().last())); m.dialog = null; rest()
        rule.onNodeWithTag("new").performClick(); rest(); assertTrue("un menú", hides(windows().last()))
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
