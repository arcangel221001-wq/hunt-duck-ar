package io.github.arcangel221001wq.trazo

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.FutureTask

/** Los botones y los paneles con el motor de verdad: cada uno hace lo que dice, y sobre lo que se está viendo. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class InterfazTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Las veces que se pidió la cámara. */
    private var photos = 0
    private val noAct = object : Actions {
        override fun openImage(asLayer: Boolean) {}
        override fun openProject() {}
        override fun saveProject() {}
        override fun shareImage() {}
        override fun exportImage(jpg: Boolean) {}
        override fun applyFullscreen(on: Boolean) {}
        override fun exportPsd() {}
        override fun takePhoto() { photos++ }
        override fun importTip(brushId: String, invert: Boolean) {}
        override fun importBrush() {}
        override fun shareBrush(id: String) {}
        override fun openFull(carry: Boolean) { full += carry }
    }
    /** Las veces que se pidió la versión completa, y si era con el dibujo. */
    private val full = ArrayList<Boolean>()

    private val disk = object : Disk() {
        @Volatile var full = false
        override fun output(f: File): FileOutputStream { if (full) throw IOException("open failed: ENOSPC (No space left on device)"); return super.output(f) }
    }
    /** Hasta que esto termina, nada lee ni escribe en el disco. */
    private var before: FutureTask<*>? = null
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu(), disk, before) }

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    /** Deja que termine todo: la interfaz, el motor y el disco. */
    private fun rest() { repeat(3) { rule.waitForIdle(); m.settle() }; rule.waitForIdle() }

    private fun gallery() { rule.setContent { App(m, noAct) }; rest() }
    private fun canvas(w: Int = 160, h: Int = 120) {
        gallery()
        m.newDrawing(w, h, 72f, 0xFFFFFF, "Prueba")
        m.waitFor("el lienzo") { rule.waitForIdle(); m.screen == Screen.CANVAS }
        m.rt.setSurface(fakeSurface(), 1280, 800)
        m.waitFor("el dibujo") { rule.waitForIdle(); m.doc != null }
        rest()
    }

    private fun text(t: String) = rule.onNodeWithText(t)
    private fun tap(t: String) { rule.onAllNodesWithText(t).onFirst().performClick(); rest() }
    /** Un campo para escribir que ahora dice [now]. */
    private fun field(now: String): SemanticsNodeInteraction =
        rule.onNode(hasSetTextAction() and SemanticsMatcher("dice «$now»") { it.config.getOrNull(SemanticsProperties.EditableText)?.text == now })
    private fun fields(): List<String> = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().map { it.config[SemanticsProperties.EditableText].text }

    /** Al abrir la app, la lista de los dibujos llega del disco un poco después: mientras tanto, no se dice que no hay ninguno. */
    @Test fun laGaleriaNoSeDaPorVaciaSinLeerla() {
        val wait = FutureTask({}, null); before = wait
        rule.mainClock.autoAdvance = false
        rule.setContent { App(m, noAct) }
        rule.mainClock.advanceTimeBy(200)
        text("Tu galería está vacía").assertDoesNotExist(); text("Cargando tus dibujos…").assertDoesNotExist()
        rule.mainClock.advanceTimeBy(600)
        text("Tu galería está vacía").assertDoesNotExist(); text("Cargando tus dibujos…").assertIsDisplayed()
        wait.run(); m.waitFor("la lista") { m.galleryRead }
        rule.mainClock.autoAdvance = true; rest()
        text("Cargando tus dibujos…").assertDoesNotExist(); text("Tu galería está vacía").assertIsDisplayed()
    }

    /** «Atrás» en la galería termina de seleccionar (antes cerraba la app). */
    @Test fun atrasTerminaDeSeleccionar() {
        canvas(); m.goHome(); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY && m.gallery.isNotEmpty() }; rest()
        assertFalse(rule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
        tap("Seleccionar"); tap("Prueba"); text("1 seleccionada").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rest()
        text("1 seleccionada").assertDoesNotExist(); text("Seleccionar").assertIsDisplayed()
        assertFalse("otra vez sale de la app", rule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    private fun layers(vararg rgb: Int) {
        for ((i, c) in rgb.withIndex()) { m.act { if (i > 0) it.addLayer(); it.fillLayer(c) }; rest() }
    }
    private fun names() = m.doc!!.layers.map { it.name }
    /** El color de cada capa, de abajo hacia arriba. */
    private fun colors(): List<Int> = m.rt.get { e -> e.doc.layers.map { l -> val p = e.readLayer(l); if (p.get(3).toInt() == 0) -1 else ((p.get(0).toInt() and 255) shl 16) or ((p.get(1).toInt() and 255) shl 8) or (p.get(2).toInt() and 255) } }

    /** Toca en la fila de la capa [name], a [dx] dp del comienzo de su nombre. */
    private fun row(name: String, dx: Int = 20) {
        val r = rule.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(r.left + dx * 2, r.center.y)) }
        rest()
    }
    private fun thumb(name: String) = row(name, -30)

    // ---------- capas ----------

    @Test fun lasOpcionesSonDeLaCapaQueSeVe() {
        canvas(); layers(0xFF0000, 0x00FF00, 0x0000FF)
        m.studio.pop = "layers"; rest()
        thumb("Capa 3")
        text("Cambiar nombre").assertIsDisplayed()
        // con las opciones de la 3 abiertas, se elige otra
        row("Capa 1"); assertEquals(0, m.doc!!.cur)
        tap("Eliminar")
        assertEquals("se elimina la de las opciones", listOf(0xFF0000, 0x00FF00), colors())
        m.undo(); rest()
        assertEquals(listOf(0xFF0000, 0x00FF00, 0x0000FF), colors())
    }

    @Test fun lasOpcionesSeVanConSuCapa() {
        canvas(); layers(0xFF0000, 0x00FF00)
        m.studio.pop = "layers"; rest()
        thumb("Capa 2"); text("Cambiar nombre").assertIsDisplayed()
        while (m.doc!!.layers.size > 1) { m.undo(); rest() }
        text("Cambiar nombre").assertDoesNotExist()
        thumb("Capa 1"); text("Cambiar nombre").assertIsDisplayed()
        tap("Borrar contenido"); assertEquals(listOf(-1), colors())
    }

    @Test fun deslizarUnaCapaMuestraMas() {
        canvas(); layers(0xFF0000, 0x00FF00, 0x0000FF)
        m.studio.pop = "layers"; rest()
        val r = rule.onNodeWithText("Capa 2").fetchSemanticsNode().boundsInRoot
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { down(Offset(r.left + 40, r.center.y)); for (i in 1..20) moveBy(Offset(-20f, 0f)); up() }
        rest()
        // «Eliminar» de esa fila (la del medio)
        rule.onAllNodesWithText("Eliminar")[1].performClick(); rest()
        assertEquals(listOf(0xFF0000, 0x0000FF), colors())
    }

    /** Arrastrar una capa la cambia de lugar; y la segunda vez también (con el orden nuevo). */
    @Test fun arrastrarUnaCapaLaCambiaDeLugar() {
        canvas(); layers(0xFF0000, 0x00FF00, 0x0000FF)
        m.studio.pop = "layers"; rest()
        fun drag(name: String, rows: Int) {
            val r = rule.onNodeWithText(name).fetchSemanticsNode().boundsInRoot
            rule.onAllNodes(isRoot()).onFirst().performTouchInput {
                down(Offset(r.left + 40, r.center.y)); advanceEventTime(900)
                for (i in 1..10) moveBy(Offset(0f, rows * 62f * 2 / 10)); up()
            }
            rest()
        }
        drag("Capa 1", -2)
        assertEquals(listOf("Capa 2", "Capa 3", "Capa 1"), names())
        drag("Capa 1", 1)
        assertEquals(listOf("Capa 2", "Capa 1", "Capa 3"), names())
        drag("Capa 1", 5)
        assertEquals("no se va más allá de la última", listOf("Capa 1", "Capa 2", "Capa 3"), names())
    }

    @Test fun laOpacidadYElModoSonDeSuCapa() {
        canvas(); layers(0xFF0000, 0x00FF00)
        m.studio.pop = "layers"; rest()
        // la letra del modo de la capa 1 (no es la activa)
        rule.onAllNodesWithText("N").onLast().performClick(); rest()
        tap("Multiplicar")
        assertEquals(listOf(Blend.MULTIPLY, Blend.NORMAL), m.doc!!.layers.map { it.blend })
    }

    @Test fun cambiarElNombreDeUnaCapa() {
        canvas(); layers(0xFF0000, 0x00FF00)
        m.studio.pop = "layers"; rest()
        thumb("Capa 2"); tap("Cambiar nombre")
        field("Capa 2").performTextReplacement("Tinta"); rest(); tap("Listo")
        assertEquals(listOf("Capa 1", "Tinta"), names())
    }

    // ---------- color ----------

    @Test fun elCodigoDelColorSoloAceptaDigitos() {
        canvas()
        m.setPref("colTab", "value"); m.setColor(0x24242A); m.studio.pop = "colors"; rest()
        field("24242A").performTextReplacement("#1a2B3cXYZ9"); rest()
        assertEquals(0x1A2B3C, m.color)
        field("1A2B3C").performTextReplacement("hola: a"); rest()
        assertEquals("lo que falta escribir no cambia nada", 0x1A2B3C, m.color)
        assertEquals(listOf("aa"), fields())
    }

    @Test fun laArmoniaTambienSeToca() {
        canvas()
        m.setPref("colTab", "harmony"); m.setColor(0xCC4444); m.studio.pop = "colors"; rest()
        val p = rule.onNodeWithTag("pop-colors").fetchSemanticsNode().boundsInRoot
        // a la izquierda del centro del disco: el tono opuesto al rojo
        val head = rule.onNodeWithText("Color").fetchSemanticsNode().boundsInRoot
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(p.center.x - 100 * 2, head.bottom + (12 + 120) * 2)) }
        rest()
        val hsv = io.github.arcangel221001wq.trazo.ui.hsvOf(m.color)
        assertEquals(180f, hsv[0], 25f); assertEquals(.83f, hsv[1], .06f)
    }

    /** Llevar el color hasta el lienzo: soltarlo rellena; sostenerlo (aunque tiemble un poco) deja cambiar cuánto. */
    @Test fun arrastrarElColorAlLienzo() {
        canvas(); m.setColor(0x00AA00); rest()
        val (cx, cy) = m.studio.toScreen(P2(80.0, 60.0))
        val root = rule.onAllNodes(isRoot()).onFirst()
        // el círculo del color es lo último de la barra de arriba
        fun start() = root.performTouchInput { down(Offset(width - (6 + 21) * 2f, 25 * 2f)); for (i in 1..10) moveTo(Offset(width - 54f + (cx - width + 54f) * i / 10, 50f + (cy - 50f) * i / 10)) }
        start(); root.performTouchInput { up() }; rest()
        assertEquals(listOf(0x00AA00), colors()); assertNull(m.studio.dragColorAt)
        m.undo(); rest(); assertEquals(listOf(-1), colors())
        start()
        // tiembla mientras espera
        for (i in 0 until 8) { root.performTouchInput { moveBy(Offset(if (i % 2 == 0) 3f else -3f, 0f)) }; rule.mainClock.advanceTimeBy(100); m.later(1) }
        rest()
        assertTrue(m.studio.dropAdjusting)
        val t = m.studio.dropThreshold
        root.performTouchInput { moveBy(Offset(60f, 0f)) }; rest()
        assertEquals(t + 10, m.studio.dropThreshold, 1.5f)
        root.performTouchInput { cancel() }; rest()
        assertFalse(m.studio.dropAdjusting); assertEquals("cancelado, no rellena", listOf(-1), colors())
        assertNull(m.rt.get { it.info().undoLabel })
    }

    // ---------- diálogos ----------

    @Test fun cambiarElTamanoSinDeformar() {
        canvas(160, 120); layers(0xFF0000)
        m.dialog = "canvas"; rest()
        tap("Remuestrear (estirar el dibujo al tamaño nuevo)")
        field("160").performTextReplacement("320"); rest()
        assertEquals(listOf("320", "240"), fields())
        field("240").performTextReplacement("60"); rest()
        assertEquals(listOf("80", "60"), fields())
        tap("Listo")
        assertEquals(80 to 60, m.doc!!.w to m.doc!!.h); assertNull(m.dialog)
        // sin remuestrear, un campo vacío es «como está»
        m.dialog = "canvas"; rest()
        field("80").performTextClearance(); rest(); tap("Listo")
        assertEquals(80 to 60, m.doc!!.w to m.doc!!.h)
        m.dialog = "canvas"; rest(); tap("Cuadrado"); tap("Listo")
        assertEquals(60 to 60, m.doc!!.w to m.doc!!.h)
        m.undo(); rest(); m.undo(); rest()
        assertEquals(160 to 120, m.doc!!.w to m.doc!!.h); assertEquals(listOf(0xFF0000), colors())
    }

    @Test fun elLienzoNoPasaDelMaximo() {
        canvas(160, 120)
        m.dialog = "canvas"; rest()
        tap("Remuestrear (estirar el dibujo al tamaño nuevo)")
        field("160").performTextReplacement("9999"); rest()
        text("Queda en 4096 × 3072 px: el máximo es 4096 px por lado.").assertIsDisplayed()
    }

    @Test fun siNoSePuedeGuardarSePregunta() {
        canvas(); layers(0xFF0000)
        disk.full = true
        tap("Galería")
        m.waitFor("la pregunta") { rule.waitForIdle(); m.dialog == "unsaved" }; rest()
        text("No se pudo guardar el dibujo").assertIsDisplayed()
        text("No queda espacio en la tableta. Libera un poco y vuelve a intentarlo.").assertIsDisplayed()
        tap("Quedarme"); assertEquals(Screen.CANVAS, m.screen); assertNull(m.dialog)
        tap("Galería"); m.waitFor("la pregunta") { rule.waitForIdle(); m.dialog == "unsaved" }; rest()
        tap("Salir sin guardar"); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY }
        disk.full = false
        text("Prueba").assertDoesNotExist()
    }

    @Test fun agregarTexto() {
        canvas()
        m.dialog = "text"; rest()
        rule.onNode(hasSetTextAction()).performTextInput("Hola\nqué tal"); rest()
        tap("Agregar")
        m.waitFor("transformar") { rule.waitForIdle(); m.studio.xfQuad != null }; rest()
        assertEquals(listOf("Capa 1", "Hola"), names()); assertEquals("transform", m.tool)
        assertNotEquals("algo se escribió", listOf(-1f), m.studio.xfQuad!!.toList())
    }

    /** Una capa que llena el dibujo: las barras (la de arriba y las dos de transformar) no tapan el asa de girar. */
    @Test fun lasBarrasNoTapanElAsaDeGirar() {
        canvas(120, 160); m.rt.setSurface(fakeSurface(), 2560, 1600); layers(0xFF0000)
        m.selectTool("transform"); m.waitFor("transformar") { rule.waitForIdle(); m.studio.xfQuad != null }; rest()
        val s = m.studio
        fun knob(q: FloatArray) = TransformGeom.handles(q, m.eng!!.screenM, m.dp, s.turnSide(q)).let { Offset(it[16], it[17]) }
        fun bar(t: String) = text(t).fetchSemanticsNode().boundsInRoot
        val q = s.xfQuad!!
        assertEquals("a la derecha", 1, s.turnSide(q)); assertTrue(knob(q).x < 2560 && knob(q).y > 200 && knob(q).y < 1400)
        for ((area, t) in listOf(s.modeBar to "Uniforme", s.actionBar to "Restablecer")) assertTrue("$area tapa «$t»", area.contains(bar(t).center))
        // un cuadro chico en el medio la tiene arriba; subirlo hasta la barra del modo la pasa abajo
        val small = floatArrayOf(40f, 60f, 80f, 60f, 80f, 100f, 40f, 100f)
        s.setQuad(small); rest(); assertEquals(0, s.turnSide(small))
        val up = small.mapIndexed { i, v -> if (i % 2 == 1) v - 45f else v }.toFloatArray()
        s.setQuad(up); rest(); assertEquals("abajo", 2, s.turnSide(up))
    }

    // ---------- ajustes ----------

    /** Dos puntos casi juntos y uno que se arrastra entre los dos: la curva sigue andando. */
    @Test fun lasCurvasConPuntosMuyJuntos() {
        canvas(); layers(0x808080)
        m.studio.adjustStart(AdjKind.CURVES); rest()
        m.studio.curves[3].apply { clear(); addAll(listOf(0f to 0f, .5f to .5f, .505f to .6f, .51f to .4f, 1f to 1f)) }
        m.studio.adjustUpdate(); rest()
        val b = rule.onNodeWithText("Aplicar").fetchSemanticsNode().boundsInRoot
        val root = rule.onAllNodes(isRoot()).onFirst()
        // todo el cuadro de la curva, de arriba abajo
        for (y in 0 until 12) root.performTouchInput { val yy = b.top - 60f - y * 40; if (yy > 300f) { down(Offset(width / 2f, yy)); for (i in 1..6) moveBy(Offset(25f, 6f)); up() } }
        rest()
        assertEquals(5, m.studio.curves[3].size)
        assertEquals("en orden", m.studio.curves[3].map { it.first }.sorted(), m.studio.curves[3].map { it.first })
        tap("Aplicar"); assertEquals("paint", m.tool); assertNull(m.studio.adjKind)
    }

    @Test fun suavizarElBordePideUnaSeleccion() {
        canvas(); layers(0x808080)
        m.selectTool("select"); m.act { it.selectRect(20f, 20f, 80f, 80f, SelMode.REPLACE) }; rest()
        assertTrue(m.studio.hasSel)
        assertEquals("solo el botón", 1, rule.onAllNodesWithText("Desvanecer").fetchSemanticsNodes().size)
        tap("Desvanecer")
        assertTrue(m.studio.featherOpen); assertEquals("y la barra", 2, rule.onAllNodesWithText("Desvanecer").fetchSemanticsNodes().size)
        m.studio.deselect(); rest()
        assertFalse(m.studio.featherOpen); assertEquals(1, rule.onAllNodesWithText("Desvanecer").fetchSemanticsNodes().size)
        tap("Desvanecer"); assertFalse("sin selección no hace nada", m.studio.featherOpen)
    }

    /** Licuar desde la varita: los modos, el tamaño y la fuerza (abajo y en la barra lateral), y «Listo». */
    @Test fun licuarDesdeLosAjustes() {
        canvas(); layers(0x808080)
        m.studio.setLiquify(LiquifyBrush(size = 200f, strength = .6f))
        m.studio.pop = "adjust"; rest()
        text("Licuar").performScrollTo(); tap("Licuar")
        assertNull(m.studio.pop); assertEquals("liquify", m.tool)
        for (k in LiquifyMode.entries) text(k.label).assertIsDisplayed()
        text("Al revés").assertDoesNotExist()
        tap("Remolino"); assertEquals(LiquifyMode.TWIRL, m.studio.liq.mode)
        tap("Al revés"); assertTrue(m.studio.liq.reverse)
        tap("Inflar"); assertEquals(LiquifyMode.BLOAT, m.studio.liq.mode); text("Al revés").assertDoesNotExist()
        assertEquals("el motor también lo sabe", m.studio.liq, m.rt.get { it.liquify })
        // abajo
        rule.onNodeWithTag("liq-size").performTouchInput { down(Offset(width * .5f, centerY)); moveBy(Offset(30f, 0f)) }; rest()
        assertTrue("se ve sobre el lienzo mientras se elige", m.studio.liqSizing)
        rule.onNodeWithTag("liq-size").performTouchInput { up() }; rest()
        assertFalse(m.studio.liqSizing); assertTrue("${m.studio.liq.size}", m.studio.liq.size != 200f)
        // y en la barra lateral, sin tocar el pincel de pintar
        val size = m.studio.liq.size; val brush = m.brush[m.paintId]!!.copy()
        rule.onNodeWithTag("side-size").performTouchInput { swipe(center, center - Offset(0f, 60f)) }; rest()
        assertTrue(m.studio.liq.size > size); assertFalse(m.studio.liqSizing)
        rule.onNodeWithTag("side-opacity").performTouchInput { swipe(center, center + Offset(0f, 60f)) }; rest()
        assertTrue(m.studio.liq.strength < .6f)
        assertEquals(brush, m.brush[m.paintId])
        tap("Listo")
        assertEquals("paint", m.tool); text("Remolino").assertDoesNotExist()
        rule.onNodeWithTag("side-size").performTouchInput { swipe(center, center - Offset(0f, 60f)) }; rest()
        assertTrue("al pintar, otra vez el del pincel", m.brush[m.paintId]!!.size > brush.size)
        assertEquals("lo que se eligió se recuerda", m.studio.liq, AppModel(RuntimeEnvironment.getApplication(), MesaGpu()).let { x -> x.studio.liq.also { x.close(); x.rt.join(5000) } })
    }

    // ---------- pinceles ----------

    /** El nombre que se escribió queda aunque se cierre el editor enseguida. */
    @Test fun elNombreDelPincelNoSePierde() {
        canvas()
        m.createBrush(); rest(); m.waitFor("el editor") { rule.waitForIdle(); m.editBrush != null }; rest()
        val id = m.editBrush!!; val old = m.brushLib.get(id)!!.name
        field(old).performTextReplacement("Mi tinta"); m.editBrush = null; rest()
        assertEquals("Mi tinta", m.brushLib.get(id)!!.name)
    }

    /** La misma biblioteca elige el pincel de la herramienta activa (y no el de otra). */
    @Test fun cadaHerramientaConSuPincel() {
        canvas()
        m.libGroup = "f:" + Brushes.sets.first { "tinta" in it.second }.first
        m.studio.pin("brushes", true); rest()
        m.selectTool("erase"); rest()
        tap("Tinta seca")
        assertEquals("tinta", m.eraseId); assertEquals("pluma", m.paintId); assertEquals("erase", m.tool)
        m.selectTool("paint"); rest()
        tap("Punta fina")
        assertEquals("tinta", m.eraseId); assertEquals("fina", m.paintId); assertEquals("paint", m.tool)
    }

    // ---------- dibujo nuevo ----------

    @Test fun unDibujoNuevoDesdeLaGaleria() {
        gallery()
        m.dialog = "new"; rest()
        val (w, h, dpi) = fields()
        field("Sin título").performTextReplacement("Mi dibujo")
        rule.onAllNodes(hasSetTextAction())[0].performTextReplacement("12a0,"); rest()
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("9000"); rest()
        assertEquals("solo números (era $w × $h a $dpi)", listOf("120,", "9000", dpi, "Mi dibujo"), fields())
        text("Lienzo: 55 × 4096 px (reducido: el máximo es 4096 px por lado)").assertIsDisplayed()
        rule.onAllNodes(hasSetTextAction())[1].performTextReplacement("200"); rest()
        tap("Crear")
        m.waitFor("el lienzo") { rule.waitForIdle(); m.screen == Screen.CANVAS }
        assertEquals(120 to 200, m.rt.get { it.doc.w to it.doc.h }); assertEquals("Mi dibujo", m.rt.get { it.doc.name })
        assertEquals(0, m.rt.get { it.doc.layers.size - 1 })
    }

    @Test fun duplicarYBorrarDesdeLaGaleria() {
        canvas(); layers(0xFF0000)
        tap("Galería"); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY && m.gallery.size == 1 }; rest()
        text("Prueba").assertIsDisplayed()
        val d = m.gallery.single()
        m.galleryTarget = d; m.dialog = "renameDrawing"; rest()
        field("Prueba").performTextReplacement("Retrato"); rest(); tap("Listo")
        m.waitFor("el nombre") { rule.waitForIdle(); m.gallery.singleOrNull()?.name == "Retrato" }; rest()
        text("Retrato").assertIsDisplayed()
        m.galleryTarget = m.gallery.single(); m.dialog = "deleteDrawing"; rest()
        tap("Borrar"); m.waitFor("borrar") { rule.waitForIdle(); m.gallery.isEmpty() }
        assertNull(m.dialog)
    }

    // ---------- ventanas angostas ----------

    private fun box(n: SemanticsNodeInteraction): Rect = n.fetchSemanticsNode().boundsInRoot
    /** Se ve entero (en una ventana angosta quedaba sin ancho, o cortado): devuelve dónde está. */
    private fun whole(n: SemanticsNodeInteraction, what: String): Rect {
        n.assertIsDisplayed()
        val size = n.fetchSemanticsNode().size; val b = box(n)
        assertTrue("$what mide $size", size.width >= 24 * m.dp && size.height >= 24 * m.dp)
        assertTrue("de $what se ve $b", b.width > size.width - 2f && b.height > size.height - 2f)
        return b
    }
    private fun whole(t: String) = whole(text(t), "«$t»")
    private fun tag(t: String) = rule.onNodeWithTag(t)
    /** Pone tres vértices con el lápiz. */
    private fun vertices() {
        m.selectTool("vertices"); val h = m.shapes.handler("vertices"); var t = 0L
        for ((x, y) in listOf(400f to 700f, 640f to 600f, 760f to 860f)) { h.down(x, y, .6f, t); h.up(x, y, t + 20); t += 400 }
        rest()
    }

    /** Con la tableta en vertical, la esquina del zoom y el rendimiento no tapa la barra de licuar, que llega hasta ella. */
    @Test @Config(qualifiers = "w753dp-h1205dp-port-xhdpi") fun elZoomNoTapaLasBarras() {
        canvas(); layers(0x808080); m.useShowPerf(true)
        for (right in listOf(false, true)) {
            m.studio.rightHand = right; m.selectTool("liquify"); rest()
            for (c in listOf("zoom", "perf")) for ((n, what) in listOf(tag("liq-size") to "el tamaño", text("Restablecer") to "«Restablecer»", text("Listo") to "«Listo»"))
                assertFalse("«$c» tapa $what", whole(tag(c), c).overlaps(whole(n, what)))
            tap("Listo"); assertEquals("paint", m.tool)
        }
        // sin una barra que llegue hasta ahí, el zoom queda en la esquina de abajo
        assertTrue(box(tag("zoom")).bottom > 2360f)
    }

    /** Media pantalla: la galería deja crear y elegir, y todas las barras, terminar. */
    @Test @Config(qualifiers = "w597dp-h753dp-port-xhdpi") fun mediaPantalla() {
        gallery()
        for (t in listOf("Seleccionar", "Importar", "Foto")) whole(t)
        tap("Foto"); assertEquals("«Foto» es con la cámara", 1, photos)
        whole(tag("new"), "«+»"); tag("new").performClick(); rest(); tap("Publicación vertical")
        m.waitFor("el lienzo") { rule.waitForIdle(); m.screen == Screen.CANVAS }; m.rt.setSurface(fakeSurface(), 1194, 1506)
        m.waitFor("el dibujo") { rule.waitForIdle(); m.doc != null }; rest()
        vertices(); whole("Cerrar")
        // con un vértice elegido la barra tiene más botones y se desliza
        m.shapes.editHandler(640f, 600f)!!.let { it.down(640f, 600f, .6f, 3000); it.up(640f, 600f, 3030) }; rest()
        whole("A todos"); whole("Listo"); text("Cerrar").performScrollTo(); whole("Cerrar"); tap("Cerrar")
        assertEquals("poly", m.shapes.geo?.t); tap("Listo"); assertNull(m.shapes.geo)
        m.studio.adjustStart(AdjKind.BALANCE); rest()
        assertFalse("no tapa la barra lateral", whole("Sombras").left < box(tag("side-size")).right); whole("Aplicar"); tap("Cancelar")
        // con un panel fijo, las barras van en lo que queda libre
        m.studio.pin("layers", true)
        for ((tool, mode) in listOf("transform" to "Libre", "liquify" to "Empujar")) {
            m.selectTool(tool); m.waitFor(tool) { rule.waitForIdle(); m.studio.xfQuad != null || m.studio.liqReady }; rest()
            for (t in listOf(mode, "Listo")) assertFalse(t, whole(t).overlaps(box(tag("panel-layers"))))
            tap("Listo"); assertEquals("paint", m.tool)
        }
        m.studio.pin("layers", false)
        m.goHome(); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY && m.gallery.isNotEmpty() }; rest()
        tap("Seleccionar"); tap("Sin título")
        for (t in listOf("1 seleccionada", "Duplicar", "Borrar", "Listo")) assertTrue(t, box(text(t)).let { it.left >= 0f && it.right <= 597 * m.dp && it.width > 60f })
        tap("Listo"); text("Seleccionar").assertIsDisplayed()
    }

    /** Un tercio de la pantalla: la barra de arriba entera, las opciones de la capa en lugar de la lista y el editor de pinceles usable. */
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi") fun unTercioDeLaPantalla() {
        canvas(); layers(0xFF0000, 0x00FF00)
        assertTrue(whole("Galería").right < whole(tag("color"), "el color").left)
        tag("color").performClick(); rest(); assertEquals("colors", m.studio.pop); whole("Paletas")
        m.studio.pop = "layers"; rest()
        thumb("Capa 2"); whole("Cambiar nombre"); text("Capa 1").assertDoesNotExist()
        tap("Volver a las capas"); text("Capa 1").assertIsDisplayed()
        // las seis cosas de copiar y pegar
        m.studio.pop = "clip"; rest()
        for (t in listOf("Cortar", "Copiar", "Copiar todo", "Duplicar", "Cortar y pegar", "Pegar")) whole(t)
        m.studio.pop = null; rest()
        // con un panel fijo no queda lugar al lado: las barras van encima, y el dibujo usa todo el ancho
        m.studio.pin("layers", true); rest()
        assertTrue("${m.insets.toList()}", m.insets[0] + m.insets[2] < 70 * m.dp)
        m.selectTool("liquify"); m.waitFor("licuar") { rule.waitForIdle(); m.studio.liqReady }; rest()
        whole("Listo"); whole("Inflar"); tap("Inflar"); assertEquals("se toca la barra, no el panel", LiquifyMode.BLOAT, m.studio.liq.mode)
        tap("Listo"); assertEquals("paint", m.tool); m.studio.pin("layers", false)
        m.createBrush(); rest()
        for (t in listOf("General", "Eliminar", "Compartir", "Listo", "Trazo")) whole(t)
        tap("Trazo"); val row = box(text("Espaciado"))
        val value = box(rule.onAllNodesWithText("%", substring = true).onFirst())
        assertTrue("al deslizador le quedan ${value.left - row.right} px", value.left - row.right > 80 * m.dp)
    }

    /** El botón del lienzo que sigue el dibujo en la versión completa: siempre a la vista, entero y sin pisar a los demás. */
    private fun jumpButton(named: Boolean) {
        canvas(); m.rt.get { it.rename("Un dibujo con un nombre bastante largo para esta barra") }; rest()
        val b = whole(tag("jump"), "el botón")
        assertTrue("$b", b.width >= 28 * m.dp && b.height >= 32 * m.dp)
        assertEquals(listOf("Seguir este dibujo en la versión completa"), tag("jump").fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        rule.onAllNodesWithText("Completa", useUnmergedTree = true).assertCountEquals(if (named) 1 else 0)
        // los demás de la barra
        val others = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().filter { it.boundsInRoot.bottom < 52 * m.dp && it.id != tag("jump").fetchSemanticsNode().id }
        assertEquals("«Galería» y cuatro a cada lado", 9, others.size)
        for (o in others + tag("color").fetchSemanticsNode()) {
            val r = o.boundsInRoot
            assertFalse("${o.config} $r pisa $b", r.overlaps(b)); assertEquals("cortado: ${o.config}", o.size.width.toFloat(), r.width, 1f)
        }
        // con un panel abierto, como los demás botones: el primer toque lo cierra
        m.studio.pop = "layers"; rest()
        tag("jump").performClick(); rest(); assertNull(m.studio.pop); assertTrue(full.isEmpty())
        tag("jump").performClick(); rest(); assertEquals("con el dibujo", listOf(true), full)
    }
    @Test fun elBotonParaPasarALaCompleta() = jumpButton(true)
    @Test @Config(qualifiers = "w753dp-h1205dp-port-xhdpi") fun elBotonParaPasarEnVertical() = jumpButton(true)
    @Test @Config(qualifiers = "w597dp-h753dp-port-xhdpi") fun elBotonParaPasarEnMediaPantalla() = jumpButton(false)
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi", fontScale = 1.3f) fun elBotonParaPasarEnUnTercioConLetraGrande() = jumpButton(false)

    /** Con la letra del sistema grande, los nombres se achican o usan dos renglones, sin «…». */
    @Test @Config(fontScale = 1.3f) fun laLetraGrande() {
        canvas()
        fun cut() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { n ->
            val r = ArrayList<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull()
            r?.takeIf { it.lineCount > 0 && it.isLineEllipsized(it.lineCount - 1) }?.layoutInput?.text?.text
        }
        for (p in listOf("actions", "brushes", "colors", "adjust", "layers", "clip")) { m.studio.pop = p; rest(); assertEquals(p, emptyList<String>(), cut()) }
        m.studio.pop = "actions"; rest(); tap("Preferencias"); assertEquals(emptyList<String>(), cut())
        m.studio.pop = null; m.dialog = "new"; rest(); assertEquals(emptyList<String>(), cut())
    }

    /** Con el sistema en un idioma que se lee de derecha a izquierda, cada barra queda en su lado. */
    @Test @Config(qualifiers = "ar-ldrtl-w1280dp-h800dp-land-xhdpi") fun conElSistemaDeDerechaAIzquierda() {
        canvas()
        assertTrue(box(text("Galería")).right < 200f); assertTrue(box(tag("color")).left > 2400f)
        assertTrue(box(tag("side-size")).right < 60 * m.dp); assertEquals(58 * m.dp, m.insets[0], 1f)
    }
}
