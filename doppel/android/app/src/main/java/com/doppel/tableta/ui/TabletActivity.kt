package com.doppel.tableta.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import com.doppel.tableta.DoppelApp
import com.doppel.tableta.input.ActiveArea
import com.doppel.tableta.input.FingerView
import com.doppel.tableta.input.InputController
import com.doppel.tableta.input.PenConfig
import com.doppel.tableta.input.TouchConfig
import com.doppel.tableta.net.ConfigMsg
import com.doppel.tableta.net.Connection
import com.doppel.tableta.net.Discovery
import com.doppel.tableta.net.Monitor
import com.doppel.tableta.net.MouseMsg
import com.doppel.tableta.net.PenSample
import com.doppel.tableta.net.ScreenStartMsg
import com.doppel.tableta.net.SessionInfo
import com.doppel.tableta.net.TouchFrame
import com.doppel.tableta.net.Wire
import com.doppel.tableta.screen.ScreenMirror
import com.doppel.tableta.settings.Action
import com.doppel.tableta.settings.AreaMode
import com.doppel.tableta.settings.Corner
import com.doppel.tableta.settings.IconStyle
import com.doppel.tableta.settings.KeyChord
import com.doppel.tableta.settings.MenuItem
import com.doppel.tableta.settings.SlotRef
import com.doppel.tableta.settings.TouchMode
import com.doppel.tableta.settings.WheelConfig
import com.doppel.tableta.settings.WheelSize
import com.doppel.tableta.settings.WheelSlot
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Estado de la capa de Compose (menú, PIN, errores). */
class TabletUi {
    var menuOpen by mutableStateOf(false)
    var pin by mutableStateOf<PinRequest?>(null)
    var fatal by mutableStateOf<String?>(null)
    var serverName by mutableStateOf("")
    var transport by mutableStateOf("")
    var monitorLabel by mutableStateOf("")
    var eraser by mutableStateOf(false)
    var touchOn by mutableStateOf(true)
    var held by mutableStateOf(emptySet<String>())
    var items by mutableStateOf(emptyList<MenuItem>())
    /** Los atajos de deshacer y rehacer, para mostrarlos en las fichas del menú. */
    var undoChord by mutableStateOf("mod+z")
    var redoChord by mutableStateOf("mod+shift+z")
    var os by mutableIntStateOf(Wire.OS_OTHER)
    var connected by mutableStateOf(false)
    /** Se está mostrando la pantalla de la PC. */
    var mirror by mutableStateOf(false)
    /** La PC conectada puede mandar su pantalla. */
    var mirrorAvailable by mutableStateOf(false)

    // Rueda de 4 dedos
    var wheelOpen by mutableStateOf(false)
    /** Dónde se tocó con los 4 dedos (el centro de la rueda), o null para el centro de la pantalla. */
    var wheelAt by mutableStateOf<Offset?>(null)
    var wheel by mutableStateOf(WheelConfig(emptyList(), emptyList()))
    /** La ranura que se está cambiando. */
    var wheelEdit by mutableStateOf<SlotRef?>(null)
    var iconStyle by mutableStateOf(IconStyle.ROUNDED)
    var wheelSize by mutableStateOf(WheelSize.MEDIUM)
    var wheelAnimate by mutableStateOf(true)
    var presetName by mutableStateOf("")
    var presetItems by mutableStateOf(emptyList<MenuItem>())
}

data class PinRequest(val server: String, val attempts: Int, val error: String?, val serial: Int)

interface OverlayCallbacks {
    fun closeMenu()
    fun runItem(item: MenuItem)
    fun closeWheel()
    fun pickSlot(ref: SlotRef)
    fun editSlot(ref: SlotRef)
    fun saveSlot(ref: SlotRef, slot: WheelSlot)
    fun closeSlotEditor()
    fun openGridMenu()
    fun editWheel()
    fun setIconStyle(style: IconStyle)
    fun toggleEraser()
    fun toggleTouch()
    fun toggleMirror()
    fun nextMonitor()
    fun openSettings()
    fun editMenu()
    fun disconnect()
    fun submitPin(pin: String)
    fun retry()
    fun exit()
}

