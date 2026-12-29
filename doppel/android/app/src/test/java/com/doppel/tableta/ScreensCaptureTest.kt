package com.doppel.tableta

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.drawToBitmap
import com.doppel.tableta.license.License
import com.doppel.tableta.net.FoundPc
import com.doppel.tableta.net.Wire
import com.doppel.tableta.settings.IconStyle
import com.doppel.tableta.settings.MenuItem
import com.doppel.tableta.settings.Ring
import com.doppel.tableta.settings.SlotRef
import com.doppel.tableta.settings.WheelSlot
import com.doppel.tableta.ui.DoppelTheme
import com.doppel.tableta.ui.InkState
import com.doppel.tableta.ui.MainActivity
import com.doppel.tableta.ui.MenuEditorActivity
import com.doppel.tableta.ui.OverlayCallbacks
import com.doppel.tableta.ui.PenTestActivity
import com.doppel.tableta.ui.PinRequest
import com.doppel.tableta.ui.SettingsActivity
import com.doppel.tableta.ui.SurfacePainter
import com.doppel.tableta.ui.SurfaceTextSizes
import com.doppel.tableta.ui.TabletOverlay
import com.doppel.tableta.ui.TabletUi
import com.doppel.tableta.ui.UsbCable
import com.doppel.tableta.ui.WheelEditorActivity
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog
import java.io.File

