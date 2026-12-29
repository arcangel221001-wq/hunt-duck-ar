package com.doppel.tableta.settings

import android.content.SharedPreferences
import com.doppel.tableta.input.PenConfig
import com.doppel.tableta.input.PressureCurve
import com.doppel.tableta.input.TouchConfig

/** Ajustes guardados en la tableta. */
class Settings(private val p: SharedPreferences) {

    private inline fun <reified T : Enum<T>> enumPref(key: String, def: T): T =
        p.getString(key, null)?.let { s -> enumValues<T>().firstOrNull { it.name == s } } ?: def

    private fun put(block: SharedPreferences.Editor.() -> Unit) = p.edit().apply(block).apply()

    // --- Programa y atajos -------------------------------------------------

    var presetId: String
        get() = p.getString("preset", Presets.PHOTOSHOP.id)!!
        set(v) = put { putString("preset", v) }

    val preset: Preset get() = Presets.byId(presetId)

    var undoChord: String
        get() = p.getString("undo", null) ?: preset.undo
        set(v) = put { putString("undo", v) }

    var redoChord: String
        get() = p.getString("redo", null) ?: preset.redo
        set(v) = put { putString("redo", v) }

    var menuItems: List<MenuItem>
        get() = MenuJson.decode(p.getString("menu", null)) ?: preset.items
        set(v) = put { putString("menu", MenuJson.encode(v)) }

    /** Cambia de programa: atajos, menú y rueda vuelven a los del perfil. */
    fun applyPreset(pr: Preset) = put {
        putString("preset", pr.id)
        putString("undo", pr.undo)
        putString("redo", pr.redo)
        putString("menu", MenuJson.encode(pr.items))
        putString("wheel", WheelJson.encode(Wheels.forPreset(pr)))
    }

    // --- Rueda de 4 dedos ---------------------------------------------------

    var wheel: WheelConfig
        get() = WheelJson.decode(p.getString("wheel", null)) ?: Wheels.forPreset(preset)
        set(v) = put { putString("wheel", WheelJson.encode(v)) }

    var wheelSize: WheelSize
        get() = enumPref("wheel_size", WheelSize.MEDIUM)
        set(v) = put { putString("wheel_size", v.name) }

    var iconStyle: IconStyle
        get() = enumPref("icon_style", IconStyle.ROUNDED)
        set(v) = put { putString("icon_style", v.name) }

    /** Animación al abrir y cerrar la rueda (sin ella aparece de golpe). */
    var wheelAnimate: Boolean
        get() = p.getBoolean("wheel_anim", true)
        set(v) = put { putBoolean("wheel_anim", v) }

    /** La rueda se cierra al elegir algo (si no, queda abierta para elegir más). */
    var wheelCloseOnPick: Boolean
        get() = p.getBoolean("wheel_close", true)
        set(v) = put { putBoolean("wheel_close", v) }

    // --- Gestos y tacto ---------------------------------------------------

    fun gesture(fingers: Int): Action = Action.decode(
        p.getString(
            "gesture$fingers",
            when (fingers) {
                2 -> "undo"
                3 -> "redo"
                4 -> "menu"
                else -> "none"
            },
        ),
    )

    fun setGesture(fingers: Int, a: Action) = put { putString("gesture$fingers", a.encode()) }

    var touchMode: TouchMode
        get() = enumPref("touch_mode", TouchMode.NAVIGATION)
        set(v) = put { putString("touch_mode", v.name) }

    var touchForward: Boolean
        get() = p.getBoolean("touch_forward", true)
        set(v) = put { putBoolean("touch_forward", v) }

    var penBlocksTouch: Boolean
        get() = p.getBoolean("pen_blocks", true)
        set(v) = put { putBoolean("pen_blocks", v) }

    var penCooldownMs: Int
        get() = p.getInt("pen_cooldown", 400)
        set(v) = put { putInt("pen_cooldown", v) }

    var maxFingerMm: Float
        get() = p.getFloat("max_finger_mm", 20f)
        set(v) = put { putFloat("max_finger_mm", v) }

    var edgeMarginMm: Float
        get() = p.getFloat("edge_mm", 0f)
        set(v) = put { putFloat("edge_mm", v) }

    var tapMaxMs: Int
        get() = p.getInt("tap_max", 300)
        set(v) = put { putInt("tap_max", v) }

    var touchpadSpeed: Float
        get() = p.getFloat("touchpad_speed", 1.5f)
        set(v) = put { putFloat("touchpad_speed", v) }

    // --- Lápiz -------------------------------------------------------------

    /** -1 firme .. 0 lineal .. 1 suave. */
    var pressureSensitivity: Float
        get() = p.getFloat("pressure_sens", 0f)
        set(v) = put { putFloat("pressure_sens", v) }

    var pressureMin: Float
        get() = p.getFloat("pressure_min", 0f)
        set(v) = put { putFloat("pressure_min", v) }