/**
 * La tableta de dibujo: pantalla completa, a la frecuencia máxima del panel,
 * con la entrada entregada sin agrupar y enviada en cuanto llega.
 */
class TabletActivity : ComponentActivity(), Connection.Listener, InputController.Listener, OverlayCallbacks {
    private val app get() = DoppelApp.instance
    private val settings get() = app.settings
    private val main = Handler(Looper.getMainLooper())
    private val ink = InkState()
    private val area = ActiveArea()
    private val penConfig = PenConfig()
    private val touchConfig = TouchConfig()
    internal val ui = TabletUi()

    private lateinit var host: String
    private var port = Wire.DEFAULT_PORT

    /** A dónde está conectada (127.0.0.1 = cable USB); para las pruebas. */
    internal val currentHost: String get() = host
    private lateinit var label: String
    private lateinit var root: FrameLayout
    private lateinit var surface: TabletSurface
    private lateinit var controller: InputController
    private lateinit var wifi: WifiKeeper
    private lateinit var usbCable: UsbCable
    /** Ya se vio el cable conectado (en algunas tabletas el aviso del USB no llega). */
    private var cableSeen = false
    /** La PC de la última sesión: si aparece por el cable, se cambia a él. */
    private var lastServerId: ByteArray? = null
    private var usbWatch: Thread? = null

    @Volatile private var conn: Connection? = null
    private var session: SessionInfo? = null
    private var refreshHz = 60f
    private var started = false
    private var retryDelayMs = 0L
    private var pcTouch = true
    private var monitorIndex = 0
    private var pinSerial = 0
    private val held = LinkedHashSet<String>()

    /** La pantalla de la PC (se dibuja debajo de la tinta). */
    private val mirror = ScreenMirror()
    private var mirrorOn = false
    private var lastScreenStart: String? = null
    private var mirrorStatusShown = false
    private var lastResyncMs = 0L

    private val interactive: Boolean get() = ui.menuOpen || ui.wheelOpen || ui.pin != null || ui.fatal != null

    /** El gesto en curso va a los menús (no a la PC): se decide al apoyar el primer dedo. */
    private var gestureToUi = false
    private val reconnectTask = Runnable { if (started && conn == null) connect() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        host = intent.getStringExtra(EXTRA_HOST) ?: run {
            finish()
            return
        }
        port = intent.getIntExtra(EXTRA_PORT, Wire.DEFAULT_PORT)
        label = intent.getStringExtra(EXTRA_NAME) ?: host
        requestedOrientation = settings.orientation.androidValue
        refreshHz = requestMaxRefreshRate()
        wifi = WifiKeeper(this)
        usbCable = UsbCable(this, ::onCable)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isSustainedPerformanceModeSupported) window.setSustainedPerformanceMode(true)

