package io.github.arcangel221001wq.trazo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import io.github.arcangel221001wq.trazo.ui.PANEL_HEAD
import io.github.arcangel221001wq.trazo.ui.PANEL_MIN_W
import io.github.arcangel221001wq.trazo.ui.PANEL_TOP
import io.github.arcangel221001wq.trazo.ui.PanelBox
import io.github.arcangel221001wq.trazo.ui.SIDE_W
import io.github.arcangel221001wq.trazo.ui.dockHeights
import io.github.arcangel221001wq.trazo.ui.layoutPanels
import io.github.arcangel221001wq.trazo.ui.moveBox
import io.github.arcangel221001wq.trazo.ui.panelReach
import io.github.arcangel221001wq.trazo.ui.resizeBox
import androidx.compose.ui.unit.dp
import io.github.arcangel221001wq.trazo.engine.Blend
import io.github.arcangel221001wq.trazo.engine.DocInfo
import io.github.arcangel221001wq.trazo.engine.LayerInfo
import io.github.arcangel221001wq.trazo.engine.LiquifyBrush
import io.github.arcangel221001wq.trazo.engine.LiquifyMode
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.ui.Actions
import io.github.arcangel221001wq.trazo.ui.App
import io.github.arcangel221001wq.trazo.ui.Th
import io.github.arcangel221001wq.trazo.engine.AdjKind
import org.junit.Assert.assertEquals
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
        override fun importTip(brushId: String, invert: Boolean) {}
        override fun importBrush() {}
        override fun shareBrush(id: String) {}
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
    fun aceleracionPorHardware() {
        val m = model()
        rule.setContent { App(m, noAct) }
        rule.waitForIdle()
        // una pantalla de 120 Hz (antes de que se arme el indicador)
        shadowOf(rule.activity.window.decorView.display).setRefreshRate(120f)
        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS; m.selectTool("paint")
        // Acciones → Preferencias: la sección nueva va arriba
        m.setPref("actTab", "prefs")
        m.studio.pop = "actions"
        shot("30-preferencias-aceleracion")
        rule.onNodeWithText("Modo de alto rendimiento").performClick()
        rule.waitForIdle()
        assertTrue("modo encendido y guardado", m.hwAccel && m.rt.boost && m.prefB("hwAcc", false))
        // sin GPU en la prueba no hay sesión de rendimiento: el hilo de dibujo lo avisa
        val t0 = System.currentTimeMillis()
        while (m.hintOn == null && System.currentTimeMillis() - t0 < 3000) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
        assertEquals(false, m.hintOn)
        rule.onNodeWithText("esta tableta no da la sesión de rendimiento", substring = true).assertExists()
        // como en una tableta de 120 Hz con Android 12 o más nuevo
        m.maxHz = 120f; m.refreshHz = 120f; m.hintOn = true
        shot("30b-modo-encendido")
        rule.onNodeWithText("Pantalla a 120 Hz", substring = true).assertExists()
        rule.onNodeWithText("Mostrar rendimiento (Hz y FPS)").performClick()
        rule.waitForIdle()
        assertTrue("indicador encendido", m.showPerf && m.rt.onPerf != null)
        m.studio.pop = null
        // unas medidas mientras se dibuja
        m.perf = Perf(119.6f, 2.4f, 4.1f); m.perfAt = SystemClock.uptimeMillis(); m.penRateNow(240)
        shot("31-indicador")
        rule.onNodeWithText("120 Hz · 120 fps · ", substring = true).assertExists()
        rule.onNodeWithText("lápiz 240/s", substring = true).assertExists()
        // sin movimiento, el lienzo no dibuja: en reposo
        m.perf = null
        rule.waitForIdle()
        rule.onNodeWithText("120 Hz · en reposo", substring = true).assertExists()
        // también con la interfaz oculta
        m.studio.hideUi = true
        rule.waitForIdle()
        rule.onNodeWithTag("perf").assertExists()
        m.studio.hideUi = false
        // lo que tiene la tableta
        m.gpu = GpuInfo("GPU de prueba", "OpenGL ES 3.2 (pruebas)", 16384, true)
        m.dialog = "gpu"
        shot("32-info-gpu", 2)
        rule.onNodeWithText("al ritmo de la pantalla (sesión de rendimiento)").assertExists()
        m.dialog = null
        // apagado, todo vuelve a como estaba
        m.useHwAccel(false); m.useShowPerf(false)
        rule.waitForIdle()
        assertTrue("apagado", !m.hwAccel && !m.rt.boost && m.rt.onPerf == null && m.hintOn == null && !m.prefB("hwAcc", true))
        rule.onNodeWithTag("perf").assertDoesNotExist()
    }

    @Test
    fun vistaAparteDelDocumento() {
        val m = model()
        val d = fakeDoc()
        m.onState(d); shadowOf(Looper.getMainLooper()).idle()
        val first = m.doc
        assertTrue(first != null)
        // mover la vista no reemplaza «doc» (los paneles no se vuelven a armar en cada cuadro): la vista va aparte
        m.onState(d.copy(zoom = .8f, rotation = .3f, flipped = true)); shadowOf(Looper.getMainLooper()).idle()
        assertTrue("mismo doc", m.doc === first)
        assertEquals(.8f, m.viewZoom, 1e-6f); assertEquals(.3f, m.viewRot, 1e-6f); assertTrue(m.viewFlip)
        assertEquals("80 %", m.zoomText)
        // un cambio de verdad sí lo reemplaza
        m.onState(d.copy(zoom = .8f, rotation = .3f, flipped = true, canUndo = false)); shadowOf(Looper.getMainLooper()).idle()
        assertTrue("doc nuevo", m.doc !== first && m.doc?.canUndo == false && m.doc?.zoom == .8f)
    }

    /** Un .abr de prueba del motor (los escribe engine/src/test/abr-fixtures/make.js), copiado para que la importación lo borre. */
    private fun abrFixture(name: String, dir: File): File {
        val src = listOf(File("../engine/src/test/resources/abr/$name"), File("engine/src/test/resources/abr/$name")).first { it.exists() }
        return src.copyTo(File(dir.also { it.mkdirs() }, "copia-$name"), overwrite = true)
    }

    /** Espera a que termine lo que se mandó al hilo de archivos y lo que este devuelve al principal. */
    private fun settle(m: AppModel, done: () -> Boolean) {
        val t0 = System.currentTimeMillis()
        while (!done() && System.currentTimeMillis() - t0 < 30_000) { m.store.io.submit {}.get(); shadowOf(Looper.getMainLooper()).idle() }
        assertTrue("terminó", done())
    }

    @Test
    fun importarDesdeLaGaleria() {
        val m = model()
        rule.setContent { App(m, noAct) }
        rule.waitForIdle()
        rule.onNodeWithText("Importar").performClick()
        shot("46-galeria-importar", 2)
        rule.onNodeWithText("Pinceles (.abr o .trazopincel)").performClick()
        rule.waitForIdle()
        m.tell("Archivo comprimido", "«pinceles.rar» está comprimido en un formato que Trazo no abre (.rar, .7z o .gz). " +
            "Descomprímelo con una app de archivos y abre el .abr que trae. Los .zip sí se abren directo.")
        shot("47-aviso-comprimido", 2)
    }

    @Test
    fun pincelesDePhotoshop() {
        val m = model()
        rule.setContent { App(m, noAct) }
        m.doc = fakeDoc(); m.zoomText = "35 %"; m.screen = Screen.CANVAS; m.selectTool("paint")
        rule.waitForIdle()
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "prueba-abr")
        // dos carpetas de Photoshop, texturas y un pincel sin punta
        val f = abrFixture("v6-2.abr", dir)
        var done = false
        m.importAbr(listOf(f to "Tintas_y_texturas.abr")) { done = true }
        settle(m) { done }
        assertTrue("la copia se borra", !f.exists())
        assertEquals(listOf("Tintas", "Viejas", "Tintas y texturas"), m.brushLib.groups().map { it.first })
        val r = m.abrReport!!
        assertEquals(4, r.brushes); assertEquals(1, r.skipped)
        assertEquals(listOf("Tintas" to 2, "Viejas" to 1, "Tintas y texturas" to 1), r.groups)
        assertTrue("aproximado: ${r.approx}", r.approx.any { it.first == "pincel doble" } && r.approx.any { it.first == "cerdas" })
        assertEquals("abrDone", m.dialog)
        // el primero queda elegido, con su punta guardada (grande: 512 px), y la biblioteca muestra su grupo
        val mancha = m.brushLib.list.first { it.name == "Mancha" }
        assertEquals(mancha.id, m.paintId)
        assertEquals("i:Tintas", m.libGroup)
        val tipKey = m.brush[mancha.id]!!.tip
        assertTrue(tipKey.startsWith("img:a") && m.brushLib.hasTip(tipKey) && m.brushLib.tip(tipKey)!!.first == 512)
        shot("40-abr-importado", 2)
        m.dialog = null; rule.waitForIdle()

        // otro archivo que se llama como un grupo que ya está: su grupo no se mezcla («Tintas 2»), y trae texturas
        val f2 = abrFixture("v6-1.abr", dir)
        done = false
        m.importAbr(listOf(f2 to "Tintas.abr")) { done = true }
        settle(m) { done }
        assertEquals(listOf("Tintas", "Viejas", "Tintas y texturas", "Tintas 2"), m.brushLib.groups().map { it.first })
        val tinta = m.brushLib.list.first { it.name == "Tinta seca ñ" }
        val gk = m.brush[tinta.id]!!.grainImg
        assertTrue("grano propio: $gk", gk.startsWith("img:g") && m.brushLib.hasGrain(gk) && m.brushLib.grain(gk)!!.w == 64)
        m.dialog = null
        m.studio.pop = "brushes"; rule.waitForIdle()
        shot("41-abr-biblioteca")
        m.libGroup = "i:Tintas"; rule.waitForIdle()
        shot("41b-abr-biblioteca-tintas")
        m.studio.pop = null; rule.waitForIdle()
        // el editor de un pincel con textura: la pestaña Grano muestra su imagen
        m.openEditor(tinta.id); rule.waitForIdle()
        shot("42-abr-editor-forma", 2)
        rule.onNodeWithText("Grano").performClick()
        shot("42b-abr-editor-grano", 2)
        m.dialog = null; rule.waitForIdle()
        // fijo y angosto: los grupos como fichas (la fila se desliza hasta el elegido)
        m.libGroup = "i:Tintas 2"
        m.studio.pin("brushes", true); m.studio.place("brushes", 300f, 120f, 360f, 520f)
        shot("43-abr-grupos-fijo")
        m.studio.pin("brushes", false); m.studio.resetPlaces(); rule.waitForIdle()
        m.groupTarget = "Viejas"
        m.dialog = "renameGroup"; shot("44-abr-renombrar-grupo", 2); m.dialog = null; rule.waitForIdle()
        m.dialog = "deleteGroup"; shot("45-abr-eliminar-grupo", 2); m.dialog = null; rule.waitForIdle()
        m.groupTarget = "Tintas 2"
        m.dialog = "deleteGroup"; shot("45b-abr-eliminar-grupo-varios", 2); m.dialog = null; rule.waitForIdle()

        // compartir el pincel con textura y volver a importarlo: trae su grano
        val tp = File(RuntimeEnvironment.getApplication().cacheDir, "textura.trazopincel")
        m.brushLib.export(tinta, tinta.name, tinta.kind, m.brush[tinta.id]!!, tp)
        val imp = tp.inputStream().use { m.brushLib.readBrushFile(it) }!!
        assertTrue(imp.grain != null && imp.grain!!.w == 64 && imp.s.grainImg == "grano.png" && imp.tip != null)
        m.importBrush(imp)
        val copy = m.brush[m.paintId]!!
        assertTrue("en «Mis pinceles», con su grano: ${copy.grainImg}", m.brushLib.get(m.paintId)?.group == "" &&
            copy.grainImg.startsWith("img:g") && copy.grainImg != gk && m.brushLib.grain(copy.grainImg)!!.w == 64)

        // cambiar el nombre de un grupo y eliminar otro (con sus pinceles y sus imágenes)
        m.renameGroup("Viejas", "Clásicas")
        assertTrue("Clásicas" in m.brushLib.groups().map { it.first })
        m.libGroup = "i:Tintas"
        m.pickBrush("paint", mancha.id)
        m.deleteGroup("Tintas")
        assertTrue(m.brushLib.list.none { it.group == "Tintas" } && m.paintId == "pluma" && m.libGroup == null)
        assertTrue("su punta se borra", !m.brushLib.hasTip(tipKey))
        m.store.io.submit {}.get()
        // otra vez la app: los grupos siguen, con sus pinceles y texturas
        val m2 = model()
        assertEquals(listOf("Clásicas", "Tintas y texturas", "Tintas 2"), m2.brushLib.groups().map { it.first })
        val t2 = m2.brushLib.list.first { it.name == "Tinta seca ñ" }
        assertEquals(gk, m2.brush[t2.id]!!.grainImg)
        assertTrue(m2.brushLib.grain(gk)!!.h == 48 && m2.brushLib.tip(m2.brush[t2.id]!!.tip)!!.first == 256)
        // un archivo que no es un .abr no deja nada
        val bad = File(dir, "malo.abr").also { it.writeBytes(ByteArray(64) { 7 }) }
        done = false
        val before = m2.brushLib.list.size
        m2.importAbr(listOf(bad to "malo.abr")) { done = true }
        settle(m2) { done }
        assertEquals(before, m2.brushLib.list.size)
        assertTrue(m2.dialog == "notice" && m2.notice?.text?.contains("malo.abr") == true)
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

        // paneles fijos: los tres a un costado; el botón de un panel fijo lo pliega y abrirlo lo despliega
        for (p in listOf("brushes", "colors", "layers")) m.studio.pin(p, true)
        shot("03b-paneles-fijos")
        m.studio.toggle("colors")
        assertTrue("plegado", m.studio.pop == null && "colors" in m.studio.folded)
        shot("03c-panel-plegado")
        m.studio.pop = "colors"
        assertTrue("desplegado sin abrir otro", m.studio.pop == null && "colors" !in m.studio.folded)
        rule.waitForIdle()
        // arrastrar el título mueve el panel: junto a la barra lateral se pega a ella
        rule.onNodeWithTag("panel-colors").performTouchInput { swipe(Offset(width * .4f, 28.dp.toPx()), Offset(width * .4f - 1700f, 28.dp.toPx() + 80f), 500) }
        rule.waitForIdle()
        val moved = m.studio.places["colors"]
        assertTrue("movido junto a la barra: $moved", moved != null && !moved.right && kotlin.math.abs(moved.edge - 66f) < .5f)
        shot("03d-panel-movido")
        // la esquina de abajo lo agranda
        rule.onNodeWithTag("resize-colors1").performTouchInput { swipe(center, center + Offset(130f, 170f), 300) }
        rule.waitForIdle()
        val bigger = m.studio.places["colors"]!!
        assertTrue("más grande: $moved -> $bigger", bigger.w > moved!!.w + 40f && bigger.h > moved.h + 40f)
        shot("03e-panel-mas-grande")
        m.studio.resetPlaces()
        m.studio.pin("brushes", false); m.studio.pin("layers", false)
        shot("03f-color-fijo")
        m.studio.pin("colors", false)
        assertTrue(m.studio.pinned.isEmpty())
        rule.waitForIdle()
        // arrastrar el título de un panel abierto lo despega: queda fijo donde se suelta
        m.studio.pop = "layers"; rule.waitForIdle()
        rule.onNodeWithTag("pop-layers").performTouchInput { swipe(Offset(width / 2f, 26.dp.toPx()), Offset(width / 2f - 900f, 26.dp.toPx() + 240f), 500) }
        rule.waitForIdle()
        val torn = m.studio.places["layers"]
        assertTrue("despegado: $torn", "layers" in m.studio.pinned && m.studio.pop == null && torn != null &&
            kotlin.math.abs(torn.x(m.studio.areaW) - (1280f - 8f - 330f - 450f)) < 2f && kotlin.math.abs(torn.y - (54f + 120f)) < 2f)
        shot("03g-panel-despegado")
        // un arrastre corto no lo despega
        m.studio.pin("layers", false); m.studio.resetPlaces()
        m.studio.pop = "colors"; rule.waitForIdle()
        rule.onNodeWithTag("pop-colors").performTouchInput { swipe(Offset(width / 2f, 26.dp.toPx()), Offset(width / 2f - 40f, 26.dp.toPx()), 200) }
        rule.waitForIdle()
        assertTrue("sigue abierto, sin fijar", m.studio.pop == "colors" && m.studio.pinned.isEmpty())
        m.studio.pop = null
        // ancho, la biblioteca de pinceles fija se ve como abierta desde la barra (grupos al costado)
        m.studio.pin("brushes", true); m.studio.place("brushes", 300f, 120f, 540f, 520f)
        shot("03h-pinceles-ancho")
        m.studio.pin("brushes", false); m.studio.resetPlaces()
        rule.waitForIdle()
        m.studio.pop = "colors"
        for (t in listOf("Clásico", "Armonía", "Valores", "Paletas", "Disco")) { rule.onNodeWithText(t).performClick(); shot("04-color-$t") }
        m.studio.pop = "actions"
        for (t in listOf("Lienzo", "Compartir", "Preferencias", "Ayuda", "Añadir")) { rule.onNodeWithText(t).performClick(); shot("05-acciones-$t") }
        m.studio.pop = "brushes"
        rule.onNodeWithText("Ajustes").performClick()
        shot("06-ajustes-pincel")
        m.studio.pop = null; rule.waitForIdle()
        // «Mis pinceles» vacío, crear uno y su editor (cada pestaña)
        m.studio.pop = "brushes"; rule.waitForIdle()
        rule.onNodeWithText("Mis pinceles").performClick()
        shot("06b-mis-pinceles-vacio")
        rule.onNodeWithText("Crear pincel").performClick()
        rule.waitForIdle()
        shot("06c-editor-forma", 2)
        for (t in listOf("Trazo", "Afilado", "Grano", "Presión", "General")) { rule.onNodeWithText(t).performClick(); shot("06d-editor-${t.lowercase()}", 2) }
        val mine = m.editBrush!!
        m.setBrush(mine) { it.tip = "hoja"; it.scatter = .5f; it.count = 3; it.rotJitter = .5f }
        rule.onNodeWithText("Forma").performClick()
        shot("06e-editor-hoja", 2)
        m.dialog = null; rule.waitForIdle()
        m.studio.pop = "brushes"; rule.waitForIdle()
        shot("06f-mis-pinceles")
        m.studio.pop = null; rule.waitForIdle()
        m.dialog = "renameBrush"; shot("06g-renombrar", 2); m.dialog = null; rule.waitForIdle()
        m.dialog = "deleteBrush"; m.brushDelBack = false; shot("06h-eliminar", 2); m.dialog = null; rule.waitForIdle()
        m.selectTool("paint")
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
        m.tool = "liquify"; m.studio.liqReady = true; m.studio.setLiquify(LiquifyBrush(LiquifyMode.TWIRL, 240f, .6f)); shot("09c-licuar")
        m.studio.liqSizing = true; shot("09d-licuar-tamano"); m.studio.liqReady = false; m.studio.liqSizing = false; m.tool = "paint"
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

        // Vértices: cuatro puntos; el último queda elegido y la barra deja elegir punta o curva y los extremos
        m.selectTool("vertices")
        val vh = m.shapes.handler("vertices")
        var t = 0L
        for ((x, y) in listOf(380f to 320f, 560f to 240f, 740f to 430f, 920f to 300f)) { vh.down(x, y, .6f, t); vh.up(x, y, t + 20); t += 400 }
        shot("20b-vertices")
        m.shapes.setCurve(true)
        shot("20c-vertices-curva")
        m.shapes.setPointed(true)
        shot("20d-vertices-extremos")
        m.shapes.setPointed(false)
        // tocar un vértice lo elige: al lado aparecen punta o curva y quitar
        fun tapAt(x: Float, y: Float) { val h = m.shapes.editHandler(x, y)!!; h.down(x, y, .6f, t); h.up(x, y, t + 30); t += 600 }
        tapAt(560f, 240f)
        assertTrue("elegido", m.shapes.sel == 1)
        shot("20e-vertice-elegido")
        rule.onNodeWithTag("vtx-sharp", useUnmergedTree = true).performClick()
        assertTrue("en punta", m.shapes.geo?.curveAt(1) == false)
        rule.onNodeWithTag("vtx-smooth", useUnmergedTree = true).performClick()
        assertTrue("en curva", m.shapes.geo?.curveAt(1) == true)
        // un extremo: redondo o en punta
        tapAt(920f, 300f)
        shot("20f-extremo-elegido")
        rule.onNodeWithTag("vtx-point", useUnmergedTree = true).performClick()
        assertTrue("extremos en punta", m.shPointed)
        rule.onNodeWithTag("vtx-round", useUnmergedTree = true).performClick()
        // quitar el vértice elegido
        rule.onNodeWithTag("vtx-del", useUnmergedTree = true).performClick()
        assertTrue("quitado", m.shapes.geo?.p?.size == 3 && m.shapes.sel == -1)
        m.shapes.discard()
        m.selectTool("paint")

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
    fun pincelesPropios() {
        val m = model()
        m.createBrush()
        val id = m.editBrush!!
        assertTrue(io.github.arcangel221001wq.trazo.engine.Brushes.isBrush(id) && m.brushLib.isMine(id) && m.paintId == id)
        m.setBrush(id) { it.size = 77f; it.tip = "hoja"; it.scatter = .4f; it.count = 3; it.taperOut = .5f; it.follow = true }
        m.renameBrush(id, "Hojas")
        m.store.io.submit {}.get()
        // otra vez la app: el pincel sigue ahí, con su nombre y sus ajustes
        val m2 = model()
        val b = m2.brush[id]!!
        assertTrue("guardado: ${m2.brushLib.get(id)} $b", m2.brushLib.get(id)?.name == "Hojas" && b.size == 77f && b.tip == "hoja" &&
            b.scatter == .4f && b.count == 3 && b.taperOut == .5f && b.follow)
        // una imagen como punta: un círculo negro sobre blanco
        val src = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        Canvas(src).apply { drawColor(Color.WHITE); drawCircle(150f, 100f, 60f, android.graphics.Paint().apply { color = Color.BLACK; isAntiAlias = true }) }
        val (n, a) = TipImport.fromBitmap(src)!!
        assertTrue(n == io.github.arcangel221001wq.trazo.engine.Tips.IMPORT)
        assertTrue("centro con tinta", (a[n / 2 * n + n / 2].toInt() and 255) > 240)
        assertTrue("esquina vacía", (a[3 * n + 3].toInt() and 255) == 0)
        // la forma ocupa casi todo el cuadrado (se recorta a ella)
        assertTrue("recortada", (a[n / 2 * n + 20].toInt() and 255) > 200)
        m2.setTipImage(id, n, a)
        val key = m2.brush[id]!!.tip
        assertTrue(key.startsWith("img:") && m2.brushLib.hasTip(key) && m2.brushLib.tip(key)?.first == n)
        // compartir y volver a importar: el mismo pincel, con su punta
        val f = File(RuntimeEnvironment.getApplication().cacheDir, "prueba.trazopincel")
        m2.brushLib.export(m2.brushLib.get(id), "Hojas", io.github.arcangel221001wq.trazo.engine.BrushKind.PAINT, m2.brush[id]!!, f)
        val imp = f.inputStream().use { m2.brushLib.readBrushFile(it) }!!
        assertTrue(imp.name == "Hojas" && imp.s.scatter == .4f && imp.s.count == 3 && imp.tip != null && imp.tip!!.first == n)
        m2.importBrush(imp)
        val id2 = m2.paintId
        assertTrue(id2 != id && m2.brushLib.get(id2)?.name == "Hojas 2" && m2.brush[id2]!!.tip.startsWith("img:"))
        // un archivo que no es un pincel
        assertTrue(m2.brushLib.readBrushFile(java.io.ByteArrayInputStream("hola".toByteArray())) == null)
        // eliminar: deja de existir y se vuelve a un pincel de siempre
        m2.deleteBrush(id2); m2.deleteBrush(id)
        assertTrue(!io.github.arcangel221001wq.trazo.engine.Brushes.isBrush(id) && m2.paintId == "pluma" && m2.brushLib.list.isEmpty())
        m2.store.io.submit {}.get()
        assertTrue("sin puntas sueltas", m2.brushLib.imageKeys().isEmpty())
    }

    @Test
    fun repartoDeLosPanelesFijos() {
        fun sum(h: Map<String, Float>) = h.values.sum()
        // los tres abiertos en una pantalla baja: entran justo, y el color (por su disco) queda con más alto
        val h = dockHeights(listOf("brushes", "colors", "layers"), emptySet(), 640f, 5)
        assertTrue("entran: $h", sum(h) + 16f <= 640.5f)
        assertTrue("color más alto: $h", h["colors"]!! > h["brushes"]!!)
        // con lugar de sobra, cada uno el alto que le gusta
        assertEquals(480f, dockHeights(listOf("colors"), emptySet(), 900f, 5)["colors"]!!, .01f)
        // un plegado ocupa su título y deja el resto a los otros
        val h3 = dockHeights(listOf("brushes", "colors"), setOf("brushes"), 640f, 5)
        assertEquals(PANEL_HEAD, h3["brushes"]!!, .01f); assertEquals(480f, h3["colors"]!!, .01f)
        // dos abiertos: cada uno al menos su mínimo
        val h4 = dockHeights(listOf("colors", "layers"), emptySet(), 640f, 8)
        assertTrue("$h4", h4["colors"]!! >= 300f && h4["layers"]!! >= 200f && sum(h4) + 8f <= 640.5f)
    }

    @Test
    fun geometriaDeLosPaneles() {
        // con decimales con coma (español), lo guardado se sigue leyendo
        java.util.Locale.setDefault(java.util.Locale.forLanguageTag("es-MX"))
        // sin mover: en la columna de la derecha, uno debajo del otro (a la izquierda con la barra lateral a la derecha)
        val col = layoutPanels(listOf("brushes", "colors"), emptySet(), emptyMap(), 1280f, 800f, dockLeft = false, layers = 3)
        val b1 = col["brushes"]!!; val b2 = col["colors"]!!
        assertEquals(1280f - 8f - 350f, b1.x, .01f); assertEquals(PANEL_TOP, b1.y, .01f)
        assertEquals(b1.x, b2.x, .01f); assertEquals(b1.b + 8f, b2.y, .01f)
        assertEquals(8f, layoutPanels(listOf("brushes"), emptySet(), emptyMap(), 1280f, 800f, true, 3)["brushes"]!!.x, .01f)
        // movido: sigue del costado donde quedó al girar la tableta, y siempre entra en la pantalla
        val pl = PanelPlace.at(900f, 300f, 300f, 400f, 1280f)
        assertTrue(pl.right); assertEquals(80f, pl.edge, .01f)
        val rot = layoutPanels(listOf("colors"), emptySet(), mapOf("colors" to pl), 800f, 1280f, false, 3)["colors"]!!
        assertEquals(PanelBox(420f, 300f, 300f, 400f), rot)
        val small = layoutPanels(listOf("colors"), emptySet(), mapOf("colors" to PanelPlace(10f, false, 700f, 900f, 900f)), 600f, 500f, false, 3)["colors"]!!
        assertTrue("$small", small.x >= 0f && small.r <= 600f && small.y >= PANEL_TOP - 4f && small.b <= 496.01f)
        // plegado: solo el título
        assertEquals(PANEL_HEAD, layoutPanels(listOf("colors"), setOf("colors"), mapOf("colors" to pl), 1280f, 800f, false, 3)["colors"]!!.h, .01f)
        // guardar y leer
        val places = mapOf("colors" to pl, "layers" to PanelPlace(8f, false, 56f, 350f, 300f))
        assertEquals(places, PanelPlace.decodeAll(PanelPlace.encodeAll(places)))
        assertTrue(PanelPlace.decodeAll("basura;colors=1,2;x=a,b,c,d,e").isEmpty())
        // mover: se pega a la barra lateral y debajo de otro panel, y no sale de la pantalla
        val start = PanelBox(500f, 200f, 300f, 300f)
        assertEquals(PanelBox(SIDE_W + 8f, 200f, 300f, 300f), moveBox(start, -425f, 0f, emptyList(), 1280f, 800f, sideLeft = true))
        val other = PanelBox(900f, 56f, 350f, 300f)
        assertEquals(PanelBox(900f, 364f, 300f, 300f), moveBox(start, 405f, 160f, listOf(other), 1280f, 800f, true))
        assertEquals(PanelBox(980f, 496f, 300f, 300f), moveBox(start, 5000f, 5000f, emptyList(), 1280f, 800f, true))
        // abajo se pega donde termina la columna, sobre el zoom
        assertEquals(800f - 60f, moveBox(start, 0f, 236f, emptyList(), 1280f, 800f, true).b, .01f)
        // cambiar el tamaño desde cada esquina y desde abajo, con mínimos
        assertEquals(PanelBox(500f, 200f, 400f, 350f), resizeBox(start, 100f, 50f, 1, emptyList(), 1280f, 800f, true, 200f))
        assertEquals(PanelBox(400f, 200f, 400f, 300f), resizeBox(start, -100f, 0f, -1, emptyList(), 1280f, 800f, true, 200f))
        assertEquals(PanelBox(500f, 200f, PANEL_MIN_W, 200f), resizeBox(start, -1000f, -1000f, 1, emptyList(), 1280f, 800f, true, 200f))
        assertEquals(PanelBox(500f, 200f, 300f, 380f), resizeBox(start, 300f, 80f, 0, emptyList(), 1280f, 800f, true, 200f))
        // lo que tapan: la columna de la derecha cuenta, un panel en el medio no
        assertEquals(0f to 366f, panelReach(listOf(PanelBox(922f, 56f, 350f, 300f), PanelBox(500f, 300f, 200f, 200f)), 1280f, true))
        assertEquals(374f to 0f, panelReach(listOf(PanelBox(66f, 56f, 300f, 300f)), 1280f, true))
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
