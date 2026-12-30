package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.Th
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/**
 * Recorre todas las pantallas de la versión tablet, en ventanas de varios tamaños y con la interfaz oscura y la clara, y en cada una revisa
 * lo mismo: lo que se toca mide lo suficiente, se ve entero, dice cómo se llama y no pisa a otro botón; y los textos se leen bien sobre su
 * fondo, no son demasiado chicos y no quedan cortados. [RespuestaTest] hace el mismo camino moviendo todo lo que encuentra.
 */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
abstract class Recorrido {
    @get:Rule(order = 0) val test = TestName()
    @get:Rule(order = 1) val rule = createAndroidComposeRule<ComponentActivity>()
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }
    private val act = NoActions()

    @After fun close() { m.settle(); m.close(); m.rt.join(5000); Th.light = false }

    // ---------- el recorrido ----------

    private fun rest() { repeat(3) { rule.waitForIdle(); m.settle() }; rule.waitForIdle() }
    private fun tap(t: String) { rule.onAllNodesWithText(t).onFirst().performClick(); rest() }
    private fun press(name: String) { rule.onAllNodesWithContentDescription(name).onFirst().performClick(); rest() }

    /** En vez de mirar cómo se ve cada pantalla, mover sus controles (ver [answer]). */
    private var answers = false

    protected fun tour(light: Boolean, answers: Boolean = false) {
        this.answers = answers
        m.studio.lightUi = light; Th.light = light
        rule.setContent { App(m, act) }
        look("galería vacía")
        tap("Nuevo dibujo"); look("lienzos para empezar"); back()
        m.newDrawing(320, 240, 72f, 0xFFFFFF, "Prueba")
        m.waitFor("el lienzo") { rule.waitForIdle(); m.screen == Screen.CANVAS }
        val v = rule.activity.window.decorView
        m.rt.setSurface(fakeSurface(), v.width, v.height)
        m.waitFor("el dibujo") { rule.waitForIdle(); m.doc != null }
        for (c in listOf(0xCC4444, 0x44AA66, 0x4466CC)) { m.act { it.fillLayer(c); it.addLayer() }; rest() }
        canvas(); dialogs(); film()
        m.goHome(); m.waitFor("la galería") { rule.waitForIdle(); m.screen == Screen.GALLERY && m.gallery.isNotEmpty() }
        look("galería")
        press("Opciones de «Prueba»"); look("menú de un dibujo"); back()
        tap("Importar"); look("importar"); back()
        tap("Seleccionar"); look("seleccionar"); tap("Prueba"); look("uno seleccionado")
        assertEquals("", bad.joinToString("\n"))
    }

    /** El botón atrás: cierra el menú que esté abierto (cada menú tiene su ventana). */
    private fun back() {
        rule.runOnUiThread {
            val top = windows().last()
            if (top === rule.activity.window.decorView) rule.activity.onBackPressedDispatcher.onBackPressed()
            else for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) top.dispatchKeyEvent(KeyEvent(a, KeyEvent.KEYCODE_BACK))
        }
        rest()
    }

    private fun canvas() {
        val s = m.studio
        look("lienzo")
        // las pestañas y los menús
        for (t in listOf("add", "canvas", "share", "prefs", "help")) { m.setPref("actTab", t); s.pop = "actions"; look("acciones $t"); s.pop = null; rest() }
        for (t in listOf("disc", "classic", "harmony", "value", "palettes")) { m.setPref("colTab", t); s.pop = "colors"; look("colores $t"); s.pop = null; rest() }
        s.pop = "adjust"; look("ajustes"); s.pop = "clip"; look("copiar y pegar"); s.pop = null; rest()
        s.pop = "brushes"; look("pinceles")
        rule.onAllNodesWithContentDescription("Opciones de", substring = true).onFirst().performClick(); look("menú de un pincel"); back()
        m.libGroup = "m"; look("mis pinceles, sin ninguno"); m.libGroup = null; s.pop = null; rest()
        s.pop = "layers"; look("capas")
        press("Opciones de la capa"); look("opciones de la capa"); s.pop = null; rest(); s.pop = "layers"; rest()
        rule.onAllNodesWithContentDescription("Opacidad y modo", substring = true).onFirst().performClick(); look("opacidad y modo"); s.pop = null; rest()
        // las herramientas, con sus barras
        m.selectTool("select"); look("seleccionar, sin nada")
        m.act { it.selectRect(20f, 20f, 200f, 150f, SelMode.REPLACE) }; rest(); look("seleccionar"); s.featherOpen = true; look("desvanecer"); s.deselect(); rest()
        m.onLayer(m.doc!!.layers[0].id); rest()
        m.selectTool("transform"); m.waitFor("transformar") { rule.waitForIdle(); s.xfQuad != null }; look("transformar"); m.selectTool("paint"); rest()
        m.selectTool("liquify"); m.waitFor("licuar") { rule.waitForIdle(); s.liqReady }; s.setLiquify(s.liq.copy(mode = LiquifyMode.TWIRL)); look("licuar"); m.selectTool("paint"); rest()
        for (k in AdjKind.entries) { s.adjustStart(k); if (m.tool == "adjust") { look("ajuste ${k.label}"); s.adjustFinish(false) }; m.selectTool("paint"); rest() }
        // las formas y los vértices
        val dp = m.dp; val w = s.areaW * dp; val y = 330 * dp
        m.selectTool("vertices"); val h = m.shapes.handler("vertices"); var t = 0L
        for ((x, up) in listOf(.35f to 0f, .5f to -40f, .65f to 30f)) { h.down(w * x, y + up * dp, .6f, t); h.up(w * x, y + up * dp, t + 20); t += 400 }
        look("vértices")
        m.shapes.editHandler(w * .5f, y - 40 * dp)?.let { it.down(w * .5f, y - 40 * dp, .6f, 3000); it.up(w * .5f, y - 40 * dp, 3030) }; look("un vértice")
        m.shapes.toggleClosed(); look("forma cerrada"); m.shapes.discard(); m.selectTool("paint"); rest()
        // lo que cambia de lugar
        m.useShowPerf(true); s.rightHand = true; look("barra a la derecha, con el rendimiento"); m.useShowPerf(false); s.rightHand = false; rest()
        for (p in s.pinnable) s.pin(p, true); look("paneles fijos"); for (p in s.pinnable) s.pin(p, false); rest()
        s.hideUi = true; look("sin interfaz"); s.hideUi = false; rest()
    }

    private fun dialogs() {
        val s = m.studio
        for (d in listOf("new", "pen", "gest", "help", "about", "paper", "text", "canvas", "guide", "info", "gpu", "renameDoc", "unsaved")) {
            m.dialog = d; look("cuadro $d"); m.dialog = null; rest()
        }
        s.setGuide(s.guide.copy(kind = 1)); m.dialog = "guide"; look("guía, cuadrícula"); m.dialog = null; s.setGuide(s.guide.copy(kind = 0))
        s.setSymmetry(Symmetry(1, false)); m.dialog = "guide"; look("guía, simetría"); m.dialog = null; s.setSymmetry(Symmetry.OFF); rest()
        m.openEditor("pluma"); look("editor de pinceles"); m.dialog = null; m.editBrush = null; rest()
        m.createBrush(); m.waitFor("el editor") { rule.waitForIdle(); m.editBrush != null }; rest()
        for (t in listOf("Trazo", "Afilado", "Grano", "Presión", "General")) { tap(t); look("editor, $t") }
        m.dialog = "deleteBrush"; look("eliminar un pincel"); m.dialog = null; m.editBrush = null; rest()
    }

    /** Elegir qué parte de un video se usa, y esperar mientras se lee. */
    private fun video(name: String, w: Int, h: Int, ms: Long, into: Boolean, change: (Clip) -> Unit = {}) {
        m.film.offer(PaintedVideo(w, h, ms), "Mi video", m.doc.takeIf { into })
        m.waitFor("el video") { rule.waitForIdle(); m.film.clip!!.run { strip.size == Clip.STRIP && shown != null } }
        change(m.film.clip!!); look(name); m.film.choose(false); rest()
    }

    /** Lo que cambia en una animación, que tiene su línea de tiempo abajo. */
    private fun film() {
        val s = m.studio; val f = m.film
        video("insertar un video", 1920, 1080, 64_300, into = false) { it.start(8000); it.end(60_000) }
        video("insertar un video de otra forma", 720, 1280, 9000, into = true) { it.fill = true }
        m.dialog = "animate"; look("animar un dibujo"); m.dialog = null; rest()
        m.onLayer(m.doc!!.layers[1].id); rest()
        f.begin(AnimStart.ACTIVE); m.waitFor("la animación") { rule.waitForIdle(); f.anim != null }
        look("línea de tiempo, un cuadro")
        m.act { e ->
            for (i in 1..13) { e.addFrame(); e.selectRect(20f * i, 60f, 20f * i + 40f, 160f, SelMode.REPLACE); e.fillLayer(0x4466CC); e.selectNone() }
            e.holdFrame(3, 2); e.holdFrame(5, 12); e.showFrame(4)
        }
        m.waitFor("las miniaturas") { rule.waitForIdle(); f.at == 4 && f.shots.size >= 5 }
        look("línea de tiempo")
        rule.onAllNodesWithContentDescription("Cuadro 5 de 14", substring = true).onFirst().performClick(); look("opciones de un cuadro"); back()
        video("insertar un video en una animación", 1280, 720, 5000, into = true)
        if (s.areaW < 760f) { press("Más de la animación"); look("más de la animación"); back() }
        f.low = true; look("línea de tiempo achicada"); f.low = false; rest()
        for (d in listOf("anim", "animEnd")) { m.dialog = d; look("cuadro $d"); m.dialog = null; rest() }
        for (t in listOf("add", "canvas", "share")) { m.setPref("actTab", t); s.pop = "actions"; look("acciones $t, en una animación"); s.pop = null; rest() }
        // exportarla, sin y con un video debajo
        m.dialog = "animExport"; for (k in FilmKind.entries) { tap(k.label); look("exportar la animación, ${k.label}") }; m.dialog = null; rest()
        val shot = m.store.cels.photo(Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF335577.toInt()) })
        m.act { e -> e.addVideo("Video", List(8) { shot }, Place.of(0f, 0f, e.doc.w.toFloat(), e.doc.h.toFloat(), 64, 36), 12) }
        m.waitFor("el video") { rule.waitForIdle(); m.doc!!.layers.any { it.video } }; rest()
        m.dialog = "animExport"; look("exportar la animación con un video"); m.dialog = null; rest()
        s.pop = "clip"; look("copiar y pegar, en una animación"); s.pop = "layers"; look("capas de una animación")
        press("Opciones de la capa"); look("opciones de una capa de la animación"); s.pop = null; rest()
        // las barras de abajo y los paneles, encima de la línea de tiempo
        m.act { it.selectRect(20f, 20f, 200f, 150f, SelMode.REPLACE) }; m.selectTool("select"); look("seleccionar, en una animación"); s.deselect(); m.selectTool("paint"); rest()
        s.adjustStart(AdjKind.CURVES); look("curvas, en una animación"); s.adjustFinish(false); m.selectTool("paint"); rest()
        for (p in s.pinnable) s.pin(p, true); look("paneles fijos, en una animación"); for (p in s.pinnable) s.pin(p, false); rest()
        s.hideUi = true; look("una animación, sin interfaz"); s.hideUi = false; rest()
    }

    // ---------- lo que se revisa ----------

    private val MAIN = setOf("Listo", "Aplicar", "Cancelar", "Nuevo dibujo", "Crear")
    /** Las muestras que se llaman por su color. */
    private val COLORS = setOf("Blanco", "Crema", "Gris claro", "Grafito", "Negro", "Azul", "Naranja", "Verde", "Violeta")

    /** Lo que se encontró, con la pantalla donde se vio primero. */
    private val bad = LinkedHashSet<String>()
    private val seen = HashSet<String>()
    /** Lo que hay en el lienzo sin nada abierto: con un panel encima, puede quedar tapado. */
    private val under = HashSet<String>()
    private fun say(where: String, what: String) { if (seen.add(what)) bad += "$where: $what" }

    /** Con TRAZO_CAPTURAS=una carpeta, guarda además cómo se ve cada pantalla, para mirarlas. */
    private val shots by lazy { System.getenv("TRAZO_CAPTURAS")?.takeIf { it.isNotEmpty() }?.let { File(it, test.methodName).also { d -> d.mkdirs() } } }
    private var count = 0

    /** Cada deslizador enseña el valor que se elige con él, y cada interruptor cambia al tocarlo. Todo queda como estaba. */
    private fun answer(where: String) {
        rest()
        fun all() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) or
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ToggleableState)).fetchSemanticsNodes()
        for (id in all().filter { SemanticsProperties.Disabled !in it.config }.map { it.id }) {
            fun config() = all().firstOrNull { it.id == id }?.config
            val name = nameOf(all().firstOrNull { it.id == id } ?: continue)
            fun value() = config()?.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current
            fun put(v: Float) { config()?.getOrNull(SemanticsActions.SetProgress)?.action?.let { a -> rule.runOnUiThread { a(v) }; rest() } }
            fun on() = config()?.getOrNull(SemanticsProperties.ToggleableState)
            fun flip() { config()?.getOrNull(SemanticsActions.OnClick)?.action?.let { a -> rule.runOnUiThread { a() }; rest() } }
            val was = value()
            if (was != null) {
                val to = if (was < .5f) .8f else .2f
                put(to); value()?.let { if (abs(it - to) > .1f) say(where, "«$name» se pone en $to y muestra $it") }
                put(was)
            } else {
                val before = on()
                flip(); if (on() == before) say(where, "«$name» no cambia al tocarlo")
                flip(); on()?.let { if (it != before) say(where, "«$name» no vuelve a como estaba") }
            }
        }
    }

    private fun look(where: String) {
        if (answers) { answer(where); return }
        rest()
        shots?.let { rule.runOnUiThread { rule.activity.picture() }.savePng(File(it, "%02d-%s.png".format(count++, where.replace(Regex("[^\\p{L}0-9]+"), "-")))) }
        val touch = rule.onAllNodes(hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes()
        val texts = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        val pics = HashMap<Any, Bitmap>()
        fun pic(n: SemanticsNode) = pics.getOrPut(n.root!!) {
            val v = (n.root as ViewRootForTest).view
            Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b -> rule.runOnUiThread { v.draw(Canvas(b)) } }
        }
        val dp = m.dp
        for (n in touch) {
            val r = n.boundsInRoot
            val name = nameOf(n)
            // lo que termina o empieza no se busca: está entero a la vista, aunque el resto de la barra se deslice
            if (name in MAIN && (r.width < n.size.width - 2 || r.height < n.size.height - 2)) say(where, "«$name» no está entero a la vista")
            if (r.width < 1f || r.height < 1f) continue
            if (name.isBlank()) say(where, "sin nombre, de ${n.size.width / dp} × ${n.size.height / dp} dp en $r")
            // las muestras de color y los íconos de la barra de arriba en un tercio de la pantalla son más angostos, pero altos
            val w = n.size.width / dp; val h = n.size.height / dp
            val lowW = if (name.startsWith("Color ") || m.studio.areaW < 500f) 27.9f else 33.9f
            if (w < lowW || h < 35.9f || w * h < 1000f) say(where, "«$name» mide $w × $h dp")
            if (!slides(n) && (r.width < n.size.width - 2 || r.height < n.size.height - 2)) say(where, "de «$name» se ve ${r.width / dp} × ${r.height / dp} de $w × $h dp")
            // un botón que es solo un dibujo se distingue del fondo (las miniaturas de las capas son del dibujo); una muestra es de su color,
            // y alcanza con que se note dónde termina
            if (where == "lienzo") under += name
            if (m.studio.pop != null && name in under) continue
            if (n.config.getOrNull(SemanticsProperties.Text) == null && SemanticsProperties.Disabled !in n.config && !name.startsWith("Elegir «")
                && name != "Opciones de la capa" && !faded(n) && r.width >= 20 && r.height >= 20) {
                val c = strongest(pic(n), r); if (c < if (name.startsWith("Color ") || name in COLORS) 1.6f else 3f) say(where, "«$name» tiene un contraste de %.1f".format(c))
            }
        }
        // la barra de la forma no tapa la lateral
        rule.onAllNodesWithTag("shape-bar").fetchSemanticsNodes().firstOrNull()?.takeIf { m.shapes.geo != null }?.let { b ->
            val x = b.boundsInRoot.intersect(rule.onNodeWithTag("side-size").fetchSemanticsNode().boundsInRoot)
            if (x.width > 0 && x.height > 0) say(where, "la barra de la forma tapa ${x.height / dp} dp del tamaño")
        }
        // sin nada encima, dos botones no se pisan
        if (m.studio.pop == null && m.dialog == null) for (i in touch.indices) for (j in 0 until i) {
            val a = touch[i]; val b = touch[j]
            if (a.root !== b.root || inside(a, b) || inside(b, a)) continue
            val x = a.boundsInRoot.intersect(b.boundsInRoot)
            if (x.width > 2 * dp && x.height > 2 * dp) say(where, "«${nameOf(a)}» y «${nameOf(b)}» se pisan ${x.width / dp} × ${x.height / dp} dp")
        }
        val lines = ArrayList<Triple<SemanticsNode, String, Rect>>()
        for (n in texts) {
            val r = n.boundsInRoot
            if (r.width < 8f || r.height < 8f) continue
            val l = ArrayList<TextLayoutResult>().also { n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.firstOrNull() ?: continue
            val text = l.layoutInput.text.text
            if (text.isBlank()) continue
            // entre dos textos del mismo renglón hay un espacio
            if (!covered(n)) for (i in 0 until l.lineCount) {
                val b = Rect(l.getLineLeft(i), l.getLineTop(i), l.getLineRight(i), l.getLineBottom(i)).translate(n.positionInRoot).intersect(r)
                if (b.width < 1f || b.height < 8f) continue
                lines.firstOrNull { (o, _, c) ->
                    o.id != n.id && o.root === n.root && minOf(b.bottom, c.bottom) - maxOf(b.top, c.top) > .6f * minOf(b.height, c.height) &&
                        maxOf(b.left, c.left) - minOf(b.right, c.right) < 4 * dp
                }?.let { (_, other, _) -> say(where, "«$other» y «$text» quedan pegados") }
                lines += Triple(n, text, b)
            }
            if (l.lineCount > 0 && l.isLineEllipsized(l.lineCount - 1)) say(where, "«$text» queda cortado")
            val size = l.layoutInput.style.fontSize
            if (size.isSp && size < 10.5.sp) say(where, "«$text» se ve a $size")
            // lo apagado, lo que está tapado y lo que se desvanece en el borde de una lista no se lee ahora
            if (generateSequence(n) { it.parent }.any { SemanticsProperties.Disabled in it.config } || covered(n) || faded(n)) continue
            val c = l.layoutInput.style.color
            if (!c.isSpecified) continue
            val back = common(pic(n), r)
            val k = contrast(c.compositeOver(back), back)
            if (k < 4.5f) say(where, "«${text.take(40)}» tiene un contraste de %.2f sobre #%06X".format(k, back.value.shr(32).toInt() and 0xFFFFFF))
        }
    }

    private fun nameOf(n: SemanticsNode): String = listOfNotNull(n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }, n.config.getOrNull(SemanticsProperties.EditableText)?.text).joinToString(" ").trim()

    /** Está tapado (los botones de una capa, que se ven al deslizarla). */
    private fun covered(n: SemanticsNode) = generateSequence(n) { it.parent }.any { it.config.isClearingSemantics }
    /** Está en algo que se desliza: puede verse a medias. */
    private fun slides(n: SemanticsNode) = generateSequence(n.parent) { it.parent }.any { SemanticsActions.ScrollBy in it.config }
    /** Se desvanece en el borde por donde sigue la lista. */
    private fun faded(n: SemanticsNode): Boolean {
        val r = n.boundsInRoot; val e = 28 * m.dp
        return generateSequence(n.parent) { it.parent }.any { p ->
            val b = p.boundsInRoot
            val v = p.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange); val h = p.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)
            v != null && (v.value() > 0 && r.top < b.top + e || v.value() < v.maxValue() && r.bottom > b.bottom - e)
                || h != null && (h.value() > 0 && r.left < b.left + e || h.value() < h.maxValue() && r.right > b.right - e)
        }
    }
    private fun inside(a: SemanticsNode, b: SemanticsNode) = generateSequence(a.parent) { it.parent }.any { it.id == b.id }

    private fun pixels(b: Bitmap, r: Rect): IntArray {
        val x = r.left.toInt().coerceIn(0, b.width - 1); val y = r.top.toInt().coerceIn(0, b.height - 1)
        val w = (r.right.toInt() - x).coerceIn(1, b.width - x); val h = (r.bottom.toInt() - y).coerceIn(1, b.height - y)
        return IntArray(w * h).also { b.getPixels(it, 0, w, x, y, w, h) }
    }
    /** El color que más se repite en [r]: el fondo. */
    private fun common(b: Bitmap, r: Rect): Color = Color(pixels(b, r).toList().groupingBy { it }.eachCount().maxBy { it.value }.key or 0xFF000000.toInt())
    /** El contraste más alto con el fondo que hay en [r]. */
    private fun strongest(b: Bitmap, r: Rect): Float { val back = common(b, r); return pixels(b, r).toSet().maxOf { contrast(Color(it or 0xFF000000.toInt()), back) } }
    private fun contrast(a: Color, b: Color): Float { val x = a.luminance(); val y = b.luminance(); return (maxOf(x, y) + .05f) / (minOf(x, y) + .05f) }
}

class RevisionTest : Recorrido() {
    @Test fun apaisada() = tour(light = false)
    @Test fun apaisadaClara() = tour(light = true)
    @Test @Config(qualifiers = "w753dp-h1205dp-port-xhdpi") fun vertical() = tour(light = false)
    @Test @Config(qualifiers = "w597dp-h753dp-port-xhdpi") fun mediaPantalla() = tour(light = true)
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi") fun unTercio() = tour(light = false)
}

/** Lo que se toca cambia a la vista: ningún control se queda mostrando el valor de antes. */
class RespuestaTest : Recorrido() {
    @Test fun todoMuestraLoQueSeElige() = tour(light = false, answers = true)
}

/** El mismo recorrido con la letra grande de Android. */
class RevisionConLetraGrandeTest : Recorrido() {
    @Test @Config(fontScale = 1.3f) fun letraGrande() = tour(light = false)
    @Test @Config(qualifiers = "w753dp-h1205dp-port-xhdpi", fontScale = 1.3f) fun letraGrandeVertical() = tour(light = true)
    @Test @Config(qualifiers = "w400dp-h753dp-port-xhdpi", fontScale = 1.3f) fun letraGrandeUnTercio() = tour(light = true)
}
