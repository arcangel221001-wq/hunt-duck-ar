package io.github.arcangel221001wq.trazo

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.ui.App
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Insertar un video para animar encima: qué parte, cómo queda, y que cada cuadro tenga lo que se ve en ese momento. */
@RunWith(MesaRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class VideoTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val m by lazy { AppModel(RuntimeEnvironment.getApplication(), MesaGpu()) }
    private val f get() = m.film
    private val c get() = f.clip!!

    @After fun close() { f.clip?.close(); m.settle(); m.close(); m.rt.join(5000) }

    private fun rest() { repeat(3) { rule.waitForIdle(); m.settle() }; rule.waitForIdle() }
    private fun wait(what: String, ok: () -> Boolean) { m.waitFor(what) { rule.waitForIdle(); ok() }; rest() }
    private fun gallery() { rule.setContent { App(m, NoActions()) }; rest() }
    private fun show() {
        wait("el lienzo") { m.screen == Screen.CANVAS && m.busy == null }
        m.rt.setSurface(fakeSurface(), 1280, 800)
        wait("el dibujo") { m.doc != null }
    }
    private fun canvas(w: Int = 320, h: Int = 180) { gallery(); m.newDrawing(w, h, 72f, 0xFFFFFF, "Prueba"); show() }
    /** Abre el cuadro con el video [v]. */
    private fun offer(v: Video, into: Boolean = true, name: String = "Mi video") {
        f.offer(v, name, m.doc.takeIf { into }); wait("el video") { c.strip.size == Clip.STRIP && c.shown != null }
    }
    private fun tap(t: String) { rule.onAllNodesWithText(t).onFirst().performClick(); rest() }
    private fun insert() { tap("Insertar"); wait("el video") { m.busy == null } }

    private fun rgb(b: java.nio.ByteBuffer, i: Int): Int {
        fun v(k: Int) = b.get(i + k).toInt() and 255
        return if (v(3) == 0) -1 else (v(0) shl 16) or (v(1) shl 8) or v(2)
    }
    private val video get() = m.doc!!.layers.first { it.video }
    /** Qué cuadro del video se ve en cada cuadro de la animación (−1: ninguno). */
    private fun shown(): List<Int> = m.rt.get { e ->
        val l = e.doc.layers.first { it.video }; val cels = e.celsOf(l)!!
        e.doc.anim!!.frames.map { x -> rgb(e.readCel(cels[x.id]), (e.doc.h / 2 * e.doc.w + e.doc.w / 2) * 4).let { if (it < 0) -1 else PaintedVideo.which(it) } }
    }
    /** El color del dibujo entero en ([x], [y]), de 0 a 1, en el cuadro [i]. */
    private fun at(x: Float, y: Float, i: Int = 0): Int = m.rt.get { e -> rgb(if (e.doc.anim == null) e.readComposite(false) else e.readFrame(i, e.doc.w, e.doc.h), ((e.doc.h * y).toInt() * e.doc.w + (e.doc.w * x).toInt()) * 4) }
    private fun near(what: String, want: Int, got: Int) =
        assertTrue("$what: ${"%06x".format(got)} en vez de ${"%06x".format(want)}", got >= 0 && listOf(0, 8, 16).all { abs((want shr it and 255) - (got shr it and 255)) <= 12 })
    /** Cuántas imágenes de videos hay en la tableta (al guardar el dibujo cambian de carpeta, no de nombre). */
    private fun files() = RuntimeEnvironment.getApplication().filesDir.walk().filter { it.extension == "jpg" }.map { it.name }.distinct().count()

    // ---------- qué parte ----------

    @Test fun losLimitesDeLaParte() {
        fun clip(ms: Long) = Clip(m, PaintedVideo(ms = ms), "x", null)
        fun Clip.now() = Triple(from, to, frames)
        clip(5000).run {
            assertEquals("corto: entero", Triple(0L, 5000L, 60), now())
            start(2000); assertEquals(Triple(2000L, 5000L, 36), now())
            end(3000); assertEquals(Triple(2000L, 3000L, 12), now())
            // una punta que llega a la otra la lleva: siempre queda por lo menos un cuadro
            end(1000); assertEquals(Triple(916L, 1000L, 1), now())
            start(4000); assertEquals(Triple(4000L, 4084L, 1), now())
            start(9000); assertEquals(Triple(4916L, 5000L, 1), now())
            end(-50); assertEquals(Triple(0L, 84L, 1), now())
            end(1084); slide(2500); assertEquals(Triple(2500L, 3584L, 13), now())
            slide(99_000); assertEquals(Triple(3916L, 5000L, 13), now()); slide(-5); assertEquals(Triple(0L, 1084L, 13), now())
            assertFalse(cut); close()
        }
        clip(600_000).run {
            assertEquals("largo: el principio", Triple(0L, 20_000L, 240), now()); assertFalse(cut)
            end(600_000); assertEquals("no entra todo: el comienzo la sigue", Triple(516_750L, 600_000L, 999), now()); assertTrue(cut)
            start(0); assertEquals(Triple(0L, 83_250L, 999), now())
            // más rápido, entra menos
            speed(30); assertEquals(Triple(49_950L, 83_250L, 999), now()); assertTrue(cut)
            speed(6); assertEquals(Triple(49_950L, 83_250L, 200), now()); assertFalse(cut); close()
        }
        clip(30).run { assertEquals("un instante", Triple(0L, 30L, 1), now()); start(20); assertEquals(Triple(0L, 30L, 1), now()); speed(60); assertEquals(2, frames); end(17); assertEquals(Triple(0L, 17L, 1), now()); close() }
        rest()
    }

    @Test fun lasMedidas() {
        fun plan(w: Int, h: Int, into: Boolean = false, fill: Boolean = false) = Clip(m, PaintedVideo(w, h), "x", m.doc.takeIf { into }).run { this.fill = fill; plan().also { close(); assertTrue(it.place.fits(it.iw, it.ih)) } }
        fun Clip.Plan.sizes() = listOf(cw, ch, iw, ih)
        assertEquals("nuevo: con su forma, y las imágenes como el video", listOf(1920, 1080, 1280, 720), plan(1280, 720).sizes())
        assertEquals("4K: a la medida del dibujo", listOf(1920, 1080, 1920, 1080), plan(3840, 2160).sizes())
        assertEquals(listOf(1080, 1920, 1080, 1920), plan(1080, 1920).sizes())
        assertEquals("siempre pares", listOf(1920, 810, 853, 360), plan(853, 360).sizes())
        assertEquals(listOf(1920, 2, 5000, 1).let { listOf(it[0], it[1], 1920, 1) }, plan(5000, 1).sizes())
        canvas(400, 400)
        plan(1280, 720, into = true).run { assertEquals(listOf(400, 400, 400, 225), sizes()); assertEquals(Place.of(0f, 87f, 400f, 225f, 400, 225), place) }
        plan(1280, 720, into = true, fill = true).run {
            assertEquals(listOf(400, 400, 711, 400), sizes()); assertEquals(listOf(0f, 0f, 400f, 400f), listOf(place.x, place.y, place.w, place.h))
            // el centro del video, sin estirar
            assertEquals(400f, place.sw, .5f); assertEquals(400f, place.sh, .5f); assertEquals(155.5f, place.sx, .5f); assertEquals(0f, place.sy, .01f)
        }
        // más chico que el lienzo: se agranda al ponerlo, no al guardarlo
        plan(100, 50, into = true).run { assertEquals(listOf(400, 400, 100, 50), sizes()); assertEquals(Place.of(0f, 100f, 400f, 200f, 100, 50), place) }
        assertTrue(Clip(m, PaintedVideo(1000, 1004), "x", m.doc).run { close(); fits }); assertFalse(Clip(m, PaintedVideo(1000, 1100), "x", m.doc).run { close(); fits })
    }

    // ---------- insertarlo ----------

    @Test fun unDibujoNuevoConUnVideo() {
        gallery()
        val v = PaintedVideo(640, 360, 2000)
        offer(v, into = false, name = "Mi video de prueba"); insert(); show()
        val d = m.doc!!
        assertEquals("Mi video de prueba", d.name); assertEquals(listOf(1920, 1080), listOf(d.w, d.h))
        assertEquals(listOf("Video", "Capa 1"), d.layers.map { it.name }); assertEquals(1, d.cur)
        assertEquals(listOf(true, false), d.layers.map { it.video }); assertEquals(listOf(true, false), d.layers.map { it.locked }); assertEquals(listOf(true, true), d.layers.map { it.animated })
        assertEquals(24, d.anim!!.frames.size); assertEquals(12, d.anim!!.fps); assertEquals(0, d.anim!!.at)
        assertNull("no hay nada que deshacer", d.undoLabel)
        // a 12 por segundo de uno de 24, uno de cada dos
        assertEquals(List(24) { it * 2 }, shown())
        // derecho y entero: la franja blanca arriba, la negra a la izquierda
        near("arriba", 0xFFFFFF, at(.5f, .1f)); near("a la izquierda", 0x000000, at(.05f, .8f)); near("el medio", PaintedVideo.paint(6), at(.6f, .6f, 3))
        assertTrue(v.closed); assertNull(f.clip); assertNull(m.busyStop)
        assertTrue("avisa qué hacer", m.toast.orEmpty().contains("Dibuja encima"))
        // se dibuja encima, y al volver a abrirlo está todo
        m.act { it.fillLayer(0x123456) }; rest(); near("lo dibujado", 0x123456, at(.6f, .6f)); near("en los otros, el video", PaintedVideo.paint(2), at(.6f, .6f, 1))
        val id = d.id
        m.goHome(); wait("la galería") { m.screen == Screen.GALLERY && m.gallery.any { it.frames == 24 } }
        m.openDrawing(id); show()
        assertEquals(List(24) { it * 2 }, shown()); near("lo dibujado", 0x123456, at(.6f, .6f)); assertTrue(video.locked)
    }

    /** Un video lento repite cuadros: cada imagen se guarda una vez. */
    @Test fun losCuadrosRepetidosComparTenImagen() {
        canvas(); val before = files()
        offer(PaintedVideo(ms = 2000, sfps = 6)); insert()
        assertEquals(24, f.anim!!.frames.size); assertEquals(List(24) { it / 2 }, shown())
        assertEquals("una imagen por cuadro distinto", 12, files() - before)
        assertEquals(12, m.rt.get { e -> e.celsOf(e.doc.layers.first { it.video })!!.values.distinctBy { System.identityHashCode(it) }.size })
    }

    /** Un dibujo recién empezado: se sigue en la capa que ya tiene, con el video debajo. */
    @Test fun enUnDibujoVacio() {
        canvas(); offer(PaintedVideo(640, 360, 1000)); insert()
        val d = m.doc!!
        assertEquals("un solo paso", "Insertar video", d.undoLabel)
        assertEquals(listOf("Video", "Capa 1"), d.layers.map { it.name }); assertEquals(1, d.cur); assertEquals(listOf(true, true), d.layers.map { it.animated })
        assertEquals(List(12) { it * 2 }, shown())
        m.undo(); rest(); assertNull(f.anim); assertEquals(1, m.doc!!.layers.size); m.redo(); rest(); assertEquals(List(12) { it * 2 }, shown())
    }

    /** Si ya hay algo dibujado, el video va encima de la capa elegida, como una foto, y se dibuja en otra. */
    @Test fun enUnDibujoConAlgo() {
        canvas(); m.act { it.fillLayer(0xCC0000); it.addLayer(); it.selectRect(200f, 100f, 320f, 180f, SelMode.REPLACE); it.fillLayer(0x00CC00); it.selectNone(); it.selectLayer(0) }; rest()
        offer(PaintedVideo(640, 360, 1000)); insert()
        val d = m.doc!!
        assertEquals("un solo paso", "Insertar video", d.undoLabel)
        assertEquals(listOf("Capa 1", "Video", "Capa 3", "Capa 2"), d.layers.map { it.name }); assertEquals(2, d.cur); assertEquals(listOf(false, true, true, false), d.layers.map { it.animated })
        assertEquals(List(12) { it * 2 }, shown())
        for (i in listOf(0, 7)) { near("lo de más arriba, en todos", 0x00CC00, at(.8f, .8f, i)); near("y el video", PaintedVideo.paint(i * 2), at(.4f, .5f, i)) }
        m.undo(); rest(); assertNull(f.anim); assertEquals(2, m.doc!!.layers.size)
    }

    /** En una animación que ya está empezada: desde el cuadro que se ve, a su velocidad, y cada tiempo con lo que le toca. */
    @Test fun enUnaAnimacionEmpezada() {
        canvas(); f.begin(); wait("la animación") { f.anim != null }
        m.act { e -> for (i in 1..3) e.addFrame(); e.holdFrame(2, 3); e.setSpeed(8, Loop.BOUNCE); e.showFrame(1) }; rest()
        offer(PaintedVideo(640, 360, 1000)); assertEquals(8, c.fps); assertEquals(8, c.frames)
        rule.onAllNodesWithText("Cuadros por segundo").assertCountEquals(0); insert()
        // del segundo en adelante hay 1 + 3 + 1 tiempos; hacen falta 3 cuadros más
        assertEquals(listOf(1, 1, 3, 1, 1, 1, 1), f.anim!!.frames.map { it.hold }); assertEquals(Loop.BOUNCE, f.anim!!.loop)
        assertEquals(listOf(-1, 0, 3, 12, 15, 18, 21), shown())
    }

    @Test fun enteroOLlenandoElLienzo() {
        canvas(300, 300)
        offer(PaintedVideo(640, 360, 500)); rule.onAllNodesWithText("Que entre entero").assertCountEquals(1); insert()
        near("arriba queda el papel", 0xFFFFFF, at(.5f, .05f)); near("abajo también", 0xFFFFFF, at(.5f, .95f)); near("la franja negra se ve", 0x000000, at(.05f, .6f))
        m.undo(); rest()
        offer(PaintedVideo(640, 360, 500)); tap("Que llene el lienzo"); insert()
        near("llega hasta abajo", PaintedVideo.paint(0), at(.5f, .97f)); near("y la franja negra quedó afuera", PaintedVideo.paint(0), at(.02f, .6f))
        m.undo(); rest()
        // con la misma forma no se pregunta
        offer(PaintedVideo(500, 500)); rule.onAllNodesWithText("Que llene el lienzo").assertCountEquals(0); tap("Cancelar")
        assertNull(f.clip); assertNull(m.dialog)
    }

    // ---------- lo que sale mal ----------

    // mientras lee hay un anillo que gira: el reloj se mueve a mano, o la interfaz no terminaría nunca
    private fun start(here: CountDownLatch) {
        rule.mainClock.autoAdvance = false
        rule.onAllNodesWithText("Insertar").onFirst().performClick()
        val t0 = System.currentTimeMillis()
        while (here.count > 0) { assertTrue("no empezó a leer", System.currentTimeMillis() - t0 < 8000); rule.mainClock.advanceTimeBy(50); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(5) }
        repeat(3) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); rule.mainClock.advanceTimeBy(50) }
    }
    private fun end(go: CountDownLatch) {
        go.countDown()
        m.waitFor("que termine") { rule.mainClock.advanceTimeBy(50); m.busy == null }
        rule.mainClock.autoAdvance = true; rest()
    }

    @Test fun cancelarNoDejaNada() {
        canvas(); m.act { it.fillLayer(0x336699) }; rest(); val before = files()
        val here = CountDownLatch(1); val go = CountDownLatch(1)
        val v = PaintedVideo(ms = 2000) { i -> if (i == 6) { here.countDown(); go.await(8, TimeUnit.SECONDS) } }
        offer(v); start(here)
        assertTrue("dice cuánto falta: ${m.busy}", m.busy.orEmpty().startsWith("Leyendo el video… "))
        rule.onAllNodesWithText("Cancelar").onFirst().performClick(); assertEquals("Cancelando…", m.busy); assertNull(m.busyStop)
        end(go)
        assertNull(f.anim); assertEquals(1, m.doc!!.layers.size); assertNull("no hay nada que explicar", m.dialog); assertEquals("las imágenes no quedan", before, files()); assertTrue(v.closed)
        m.act { it.fillLayer(0x993366) }; rest(); near("se sigue dibujando", 0x993366, at(.5f, .5f))
    }

    @Test fun cancelarUnDibujoNuevoVuelveALaGaleria() {
        gallery(); val here = CountDownLatch(1); val go = CountDownLatch(1)
        offer(PaintedVideo(ms = 2000) { i -> if (i == 3) { here.countDown(); go.await(8, TimeUnit.SECONDS) } }, into = false)
        start(here); rule.runOnUiThread { m.busyStop!!() }; end(go)
        assertEquals(Screen.GALLERY, m.screen); assertNull(m.toast); assertTrue(m.store.list().isEmpty()); assertEquals(0, files())
    }

    @Test fun siElVideoFallaElDibujoQuedaIgual() {
        canvas(); m.act { it.fillLayer(0x336699) }; rest(); val before = files()
        fun fails(v: Video): String {
            offer(v); insert()
            assertNull(f.anim); assertEquals(1, m.doc!!.layers.size); assertEquals(before, files())
            return m.notice!!.also { assertEquals("notice", m.dialog); assertEquals("No se pudo insertar el video", it.title); m.dialog = null; rest() }.text
        }
        assertEquals("lo que dice el lector", "Está roto", fails(PaintedVideo { if (it == 5) throw Problem("Está roto") }))
        assertTrue(fails(PaintedVideo { if (it == 5) throw IOException("x") }).contains("Prueba otra vez"))
        // uno que se corta antes de lo que decía
        val short = object : Video by PaintedVideo() { override fun read(at: LongArray, w: Int, h: Int, each: (Int, android.graphics.Bitmap?) -> Boolean) = PaintedVideo().read(at.copyOf(4), w, h, each) }
        assertTrue(fails(short).contains("dañado"))
        // y uno que ya no se puede leer a la mitad de un dibujo nuevo
        offer(PaintedVideo { throw Problem("Está roto") }, into = false); insert()
        assertEquals("vuelve al dibujo que estaba", "Prueba", m.doc!!.name)
    }

    @Test fun abrirlo() {
        canvas()
        val opener = Opener(RuntimeEnvironment.getApplication(), m); val uri = Uri.parse("file:///no/existe/Mi%20perro.mp4")
        f.opener = { throw Problem("No es un video") }
        opener.video(uri, true); wait("el aviso") { m.dialog == "notice" }
        assertEquals("No se pudo abrir el video" to "No es un video", m.notice!!.let { it.title to it.text }); assertNull(m.busy); assertNull(f.clip); m.dialog = null; rest()
        f.opener = { PaintedVideo() }
        opener.video(uri, true); wait("el video") { f.clip != null }
        assertTrue(c.into); assertEquals("sin nombre conocido", "Animación", c.name); assertEquals("video", m.dialog)
        // abrir otro cierra el que estaba
        val old = c; opener.video(uri, false); wait("el otro") { f.clip !== old }; assertFalse(c.into); assertNotNull(f.clip)
    }

    // ---------- el cuadro ----------

    private fun drag(from: Float, by: Float) {
        rule.onNodeWithTag("trim").performTouchInput {
            // las puntas van en un margen de 24 dp a cada lado
            val pad = 24 * density; val x = pad + (width - 2 * pad) * from
            down(Offset(x, height / 2f)); for (i in 1..8) moveBy(Offset((width - 2 * pad) * by / 8, 0f)); up()
        }
        rest()
    }

    @Test fun lasPuntasSeArrastran() {
        gallery(); offer(PaintedVideo(ms = 10_000), into = false); assertEquals(0L to 10_000L, c.from to c.to)
        fun close(want: Pair<Long, Long>, got: Pair<Long, Long>) = assertTrue("$got en vez de $want", abs(want.first - got.first) < 60 && abs(want.second - got.second) < 60)
        drag(-.01f, .3f); close(3000L to 10_000L, c.from to c.to)
        drag(1.01f, -.2f); close(3000L to 8000L, c.from to c.to)
        drag(.55f, -.1f); close(2000L to 7000L, c.from to c.to)
        drag(.55f, -.9f); close(0L to 5000L, c.from to c.to)
        // hacia abajo se desliza el cuadro, no la punta
        rule.onNodeWithTag("trim").performTouchInput { down(Offset(20f, 10f)); for (i in 1..8) moveBy(Offset(1f, 25f)); up() }; rest(); close(0L to 5000L, c.from to c.to)
    }

    @Test fun losBotonesAjustanDeAPoco() {
        gallery(); offer(PaintedVideo(ms = 10_000), into = false)
        fun press(n: String) { rule.onAllNodesWithContentDescription(n).onFirst().performClick(); rest() }
        press("Mover el final hacia atrás"); assertEquals(9900L, c.to); press("Mover el comienzo hacia adelante"); press("Mover el comienzo hacia adelante"); assertEquals(200L, c.from)
        press("Mover el comienzo hacia atrás"); assertEquals(100L, c.from); press("Mover el final hacia adelante"); press("Mover el final hacia adelante"); assertEquals(10_000L, c.to)
        // apretado, sigue solo y cada vez más rápido; al soltarlo no se mueve de más
        rule.mainClock.autoAdvance = false
        val b = rule.onAllNodesWithContentDescription("Mover el final hacia atrás").onFirst()
        b.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(2500)
        val held = c.to; assertTrue("avanzó hasta $held", held in 0L..6000L)
        b.performTouchInput { up() }; rule.mainClock.autoAdvance = true; rest(); assertEquals(held, c.to)
    }

    /** El lector de pantalla puede mover las puntas, y sabe dónde están. */
    @Test fun lasPuntasSonDeslizadores() {
        gallery(); offer(PaintedVideo(ms = 10_000), into = false)
        fun knob(name: String) = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes().first { name in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        rule.runOnUiThread { knob("Dónde empieza").config[SemanticsActions.SetProgress].action!!(.25f) }; rest(); assertEquals(2500L, c.from)
        assertEquals("0:02.5", knob("Dónde empieza").config[SemanticsProperties.StateDescription].replace(',', '.'))
        rule.runOnUiThread { knob("Dónde termina").config[SemanticsActions.SetProgress].action!!(.5f) }; rest(); assertEquals(5000L, c.to)
    }

    /** Lo que se escribe abajo es lo que va a pasar. */
    @Test fun elTextoDiceCuantosCuadros() {
        gallery(); offer(PaintedVideo(1280, 720, 60_000), into = false)
        fun says(t: String) = assertEquals(t, 1, rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().size)
        says("240 cuadros"); says("1920\u00a0×\u00a01080\u00a0px"); says("El sonido del video no se agrega")
        tap("24"); says("480 cuadros"); c.end(60_000); rest(); says("999 cuadros"); says("no entra más")
        tap("Cancelar"); canvas0(); offer(PaintedVideo(ms = 1000)); says("se dibuja en otra, encima de él")
    }
    private fun canvas0() { m.newDrawing(320, 180, 72f, 0xFFFFFF, "Prueba"); show() }
}