    var pressureMax: Float
        get() = p.getFloat("pressure_max", 1f)
        set(v) = put { putFloat("pressure_max", v) }

    var activation: Float
        get() = p.getFloat("activation", 0f)
        set(v) = put { putFloat("activation", v) }

    var sideButton: SideButton
        get() = enumPref("side_button", SideButton.BARREL)
        set(v) = put { putString("side_button", v.name) }

    var sideChord: String
        get() = p.getString("side_chord", "alt")!!
        set(v) = put { putString("side_chord", v) }

    var tiltEnabled: Boolean
        get() = p.getBoolean("tilt", true)
        set(v) = put { putBoolean("tilt", v) }

    // --- Pantalla ------------------------------------------------------------

    var areaMode: AreaMode
        get() = enumPref("area", AreaMode.FULL)
        set(v) = put { putString("area", v.name) }

    var orientation: Orientation
        get() = enumPref("orientation", Orientation.AUTO)
        set(v) = put { putString("orientation", v.name) }

    var menuCorner: Corner
        get() = enumPref("menu_corner", Corner.TOP_LEFT)
        set(v) = put { putString("menu_corner", v.name) }

    var showInk: Boolean
        get() = p.getBoolean("show_ink", true)
        set(v) = put { putBoolean("show_ink", v) }

    var showCursor: Boolean
        get() = p.getBoolean("show_cursor", true)
        set(v) = put { putBoolean("show_cursor", v) }

    var showTouches: Boolean
        get() = p.getBoolean("show_touches", false)
        set(v) = put { putBoolean("show_touches", v) }

    var dimScreen: Boolean
        get() = p.getBoolean("dim", false)
        set(v) = put { putBoolean("dim", v) }

    /** Botones de volumen: subir = rehacer, bajar = deshacer. */
    var volumeKeys: Boolean
        get() = p.getBoolean("volume_keys", false)
        set(v) = put { putBoolean("volume_keys", v) }

    var haptics: Boolean
        get() = p.getBoolean("haptics", true)
        set(v) = put { putBoolean("haptics", v) }

    // --- Pantalla de la PC -------------------------------------------------

    /** Ver en la tableta la pantalla de la PC (si la PC puede enviarla). */
    var mirrorScreen: Boolean
        get() = p.getBoolean("mirror", true)
        set(v) = put { putBoolean("mirror", v) }

    var mirrorQuality: MirrorQuality
        get() = enumPref("mirror_quality", MirrorQuality.BALANCED)
        set(v) = put { putString("mirror_quality", v.name) }

    // --- Red -----------------------------------------------------------------

    var useUdp: Boolean
        get() = p.getBoolean("udp", true)
        set(v) = put { putBoolean("udp", v) }

    /**
     * Con el cable USB conectado, conectarse sola por cable: al abrir la app,
     * al enchufarlo y aunque ya esté conectada por Wi-Fi (el cable tiene menos
     * retraso).
     */
    var autoUsb: Boolean
        get() = p.getBoolean("auto_usb", true)
        set(v) = put { putBoolean("auto_usb", v) }

    var lastHost: String
        get() = p.getString("last_host", "")!!
        set(v) = put { putString("last_host", v) }

    /** Monitor elegido para cada PC (índice, 255 = todos, -1 = el principal). */
    fun monitorFor(serverKey: String): Int = p.getInt("monitor_$serverKey", -1)
    fun setMonitorFor(serverKey: String, m: Int) = put { putInt("monitor_$serverKey", m) }

    // --- Configuración para la lógica de entrada ---------------------------

    fun penConfig(into: PenConfig = PenConfig()): PenConfig = into.apply {
        curve = PressureCurve(pressureMin, pressureMax.coerceAtLeast(pressureMin + 0.05f), PressureCurve.gammaFor(pressureSensitivity))
        activation = this@Settings.activation
        sideButton = this@Settings.sideButton
        sideChord = this@Settings.sideChord
    }

    fun touchConfig(into: TouchConfig = TouchConfig()): TouchConfig = into.apply {
        mode = touchMode
        forward = touchForward
        penBlocks = penBlocksTouch
        penCooldownMs = this@Settings.penCooldownMs.toLong()
        maxFingerMm = this@Settings.maxFingerMm
        edgeMarginMm = this@Settings.edgeMarginMm
        tapMaxMs = this@Settings.tapMaxMs.toLong()
        gestures = (2..4).any { gesture(it) != Action.None }
    }

    /**
     * Todo a como estaba al instalar, menos la identidad de la tableta: las PCs
     * la reconocen por ella, y sin ella cada PC volvería a pedir el PIN.
     */
    fun resetAll() {
        val id = p.getString(DEVICE_ID, null)
        // clear() se aplica antes que el resto de este mismo cambio.
        put {
            clear()
            if (id != null) putString(DEVICE_ID, id)
        }
    }

    companion object {
        /** La identidad de la tableta ante las PCs (la crea DoppelApp la primera vez). */
        const val DEVICE_ID = "device_id"
    }
}
