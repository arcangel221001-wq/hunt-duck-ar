package com.doppel.tableta

import android.graphics.Bitmap
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.view.drawToBitmap
import com.doppel.tableta.settings.Action
import com.doppel.tableta.settings.IconStyle
import com.doppel.tableta.settings.Presets
import com.doppel.tableta.settings.Ring
import com.doppel.tableta.settings.SlotIcon
import com.doppel.tableta.settings.SlotRef
import com.doppel.tableta.settings.WheelSize
import com.doppel.tableta.settings.WheelSlot
import com.doppel.tableta.settings.Wheels
import com.doppel.tableta.ui.DoppelTheme
import com.doppel.tableta.ui.RadialWheel
import com.doppel.tableta.ui.SlotEditor
import com.doppel.tableta.ui.WheelEditorActivity
import com.doppel.tableta.ui.WheelGeometry
import com.doppel.tableta.ui.WheelLook
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration

/**
 * Dibuja la rueda de verdad (con los gráficos nativos de Robolectric) y
 * comprueba algunos puntos: el anillo, el centro y la cápsula bajo el dedo.
 * Las imágenes quedan en build/capturas-rueda para verlas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WheelScreenshotTest {
    private val out = File(System.getenv("DOPPEL_CAPTURAS") ?: "build/capturas-rueda").apply { mkdirs() }

    @Before
    fun frames() {
        FreshCompose.install()
        ShadowChoreographer.setPaused(true)
    }

    @After
    fun done() = FreshCompose.uninstall()

    /**
     * Deja pasar [ms] en cuadros de 16 ms: con los cuadros en pausa, Robolectric
     * entrega un cuadro por cada salto del reloj, y la animación avanza de
     * cuadro en cuadro como en la pantalla.
     */
    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(16L, left)
            FreshCompose.idle(step)
            left -= step
        }
    }

    private fun save(v: View, name: String): Bitmap {
        val b = v.drawToBitmap()
        File(out, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    private fun near(c: Int, want: Long, tol: Int = 12): Boolean {
        val w = want.toInt()
        return listOf(16, 8, 0).all { sh -> kotlin.math.abs(((c shr sh) and 0xFF) - ((w shr sh) and 0xFF)) <= tol }
    }

    private fun finger(action: Int, x: Float, y: Float, down: Long, t: Long): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 0.1f })
        return MotionEvent.obtain(down, t, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    /** Un lienzo con unos trazos, para ver la rueda como se ve sobre un dibujo. */
    @Composable
    private fun FakeDrawing() {
        Canvas(Modifier.fillMaxSize().background(Color(0xFFF3EEE4))) {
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

    @Test
    fun wheelOverADrawing() {
        val wheel = Wheels.forPreset(Presets.PHOTOSHOP)
            .with(SlotRef(Ring.OUTER, 6), WheelSlot(Action.Keys("x"), SlotIcon(SlotIcon.Type.EMOJI, "⭐"), "Favorito"))
            .with(SlotRef(Ring.OUTER, 7), WheelSlot(Action.Keys("f5"), SlotIcon(SlotIcon.Type.TEXT, "F5"), "Pinceles"))
            .with(SlotRef(Ring.OUTER, 3), WheelSlot.EMPTY)
        val ctl = Robolectric.buildActivity(WheelEditorActivity::class.java).setup()
        try {
            val a = ctl.get()
            var open by mutableStateOf(false)
            a.setContent {
                DoppelTheme {
                    Box(Modifier.fillMaxSize()) {
                        FakeDrawing()
                        RadialWheel(
                            config = wheel,
                            look = WheelLook(IconStyle.ROUNDED, WheelSize.MEDIUM, animate = true),
                            open = open,
                            at = Offset(1500f, 820f),
                            isActive = { it == Action.Keys("x") },
                            onPick = {},
                            onEdit = {},
                            onCenter = {},
                            onDismiss = {},
                        )
                    }
                }
            }
            idle(100)
            open = true
            idle(150)
            val root = a.window.decorView
            save(root, "1-abriendo.png")
            idle(600)
            val full = save(root, "2-abierta.png")
            // Densidad 2 (xhdpi): el centro está donde se pidió (cabe entera).
            val g = WheelGeometry(wheel.inner.size, wheel.outer.size, 1f, 2f)
            val cx = 1500
            val cy = 820
            // El botón del centro es blanco (arriba de sus tres puntos).
            assertTrue("centro blanco: #" + Integer.toHexString(full.getPixel(cx, cy - 40)), near(full.getPixel(cx, cy - 40), 0xF4F4F6))
            // El gris de la rueda: en el anillo exterior (fuera del icono), en el interior
            // junto al centro y justo a los lados de la línea blanca (sin huecos al dibujo).
            fun at(deg: Double, r: Float): Int {
                val ang = Math.toRadians(deg - 90.0)
                return full.getPixel((cx + kotlin.math.cos(ang) * r).toInt(), (cy + kotlin.math.sin(ang) * r).toInt())
            }
            for ((what, px) in listOf(
                "anillo exterior" to at(90.0, g.outerTo - 6f * 2f),
                "junto al centro" to at(90.0, g.rCenter + 3f * 2f),
                "dentro de la línea" to at(150.0, g.divider - 3f * 2f),
                "fuera de la línea" to at(150.0, g.divider + 3f * 2f),
            )) {
                assertTrue("$what: #" + Integer.toHexString(px), near(px, 0x2E2E33))
            }
            assertTrue("línea blanca: #" + Integer.toHexString(at(150.0, g.divider)), near(at(150.0, g.divider), 0xFFFFFF, 40))
            // Lejos de la rueda se ve el dibujo (oscurecido apenas).
            assertTrue("fondo", (full.getPixel(40, 40) and 0xFF) > 170)

            // El dedo sobre la ranura 1 del exterior: cápsula clara y su nombre arriba.
            val (sx, sy) = g.slotCenter(SlotRef(Ring.OUTER, 1))
            val t = SystemClock.uptimeMillis()
            root.dispatchTouchEvent(finger(MotionEvent.ACTION_DOWN, cx + sx, cy + sy, t, t))
            idle(350)
            val pressed = save(root, "3-dedo-encima.png")
            val px = (cx + sx * 0.82f).toInt()
            val py = (cy + sy * 0.82f).toInt()
            assertTrue("cápsula bajo el dedo: #" + Integer.toHexString(pressed.getPixel(px, py)), near(pressed.getPixel(px, py), 0x5F5F69, 16))
            root.dispatchTouchEvent(finger(MotionEvent.ACTION_CANCEL, cx + sx, cy + sy, t, t + 360))
            idle(50)
        } finally {
            ctl.pause().stop().destroy()
        }
    }

    @Test
    fun slotEditorScreens() {
        val ctl = Robolectric.buildActivity(WheelEditorActivity::class.java).setup()
        try {
            val a = ctl.get()
            idle(800)
            save(a.window.decorView, "4-pantalla-rueda.png")
            val brush = Wheels.forPreset(Presets.PHOTOSHOP).inner[0]
            var slot by mutableStateOf(brush)
            var icon by mutableStateOf(false)
            a.setContent {
                DoppelTheme {
                    Box(Modifier.fillMaxSize().background(Color(0xFF12121A))) {
                        key(icon, slot) {
                            SlotEditor(
                                initial = slot,
                                where = "Anillo interior · ranura 1",
                                style = IconStyle.ROUNDED,
                                presetName = Presets.PHOTOSHOP.name,
                                presetItems = Presets.PHOTOSHOP.items,
                                menuItems = Presets.PHOTOSHOP.items,
                                os = com.doppel.tableta.net.Wire.OS_WINDOWS,
                                onStyle = {},
                                onSave = {},
                                onCancel = {},
                                startOnIcon = icon,
                            )
                        }
                    }
                }
            }
            idle(300)
            save(a.window.decorView, "5-editar-que-hace.png")
            icon = true
            idle(300)
            save(a.window.decorView, "6-editar-icono.png")
            // Una ranura con emoji abre en la pestaña «Emoji» (sin muestras de colores).
            slot = brush.copy(icon = SlotIcon(SlotIcon.Type.EMOJI, "⭐"))
            idle(300)
            save(a.window.decorView, "7-editar-emoji.png")
        } finally {
            ctl.pause().stop().destroy()
        }
    }
}
