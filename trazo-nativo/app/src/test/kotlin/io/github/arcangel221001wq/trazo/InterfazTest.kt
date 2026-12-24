package io.github.arcangel221001wq.trazo

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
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

    private val noAct = object : Actions {
        override fun openImage(asLayer: Boolean) {}
        override fun openProject() {}
        override fun saveProject() {}
        override fun shareImage() {}
        override fun exportImage(jpg: Boolean) {}
        override fun applyFullscreen(on: Boolean) {}
        override fun exportPsd() {}
        override fun takePhoto() {}
        override fun importTip(brushId: String, invert: Boolean) {}
        override fun importBrush() {}
        override fun shareBrush(id: String) {}
    }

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
}
