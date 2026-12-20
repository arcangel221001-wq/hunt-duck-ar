package com.dopler.tableta.ui

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Process
import android.view.Display
import android.view.InputDevice
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dopler.tableta.DoplerApp
import com.dopler.tableta.net.Connection
import com.dopler.tableta.net.DeviceInfo
import com.dopler.tableta.net.SocketBinder
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket

@Suppress("DEPRECATION")
fun Activity.currentDisplay(): Display {
    if (Build.VERSION.SDK_INT >= 30) {
        // Algunas versiones lanzan una excepción si la ventana todavía no tiene pantalla asignada.
        val d = try {
            display
        } catch (e: UnsupportedOperationException) {
            null
        }
        if (d != null) return d
    }
    return windowManager.defaultDisplay
}

/**
 * Pide el modo de pantalla con la frecuencia más alta (misma resolución).
 * Devuelve esa frecuencia: 120 Hz en una Galaxy Tab S, por ejemplo.
 */
fun Activity.requestMaxRefreshRate(): Float {
    val d = currentDisplay()
    val cur = d.mode
    val best = d.supportedModes
        .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: cur
    window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    return best.refreshRate
}

/** Pantalla completa: sin barras del sistema (vuelven con un deslizamiento). */
fun Activity.enterImmersive(root: View) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    val c = WindowCompat.getInsetsController(window, root)
    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    c.hide(WindowInsetsCompat.Type.systemBars())
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    if (Build.VERSION.SDK_INT >= 28) {
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
}

fun Context.hasStylus(): Boolean = InputDevice.getDeviceIds().any { id ->
    InputDevice.getDevice(id)?.supportsSource(InputDevice.SOURCE_STYLUS) == true
}

/** Datos de la tableta para HELLO. */
fun Activity.deviceInfo(refreshHz: Float): DeviceInfo {
    val app = DoplerApp.instance
    val dm = resources.displayMetrics
    val (w, h) = if (Build.VERSION.SDK_INT >= 30) {
        val b = windowManager.currentWindowMetrics.bounds
        b.width() to b.height()
    } else {
        @Suppress("DEPRECATION")
        val real = android.util.DisplayMetrics().also { currentDisplay().getRealMetrics(it) }
        real.widthPixels to real.heightPixels
    }
    return DeviceInfo(
        deviceId = app.deviceId,
        name = app.deviceName(),
        widthPx = w,
        heightPx = h,
        widthMm = w / dm.xdpi * 25.4f,
        heightMm = h / dm.ydpi * 25.4f,
        refreshHz = refreshHz,
        stylus = hasStylus(),
    )
}

/** Mantiene el Wi-Fi despierto y en modo de baja latencia mientras se dibuja. */
class WifiKeeper(context: Context) {
    private val lock: WifiManager.WifiLock? = runCatching {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wm.createWifiLock(mode, "dopler:dibujo").apply { setReferenceCounted(false) }
    }.getOrNull()

    fun acquire() {
        runCatching { lock?.acquire() }
    }

    fun release() {
        runCatching { if (lock?.isHeld == true) lock.release() }
    }
}

/**
 * Ata los sockets a la red que contiene la IP de la PC. Sin esto, si el Wi-Fi
 * no tiene internet (p. ej. la zona Wi-Fi de la PC), Android podría mandar el
 * tráfico por datos móviles.
 */
class NetworkBinder(context: Context) : SocketBinder {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun networkFor(target: InetAddress): Network? {
        if (target.isLoopbackAddress) return null
        @Suppress("DEPRECATION")
        for (n in cm.allNetworks) {
            val lp = cm.getLinkProperties(n) ?: continue
            for (la in lp.linkAddresses) {
                val a = la.address
                if (a is Inet4Address && target is Inet4Address && sameSubnet(a, target, la.prefixLength)) return n
            }
        }
        return null
    }

    private fun sameSubnet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
        val x = a.address
        val y = b.address
        var bits = prefix
        for (i in x.indices) {
            if (bits <= 0) return true
            val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
            if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    override fun bind(socket: Socket, target: InetAddress) {
        networkFor(target)?.bindSocket(socket)
    }

    override fun bind(socket: DatagramSocket, target: InetAddress) {
        networkFor(target)?.bindSocket(socket)
    }
}

/** Prioridad alta para los hilos de red (entrada sin demoras). */
val netThreadSetup: (String) -> Unit = { role ->
    runCatching {
        Process.setThreadPriority(if (role == "envio") Process.THREAD_PRIORITY_URGENT_DISPLAY else Process.THREAD_PRIORITY_DISPLAY)
    }
}

fun connectionOptions(context: Context, useUdp: Boolean) = Connection.Options(
    useUdp = useUdp,
    binder = NetworkBinder(context),
    threadSetup = netThreadSetup,
)
