package com.doppel.tableta.net

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/** Constantes del protocolo Doppel v1 (ver protocolo/PROTOCOLO.md). */
object Wire {
    const val MAGIC = "DPPL"
    const val DISCOVERY_MAGIC = "DPPD"

    /** Firma del saludo de la PC con los nombres anteriores de Doppel. */
    val OLD_NAMES = mapOf("DPLR" to "Dopler", "TRZO" to "Trazo")
    const val VERSION = 1
    const val DEFAULT_PORT = 47800
    const val DISCOVERY_PORT = 47801
    const val MAX_MESSAGE = 1 shl 20
    const val MAX_STRING = 1024
    const val UDP_MAGIC = 0xD7
    const val MAX_PEN_BATCH = 64
    const val MAX_TOUCHES = 10
    const val PEN_SAMPLE_SIZE = 14
    const val CONTACT_SIZE = 8
    const val FULL = 65535
    const val ALL_MONITORS = 0xFF
    const val DISTANCE_UNKNOWN = 255

    // Tableta → PC
    const val MSG_HELLO = 0x01
    const val MSG_PAIR = 0x03
    const val MSG_PEN = 0x10
    const val MSG_TOUCH = 0x11
    const val MSG_KEYS = 0x12
    const val MSG_MOUSE = 0x13
    const val MSG_CONFIG = 0x14
    const val MSG_SCREEN_START = 0x15
    const val MSG_SCREEN_STOP = 0x16
    const val MSG_SCREEN_ACK = 0x17
    const val MSG_PING = 0x20
    const val MSG_BYE = 0x30

    // PC → tableta
    const val MSG_SERVER_HELLO = 0x80
    const val MSG_PAIR_NEEDED = 0x82
    const val MSG_PAIRED = 0x83
    const val MSG_PAIR_FAIL = 0x84
    const val MSG_WELCOME = 0x85
    const val MSG_SCREENS = 0x86
    const val MSG_UDP_OK = 0x87
    const val MSG_SCREEN_FORMAT = 0x88
    const val MSG_SCREEN_TILE = 0x89
    const val MSG_SCREEN_FRAME = 0x8A
    const val MSG_SCREEN_STATUS = 0x8B
    const val MSG_PONG = 0xA0
    const val MSG_NOTICE = 0xA2
    const val MSG_ERROR = 0xFF

    // Datagramas UDP
    const val UDP_PEN = 1
    const val UDP_TOUCH = 2
    const val UDP_PROBE = 3

    // Banderas de una muestra de lápiz
    const val PEN_IN_RANGE = 0x01
    const val PEN_CONTACT = 0x02
    const val PEN_BARREL = 0x04
    const val PEN_BARREL2 = 0x08
    const val PEN_ERASER = 0x10
    const val PEN_CANCELED = 0x20

    // Banderas de un contacto táctil
    const val TOUCH_CANCELED = 0x01

    // Banderas de WELCOME
    const val WELCOME_LOCAL = 0x01
    const val WELCOME_NATIVE_PRESSURE = 0x02
    const val WELCOME_TOUCH = 0x04
    const val WELCOME_SCREEN = 0x08

    // Pantalla de la PC
    const val TILE_JPEG = 1
    const val TILE_SOLID = 2
    const val SCREEN_TILE_HEADER = 17
    const val FRAME_CURSOR_VISIBLE = 0x01
    const val SCREEN_OK = 0
    const val SCREEN_UNSUPPORTED = 1
    const val SCREEN_PAUSED = 2
    const val SCREEN_FAILED = 3
    const val METHOD_SIMULATED = 0
    const val METHOD_DXGI = 1
    const val METHOD_GDI = 2

    // Acciones de KEYS
    const val KEYS_TAP = 0
    const val KEYS_DOWN = 1
    const val KEYS_UP = 2
    const val KEYS_RELEASE_ALL = 3

    // MOUSE
    const val MOUSE_MOVE = 1
    const val MOUSE_BUTTON = 2
    const val MOUSE_SCROLL = 3
    const val BUTTON_LEFT = 1
    const val BUTTON_RIGHT = 2
    const val BUTTON_MIDDLE = 3

    // Códigos de ERROR
    const val ERR_VERSION = 1
    const val ERR_BUSY = 2
    const val ERR_PAIRING = 3
    const val ERR_AUTH = 4
    const val ERR_INTERNAL = 5

    // Sistemas operativos
    const val OS_OTHER = 0
    const val OS_WINDOWS = 1
    const val OS_LINUX = 2
    const val OS_MAC = 3

    // Capacidades de HELLO
    const val CAP_STYLUS = 0x01
    const val CAP_UDP = 0x02

    fun osName(os: Int): String = when (os) {
        OS_WINDOWS -> "Windows"
        OS_LINUX -> "Linux"
        OS_MAC -> "macOS"
        else -> "PC"
    }
}

open class ProtocolException(message: String) : IOException(message)

/** Acumula bytes en little-endian, igual que protocol.Enc en Go. */
class Enc(capacity: Int = 64) {
    var buf = ByteArray(capacity)
        private set
    var size = 0
        private set

    fun reset(): Enc {
        size = 0
        return this
    }

