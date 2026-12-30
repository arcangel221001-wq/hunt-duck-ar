package io.github.arcangel221001wq.trazo

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.App
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La línea de tiempo de una animación, con el motor de verdad: cada botón y cada gesto hace lo que dice, y el lienzo le deja su lugar. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class LineaDeTiempoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }
    private val f get() = m.film

    @After fun close() { m.settle(); m.close(); m.rt.join(5000) }

    private fun rest() { repeat(3) { rule.waitForIdle(); m.settle() }; rule.waitForIdle() }
    private fun wait(what: String, ok: () -> Boolean) { m.waitFor(what) { rule.waitForIdle(); ok() }; rest() }
    private fun gallery() { rule.setContent { App(m, NoActions()) }; rest() }
    /** El lienzo ya se abrió: se le da dónde dibujar. */
    private fun show() {
        wait("el lienzo") { m.screen == Screen.CANVAS }
        m.rt.setSurface(fakeSurface(), 1280, 800)
        wait("el dibujo") { m.doc != null }
    }
    private fun canvas(w: Int = 160, h: Int = 120) { gallery(); m.newDrawing(w, h, 72f, 0xFFFFFF, "Prueba"); show() }
    /** Una animación con un cuadrado en cada cuadro (de los [n]), cada uno de su color. */
    private fun movie(n: Int) {
        canvas()
        f.begin(); wait("la animación") { f.anim != null }
        m.act { e -> for (i in 0 until n) { if (i > 0) e.addFrame(); e.fillLayer(color(i)) }; e.showFrame(0) }
        rest()
    }
    private fun color(i: Int) = 0x100000 * (i % 15 + 1) + 0x20

    private fun text(t: String) = rule.onNodeWithText(t)
    private fun tap(t: String) { rule.onAllNodesWithText(t).onFirst().performClick(); rest() }
    private fun press(name: String) { rule.onAllNodesWithContentDescription(name, substring = true).onFirst().performClick(); rest() }
    /** Pone el deslizador que se llama [name] en [v]. Devuelve lo que decía antes. */
    private fun slide(name: String, v: Float): String? {
        val n = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes().first { n ->
            (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).any { it == name }
        }
        rule.runOnUiThread { n.config[SemanticsActions.SetProgress].action!!(v) }; rest()
        return n.config.getOrNull(SemanticsProperties.StateDescription)
    }
    private fun bounds(tag: String): Rect = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    private fun shot(i: Int): Rect? = rule.onAllNodesWithContentDescription("Cuadro ${i + 1} de ", substring = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    /** Lo que tiene la capa activa en cada cuadro (0xRRGGBB, o −1 si está vacía). */
    private fun colors(): List<Int> = m.rt.get { e ->
        val c = e.celsOf(e.doc.curLayer)!!
        e.doc.anim!!.frames.map { x -> rgb(e.readCel(c[x.id]), 0) }
    }
    private fun rgb(b: java.nio.ByteBuffer, i: Int): Int {
        fun v(k: Int) = b.get(i + k).toInt() and 255
        return if (v(3) == 0) -1 else (v(0) shl 16) or (v(1) shl 8) or v(2)
    }
    private fun holds() = f.anim!!.frames.map { it.hold }
    /** El color que se ve en el medio del lienzo, con lo que hay de guía. */
    private fun seen(): Int = m.rt.get { e -> rgb(e.readComposite(false), (e.doc.h / 2 * e.doc.w + e.doc.w / 2) * 4) }

    // ---------- empezar ----------

    @Test fun unaAnimacionNuevaDesdeLaGaleria() {
        gallery()
        tap("Nuevo dibujo"); tap("Animación"); show()
        val d = m.doc!!
        assertEquals(listOf(1920, 1080), listOf(d.w, d.h))
        assertEquals(listOf(1, Anim.FPS, Loop.REPEAT), listOf(d.anim!!.frames.size, d.anim!!.fps, d.anim!!.loop))
        assertNull("recién hecho, no hay nada que deshacer", d.undoLabel)
        rule.onNodeWithTag("timeline").assertIsDisplayed(); text("1 / 1").assertIsDisplayed()
    }

    @Test fun unaAnimacionNuevaConOtraMedida() {
        gallery(); m.dialog = "new"; rest()
        tap("Es una animación, con varios cuadros"); tap("Crear"); show()
        assertNotNull(m.doc!!.anim)
    }

    /** Un dibujo vacío pasa a ser una animación sin preguntar; y se puede deshacer. */
    @Test fun unDibujoVacioSeAnimaSinPreguntar() {
        canvas()
        rule.onAllNodesWithTag("timeline").assertCountEquals(0); assertEquals(0f, f.height, 0f)
        m.setPref("actTab", "canvas"); m.studio.pop = "actions"; rest(); tap("Animación")
        assertNull(m.dialog); assertNull(m.studio.pop); rule.onNodeWithTag("timeline").assertIsDisplayed()
        m.undo(); rest()
        assertNull(f.anim); rule.onAllNodesWithTag("timeline").assertCountEquals(0)
    }

    /** Uno que ya tiene algo pregunta qué se anima. */
    @Test fun unDibujoConAlgoPreguntaQueSeAnima() {
        canvas(); m.act { it.fillLayer(0xCC0000); it.addLayer(); it.fillLayer(0x00CC00) }; rest()
        fun start(how: String?) { f.begin(); wait("la pregunta") { m.dialog == "animate" }; if (how != null) tap(how); tap(if (how == null) "Cancelar" else "Animar") }
        start(null); assertNull(f.anim)
        start("La capa «Capa 2»"); assertEquals(listOf(false, true), m.doc!!.layers.map { it.animated }); assertEquals(1, f.anim!!.frames.size)
        m.undo(); rest(); assertNull(f.anim)
        start("Una capa nueva, encima de todo"); assertEquals(listOf(false, false, true), m.doc!!.layers.map { it.animated })
        m.undo(); rest()
        start("Cada capa es un cuadro"); assertEquals(2, f.anim!!.frames.size); assertEquals(listOf(0xCC0000, 0x00CC00), colors())
    }

    @Test fun quitarLaAnimacion() {
        movie(3)
        m.act { it.showFrame(1) }; rest()
        // desde los ajustes: pregunta, porque se dejan de ver otros cuadros; al cancelar se vuelve a ellos
        press("Ajustes de la animación"); tap("Quitar la animación…")
        text("Queda solo el cuadro 2, el que estás viendo, y se quitan los otros 2. Puedes deshacerlo mientras el dibujo siga abierto.").assertIsDisplayed()
        tap("Cancelar"); text("Ajustes de la animación").assertIsDisplayed(); assertEquals(3, f.anim!!.frames.size)
        tap("Quitar la animación…"); tap("Quitar")
        assertNull(f.anim); assertNull(m.dialog); rule.onAllNodesWithTag("timeline").assertCountEquals(0)
        assertEquals(color(1), seen())
        m.undo(); rest()
        assertEquals(listOf(color(0), color(1), color(2)), colors()); assertEquals(1, f.at)
        // desde el menú, cancelar solo cierra; y con un cuadro no hay nada que perder
        m.setPref("actTab", "canvas"); m.studio.pop = "actions"; rest(); tap("Animación"); tap("Cancelar"); assertNull(m.dialog)
        f.delete(f.anim!!.frames[2].id); f.delete(f.anim!!.frames[1].id); rest()
        m.studio.pop = "actions"; rest(); tap("Animación")
        assertNull(m.dialog); assertNull(f.anim)
    }

    // ---------- los cuadros ----------

    @Test fun agregarDuplicarYPasarDeUnCuadroAOtro() {
        movie(1)
        press("Agregar un cuadro vacío"); text("2 / 2").assertIsDisplayed(); assertEquals(listOf(color(0), -1), colors())
        press("Cuadro 1 de 2"); assertEquals(0, f.at); assertEquals(0, m.doc!!.anim!!.at)
        press("Duplicar este cuadro"); assertEquals(1, f.at); assertEquals(listOf(color(0), color(0), -1), colors())
        press("Cuadro 3 de 3"); text("3 / 3").assertIsDisplayed(); assertEquals(2, f.at)
        assertEquals("pasar de un cuadro a otro no es un paso", "Duplicar cuadro", m.doc!!.undoLabel)
    }

    @Test fun lasOpcionesDeUnCuadro() {
        movie(4)
        press("Cuadro 2 de 4"); rule.onAllNodesWithText("Llevarlo antes").assertCountEquals(0)
        // tocar otra vez el que se ve
        fun menu(i: Int) { press("Cuadro ${i + 1} de "); if (rule.onAllNodesWithText("Eliminar").fetchSemanticsNodes().isEmpty()) press("Cuadro ${i + 1} de ") }
        menu(1); text("Cuadro 2 de 4").assertIsDisplayed(); text("Dura 1 tiempo").assertIsDisplayed()
        press("Un tiempo más"); press("Un tiempo más"); text("Dura 3 tiempos").assertIsDisplayed(); press("Un tiempo menos")
        assertEquals(listOf(1, 2, 1, 1), holds())
        rule.onAllNodesWithContentDescription("Cuadro 2 de 4, dura 2 tiempos", substring = true).assertCountEquals(1)
        tap("Llevarlo después"); assertEquals(listOf(0, 2, 1, 3).map(::color), colors()); assertEquals("se sigue viendo el mismo", 2, f.at)
        menu(2); tap("Llevarlo antes"); assertEquals(listOf(0, 1, 2, 3).map(::color), colors()); assertEquals(1, f.at)
        menu(1); tap("Duplicar"); assertEquals(listOf(0, 1, 1, 2, 3).map(::color), colors()); assertEquals(2, f.at)
        menu(2); tap("Eliminar"); assertEquals(listOf(0, 1, 2, 3).map(::color), colors())
        menu(0); text("Eliminar").assertIsDisplayed()
        // el primero no puede ir antes
        tap("Llevarlo antes"); assertEquals(listOf(0, 1, 2, 3).map(::color), colors())
    }

    /** Mantener apretado un cuadro lo levanta; donde se suelta, queda. */
    @Test fun arrastrarUnCuadroLoLlevaAOtroLugar() {
        movie(6)
        val tl = bounds("frames")
        fun drag(from: Int, to: Int, cancel: Boolean = false) {
            val a = shot(from)!!; val b = shot(to)!!
            rule.onNodeWithTag("timeline").performTouchInput {
                val at = Offset(a.center.x, a.center.y - bounds("timeline").top)
                down(at); advanceEventTime(700)
                for (i in 1..10) { moveTo(at + Offset((b.center.x - a.center.x) * i / 10, 0f)) }
            }
            rule.waitForIdle()
            rule.onNodeWithTag("timeline").performTouchInput { if (cancel) cancel() else up() }
            rest()
        }
        drag(1, 4)
        assertEquals(listOf(0, 2, 3, 4, 1, 5).map(::color), colors()); assertEquals("Mover cuadro", m.doc!!.undoLabel)
        drag(4, 0)
        assertEquals(listOf(1, 0, 2, 3, 4, 5).map(::color), colors())
        val undo = m.rt.get { it.info().undoLabel }
        drag(2, 5, cancel = true)
        assertEquals("cancelado, queda donde estaba", listOf(1, 0, 2, 3, 4, 5).map(::color), colors()); assertEquals(undo, m.doc!!.undoLabel)
        // sin moverlo, no pasa nada (ni se abre el menú)
        drag(2, 2); rule.onAllNodesWithText("Eliminar").assertCountEquals(0); assertEquals(6, f.anim!!.frames.size)
        assertEquals("la tira no se deslizó", tl, bounds("frames"))
    }

    /** Con muchos cuadros la tira se desliza, y el que se ve está siempre a la vista. */
    @Test fun elCuadroQueSeVeEstaALaVista() {
        movie(40)
        for (i in listOf(39, 20, 0, 25)) {
            f.go(i); rest()
            val r = shot(i)!!; val b = bounds("frames")
            assertTrue("el cuadro $i se ve entero: $r en $b", r.left >= b.left && r.right <= b.right && r.width >= 80)
        }
        // agregar uno al final también lo muestra
        f.go(39); rest(); press("Agregar un cuadro vacío"); assertEquals(40, f.at); assertNotNull(shot(40))
        // deslizar con el dedo no cambia de cuadro
        rule.onNodeWithTag("frames").performTouchInput { down(center); for (i in 1..10) moveBy(Offset(60f, 0f)); up() }; rest()
        assertEquals(40, f.at)
    }

    /** Cada cuadro de la tira tiene su miniatura, y cambia con lo que se dibuja. */
    @Test fun lasMiniaturas() {
        movie(3)
        fun mid(i: Int) = f.shots[f.anim!!.frames[i].id]?.let { s -> val b = IntArray(1); s.img.readPixels(b, s.img.width / 2, s.img.height / 2, 1, 1); b[0] and 0xFFFFFF }
        wait("las miniaturas") { mid(0) == color(0) && mid(1) == color(1) && mid(2) == color(2) }
        m.act { it.showFrame(1); it.fillLayer(0x00AA00) }
        wait("la que cambió") { mid(1) == 0x00AA00 }
        assertEquals(color(0), mid(0)); assertEquals(color(2), mid(2))
        m.undo(); wait("al deshacer") { mid(1) == color(1) }
        // al cerrar el dibujo se sueltan
        m.goHome(); wait("la galería") { m.screen == Screen.GALLERY && m.busy == null }
        assertTrue(f.shots.isEmpty())
        rule.onAllNodesWithContentDescription("Animación de 3 cuadros", useUnmergedTree = true).assertCountEquals(1)
    }

    // ---------- reproducir ----------

    private class P(var x: Float, var y: Float)
    private lateinit var view: CanvasView
    private var t0 = 0L
    private fun send(action: Int, tool: Int, vararg at: P) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) t0 = now
        val e = MotionEvent.obtain(t0, now, action, at.size, Array(at.size) { i -> MotionEvent.PointerProperties().also { it.id = i; it.toolType = tool } },
            Array(at.size) { i -> MotionEvent.PointerCoords().also { it.x = at[i].x; it.y = at[i].y; it.pressure = .6f; it.touchMajor = 8f; it.touchMinor = 8f } }, 0, 0, 1f, 1f, 0, 0,
            if (tool == MotionEvent.TOOL_TYPE_STYLUS) InputDevice.SOURCE_STYLUS else InputDevice.SOURCE_TOUCHSCREEN, 0)
        rule.runOnUiThread { view.onTouchEvent(e) }; e.recycle(); m.settle()
    }
    private fun stroke(tool: Int, dx: Float = 60f) {
        val p = P(600f, 380f)
        send(MotionEvent.ACTION_DOWN, tool, p)
        for (i in 1..8) { m.later(10); p.x += dx / 8; send(MotionEvent.ACTION_MOVE, tool, p) }
        send(MotionEvent.ACTION_UP, tool, p); rest()
    }
    private fun play() { press("Reproducir la animación"); wait("que se reproduzca") { f.playing?.ready == 1f } }

    @Test fun reproducirYDetener() {
        movie(5); f.speed(30, Loop.REPEAT); rest()
        view = CanvasView(RuntimeEnvironment.getApplication(), m); m.penSeenNow = true; m.selectTool("paint")
        val before = colors(); val label = m.doc!!.undoLabel
        play(); val seen = HashSet<Int>(); wait("otros cuadros") { seen.add(f.at); seen.size >= 3 }
        press("Detener la animación"); assertNull(f.playing)
        // se queda en el que se estaba viendo
        assertEquals(f.at, m.doc!!.anim!!.at)
        // el lápiz en el lienzo la detiene, y ese toque no dibuja
        play(); stroke(MotionEvent.TOOL_TYPE_STYLUS); assertNull(f.playing); assertEquals(before, colors()); assertEquals(label, m.doc!!.undoLabel)
        // el siguiente sí
        stroke(MotionEvent.TOOL_TYPE_STYLUS); assertNotEquals(label, m.doc!!.undoLabel); m.undo(); rest()
        // un toque con el dedo también la detiene
        play(); send(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_FINGER, P(600f, 380f)); m.later(40); send(MotionEvent.ACTION_UP, MotionEvent.TOOL_TYPE_FINGER, P(600f, 380f)); rest()
        assertNull(f.playing)
    }

    /** Acercarse con dos dedos no detiene la animación. */
    @Test fun acercarseMientrasSeReproduce() {
        movie(4)
        view = CanvasView(RuntimeEnvironment.getApplication(), m); m.penSeenNow = true
        play()
        val zoom = m.eng!!.screenM.a
        val a = P(560f, 380f); val b = P(680f, 380f); val finger = MotionEvent.TOOL_TYPE_FINGER
        send(MotionEvent.ACTION_DOWN, finger, a); send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), finger, a, b)
        for (i in 1..12) { m.later(20); a.x -= 10; b.x += 10; send(MotionEvent.ACTION_MOVE, finger, a, b) }
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), finger, a, b); send(MotionEvent.ACTION_UP, finger, a); rest()
        assertNotNull(f.playing); assertTrue("se acercó", m.eng!!.screenM.a > zoom * 1.3f)
        // mantener un dedo quieto no saca el cuentagotas
        send(MotionEvent.ACTION_DOWN, finger, P(600f, 380f)); m.later(900); assertNull(m.studio.loupe)
        send(MotionEvent.ACTION_UP, finger, P(600f, 380f)); rest()
        assertNotNull("un toque largo no es un toque", f.playing)
    }

    /** Al salir de la app se detiene, y lo que se toca mientras se reproduce la detiene en su cuadro. */
    @Test fun loQueLaDetiene() {
        movie(4)
        play(); m.onStop(); rest(); assertNull(f.playing)
        play(); press("Agregar un cuadro vacío"); assertNull(f.playing); assertEquals(5, f.anim!!.frames.size)
        play(); f.go(3); rest(); assertNull(f.playing); assertEquals(3, f.at)
        play(); f.step(1); rest(); assertNull(f.playing)
        // tocar un cuadro lo muestra; no abre sus opciones aunque sea el que justo se veía
        play(); press("Cuadro 2 de 5"); assertNull(f.playing); assertEquals(1, f.at); rule.onAllNodesWithText("Eliminar").assertCountEquals(0)
    }

    /** Se puede salir del dibujo sin detenerla: queda todo guardado. */
    @Test fun salirMientrasSeReproduce() {
        movie(6); val c = colors()
        play(); tap("Galería"); wait("la galería") { m.screen == Screen.GALLERY && m.busy == null }
        assertNull(f.playing); assertEquals(0f, f.height, 0f)
        m.openDrawing(m.gallery.single().id); show()
        assertEquals(c, colors()); assertNull(f.playing); wait("las miniaturas") { f.shots.size == 6 }
        // deshacer algo mientras se reproduce la detiene y lo deshace
        m.act { it.fillLayer(0x00AA00) }; rest(); play(); m.undo(); rest(); assertNull(f.playing); assertEquals(c, colors())
    }

    @Test fun conUnSoloCuadroNoHayNadaQueReproducir() {
        movie(1); press("Reproducir la animación"); assertNull(f.playing); assertNotNull("dice por qué", m.toast)
    }

    // ---------- los ajustes y el papel cebolla ----------

    @Test fun losAjustes() {
        movie(3); press("Ajustes de la animación")
        tap("24"); assertEquals(24, f.anim!!.fps); tap("Ida y vuelta"); assertEquals(Loop.BOUNCE, f.anim!!.loop); assertEquals(24, f.anim!!.fps)
        // el deslizador llega a cualquier otra
        slide("Cuadros por segundo", 1f)
        assertEquals(Anim.MAX_FPS, f.anim!!.fps)
        tap("Listo"); assertNull(m.dialog)
        m.undo(); rest(); assertEquals(24, f.anim!!.fps)
    }

    /** El papel cebolla deja ver el cuadro de al lado; es una guía: no está en lo que se guarda ni cambia el dibujo. */
    @Test fun elPapelCebolla() {
        canvas(); f.begin(); wait("la animación") { f.anim != null }
        m.act { it.fillLayer(0x000000); it.addFrame() }; rest()
        fun screen() = m.rt.get { e -> e.onion }
        assertTrue(f.onion.on); assertEquals(f.onion, screen())
        press("Papel cebolla"); assertFalse(f.onion.on); assertFalse(screen().on)
        press("Papel cebolla"); assertTrue(screen().on)
        f.setOnion(f.onion.copy(before = 4, after = 0, opacity = .7f, tint = false)); rest()
        // se recuerda para la próxima vez
        assertEquals(Onion(true, 4, 0, .7f, false), AppModel(RuntimeEnvironment.getApplication(), MesaGpu()).also { it.close() }.film.onion)
        assertEquals("no es parte del dibujo", -1, seen())
    }

    // ---------- achicada, oculta, y lo que la rodea ----------

    @Test fun achicada() {
        movie(5); val tall = f.height
        press("Achicar la línea de tiempo")
        assertEquals(Film.LOW, f.height, 0f); assertTrue(f.height < tall); assertEquals(Film.LOW * 2, bounds("timeline").height, 1f)
        press("Cuadro siguiente"); assertEquals(1, f.at); press("Cuadro anterior"); press("Cuadro anterior"); assertEquals("antes del primero está el último", 4, f.at)
        press("Cuadro siguiente"); assertEquals(0, f.at)
        rule.onNodeWithTag("timeline").assertIsDisplayed(); text("1 / 5").assertIsDisplayed()
        assertEquals("1 de 5", slide("Cuadro", .5f)); assertEquals(2, f.at)
        play(); press("Detener"); press("Agrandar la línea de tiempo"); assertEquals(tall, f.height, 0f)
    }

    /** Con la interfaz oculta no hay línea de tiempo, pero se puede reproducir. */
    @Test fun sinInterfaz() {
        movie(3)
        m.studio.hideUi = true; rest()
        assertEquals(0f, f.height, 0f); rule.onAllNodesWithTag("timeline").assertCountEquals(0)
        play(); assertNotNull(f.playing); press("Detener la animación"); assertNull(f.playing)
        m.studio.hideUi = false; rest(); rule.onNodeWithTag("timeline").assertIsDisplayed()
    }

    /** Las barras de abajo, los paneles y el dibujo entero quedan encima de la línea de tiempo. */
    @Test fun nadaQuedaDebajoDeLaLineaDeTiempo() {
        movie(3); val s = m.studio
        val top = bounds("timeline").top
        // el dibujo se ajusta al lugar que queda
        val low = s.toScreen(P2(80.0, 120.0)).second
        assertTrue("el dibujo llega hasta $low de $top", low <= top)
        m.act { it.selectRect(20f, 20f, 100f, 100f, SelMode.REPLACE) }; m.selectTool("select"); rest()
        assertTrue(rule.onNodeWithText("Deseleccionar").fetchSemanticsNode().boundsInRoot.bottom <= top); s.deselect(); m.selectTool("paint"); rest()
        for (p in s.pinnable) s.pin(p, true); rest()
        for ((id, b) in io.github.arcangel221001wq.trazo.ui.panelBoxes(m)) assertTrue("$id llega hasta ${b.b * 2} de $top", b.b * 2 <= top + 1)
        // al achicarla o quitarla, el lienzo recupera el lugar
        val z = m.eng!!.screenM.a
        for (p in s.pinnable) s.pin(p, false); f.askEnd(back = false); rest(); tap("Quitar")
        assertTrue("el dibujo se ve más grande", m.eng!!.screenM.a > z)
    }

    // ---------- las capas ----------

    @Test fun unaCapaIgualEnTodosLosCuadros() {
        movie(3)
        m.act { it.showFrame(1); it.addLayer(); it.selectRect(0f, 0f, 160f, 60f, SelMode.REPLACE); it.fillLayer(0x00AA00); it.selectNone() }; rest()
        assertEquals("una capa nueva cambia de un cuadro a otro", listOf(-1, 0x00AA00, -1), colors())
        m.studio.pop = "layers"; rest(); rule.onAllNodesWithText("igual en todos").assertCountEquals(0)
        press("Opciones de la capa"); text("Igual en todos los cuadros").performScrollTo().performClick(); rest()
        assertFalse(m.doc!!.layers[1].animated); rule.onAllNodesWithText("igual en todos", substring = true).assertCountEquals(1)
        m.studio.pop = null; rest(); m.act { it.showFrame(2) }; rest()
        // queda lo que se veía al encenderlo, ahora en todos
        assertEquals(0x00AA00, m.rt.get { e -> rgb(e.readLayer(e.doc.layers[1]), 0) })
        m.film.still(m.doc!!.layers[1].id, false); rest(); assertTrue(m.doc!!.layers[1].animated); assertEquals(listOf(0x00AA00, 0x00AA00, 0x00AA00), colors())
    }

    /** Combinar las capas de una animación larga dice cuánto falta, y es un solo paso. */
    @Test fun combinarLasCapasDeMuchosCuadros() {
        movie(30)
        m.act { e -> e.addLayer(); for (i in listOf(3, 17)) { e.showFrame(i); e.selectRect(0f, 0f, 160f, 60f, SelMode.REPLACE); e.fillLayer(0x00AA00); e.selectNone() } }; rest()
        m.mergeDown(m.doc!!.layers[1].id)
        wait("que empiece") { m.busy?.startsWith("Combinando") == true || m.doc!!.layers.size == 1 }
        wait("que termine") { m.busy == null && m.doc!!.layers.size == 1 }
        assertEquals("Combinar hacia abajo", m.doc!!.undoLabel)
        val c = colors(); for (i in 0 until 30) assertEquals("cuadro $i", if (i == 3 || i == 17) 0x00AA00 else color(i), c[i])
        m.undo(); rest(); assertEquals(2, m.doc!!.layers.size)
        // pocos cuadros: directamente
        for (x in f.anim!!.frames.drop(3)) f.delete(x.id); rest()
        m.mergeDown(m.doc!!.layers[1].id); rest(); assertNull(m.busy); assertEquals(1, m.doc!!.layers.size)
    }

    /** Copiar algo de un cuadro y ponerlo en otro, en la misma capa. */
    @Test fun pegarEnLaCapaElegida() {
        movie(2)
        m.studio.pop = "clip"; rest(); tap("Copiar")
        m.act { it.addFrame() }; rest()
        m.studio.pop = "clip"; rest(); tap("Pegar en la capa")
        assertEquals(1, m.doc!!.layers.size); assertEquals("se agregó después del primero", listOf(color(0), color(0), color(1)), colors())
        m.undo(); rest(); assertEquals(listOf(color(0), -1, color(1)), colors())
    }

    /** En una ventana angosta los botones están en un menú, y hacen lo mismo. */
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi") fun enUnTercioDeLaPantalla() {
        movie(2)
        press("Más de la animación"); tap("Duplicar este cuadro"); assertEquals(3, f.anim!!.frames.size)
        press("Más de la animación"); tap("Papel cebolla"); assertFalse(f.onion.on)
        press("Agregar un cuadro vacío"); assertEquals(4, f.anim!!.frames.size)
        press("Más de la animación"); tap("Achicar la línea de tiempo"); assertTrue(f.low)
        press("Agrandar la línea de tiempo"); press("Más de la animación"); tap("Ajustes de la animación"); assertEquals("anim", m.dialog)
    }
}
