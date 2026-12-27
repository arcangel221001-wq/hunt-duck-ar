package com.dopler.tableta

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.IconStyle
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.MenuJson
import com.dopler.tableta.settings.Presets
import com.dopler.tableta.settings.Ring
import com.dopler.tableta.settings.Settings
import com.dopler.tableta.settings.SlotIcon
import com.dopler.tableta.settings.SlotRef
import com.dopler.tableta.settings.WheelConfig
import com.dopler.tableta.settings.WheelJson
import com.dopler.tableta.settings.WheelSize
import com.dopler.tableta.settings.WheelSlot
import com.dopler.tableta.settings.Wheels
import com.dopler.tableta.ui.WheelGeometry
import com.dopler.tableta.ui.WheelEmoji
import com.dopler.tableta.ui.firstGrapheme
import com.dopler.tableta.ui.icons.IconCat
import com.dopler.tableta.ui.icons.WheelIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.sin

/** La rueda de 4 dedos: cómo se guarda, qué trae cada programa, sus iconos y qué hay bajo el dedo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WheelTest {
    private fun settings(): Settings {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val p = ctx.getSharedPreferences("rueda-prueba", Context.MODE_PRIVATE)
        p.edit().clear().commit()
        return Settings(p)
    }

    private val sample = WheelConfig(
        inner = listOf(
            WheelSlot(Action.Keys("b"), SlotIcon.icon("brush"), "Pincel"),
            WheelSlot(Action.Hold("espacio"), SlotIcon(SlotIcon.Type.EMOJI, "✋"), "Mano"),
            WheelSlot(Action.EraserToggle, SlotIcon.icon("eraser"), "Borrador"),
        ),
        outer = listOf(
            WheelSlot(Action.Keys("mod+shift+alt+n"), SlotIcon(SlotIcon.Type.TEXT, "Capa"), "Nueva capa"),
            WheelSlot.EMPTY,
            WheelSlot(Action.Undo, SlotIcon.icon("undo"), "Deshacer"),
            WheelSlot(Action.Grid, SlotIcon.icon("grid_menu"), "Menú"),
            WheelSlot(Action.MirrorToggle, SlotIcon.icon("pc_screen"), ""),
            WheelSlot.EMPTY,
            WheelSlot(Action.Disconnect, SlotIcon.icon("disconnect"), "Salir"),
            WheelSlot(Action.Keys("f5"), SlotIcon(SlotIcon.Type.TEXT, "F5"), "Actualizar"),
        ),
    )

    @Test
    fun jsonRoundTrip() {
        val back = WheelJson.decode(WheelJson.encode(sample))
        assertEquals(sample, back)
    }

    @Test
    fun jsonIsTolerant() {
        assertNull(WheelJson.decode(null))
        assertNull(WheelJson.decode(""))
        assertNull(WheelJson.decode("{esto no es json"))
        // Faltan anillos: quedan con el mínimo de ranuras, vacías.
        val empty = WheelJson.decode("{}")!!
        assertEquals(WheelConfig.MIN_INNER, empty.inner.size)
        assertEquals(WheelConfig.MIN_OUTER, empty.outer.size)
        assertTrue((empty.inner + empty.outer).all { it.isEmpty })
        // Icono desconocido o ausente: el de su acción. «Abrir la rueda» dentro de la rueda: vacía.
        val w = WheelJson.decode(
            """{"inner":[{"a":"undo"},{"a":"keys:b","i":"patata","c":-1,"n":"Pincel"},{"a":"menu","i":"icon:brush"},null,{"a":"keys:ctrl+patata"}],
                "outer":[${(1..20).joinToString(",") { """{"a":"redo","i":"text:ABCDEFG"}""" }}]}""",
        )!!
        assertEquals(SlotIcon.icon("undo"), w.inner[0].icon)
        assertEquals(SlotIcon.icon("keyboard"), w.inner[1].icon)
        assertEquals("Pincel", w.inner[1].name)
        assertTrue(w.inner[2].isEmpty)
        assertTrue(w.inner[3].isEmpty)
        // Más ranuras de las que caben: se cortan. Texto de más de 4 letras: se corta.
        assertEquals(WheelConfig.MAX_OUTER, w.outer.size)
        assertEquals("ABCD", w.outer[0].icon.value)
    }

    @Test
    fun slotIconCodes() {
        assertEquals("icon:brush", SlotIcon.icon("brush").encode())
        assertEquals(SlotIcon(SlotIcon.Type.EMOJI, "⭐"), SlotIcon.decode("emoji:⭐"))
        assertEquals(SlotIcon(SlotIcon.Type.TEXT, "1:1"), SlotIcon.decode("text:1:1"))
        assertNull(SlotIcon.decode("icon:"))
        assertNull(SlotIcon.decode("brush"))
        assertNull(SlotIcon.decode("otro:brush"))
    }

    @Test
    fun resizeAndReplace() {
        val r = SlotRef(Ring.OUTER, 1)
        val slot = WheelSlot(Action.Keys("e"), SlotIcon.icon("eraser"), "Borrador")
        val w = sample.with(r, slot)
        assertEquals(slot, w[r])
        assertEquals(sample.outer[0], w.outer[0])
        assertEquals(w, w.with(SlotRef(Ring.OUTER, 99), slot)) // fuera de rango: nada cambia
        val small = w.resized(1, 4)
        assertEquals(1, small.inner.size)
        assertEquals(4, small.outer.size)
        assertEquals(slot, small[r])
        val big = small.resized(99, 99)
        assertEquals(WheelConfig.MAX_INNER, big.inner.size)
        assertEquals(WheelConfig.MAX_OUTER, big.outer.size)
        assertTrue(big.outer.drop(4).all { it.isEmpty })
    }

    @Test
    fun everyProgramHasItsWheel() {
        for (p in Presets.all) {
            val w = Wheels.forPreset(p)
            assertEquals(p.id, Wheels.INNER, w.inner.size)
            assertEquals(p.id, Wheels.OUTER, w.outer.size)
            // Lo que el perfil pide para la rueda existe entre sus herramientas.
            assertEquals(p.id + " interior", p.wheelInner.size, w.inner.count { !it.isEmpty })
            assertEquals(p.id + " exterior", p.wheelOuter.size, w.outer.count { !it.isEmpty })
            for (s in w.inner + w.outer) {
                if (s.isEmpty) continue
                assertTrue(p.id + ": " + s.name, s.name.isNotBlank())
                assertTrue(p.id + ": " + s.name, p.items.any { it.action == s.action && it.label == s.name })
            }
        }
        val ps = Wheels.forPreset(Presets.PHOTOSHOP)
        assertEquals(Action.Keys("b"), ps.inner[0].action)
        assertEquals(SlotIcon.icon("brush"), ps.inner[0].icon)
    }

    @Test
    fun everyPresetIconExistsInEveryStyle() {
        val ids = (Presets.all.flatMap { it.items } + Wheels.doplerActions.map { MenuItem(it.first, it.second, Wheels.defaultIcon(it.second).encode()) })
            .mapNotNull { SlotIcon.decode(it.icon ?: Wheels.defaultIcon(it.action).encode()) }
            .filter { it.type == SlotIcon.Type.ICON }
            .map { it.value }
            .toSet() + setOf("keyboard", "more", "undo", "redo")
        for (id in ids) {
            assertNotNull("icono «$id» en la biblioteca", WheelIcons.info(id))
            for (st in IconStyle.entries) assertNotNull("icono «$id» ($st)", WheelIcons.vector(id, st))
        }
        // Todos los de Presets llevan icono.
        for (p in Presets.all) for (it in p.items) assertNotNull(p.id + ": " + it.label, SlotIcon.decode(it.icon))
    }

    @Test
    fun iconLibrary() {
        val all = WheelIcons.all
        assertTrue("hay ${all.size} iconos", all.size >= 150)
        assertEquals("ids repetidos", all.size, all.map { it.id }.toSet().size)
        for (c in IconCat.entries) assertTrue("categoría vacía: $c", all.any { it.cat == c })
        for (i in all) for (st in IconStyle.entries) assertNotNull(i.id + " " + st, WheelIcons.vector(i.id, st))
        // Los propios (borrador, lazo, con «+» o «−») se dibujan en 24×24 como los de Material.
        for (id in listOf("eraser", "lasso", "brush_bigger", "brush_smaller", "layer_add")) {
            for (st in IconStyle.entries) {
                val v = WheelIcons.vector(id, st)!!
                assertEquals(24f, v.viewportWidth)
                assertEquals(24f, v.viewportHeight)
                assertTrue(id, v.root.size > 0)
            }
        }
        assertNull(WheelIcons.vector("no-existe", IconStyle.ROUNDED))
        // Búsqueda sin acentos ni mayúsculas, por nombre o palabra.
        assertTrue(WheelIcons.search("pincel").any { it.id == "brush" })
        assertTrue(WheelIcons.search("LAPIZ").any { it.id == "pencil" })
        assertTrue(WheelIcons.search("goma").any { it.id == "eraser" })
        assertTrue(WheelIcons.search("nueva capa").any { it.id == "layer_add" })
        assertTrue(WheelIcons.search("", IconCat.LAYERS).all { it.cat == IconCat.LAYERS })
        assertTrue(WheelIcons.search("zzzz").isEmpty())
    }

    @Test
    fun noColorPalettes() {
        // La rueda no tiene paletas de colores: ni iconos de paleta ni muestras de color entre los emoji.
        for (id in listOf("palette", "color_lens")) assertNull("icono de paleta: $id", WheelIcons.info(id))
        assertTrue(WheelIcons.search("paleta").isEmpty())
        for (e in "🎨 🌈 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🟥 🟧 🟨 🟩 🟦 🟪 🟫 ⬛ ⬜ 🧡 💛 💚 💙 💜 🖤 🤍 🤎".split(' ')) {
            assertFalse("emoji de color: $e", e in WheelEmoji)
        }
        // Una rueda guardada con colores (Dopler 1.3.0) se lee igual, sin ellos: todo en blanco.
        val old = WheelJson.decode("""{"v":1,"inner":[{"a":"keys:b","i":"icon:brush","c":-1092784,"n":"Pincel"}],"outer":[]}""")!!
        assertEquals(WheelSlot(Action.Keys("b"), SlotIcon.icon("brush"), "Pincel"), old.inner[0])
        assertFalse("\"c\"" in WheelJson.encode(old))
        // Una ranura con el icono «Paleta» o «Colores» de 1.3.0 toma el icono de su acción (no un «?»).
        for (id in listOf("palette", "color_lens")) {
            assertNull(SlotIcon.decode("icon:$id"))
            val w = WheelJson.decode("""{"v":1,"inner":[{"a":"keys:x","i":"icon:$id","n":"Colores"}],"outer":[]}""")!!
            assertEquals(WheelSlot(Action.Keys("x"), Wheels.defaultIcon(Action.Keys("x")), "Colores"), w.inner[0])
            assertTrue(WheelIcons.info(w.inner[0].icon.value) != null)
        }
    }

    @Test
    fun emoji() {
        assertTrue(WheelEmoji.size >= 80)
        assertEquals(WheelEmoji.size, WheelEmoji.toSet().size)
        for (e in WheelEmoji) assertEquals(e, firstGrapheme(e))
        assertEquals("👍🏽", firstGrapheme(" 👍🏽 y más"))
        assertEquals("👩‍🎨", firstGrapheme("👩‍🎨👩‍🎨"))
        assertEquals("a", firstGrapheme("abc"))
        assertEquals("", firstGrapheme("  "))
    }

    @Test
    fun settingsKeepTheWheel() {
        val s = settings()
        // Sin nada guardado: la del perfil elegido.
        assertEquals(Wheels.forPreset(s.preset), s.wheel)
        s.wheel = sample
        assertEquals(sample, s.wheel)
        s.wheelSize = WheelSize.LARGE
        s.iconStyle = IconStyle.TWO_TONE
        s.wheelAnimate = false
        s.wheelCloseOnPick = false
        assertEquals(WheelSize.LARGE, s.wheelSize)
        assertEquals(IconStyle.TWO_TONE, s.iconStyle)
        assertFalse(s.wheelAnimate)
        assertFalse(s.wheelCloseOnPick)
        // Cambiar de programa también cambia la rueda.
        s.applyPreset(Presets.KRITA)
        assertEquals(Wheels.forPreset(Presets.KRITA), s.wheel)
        // Los iconos del menú de botones se guardan.
        val items = listOf(MenuItem("Pincel", Action.Keys("b"), "icon:brush"), MenuItem("Esc", Action.Keys("esc")))
        assertEquals(items, MenuJson.decode(MenuJson.encode(items)))
        // Los gestos aceptan las dos formas de menú.
        assertEquals(Action.Menu, s.gesture(4))
        s.setGesture(3, Action.Grid)
        assertEquals(Action.Grid, s.gesture(3))
        assertEquals(Action.Grid, Action.decode("grid"))
        assertEquals("grid", Action.Grid.encode())
    }

    @Test
    fun geometryFindsTheSlotUnderTheFinger() {
        val g = WheelGeometry(3, 8, 1f, 2f)
        fun at(deg: Float, r: Float): WheelGeometry.Hit {
            val a = Math.toRadians((deg - 90f).toDouble())
            return g.hit((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
        }
        fun slot(ring: Ring, i: Int) = WheelGeometry.Hit.Slot(SlotRef(ring, i))
        val inner = g.mid(Ring.INNER)
        val outer = g.mid(Ring.OUTER)
        assertEquals(WheelGeometry.Hit.Center, g.hit(0f, 0f))
        assertEquals(WheelGeometry.Hit.Center, g.hit(g.innerFrom - 1f, 0f))
        // Interior (3): arriba, abajo a la derecha, abajo a la izquierda.
        assertEquals(slot(Ring.INNER, 0), at(0f, inner))
        assertEquals(slot(Ring.INNER, 0), at(59f, inner))
        assertEquals(slot(Ring.INNER, 1), at(61f, inner))
        assertEquals(slot(Ring.INNER, 1), at(120f, inner))
        assertEquals(slot(Ring.INNER, 2), at(240f, inner))
        assertEquals(slot(Ring.INNER, 0), at(301f, inner))
        // Exterior (8): cada 45°, la 0 centrada arriba.
        assertEquals(slot(Ring.OUTER, 0), at(-22f, outer))
        assertEquals(slot(Ring.OUTER, 0), at(22f, outer))
        assertEquals(slot(Ring.OUTER, 1), at(23f, outer))
        assertEquals(slot(Ring.OUTER, 2), at(90f, outer))
        assertEquals(slot(Ring.OUTER, 4), at(180f, outer))
        assertEquals(slot(Ring.OUTER, 7), at(315f, outer))
        // Un poco por fuera todavía cuenta; lejos, ya no.
        assertEquals(slot(Ring.OUTER, 2), at(90f, g.outerTo + 20f * 2f))
        assertEquals(WheelGeometry.Hit.Outside, at(90f, g.outerTo + 40f * 2f))
        // La línea blanca separa los anillos.
        assertEquals(slot(Ring.INNER, 0), at(0f, g.divider - 1f))
        assertEquals(slot(Ring.OUTER, 0), at(0f, g.divider + 1f))
        // Los dos anillos se tocan: no hay huecos.
        assertEquals(g.bandTo(Ring.INNER), g.bandFrom(Ring.OUTER))
        assertEquals(g.rCenter, g.bandFrom(Ring.INNER))
        // El centro de cada ranura cae en ella.
        for (ring in Ring.entries) for (i in 0 until g.count(ring)) {
            val (x, y) = g.slotCenter(SlotRef(ring, i))
            assertEquals(slot(ring, i), g.hit(x, y))
        }
        // Un solo botón en el anillo interior: todo el anillo.
        val one = WheelGeometry(1, 4, 1f, 1f)
        assertEquals(slot(Ring.INNER, 0), one.hit(0f, one.mid(Ring.INNER)))
        assertEquals(slot(Ring.INNER, 0), one.hit(0f, -one.mid(Ring.INNER)))
        // Más grande: todo escala.
        val big = WheelGeometry(3, 8, WheelSize.LARGE.scale, 2f)
        assertTrue(big.outerTo > g.outerTo)
    }
}