    private fun ensure(n: Int) {
        if (size + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + n))
    }

    fun u8(v: Int): Enc {
        ensure(1)
        buf[size++] = v.toByte()
        return this
    }

    fun i8(v: Int): Enc = u8(v)

    fun u16(v: Int): Enc {
        ensure(2)
        buf[size++] = v.toByte()
        buf[size++] = (v ushr 8).toByte()
        return this
    }

    fun u32(v: Int): Enc {
        ensure(4)
        buf[size++] = v.toByte()
        buf[size++] = (v ushr 8).toByte()
        buf[size++] = (v ushr 16).toByte()
        buf[size++] = (v ushr 24).toByte()
        return this
    }

    fun u32(v: Long): Enc = u32(v.toInt())
    fun i32(v: Int): Enc = u32(v)
    fun f32(v: Float): Enc = u32(v.toRawBits())

    fun raw(b: ByteArray, off: Int = 0, len: Int = b.size - off): Enc {
        ensure(len)
        System.arraycopy(b, off, buf, size, len)
        size += len
        return this
    }

    fun str(s: String): Enc {
        var b = s.toByteArray(Charsets.UTF_8)
        if (b.size > Wire.MAX_STRING) b = truncateUtf8(b, Wire.MAX_STRING)
        u16(b.size)
        return raw(b)
    }

    fun bytes(): ByteArray = buf.copyOf(size)

    companion object {
        /** Corta sin partir un carácter de varios bytes. */
        fun truncateUtf8(b: ByteArray, max: Int): ByteArray {
            if (b.size <= max) return b
            var n = max
            while (n > 0 && (b[n].toInt() and 0xC0) == 0x80) n--
            return b.copyOf(n)
        }
    }
}

/**
 * Lee bytes en little-endian. Como en Go, el primer error se recuerda y las
 * lecturas siguientes devuelven ceros; al final se llama a [check].
 */
class Dec(private val b: ByteArray, private var off: Int = 0, private val end: Int = b.size) {
    var error: String? = null
        private set
    val ok: Boolean get() = error == null
    val remaining: Int get() = end - off

    private fun need(n: Int): Boolean {
        if (error != null) return false
        if (n < 0 || off + n > end) {
            error = "mensaje incompleto"
            return false
        }
        return true
    }

    fun u8(): Int {
        if (!need(1)) return 0
        return b[off++].toInt() and 0xFF
    }

    fun i8(): Int {
        if (!need(1)) return 0
        return b[off++].toInt()
    }

    fun u16(): Int {
        if (!need(2)) return 0
        val v = (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        off += 2
        return v
    }

    fun i32(): Int {
        if (!need(4)) return 0
        val v = (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
        off += 4
        return v
    }

    fun u32(): Long = i32().toLong() and 0xFFFFFFFFL
    fun f32(): Float = Float.fromBits(i32())

    fun raw(n: Int): ByteArray {
        if (!need(n)) return ByteArray(maxOf(n, 0))
        val r = b.copyOfRange(off, off + n)
        off += n
        return r
    }

    fun str(): String {
        val n = u16()
        if (error == null && n > Wire.MAX_STRING) {
            error = "cadena demasiado larga ($n)"
            return ""
        }
        return String(raw(n), Charsets.UTF_8)
    }

    fun fail(msg: String) {
        if (error == null) error = msg
    }

    fun check() {
        error?.let { throw ProtocolException(it) }
    }
}

/** Marcos TCP: `u32 largo` (tipo + carga) · `u8 tipo` · carga. */
object Frames {
    fun frame(type: Int, payload: ByteArray = EMPTY, off: Int = 0, len: Int = payload.size - off): ByteArray {
        val out = ByteArray(5 + len)
        val n = 1 + len
        out[0] = n.toByte()
        out[1] = (n ushr 8).toByte()
        out[2] = (n ushr 16).toByte()
        out[3] = (n ushr 24).toByte()
        out[4] = type.toByte()
        System.arraycopy(payload, off, out, 5, len)
        return out
    }

    val EMPTY = ByteArray(0)
}

class Message(val type: Int, val payload: ByteArray)

/** Lee mensajes completos de un flujo TCP. */
class MessageReader(private val input: InputStream) {
    private val header = ByteArray(5)

    fun read(): Message {
        readFully(header, 5)
        val n = (header[0].toLong() and 0xFF) or
            ((header[1].toLong() and 0xFF) shl 8) or
            ((header[2].toLong() and 0xFF) shl 16) or
            ((header[3].toLong() and 0xFF) shl 24)
        if (n == 0L) throw ProtocolException("mensaje vacío")
        if (n > Wire.MAX_MESSAGE) throw ProtocolException("mensaje demasiado grande")
        val payload = ByteArray((n - 1).toInt())
        readFully(payload, payload.size)
        return Message(header[4].toInt() and 0xFF, payload)
    }

    private fun readFully(b: ByteArray, len: Int) {
        var got = 0
        while (got < len) {
            val r = input.read(b, got, len - got)
            if (r < 0) throw EOFException()
            got += r
        }
    }
}

fun ByteArray.toHex(): String {
    val sb = StringBuilder(size * 2)
    for (v in this) {
        val i = v.toInt() and 0xFF
        sb.append(HEX[i ushr 4]).append(HEX[i and 0xF])
    }
    return sb.toString()
}

fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "hex impar" }
    return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}

private const val HEX = "0123456789abcdef"
