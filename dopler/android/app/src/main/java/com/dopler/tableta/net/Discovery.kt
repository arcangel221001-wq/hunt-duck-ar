package com.dopler.tableta.net

import java.io.BufferedInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

/** Una PC con Dopler abierto, encontrada por Wi-Fi o por el cable USB. */
class FoundPc(
    val key: String,
    val serverId: String,
    val name: String,
    val host: String,
    val port: Int,
    val os: Int,
    val version: String,
    val usb: Boolean,
    val seenAtMs: Long,
)

/**
 * Busca PCs: manda una consulta por difusión UDP cada pocos segundos y, en
 * paralelo, prueba 127.0.0.1 (lo que `adb reverse` lleva por el cable USB).
 */
class Discovery(
    private val onUpdate: (List<FoundPc>) -> Unit,
    private val usbPort: Int = Wire.DEFAULT_PORT,
    private val discoveryPort: Int = Wire.DISCOVERY_PORT,
    private val targets: () -> List<InetAddress> = ::broadcastTargets,
    private val probeUsb: Boolean = true,
) {
    @Volatile private var running = false
    @Volatile private var usbWake = false
    private var socket: DatagramSocket? = null
    private val found = LinkedHashMap<String, FoundPc>()
    private var lastPublished = ""

    fun start() {
        if (running) return
        running = true
        thread(name = "dopler-busca", isDaemon = true) { udpLoop() }
        if (probeUsb) thread(name = "dopler-usb", isDaemon = true) { usbLoop() }
    }

    fun stop() {
        running = false
        runCatching { socket?.close() }
    }

    /** Probar el cable ya (p. ej. porque se acaba de conectar). */
    fun probeUsbNow() {
        usbWake = true
    }

    private fun now() = System.nanoTime() / 1_000_000

    private fun put(pc: FoundPc) {
        synchronized(found) {
            val cur = found[pc.key]
            // Si la PC responde desde dos redes, conservar la dirección que ya se mostraba.
            found[pc.key] = if (cur != null && cur.host != pc.host && pc.seenAtMs - cur.seenAtMs < EXPIRE_MS) {
                FoundPc(cur.key, cur.serverId, pc.name, cur.host, cur.port, pc.os, pc.version, cur.usb, pc.seenAtMs)
            } else {
                pc
            }
        }
        publish()
    }

    private fun publish() {
        val list: List<FoundPc>
        synchronized(found) {
            val t = now()
            found.values.removeAll { t - it.seenAtMs > EXPIRE_MS }
            list = found.values.sortedWith(compareByDescending<FoundPc> { it.usb }.thenBy { it.name.lowercase() })
        }
        val sig = list.joinToString("|") { "${it.key}/${it.host}/${it.name}" }
        if (sig != lastPublished) {
            lastPublished = sig
            onUpdate(list)
        }
    }

    private fun udpLoop() {
        val s = try {
            DatagramSocket().apply {
                broadcast = true
                soTimeout = 300
            }
        } catch (e: IOException) {
            return
        }
        socket = s
        val buf = ByteArray(1500)
        var nextQuery = 0L
        try {
            while (running) {
                val t = now()
                if (t >= nextQuery) {
                    for (addr in runCatching(targets).getOrDefault(emptyList())) {
                        runCatching { s.send(DatagramPacket(Announce.QUERY, Announce.QUERY.size, addr, discoveryPort)) }
                    }
                    nextQuery = t + QUERY_INTERVAL_MS
                    publish() // también caduca las PCs que dejaron de responder
                }
                val p = DatagramPacket(buf, buf.size)
                try {
                    s.receive(p)
                } catch (e: SocketTimeoutException) {
                    continue
                }
                val a = runCatching { Announce.decode(p.data, p.length) }.getOrNull() ?: continue
                val host = p.address.hostAddress ?: continue
                val id = a.serverId.toHex()
                put(FoundPc("wifi:$id", id, a.name.ifBlank { host }, host, a.tcpPort, a.os, a.appVersion, false, now()))
            }
        } catch (e: IOException) {
            // socket cerrado al detener
        } finally {
            runCatching { s.close() }
        }
    }

    private fun usbLoop() {
        var fails = 0
        while (running) {
            usbWake = false
            val hello = probe("127.0.0.1", usbPort)
            if (hello != null) {
                fails = 0
                val id = hello.serverId.toHex()
                put(FoundPc("usb:$id", id, hello.name.ifBlank { "PC" }, "127.0.0.1", usbPort, hello.os, hello.appVersion, true, now()))
            } else {
                // Dos fallos seguidos: se desconectó el cable o se cerró Dopler
                // en la PC. Se quita ya, sin esperar a que caduque.
                if (++fails >= 2) synchronized(found) { found.keys.removeAll { it.startsWith("usb:") } }
                publish()
            }
            val until = now() + USB_INTERVAL_MS
            while (running && !usbWake && now() < until) Thread.sleep(50)
        }
    }

    companion object {
        const val QUERY_INTERVAL_MS = 1500L
        /** Probar 127.0.0.1 es casi gratis: así el cable aparece enseguida. */
        const val USB_INTERVAL_MS = 1000L
        const val EXPIRE_MS = 5000L

        /** Lee el saludo de la PC sin iniciar sesión (sirve para detectar el cable). */
        fun probe(host: String, port: Int, timeoutMs: Int = 700): ServerHello? = try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, port), timeoutMs)
                s.soTimeout = timeoutMs
                val m = MessageReader(BufferedInputStream(s.getInputStream())).read()
                if (m.type == Wire.MSG_SERVER_HELLO) ServerHello.decode(m.payload) else null
            }
        } catch (e: IOException) {
            null
        }

        /** 255.255.255.255 más la dirección de difusión de cada red activa. */
        fun broadcastTargets(): List<InetAddress> {
            val out = LinkedHashSet<InetAddress>()
            out += InetAddress.getByName("255.255.255.255")
            runCatching {
                for (ni in NetworkInterface.getNetworkInterfaces()) {
                    if (!ni.isUp || ni.isLoopback) continue
                    for (ia in ni.interfaceAddresses) {
                        val b = ia.broadcast ?: continue
                        if (ia.address is Inet4Address) out += b
                    }
                }
            }
            return out.toList()
        }
    }
}