/**
 * Capturas de todas las pantallas (tableta horizontal y vertical, teléfono y
 * letra grande) para revisar la interfaz, en build/capturas-app. De paso
 * revisa cada pantalla como lo haría TalkBack: cada control debe tener nombre
 * y medir al menos 48 dp (lo cómodo para un dedo); si no, la prueba falla y
 * build/capturas-app/<tamaño>/revision.txt dice cuál.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensCaptureTest {
    private val root = File(System.getenv("DOPPEL_CAPTURAS_APP") ?: "build/capturas-app")
    private val issues = ArrayList<String>()

    @Before
    fun frames() {
        FreshCompose.install()
        ShadowChoreographer.setPaused(true)
    }

    @After
    fun done() {
        FreshCompose.uninstall()
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            FreshCompose.idle(step)
            left -= step
        }
    }

    private fun dir(name: String) = File(root, name).apply { mkdirs() }

    private fun write(b: Bitmap, f: File) = f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    /** La ventana de la actividad y, si hay un diálogo abierto, el diálogo encima (con el fondo oscurecido). */
    private fun shot(d: File, name: String, a: Activity) {
        val base = a.window.decorView.drawToBitmap()
        val dialog = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }
        val out = if (dialog == null) {
            base
        } else {
            val dv = dialog.window!!.decorView
            val db = dv.drawToBitmap()
            Canvas(base).apply {
                drawColor(0x99000000.toInt())
                drawBitmap(db, (base.width - db.width) / 2f, (base.height - db.height) / 2f, null)
            }
            audit("${d.name}/$name (diálogo)", dv)
            base
        }
        write(out, File(d, "$name.png"))
        audit("${d.name}/$name", a.window.decorView)
    }

    /** Una pantalla larga en trozos del alto de [slice] px (sin los trozos vacíos del final). */
    private fun tall(d: File, name: String, a: Activity, slice: Int) {
        val b = a.window.decorView.drawToBitmap()
        val bg = b.getPixel(2, b.height - 2)
        var y = 0
        var part = 1
        while (y < b.height) {
            val h = minOf(slice, b.height - y)
            val piece = Bitmap.createBitmap(b, 0, y, b.width, h)
            if (!uniform(piece, bg)) write(piece, File(d, "$name-${part++}.png"))
            y += h
        }
        audit("${d.name}/$name", a.window.decorView)
    }

    private fun uniform(b: Bitmap, c: Int): Boolean {
        for (y in 0 until b.height step 8) for (x in 0 until b.width step 8) if (b.getPixel(x, y) != c) return false
        return true
    }

    private fun composeRoots(v: View): List<ViewRootForTest> = buildList {
        fun walk(x: View) {
            if (x is ViewRootForTest) add(x)
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
    }

    private fun nameOf(n: SemanticsNode): String {
        val c = n.config
        return listOfNotNull(
            c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
            c.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
        ).joinToString(" ").trim()
    }

    /** Controles sin nombre para TalkBack o más chicos que 48 dp. */
    private fun audit(where: String, v: View) {
        val density = v.resources.displayMetrics.density
        for (r in composeRoots(v)) {
            for (n in r.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)) {
                if (SemanticsActions.OnClick !in n.config) continue
                val b = n.boundsInRoot
                if (b.width <= 0f || b.height <= 0f) continue // fuera de la vista
                val name = nameOf(n)
                // Lo que se puede tocar: Material agranda a 48 dp los botones de 40 dp.
                val w = n.layoutInfo.width / density
                val h = n.layoutInfo.height / density
                if (w < 47.5f || h < 47.5f) issues += "$where: control de ${w.toInt()}×${h.toInt()} dp «$name»"
                if (name.isEmpty()) issues += "$where: control sin nombre en (${(b.left / density).toInt()}, ${(b.top / density).toInt()}) dp"
            }
        }
    }

    private fun <T : Activity> open(cls: Class<T>, block: (T) -> Unit) {
        val ctl = Robolectric.buildActivity(cls).setup()
        try {
            idle(600)
            block(ctl.get())
        } finally {
            ShadowDialog.getLatestDialog()?.dismiss()
            ctl.pause().stop().destroy()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> state(obj: Any, field: String): MutableState<T> =
        obj.javaClass.getDeclaredField("$field\$delegate").apply { isAccessible = true }.get(obj) as MutableState<T>

    /**
     * Toca el primer control cuyo nombre empieza con ese texto (o es justo ese,
     * con [exact]), por su acción, como TalkBack.
     */
    private fun click(a: Activity, text: String, exact: Boolean = false) {
        val n = composeRoots(a.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
            .first { SemanticsActions.OnClick in it.config && nameOf(it).let { name -> if (exact) name == text else name.startsWith(text) } }
        n.config[SemanticsActions.OnClick].action!!.invoke()
        idle(400)
    }

    private fun pcs() = listOf(
        FoundPc("u", "id-1", "PC-ESTUDIO", "127.0.0.1", Wire.DEFAULT_PORT, Wire.OS_WINDOWS, "1.2.0", usb = true, seenAtMs = 0),
        FoundPc("w", "id-2", "LAPTOP-SALA", "192.168.1.34", Wire.DEFAULT_PORT, Wire.OS_WINDOWS, "1.2.0", usb = false, seenAtMs = 0),
    )

    private fun screens(d: File) {
        open(MainActivity::class.java) { a ->
            shot(d, "01-inicio-buscando", a)
            FreshCompose.idle(MainActivity.TIPS_AFTER_MS + 2500)
            idle(200)
            shot(d, "02-inicio-sin-pc", a)
            state<UsbCable.State>(a, "cable").value = UsbCable.State(connected = true)
            state<List<FoundPc>>(a, "found").value = pcs()
            idle(300)
            shot(d, "03-inicio-pcs-encontradas", a)
        }
        open(SettingsActivity::class.java) { a ->
            shot(d, "04-ajustes", a)
            click(a, "Restablecer todos los ajustes")
            shot(d, "04b-ajustes-restablecer", a)
        }
        open(MenuEditorActivity::class.java) { a ->
            shot(d, "05-menu-de-botones", a)
            click(a, "Quitar «Lazo»")
            idle(600)
            shot(d, "05b-menu-quitar-y-deshacer", a)
            // El «Deshacer» del aviso de abajo (no el botón «Deshacer» de la lista).
            click(a, "Deshacer", exact = true)
            idle(600)
            click(a, "Pincel")
            shot(d, "06-editar-boton", a)
        }
        open(WheelEditorActivity::class.java) { a -> shot(d, "07-rueda", a) }
        open(PenTestActivity::class.java) { a -> shot(d, "08-prueba-del-lapiz", a) }
        session(d)
        license(d)
    }

    /** La prueba gratis en marcha, terminada y la compra (con un Google Play de mentiras). */
    private fun license(d: File) {
        val hour = 60L * 60 * 1000
        val prefs = DoppelApp.instance.getSharedPreferences(License.PREFS, android.content.Context.MODE_PRIVATE)
        var now = System.currentTimeMillis() - 26 * hour
        val license = License(prefs) { now }.also { it.useStore(FakeStore()) }
        DoppelApp.instance.license = license
        license.onConnected()
        now += 26 * hour
        license.observe()
        open(MainActivity::class.java) { a -> shot(d, "09-inicio-prueba-gratis", a) }
        now += 3 * 24 * hour
        open(MainActivity::class.java) { a ->
            shot(d, "09b-inicio-prueba-terminada", a)
            click(a, "Conectar por USB")
            shot(d, "09c-compra", a)
        }
        open(SettingsActivity::class.java) { a -> shot(d, "09d-ajustes-compra", a) }
    }

    /** La capa de la sesión (menú, PIN, error, rueda, editor) sobre un dibujo de la PC. */
    private fun session(d: File) {
        val ctl = Robolectric.buildActivity(WheelEditorActivity::class.java).setup()
        try {
            val a: ComponentActivity = ctl.get()
            val s = DoppelApp.instance.settings
            val ui = TabletUi().apply {
                connected = true
                serverName = "PC-ESTUDIO"
                transport = "Cable USB · 2.1 ms"
                monitorLabel = "Monitor 1 · 1920×1080"
                items = s.menuItems
                mirrorAvailable = true
                mirror = true
                wheel = s.wheel
                presetName = s.preset.name
                presetItems = s.preset.items
                os = Wire.OS_WINDOWS
                // Encendidos, para ver cómo se marcan: el borrador y la tecla Espacio mantenida.
                eraser = true
                held = setOf("espacio")
            }
            a.setContent { DoppelTheme { Box(Modifier.fillMaxSize()) { FakeDrawing(); TabletOverlay(ui, NoCallbacks) } } }
            idle(300)
            ui.menuOpen = true
            idle(300)
            shot(d, "09-sesion-menu-de-botones", a)
            ui.menuOpen = false
            ui.pin = PinRequest("PC-ESTUDIO", 3, null, 1)
            idle(300)
            shot(d, "10-sesion-pin", a)
            ui.pin = PinRequest("PC-ESTUDIO", 2, "PIN incorrecto.", 2)
            idle(300)
            shot(d, "11-sesion-pin-incorrecto", a)
            ui.pin = null
            ui.fatal = "La PC tiene otra versión de Doppel (protocolo v2, esta app usa v1). Actualiza la app o el programa de la PC."
            idle(300)
            shot(d, "12-sesion-error", a)
            ui.fatal = null
            ui.wheelOpen = true
            idle(500)
            shot(d, "13-sesion-rueda", a)
            ui.wheelOpen = false
            ui.wheelEdit = SlotRef(Ring.INNER, 0)
            idle(400)
            shot(d, "14-sesion-editar-ranura", a)
            drawingSurface(d, a)
        } finally {
            ctl.pause().stop().destroy()
        }
    }

    /**
     * La superficie de dibujo (no es de Compose): el botón del menú, un gesto y
     * un aviso largo, sobre un lienzo blanco de la PC y sobre el fondo de la app.
     */
    private fun drawingSurface(d: File, a: Activity) {
        val dm = a.resources.displayMetrics
        val w = a.window.decorView.width
        val h = a.window.decorView.height
        val m = 64 * dm.density
        val ink = InkState().apply {
            area = RectF(0f, 0f, w.toFloat(), h.toFloat())
            menuButton = RectF(0f, 0f, m, m)
            setStatus(
                "Reconectando… La PC no responde por Wi-Fi: revisa que las dos estén en la misma red o conecta el cable USB, que tiene menos retraso.",
                android.graphics.Color.rgb(255, 183, 77),
                sticky = true,
            )
            gesture("Deshacer")
        }
        val painter = SurfacePainter(ink, dm.density, SurfaceTextSizes.of(dm))
        val sketch = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 4 * dm.density
            color = android.graphics.Color.rgb(60, 60, 70)
        }
        for ((name, paper) in listOf("15-superficie-lienzo-blanco" to android.graphics.Color.WHITE, "16-superficie-fondo-oscuro" to null)) {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            painter.background(c, null)
            if (paper != null) {
                // Así se ve el lienzo de la PC debajo: blanco con un boceto.
                c.drawColor(paper)
                c.drawCircle(w * 0.3f, h * 0.55f, h * 0.18f, sketch)
                c.drawLine(w * 0.5f, h * 0.8f, w * 0.85f, h * 0.35f, sketch)
            }
            painter.overlay(c, android.os.SystemClock.uptimeMillis())
            write(b, File(d, "$name.png"))
        }
    }

    private fun report(d: File) {
        File(d, "revision.txt").writeText(issues.distinct().joinToString("\n", postfix = "\n"))
        println("== ${d.name}: ${issues.distinct().size} avisos\n" + issues.distinct().joinToString("\n"))
        assertTrue(d.listFiles()!!.any { it.name.endsWith(".png") })
        // Ningún control sin nombre para TalkBack ni más chico que un dedo.
        assertTrue("avisos de accesibilidad en ${d.name}:\n" + issues.distinct().joinToString("\n"), issues.isEmpty())
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletaHorizontal() = dir("tableta-horizontal").let { screens(it); report(it) }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun tabletaVertical() = dir("tableta-vertical").let { screens(it); report(it) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun telefono() = dir("telefono").let { screens(it); report(it) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun letraGrande() {
        RuntimeEnvironment.setFontScale(1.3f)
        dir("letra-grande").let { screens(it); report(it) }
    }

    /** Las pantallas largas completas, para leerlas de arriba abajo. */
    @Test
    @Config(qualifiers = "w1280dp-h6000dp-port-mdpi")
    fun paginasCompletas() {
        val d = dir("paginas-completas")
        open(MainActivity::class.java) { a ->
            FreshCompose.idle(MainActivity.TIPS_AFTER_MS + 2500)
            idle(200)
            tall(d, "inicio", a, 1500)
        }
        open(SettingsActivity::class.java) { a -> tall(d, "ajustes", a, 1500) }
        open(MenuEditorActivity::class.java) { a -> tall(d, "menu-de-botones", a, 1500) }
        report(d)
    }

    private object NoCallbacks : OverlayCallbacks {
        override fun closeMenu() = Unit
        override fun runItem(item: MenuItem) = Unit
        override fun closeWheel() = Unit
        override fun pickSlot(ref: SlotRef) = Unit
        override fun editSlot(ref: SlotRef) = Unit
        override fun saveSlot(ref: SlotRef, slot: WheelSlot) = Unit
        override fun closeSlotEditor() = Unit
        override fun openGridMenu() = Unit
        override fun editWheel() = Unit
        override fun setIconStyle(style: IconStyle) = Unit
        override fun toggleEraser() = Unit
        override fun toggleTouch() = Unit
        override fun toggleMirror() = Unit
        override fun nextMonitor() = Unit
        override fun openSettings() = Unit
        override fun editMenu() = Unit
        override fun disconnect() = Unit
        override fun submitPin(pin: String) = Unit
        override fun retry() = Unit
        override fun exit() = Unit
    }
}

/** Un lienzo claro con unos trazos, como la pantalla de un programa de dibujo. */
@Composable
internal fun FakeDrawing() {
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().background(Color(0xFFF3EEE4))) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.08f, h * 0.7f)
            cubicTo(w * 0.25f, h * 0.2f, w * 0.45f, h * 0.95f, w * 0.62f, h * 0.35f)
            cubicTo(w * 0.7f, h * 0.1f, w * 0.85f, h * 0.5f, w * 0.95f, h * 0.25f)
        }
        drawPath(p, Color(0xFF3A3F58), style = Stroke(w * 0.006f, cap = StrokeCap.Round))
        drawCircle(Color(0xFFE57373), h * 0.12f, Offset(w * 0.78f, h * 0.72f))
        drawCircle(Color(0xFF81C784), h * 0.07f, Offset(w * 0.2f, h * 0.25f))
    }
}
