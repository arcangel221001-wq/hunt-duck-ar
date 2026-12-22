package com.dopler.tableta

import com.dopler.tableta.input.ActiveArea
import com.dopler.tableta.input.PressureCurve
import com.dopler.tableta.input.Tilt
import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.AreaMode
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.MenuJson
import com.dopler.tableta.settings.Presets
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI

class SettingsLogicTest {
    @Test
    fun keyNamesMatchPc() {
        val f = listOf("../../protocolo/teclas.json", "../protocolo/teclas.json").map { File(it) }.first { it.exists() }
        val json = JSONObject(f.readText())
        val arr = json.getJSONArray("teclas")
        val go = (0 until arr.length()).map { arr.getString(it) }.toSet()
        val kt = KeyChord.acceptedNames()
        assertEquals("solo en Go: ${go - kt}, solo en Kotlin: ${kt - go}", go, kt)
        val mods = json.getJSONArray("principal")
        assertEquals((0 until mods.length()).map { mods.getString(it) }, KeyChord.modAliases)
    }

    @Test
    fun chordParsing() {
        assertEquals(listOf("Mod", "Shift", "Z"), KeyChord.parse("mod+shift+z").keys)
        assertEquals(listOf("Ctrl", "Shift", "Z"), KeyChord.parse("Shift+Ctrl+Z").keys)
        assertEquals(listOf("Ctrl", "="), KeyChord.parse("ctrl++").keys)
        assertEquals(listOf("="), KeyChord.parse("+").keys)
        assertEquals(listOf("Espacio"), KeyChord.parse(" espacio ").keys)
        assertEquals(listOf("Shift", "F5"), KeyChord.parse("Mayús+F5").keys)
        assertEquals(listOf("A"), KeyChord.parse("a+a").keys)
        assertNotNull(KeyChord.validate(""))
        assertNotNull(KeyChord.validate("ctrl+"))
        assertNotNull(KeyChord.validate("ctrl+patata"))
        assertNotNull(KeyChord.validate("a+b+c+d+e+f+g"))
        assertNull(KeyChord.validate("ctrl+alt+supr"))
        assertEquals("Ctrl+Shift+Z", KeyChord.pretty("mod+shift+z", Wire.OS_WINDOWS))
        assertEquals("Cmd+Shift+Z", KeyChord.pretty("mod+shift+z", Wire.OS_MAC))
        assertEquals("Option+Espacio", KeyChord.pretty("alt+espacio", Wire.OS_MAC))
    }

    @Test
    fun presetsAreValid() {
        for (p in Presets.all) {
            assertNull(p.id + " deshacer", KeyChord.validate(p.undo))
            assertNull(p.id + " rehacer", KeyChord.validate(p.redo))
            for (it in p.items) {
                when (val a = it.action) {
                    is Action.Keys -> assertNull("${p.id}: ${it.label}", KeyChord.validate(a.chord))
                    is Action.Hold -> assertNull("${p.id}: ${it.label}", KeyChord.validate(a.chord))
                    else -> Unit
                }
            }
            assertEquals(p.items, MenuJson.decode(MenuJson.encode(p.items)))
        }
    }

    @Test
    fun actionsRoundTrip() {
        val all = listOf(
            Action.Undo, Action.Redo, Action.Menu, Action.None, Action.Keys("mod+s"), Action.Hold("espacio"),
            Action.EraserToggle, Action.TouchToggle, Action.NextMonitor, Action.MirrorToggle, Action.OpenSettings, Action.Disconnect,
        )
        for (a in all) assertEquals(a, Action.decode(a.encode()))
        assertEquals(Action.None, Action.decode("basura"))
        assertEquals(Action.None, Action.decode("keys:"))
        assertNull(MenuJson.decode("no es json"))
        assertEquals(listOf(MenuItem("Ok", Action.Undo)), MenuJson.decode("""[{"label":"Ok","action":"undo"},{"label":"","action":"redo"},{"label":"X","action":"?"}]"""))
    }

    @Test
    fun tiltConventions() {
        val t45 = (PI / 4).toFloat()
        // Diestro: la punta apunta arriba-izquierda (orientación ≈ -45°) y el
        // extremo de arriba del lápiz se inclina hacia la derecha y hacia el usuario.
        assertTrue(Tilt.x(t45, (-PI / 4).toFloat()) > 0)
        assertTrue(Tilt.y(t45, (-PI / 4).toFloat()) > 0)
        // Punta hacia arriba: inclinado solo hacia el usuario.
        assertEquals(0, Tilt.x(t45, 0f))
        assertEquals(45, Tilt.y(t45, 0f))
        // Punta hacia la derecha: el lápiz se inclina hacia la izquierda.
        assertEquals(-45, Tilt.x(t45, (PI / 2).toFloat()))
        assertEquals(0, Tilt.y(t45, (PI / 2).toFloat()))
        assertEquals(0, Tilt.x(0f, 1f))
        assertEquals(0, Tilt.x(Float.NaN, 1f))
        assertEquals(90, Tilt.y((PI / 2).toFloat(), 0f))
    }

    @Test
    fun pressureCurves() {
        val lin = PressureCurve()
        assertEquals(0.5f, lin.apply(0.5f), 1e-4f)
        val soft = PressureCurve(gamma = PressureCurve.gammaFor(1f))
        val firm = PressureCurve(gamma = PressureCurve.gammaFor(-1f))
        assertTrue(soft.apply(0.3f) > 0.3f)
        assertTrue(firm.apply(0.3f) < 0.3f)
        assertEquals(1f, PressureCurve(max = 0.8f).apply(0.9f), 1e-4f)
        assertEquals(0f, PressureCurve(min = 0.1f).apply(0.05f), 1e-4f)
        assertEquals(0, lin.toWire(0.7f, contact = false))
    }

    @Test
    fun activeAreaKeepsAspect() {
        val a = ActiveArea()
        // Tableta 16:10 con monitor 16:9 (más ancho): se recorta arriba y abajo.
        a.update(2560, 1600, AreaMode.KEEP_ASPECT, 16f / 9f)
        assertEquals(2560f, a.width, 0.5f)
        assertEquals(1440f, a.height, 0.5f)
        assertEquals(80f, a.top, 0.5f)
        assertEquals(0, a.ny(a.top))
        assertEquals(Wire.FULL, a.ny(a.top + a.height - 1))
        // Monitor 4:3 (más angosto): se recorta a los lados.
        a.update(2560, 1600, AreaMode.KEEP_ASPECT, 4f / 3f)
        assertEquals(1600f * 4f / 3f, a.width, 0.5f)
        assertEquals((2560f - a.width) / 2f, a.left, 0.5f)
        assertEquals(0, a.nx(a.left))
        assertEquals(Wire.FULL, a.nx(a.left + a.width - 1))
        // Tableta en vertical.
        a.update(1600, 2560, AreaMode.KEEP_ASPECT, 16f / 9f)
        assertEquals(1600f / (16f / 9f), a.height, 0.5f)
        a.update(2560, 1600, AreaMode.FULL, 16f / 9f)
        assertEquals(0f, a.left, 0f)
        assertEquals(2560f, a.width, 0f)
    }
}
