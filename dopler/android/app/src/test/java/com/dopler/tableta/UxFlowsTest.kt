package com.dopler.tableta

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import com.dopler.tableta.settings.Settings
import com.dopler.tableta.ui.MenuEditorActivity
import com.dopler.tableta.ui.SettingsActivity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowDialog

/**
 * Lo que no se puede deshacer pregunta antes (restablecer, olvidar las PCs) y
 * lo que se quita del menú se puede recuperar. Se toca como TalkBack: por la
 * acción de cada control, buscándolo por su nombre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UxFlowsTest {
    private val serverId = ByteArray(16) { it.toByte() }
    private val token = ByteArray(32) { (it * 7).toByte() }

    @Before
    fun frames() {
        FreshCompose.install()
        ShadowChoreographer.setPaused(true)
    }

    @After
    fun done() = FreshCompose.uninstall()

    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            FreshCompose.idle(step)
            left -= step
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

    private fun roots(v: View): List<ViewRootForTest> = buildList {
        fun walk(x: View) {
            if (x is ViewRootForTest) add(x)
            if (x is ViewGroup) for (i in 0 until x.childCount) walk(x.getChildAt(i))
        }
        walk(v)
    }

    private fun dialog() = ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }

    /** Los controles del diálogo abierto, o si no hay, los de la pantalla. */
    private fun nodes(a: Activity): List<SemanticsNode> =
        roots(dialog()?.window?.decorView ?: a.window.decorView).flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }

    private fun nameOf(n: SemanticsNode): String = listOfNotNull(
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
        n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
    ).joinToString(" ").trim()

    private fun click(a: Activity, name: String) {
        val n = nodes(a).firstOrNull { SemanticsActions.OnClick in it.config && nameOf(it) == name }
        assertNotNull("no hay un control «$name»: ${nodes(a).map(::nameOf).filter { it.isNotEmpty() }}", n)
        n!!.config[SemanticsActions.OnClick].action!!.invoke()
        idle(400)
    }

    private fun shows(a: Activity, text: String) = nodes(a).any { nameOf(it).contains(text) }

    @Test
    fun resetAsksFirstAndKeepsThePairings() {
        val app = DoplerApp.instance
        val s = app.settings
        val prefs = app.getSharedPreferences("dopler", Context.MODE_PRIVATE)
        val id = prefs.getString(Settings.DEVICE_ID, null)
        assertNotNull(id)
        val defaultMenu = s.menuItems
        app.tokens.put(serverId, token)
        s.showTouches = true
        s.menuItems = defaultMenu.drop(3)

        open(SettingsActivity::class.java) { a ->
            click(a, "Restablecer todos los ajustes")
            assertTrue("pregunta antes", shows(a, "¿Restablecer todos los ajustes?"))
            click(a, "Cancelar")
            assertNull("se cerró la pregunta", dialog())
            assertTrue("Cancelar no cambia nada", s.showTouches)
            assertEquals(defaultMenu.size - 3, s.menuItems.size)

            click(a, "Restablecer todos los ajustes")
            click(a, "Restablecer")
            assertNull(dialog())
            assertFalse("los ajustes vuelven a los de fábrica", s.showTouches)
            assertEquals(defaultMenu, s.menuItems)
            // La tableta sigue siendo la misma para las PCs: no hay que emparejar otra vez.
            assertEquals(id, prefs.getString(Settings.DEVICE_ID, null))
            assertArrayEquals(token, app.tokens.get(serverId))
        }
    }

    @Test
    fun forgettingThePcsAsksFirst() {
        val app = DoplerApp.instance
        app.tokens.put(serverId, token)
        open(SettingsActivity::class.java) { a ->
            click(a, "Olvidar las PCs emparejadas")
            assertTrue(shows(a, "¿Olvidar las PCs emparejadas?"))
            click(a, "Cancelar")
            assertArrayEquals("Cancelar no olvida nada", token, app.tokens.get(serverId))

            click(a, "Olvidar las PCs emparejadas")
            click(a, "Olvidar")
            assertNull(app.tokens.get(serverId))
            assertTrue("avisa que se hizo", shows(a, "cada PC pedirá su PIN"))
        }
    }

    @Test
    fun aRemovedButtonComesBackWithUndo() {
        val s = DoplerApp.instance.settings
        val before = s.menuItems
        val lasso = before.indexOfFirst { it.label == "Lazo" }
        assertTrue(lasso > 0)
        open(MenuEditorActivity::class.java) { a ->
            click(a, "Quitar «Lazo»")
            idle(600)
            assertTrue("se guarda en seguida", s.menuItems.none { it.label == "Lazo" })
            assertTrue("avisa y ofrece deshacer", shows(a, "Se quitó «Lazo»"))
            click(a, "Deshacer")
            idle(600)
            assertEquals("vuelve a su lugar", before, s.menuItems)
            assertFalse(shows(a, "Se quitó «Lazo»"))
        }
    }
}
