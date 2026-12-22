package com.dopler.tableta.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * El cable USB visto desde la tableta: si está conectada a una computadora
 * con un cable de datos y si la «Depuración USB» (la que usa el cable de
 * Dopler) está activa. Avisa en el hilo principal cada vez que algo cambia.
 */
class UsbCable(context: Context, private val onChange: (State) -> Unit) {

    data class State(
        /** Conectada a una computadora con un cable de datos. */
        val connected: Boolean = false,
        /** La depuración USB está activa. */
        val debugging: Boolean = false,
        /** Las «Opciones de desarrollador» ya están visibles en Ajustes. */
        val developerOptions: Boolean = false,
        /** Carga por USB pero sin datos: casi siempre un cable que solo carga. */
        val chargeOnly: Boolean = false,
    )

    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var usbConnected = false
    private var started = false

    var state = State()
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == ACTION_USB_STATE) usbConnected = intent.getBooleanExtra(EXTRA_CONNECTED, false)
            refresh()
        }
    }

    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = refresh()
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_STATE)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        // El estado del USB es «pegajoso»: el registro devuelve el actual.
        val sticky = runCatching { ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }.getOrNull()
        if (sticky?.action == ACTION_USB_STATE) usbConnected = sticky.getBooleanExtra(EXTRA_CONNECTED, false)
        runCatching {
            ctx.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, observer)
            ctx.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED), false, observer)
        }
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { ctx.unregisterReceiver(receiver) }
        runCatching { ctx.contentResolver.unregisterContentObserver(observer) }
    }

    /** Vuelve a leer todo (p. ej. al volver de Ajustes). */
    fun refresh() {
        val cr = ctx.contentResolver
        val debugging = runCatching { Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1 }.getOrDefault(false)
        val devOptions = runCatching { Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1 }.getOrDefault(false)
        val battery = runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val pluggedUsb = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) == BatteryManager.BATTERY_PLUGGED_USB
        val s = State(
            connected = usbConnected,
            debugging = debugging,
            developerOptions = devOptions || debugging,
            chargeOnly = pluggedUsb && !usbConnected,
        )
        if (s != state) {
            state = s
            onChange(s)
        }
    }

    companion object {
        /** Lo emite el sistema al conectar o desconectar el USB (UsbManager.ACTION_USB_STATE). */
        const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        const val EXTRA_CONNECTED = "connected"

        /** Abre donde se activa la depuración USB (o, si no hay opciones de desarrollador, «Acerca de»). */
        fun openDebuggingSettings(context: Context, developerOptions: Boolean) {
            val tries = if (developerOptions) {
                listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS)
            } else {
                listOf(Settings.ACTION_DEVICE_INFO_SETTINGS, Settings.ACTION_SETTINGS)
            }
            for (a in tries) {
                if (runCatching { context.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
            }
        }
    }
}