        root = FrameLayout(this)
        surface = TabletSurface(this, ink).apply { preferredFps = refreshHz }
        root.addView(surface, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val overlay = ComposeView(this).apply {
            setContent { DoppelTheme { TabletOverlay(ui, this@TabletActivity) } }
        }
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        enterImmersive(root)

        controller = InputController(surface, area, penConfig, touchConfig, this)
        mirror.callbacks = object : ScreenMirror.Callbacks {
            override fun ack(frame: Int) {
                conn?.ackScreen(frame) // desde el hilo de dibujo: el envío no bloquea
            }

            override fun redraw() = surface.requestRender()

            override fun status(code: Int, message: String) {
                main.post { onMirrorStatus(code, message) }
            }

            override fun resync() {
                main.post { resyncMirror() }
            }
        }
        applySettings()
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
            if (r - l != orr - ol || b - t != ob - ot) updateGeometry()
        }
        onBackPressedDispatcher.addCallback(this) {
            when {
                ui.wheelEdit != null -> closeSlotEditor()
                ui.wheelOpen -> closeWheel()
                ui.menuOpen -> closeMenu()
                ui.pin != null || ui.fatal != null -> finish()
                else -> openMenu() // atrás nunca desconecta por accidente: el menú tiene "Desconectar"
            }
        }
    }

    override fun onStart() {
        super.onStart()
        started = true
        if (!Connection.isLoopback(host)) wifi.acquire()
        usbCable.start()
        controller.requestUnbuffered()
        if (conn == null && ui.fatal == null) connect()
    }

    override fun onResume() {
        super.onResume()
        applySettings()
        updateGeometry()
    }

    override fun onStop() {
        super.onStop()
        app.license.observe()
        started = false
        main.removeCallbacks(reconnectTask)
        controller.suspend()
        releaseHeld()
        conn?.close()
        conn = null
        session = null
        ui.connected = false
        ui.pin = null
        resetMirror()
        wifi.release()
        usbCable.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        mirror.close()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enterImmersive(root)
            controller.requestUnbuffered()
        } else {
            controller.suspend()
        }
    }

    // ------------------------------------------------------------------
    // Entrada: todo pasa directo al controlador salvo que haya un diálogo.

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Un gesto termina donde empezó: si la rueda se cierra con un dedo
        // todavía apoyado, el resto de ese gesto no va a la PC (ni al revés).
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) gestureToUi = interactive
        if (gestureToUi) return super.dispatchTouchEvent(ev)
        return controller.onTouchEvent(ev)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (interactive) return super.dispatchGenericMotionEvent(ev)
        return controller.onGenericMotionEvent(ev) || super.dispatchGenericMotionEvent(ev)
    }

    private fun volumeShortcut(keyCode: Int) = !interactive && settings.volumeKeys &&
        (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!volumeShortcut(keyCode)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) runAction(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) Action.Redo else Action.Undo)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        volumeShortcut(keyCode) || super.onKeyUp(keyCode, event)

    // ------------------------------------------------------------------
    // Ajustes y geometría

    private fun applySettings() {
        settings.penConfig(penConfig)
        settings.touchConfig(touchConfig)
        penConfig.eraserMode = ui.eraser
        ui.touchOn = touchConfig.forward
        limitTouchToPc()
        controller.tiltEnabled = settings.tiltEnabled
        ink.showInk = settings.showInk
        ink.showCursor = settings.showCursor
        ink.showTouches = settings.showTouches
        ui.items = settings.menuItems
        ui.undoChord = settings.undoChord
        ui.redoChord = settings.redoChord
        ui.wheel = settings.wheel
        ui.iconStyle = settings.iconStyle
        ui.wheelSize = settings.wheelSize
        ui.wheelAnimate = settings.wheelAnimate
        settings.preset.let {
            ui.presetName = it.name
            ui.presetItems = it.items
        }
        window.attributes = window.attributes.apply { screenBrightness = if (settings.dimScreen) 0.05f else -1f }
        if (requestedOrientation != settings.orientation.androidValue) requestedOrientation = settings.orientation.androidValue
        if (::surface.isInitialized) surface.requestRender()
    }

    private fun targetAspect(): Float {
        val mons = session?.monitors ?: return 0f
        if (mons.isEmpty()) return 0f
        if (monitorIndex == Wire.ALL_MONITORS) {
            val l = mons.minOf { it.x }
            val t = mons.minOf { it.y }
            val r = mons.maxOf { it.x + it.w }
            val b = mons.maxOf { it.y + it.h }
            return (r - l).toFloat() / (b - t).coerceAtLeast(1)
        }
        val m = mons.getOrNull(monitorIndex) ?: mons.firstOrNull { it.primary } ?: mons[0]
        return m.w.toFloat() / m.h.coerceAtLeast(1)
    }

    private fun currentMonitorSize(): Pair<Int, Int>? {
        val mons = session?.monitors ?: return null
        if (mons.isEmpty()) return null
        if (monitorIndex == Wire.ALL_MONITORS) {
            return (mons.maxOf { it.x + it.w } - mons.minOf { it.x }) to (mons.maxOf { it.y + it.h } - mons.minOf { it.y })
        }
        val m = mons.getOrNull(monitorIndex) ?: return null
        return m.w to m.h
    }

    private fun updateGeometry() {
        val w = root.width
        val h = root.height
        if (w <= 0 || h <= 0) return
        // Con la pantalla de la PC, la zona tiene la forma del monitor: el lápiz
        // cae exactamente donde se ve.
        val mode = if (mirrorWanted()) AreaMode.KEEP_ASPECT else settings.areaMode
        area.update(w, h, mode, targetAspect())
        ink.area = RectF(area.left, area.top, area.left + area.width, area.top + area.height)
        controller.setGeometry(w, h, resources.displayMetrics.xdpi / 25.4f)
        val d = resources.displayMetrics.density
        val size = 64 * d
        val m = 4 * d
        val rect = when (settings.menuCorner) {
            Corner.NONE -> null
            Corner.TOP_LEFT -> RectF(m, m, m + size, m + size)
            Corner.TOP_RIGHT -> RectF(w - m - size, m, w - m, m + size)
            Corner.BOTTOM_LEFT -> RectF(m, h - m - size, m + size, h - m)
            Corner.BOTTOM_RIGHT -> RectF(w - m - size, h - m - size, w - m, h - m)
        }
        ink.menuButton = rect
        controller.touch.menuButton = rect?.let { floatArrayOf(it.left, it.top, it.right, it.bottom) }
        ink.areaLabel = monitorText()
        ui.monitorLabel = monitorText()
        updateMirror()
        surface.requestRender()
    }

    private fun monitorText(): String {
        val s = session ?: return ""
        if (monitorIndex == Wire.ALL_MONITORS) {
            val (w, h) = currentMonitorSize() ?: return "Todos los monitores"
            return "Todos los monitores · ${w}×$h"
        }
        val m = s.monitors.getOrNull(monitorIndex) ?: return ""
        val name = m.name.ifBlank { "Monitor ${monitorIndex + 1}" }
        return "$name · ${m.w}×${m.h}"
    }

    // ------------------------------------------------------------------
    // Conexión

    private fun connect() {
        main.removeCallbacks(reconnectTask)
        if (!app.license.canConnect()) {
            // Terminó la prueba gratis: la pantalla principal muestra la compra.
            app.license.paywall = true
            finish()
            return
        }
        ui.fatal = null
        val c = Connection(host, port, deviceInfo(refreshHz), app.tokens, this, connectionOptions(this, settings.useUdp))
        c.screenSink = mirror
        conn = c
        ink.setStatus("Conectando con $label…", Color.rgb(200, 200, 220), sticky = true)
        surface.requestRender()
        c.start()
    }

    override fun onStatus(conn: Connection, status: Connection.Status) {
        main.post { if (conn === this.conn) handleStatus(conn, status) }
    }

    override fun onScreens(conn: Connection, selected: Int, monitors: List<Monitor>) {
        main.post {
            if (conn !== this.conn) return@post
            if (monitorIndex != Wire.ALL_MONITORS && monitorIndex !in monitors.indices) {
                monitorIndex = selected
                sendConfig()
            }
            updateGeometry()
            ink.setStatus("Cambiaron los monitores de la PC", Color.WHITE, sticky = false)
        }
    }

    override fun onNotice(conn: Connection, message: String) {
        main.post { ink.setStatus(message, Color.rgb(255, 213, 79), sticky = false) }
    }

    override fun onStats(conn: Connection, rttUs: Int, udp: Boolean) {
        main.post {
            if (conn !== this.conn) return@post
            val s = session ?: return@post
            val via = if (s.local) "Cable USB" else if (udp) "Wi-Fi" else "Wi-Fi (solo TCP)"
            ui.transport = "$via · ${"%.1f".format(rttUs / 1000f)} ms"
        }
    }

    private fun handleStatus(c: Connection, s: Connection.Status) {
        when (s) {
            is Connection.Status.Connecting -> Unit
            is Connection.Status.NeedPin -> {
                controller.suspend()
                ui.pin = PinRequest(s.serverName, s.attemptsLeft, s.error, ++pinSerial)
                ink.setStatus("Escribe el PIN que muestra la PC", Color.WHITE, sticky = true)
            }
            is Connection.Status.Connected -> {
                val info = s.session
                session = info
                app.license.onConnected() // la primera vez empieza la prueba gratis
                lastServerId = info.serverId
                resetMirror()
                retryDelayMs = 0
                ui.pin = null
                ui.fatal = null
                ui.connected = true
                ui.serverName = info.serverName
                ui.os = info.os
                ui.transport = if (info.local) "Cable USB" else "Wi-Fi"
                val saved = settings.monitorFor(info.serverKey)
                monitorIndex = if (saved == Wire.ALL_MONITORS || saved in info.monitors.indices) saved else info.selected
                sendConfig()
                updateGeometry()
                if (!info.local) settings.lastHost = host
                pcTouch = info.touch
                limitTouchToPc()
                ui.mirrorAvailable = info.screen
                var warn = if (!info.nativePressure) " · sin presión (modo mouse)" else ""
                if (!info.touch) warn += " · sin táctil en esta PC"
                if (settings.mirrorScreen && !info.screen) warn += " · sin imagen de la PC"
                ink.setStatus("✓ Conectado a ${info.serverName}$warn", Color.rgb(105, 240, 174), sticky = false)
                haptic()
            }
            is Connection.Status.Closed -> {
                if (conn === c) conn = null
                session = null
                resetMirror()
                ui.connected = false
                ui.pin = null
                held.clear()
                ui.held = emptySet()
                controller.suspend()
                if (s.userInitiated || !started) return
                if (s.retry) {
                    val usb = Connection.isLoopback(host)
                    // Por cable, probar 127.0.0.1 es casi gratis: se reintenta seguido
                    // para volver en cuanto la PC lo deje listo.
                    retryDelayMs = if (usb) USB_RETRY_MS else (if (retryDelayMs == 0L) 500L else retryDelayMs * 2).coerceAtMost(5000L)
                    val why = if (usb && cableSeen && !usbCable.state.connected) "Se desconectó el cable USB: vuelve a conectarlo." else s.reason
                    ink.setStatus("Reconectando… $why", Color.rgb(255, 183, 77), sticky = true)
                    main.postDelayed(reconnectTask, retryDelayMs)
                } else {
                    ink.setStatus("", Color.WHITE, sticky = false)
                    ui.fatal = s.reason
                }
                surface.requestRender()
            }
        }
    }

    private fun sendConfig() {
        conn?.sendConfig(ConfigMsg(monitorIndex))
    }

    // ------------------------------------------------------------------
    // Cable USB

    private fun onCable(st: UsbCable.State) {
        if (st.connected) cableSeen = true
        if (!st.connected || !started) return
        if (Connection.isLoopback(host)) {
            // Se volvió a conectar el cable: reintentar ya, sin esperar.
            if (conn == null && ui.fatal == null) {
                main.removeCallbacks(reconnectTask)
                main.post(reconnectTask)
            }
        } else if (settings.autoUsb) {
            watchUsb()
        }
    }

    /**
     * Se conectó el cable mientras se usa Wi-Fi: en cuanto la misma PC
     * responda por el cable (cuando termina de prepararlo), cambiar a él.
     */
    private fun watchUsb() {
        val want = lastServerId ?: return
        if (usbWatch?.isAlive == true) return
        usbWatch = thread(name = "doppel-cable", isDaemon = true) {
            val end = SystemClock.uptimeMillis() + USB_WATCH_MS
            while (SystemClock.uptimeMillis() < end) {
                val hello = Discovery.probe("127.0.0.1", Wire.DEFAULT_PORT)
                if (hello != null && hello.serverId.contentEquals(want)) {
                    main.post { switchToUsb(want) }
                    return@thread
                }
                Thread.sleep(600)
            }
        }
    }

    private fun switchToUsb(serverId: ByteArray) {
        if (!started || Connection.isLoopback(host) || ui.pin != null) return
        if (lastServerId?.contentEquals(serverId) != true) return
        controller.suspend() // suelta el lápiz y los dedos en la PC antes de cambiar
        val old = conn
        conn = null // lo que avise la conexión vieja ya no cuenta
        session = null
        ui.connected = false
        resetMirror()
        held.clear()
        ui.held = emptySet()
        old?.close()
        host = "127.0.0.1"
        port = Wire.DEFAULT_PORT
        wifi.release()
        main.removeCallbacks(reconnectTask)
        retryDelayMs = 0
        connect()
        ink.setStatus("Cambiando al cable USB (menos retraso)…", Color.rgb(200, 200, 220), sticky = true)
    }

    // ------------------------------------------------------------------
    // Acciones (gestos, menú, botones)

    private fun haptic() {
        if (!settings.haptics) return
        surface.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    private fun feedback(text: String) {
        ink.gesture(text)
        surface.requestRender()
        haptic()
    }

    private fun tap(chord: String) {
        conn?.sendKeys(Wire.KEYS_TAP, chord)
    }

    private fun runAction(a: Action, label: String? = null) {
        when (a) {
            Action.Undo -> {
                tap(settings.undoChord)
                feedback("↶  Deshacer")
            }
            Action.Redo -> {
                tap(settings.redoChord)
                feedback("↷  Rehacer")
            }
            Action.Menu -> if (ui.wheelOpen) closeWheel() else openWheel()
            Action.Grid -> if (ui.menuOpen) closeMenu() else openMenu()
            Action.None -> Unit
            is Action.Keys -> {
                tap(a.chord)
                feedback(label ?: KeyChord.pretty(a.chord, ui.os))
            }
            is Action.Hold -> toggleHold(a.chord, label)
            Action.EraserToggle -> toggleEraser()
            Action.TouchToggle -> toggleTouch()
            Action.NextMonitor -> nextMonitor()
            Action.MirrorToggle -> toggleMirror()
            Action.OpenSettings -> openSettings()
            Action.Disconnect -> disconnect()
        }
    }

    private fun toggleHold(chord: String, label: String?) {
        val name = label ?: KeyChord.pretty(chord, ui.os)
        if (held.remove(chord)) {
            conn?.sendKeys(Wire.KEYS_UP, chord)
            feedback("$name: soltado")
        } else {
            held += chord
            conn?.sendKeys(Wire.KEYS_DOWN, chord)
            feedback("$name: mantenido")
        }
        ui.held = held.toSet()
    }

    private fun releaseHeld() {
        if (held.isEmpty()) return
        conn?.sendKeys(Wire.KEYS_RELEASE_ALL, "")
        held.clear()
        ui.held = emptySet()
    }

    private fun openMenu() {
        controller.suspend()
        ui.items = settings.menuItems
        ui.menuOpen = true
    }

    override fun closeMenu() {
        ui.menuOpen = false
        enterImmersive(root)
    }

    override fun runItem(item: MenuItem) {
        closeMenu()
        runAction(item.action, item.label)
    }

    // ------------------------------------------------------------------
    // Rueda de 4 dedos

    private fun openWheel(x: Float? = null, y: Float? = null) {
        controller.suspend()
        ui.menuOpen = false
        ui.wheel = settings.wheel
        ui.wheelAt = if (x != null && y != null) Offset(x, y) else null
        ui.wheelOpen = true
        haptic()
    }

    override fun closeWheel() {
        ui.wheelEdit = null
        ui.wheelOpen = false
        enterImmersive(root)
    }

    override fun pickSlot(ref: SlotRef) {
        val slot = ui.wheel[ref] ?: return
        if (slot.isEmpty) {
            editSlot(ref)
            return
        }
        // Lo que lleva a otra pantalla cierra la rueda siempre.
        val leaves = slot.action == Action.Grid || slot.action == Action.OpenSettings || slot.action == Action.Disconnect
        if (leaves || settings.wheelCloseOnPick) closeWheel()
        runAction(slot.action, slot.name.ifBlank { null })
    }

    override fun editSlot(ref: SlotRef) {
        ui.wheelEdit = ref
    }

    override fun saveSlot(ref: SlotRef, slot: WheelSlot) {
        val w = ui.wheel.with(ref, slot)
        settings.wheel = w
        ui.wheel = w
        ui.wheelEdit = null
    }

    override fun closeSlotEditor() {
        ui.wheelEdit = null
        enterImmersive(root)
    }

    override fun openGridMenu() {
        closeWheel()
        openMenu()
    }

    override fun editWheel() {
        closeMenu()
        closeWheel()
        startActivity(Intent(this, WheelEditorActivity::class.java))
    }

    override fun setIconStyle(style: IconStyle) {
        settings.iconStyle = style
        ui.iconStyle = style
    }

    override fun toggleEraser() {
        ui.eraser = !ui.eraser
        penConfig.eraserMode = ui.eraser
        controller.pen.refresh()
        feedback(if (ui.eraser) "Lápiz borrador activado" else "Lápiz borrador desactivado")
    }

    /** Si la PC no acepta táctil (macOS), los dedos solo se mandan en modo touchpad (como mouse). */
    private fun limitTouchToPc() {
        if (!pcTouch && touchConfig.mode != TouchMode.TOUCHPAD) {
            touchConfig.forward = false
            ui.touchOn = false
        }
    }

    override fun toggleTouch() {
        val on = !touchConfig.forward
        if (on && !pcTouch && touchConfig.mode != TouchMode.TOUCHPAD) {
            feedback("Esta PC no acepta táctil: usa el modo touchpad (los gestos siguen)")
            return
        }
        touchConfig.forward = on
        settings.touchForward = on
        ui.touchOn = on
        if (!on) controller.touch.releaseAll(android.os.SystemClock.uptimeMillis() * 1_000_000L)
        feedback(if (on) "Tacto en la PC: sí" else "Tacto en la PC: no (los gestos siguen)")
    }

    // ------------------------------------------------------------------
    // Pantalla de la PC

    /** La PC manda su pantalla y el usuario la quiere ver. */
    private fun mirrorWanted(): Boolean = settings.mirrorScreen && session?.screen == true

    /**
     * Pide (o deja de pedir) la pantalla de la PC con el tamaño en que se va a
     * mostrar. Se vuelve a pedir si cambia la zona (giro, otro monitor) o la
     * calidad; [force] la pide aunque nada cambió (imagen completa de nuevo).
     */
    private fun updateMirror(force: Boolean = false) {
        val c = conn ?: return
        if (session == null || !started) return
        if (!mirrorWanted()) {
            if (mirrorOn) c.stopScreen()
            resetMirror()
            return
        }
        val q = settings.mirrorQuality
        val w = (area.width * q.scale).roundToInt().coerceIn(1, 65535)
        val h = (area.height * q.scale).roundToInt().coerceIn(1, 65535)
        val fps = refreshHz.roundToInt().coerceIn(1, 255)
        val key = "${w}x$h@$fps/${q.jpeg}"
        ink.mirror = mirror
        ink.inkFadeMs = MIRROR_INK_FADE_MS
        ui.mirror = true
        if (!force && mirrorOn && key == lastScreenStart) return
        c.startScreen(ScreenStartMsg(w, h, fps, q.jpeg))
        mirrorOn = true
        lastScreenStart = key
    }

    /** Olvida la transmisión (sin avisar a la PC: la sesión ya terminó o empieza). */
    private fun resetMirror() {
        mirrorOn = false
        lastScreenStart = null
        mirror.clear()
        ink.mirror = null
        ink.inkFadeMs = INK_FADE_MS
        ui.mirror = false
        if (mirrorStatusShown) {
            mirrorStatusShown = false
            ink.setStatus("", Color.WHITE, sticky = false)
        }
    }

    private fun onMirrorStatus(code: Int, message: String) {
        if (!mirrorOn) return
        if (code == Wire.SCREEN_OK) {
            if (mirrorStatusShown) {
                mirrorStatusShown = false
                ink.setStatus("", Color.WHITE, sticky = false)
            }
        } else {
            mirrorStatusShown = true
            // Pausa (pantalla bloqueada, aviso de Windows): queda hasta que vuelve.
            ink.setStatus("Pantalla de la PC: $message", Color.rgb(255, 213, 79), sticky = code == Wire.SCREEN_PAUSED)
        }
        surface.requestRender()
    }

    /** Algo llegó mal: pedir la imagen completa otra vez (como mucho una vez por segundo). */
    private fun resyncMirror() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!mirrorOn || now - lastResyncMs < 1000) return
        lastResyncMs = now
        updateMirror(force = true)
    }

    override fun toggleMirror() {
        val s = session
        if (s != null && !s.screen) {
            feedback("Esta PC no envía su pantalla (necesita Doppel 1.1 en Windows)")
            return
        }
        settings.mirrorScreen = !settings.mirrorScreen
        updateGeometry()
        feedback(if (settings.mirrorScreen) "Pantalla de la PC: sí" else "Pantalla de la PC: no")
    }

    override fun nextMonitor() {
        val s = session ?: return
        val n = s.monitors.size
        if (n == 0) return
        val options = (0 until n).toList() + if (n > 1) listOf(Wire.ALL_MONITORS) else emptyList()
        val i = options.indexOf(monitorIndex)
        monitorIndex = options[(i + 1) % options.size]
        settings.setMonitorFor(s.serverKey, monitorIndex)
        sendConfig()
        updateGeometry()
        feedback(monitorText().substringBefore(" ·"))
    }

    override fun openSettings() {
        closeMenu()
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun editMenu() {
        closeMenu()
        startActivity(Intent(this, MenuEditorActivity::class.java))
    }

    override fun disconnect() {
        finish()
    }

    override fun submitPin(pin: String) {
        conn?.submitPin(pin)
    }

    override fun retry() {
        ui.fatal = null
        retryDelayMs = 0
        if (conn == null) connect()
    }

    override fun exit() {
        finish()
    }

    // ------------------------------------------------------------------
    // Del controlador de entrada

    override fun sendPen(samples: List<PenSample>) {
        conn?.sendPen(samples)
    }

    override fun sendTouch(frame: TouchFrame) {
        conn?.sendTouch(frame)
    }

    override fun sendKeys(action: Int, chord: String) {
        conn?.sendKeys(action, chord)
    }

    override fun sendMouse(m: MouseMsg) {
        conn?.sendMouse(m)
    }

    override fun onTapGesture(fingers: Int, x: Float, y: Float) {
        when (val a = settings.gesture(fingers)) {
            Action.None -> Unit
            // La rueda se abre donde se tocó.
            Action.Menu -> if (ui.wheelOpen) closeWheel() else openWheel(x, y)
            else -> runAction(a)
        }
    }

    override fun onMenuButton() {
        // El botón ☰ de la esquina abre la rueda junto a él.
        val r = ink.menuButton
        if (r != null) openWheel(r.centerX(), r.centerY()) else openWheel()
    }

    override fun onPenLocal(x: Float, y: Float, inRange: Boolean, contact: Boolean, pressure: Float, eraser: Boolean) {
        ink.penX = x
        ink.penY = y
        ink.penInRange = inRange
        ink.penContact = contact
        ink.penEraser = eraser
        if (contact && !eraser) ink.addPoint(x, y, 1.2f + pressure * 5f) else ink.endStroke()
        surface.requestRender()
    }

    override fun onFingers(fingers: List<FingerView>) {
        ink.fingers = fingers
        surface.requestRender()
    }

    override fun mouseScale(): Float {
        val (mw, _) = currentMonitorSize() ?: (1920 to 1080)
        val w = root.width.coerceAtLeast(1)
        val base = mw.toFloat() / w
        return base * settings.touchpadSpeed
    }

    companion object {
        /** Estela de tinta normal y con la pantalla de la PC (la imagen real la alcanza enseguida). */
        const val INK_FADE_MS = 1200L
        const val MIRROR_INK_FADE_MS = 350L

        /** Reintento por cable (127.0.0.1 responde al instante, sin red de por medio). */
        const val USB_RETRY_MS = 400L
        /** Cuánto se espera a que la PC prepare el cable tras conectarlo. */
        const val USB_WATCH_MS = 15_000L
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_NAME = "name"

        fun intent(context: Context, host: String, port: Int, name: String) =
            Intent(context, TabletActivity::class.java)
                .putExtra(EXTRA_HOST, host)
                .putExtra(EXTRA_PORT, port)
                .putExtra(EXTRA_NAME, name)
    }
}
