package io.github.arcangel221001wq.trazo

import android.view.Display
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplayManager

/** El modo de aceleración por hardware le pide a la ventana el modo de la pantalla con más cuadros por segundo. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-xhdpi")
class HwAccelActivityTest {
    @After fun clean() { MainActivity.Holder.model = null }

    /** Un modo de la pantalla (la clase de Android no tiene un constructor público). */
    private fun mode(id: Int, w: Int, h: Int, hz: Float): Display.Mode =
        ShadowDisplayManager::class.java.getDeclaredMethod("displayModeOf", Int::class.java, Int::class.java, Int::class.java, Float::class.java)
            .apply { isAccessible = true }.invoke(null, id, w, h, hz) as Display.Mode

    @Test fun pideLaFrecuenciaMasAlta() {
        val ctrl = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = ctrl.get()
        @Suppress("DEPRECATION") val cur = a.windowManager.defaultDisplay.mode
        // la misma pantalla con 60, 90 y 120 Hz, y una resolución más chica a 144 Hz (no se elige: parpadearía)
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY,
            cur, mode(cur.modeId + 1, cur.physicalWidth, cur.physicalHeight, 90f), mode(cur.modeId + 2, cur.physicalWidth, cur.physicalHeight, 120f),
            mode(cur.modeId + 3, cur.physicalWidth / 2, cur.physicalHeight / 2, 144f))
        val m = MainActivity.Holder.model!!
        m.useHwAccel(true); a.applyHwAccel(true)
        assertEquals(cur.modeId + 2, a.window.attributes.preferredDisplayModeId)
        assertEquals(120f, m.maxHz, .01f)
        // apagado, decide el sistema
        m.useHwAccel(false); a.applyHwAccel(false)
        assertEquals(0, a.window.attributes.preferredDisplayModeId)
        // con el modo guardado, la actividad lo pone al abrirse
        m.useHwAccel(true)
        ctrl.pause().stop().destroy()
        val b = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertEquals(cur.modeId + 2, b.window.attributes.preferredDisplayModeId)
        m.useHwAccel(false)
    }
}
