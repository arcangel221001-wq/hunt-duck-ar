package com.dopler.tableta.net

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Una dirección IPv4 de esta tableta: sirve para mostrarla y comparar redes. */
class LocalAddress(val iface: String, val address: Inet4Address, val prefix: Int) {
    /** «Wi-Fi», «Ethernet», «USB»... según el nombre de la interfaz. */
    val kind: String get() = kindOf(iface)

    /** Redes donde puede estar la PC (no los datos móviles ni una VPN). */
    val isLan: Boolean get() = kind != MOBILE && kind != VPN

    fun contains(other: InetAddress): Boolean = sameSubnet(address, other, prefix)

    /** «192.168.1.x» para una red /24; si no, la dirección con su prefijo. */
    fun networkText(): String {
        val b = address.address
        return if (prefix == 24) "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}.x"
        else "${address.hostAddress}/$prefix"
    }

    override fun toString() = "${address.hostAddress} ($kind)"

    companion object {
        const val MOBILE = "datos móviles"
        const val VPN = "VPN"

        fun kindOf(iface: String): String {
            val n = iface.lowercase()
            return when {
                n.startsWith("wlan") || n.startsWith("wifi") -> "Wi-Fi"
                n.startsWith("eth") -> "Ethernet"
                n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm") -> "USB"
                // swlan0 es la zona Wi-Fi de los Samsung; ap0/softap0, la de otros.
                n.startsWith("swlan") || n.startsWith("ap") || n.startsWith("softap") -> "zona Wi-Fi"
                n.startsWith("rmnet") || n.startsWith("v4-rmnet") || n.startsWith("ccmni") ||
                    n.startsWith("pdp") || n.startsWith("wwan") -> MOBILE
                n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("ipsec") || n.startsWith("wg") -> VPN
                else -> iface
            }
        }
    }
}

/** true si a y b están en la misma subred de `prefix` bits. */
fun sameSubnet(a: InetAddress, b: InetAddress, prefix: Int): Boolean {
    val x = a.address
    val y = b.address
    if (x.size != y.size) return false
    var bits = prefix
    for (i in x.indices) {
        if (bits <= 0) return true
        val mask = if (bits >= 8) 0xFF else (0xFF shl (8 - bits)) and 0xFF
        if ((x[i].toInt() and mask) != (y[i].toInt() and mask)) return false
        bits -= 8
    }
    return true
}

object LocalNetwork {
    /** Direcciones IPv4 activas de la tableta (sin la local ni las 169.254.x.x). */
    fun addresses(): List<LocalAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                ni.interfaceAddresses.mapNotNull { ia ->
                    val a = ia.address as? Inet4Address ?: return@mapNotNull null
                    if (a.isLinkLocalAddress) null else LocalAddress(ni.name, a, ia.networkPrefixLength.toInt())
                }
            }
    }.getOrDefault(emptyList())

    /** "192.168.1.20" → dirección; nombres u otros textos → null (sin buscar en DNS). */
    fun parseIpv4(text: String): Inet4Address? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val v = p.toInt()
            if (v > 255) return null
            bytes[i] = v.toByte()
        }
        return InetAddress.getByAddress(bytes) as Inet4Address
    }

    /**
     * Aviso si la IP escrita es de otra red que la de la tableta: es la causa
     * más común de «no responde» al conectar a mano. null si no hace falta.
     */
    fun otherNetworkHint(host: String, locals: List<LocalAddress>): String? {
        val ip = parseIpv4(host) ?: return null
        if (ip.isLoopbackAddress) return null
        val lan = locals.filter { it.isLan }
        if (lan.isEmpty()) return "La tableta no está conectada a ninguna red Wi-Fi."
        if (lan.any { it.contains(ip) }) return null
        val mine = lan.joinToString(" o ") { it.networkText() }
        return "Ojo: la tableta está en la red $mine y esa IP es de otra red. " +
            "Conecta las dos a la misma red Wi-Fi (o usa el cable USB)."
    }
}
