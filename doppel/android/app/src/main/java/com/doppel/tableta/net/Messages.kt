package com.doppel.tableta.net

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** En la PC respondió el programa con un nombre anterior de Doppel («Dopler» o «Trazo»). */
class OldProgramException(val oldName: String) : ProtocolException("programa viejo «$oldName»")

// Mensajes del protocolo v1. Cada codificación es idéntica a la de
// pc/internal/protocol (se verifica con protocolo/vectores.json).

class ServerHello(
    val version: Int,
    val serverId: ByteArray,
    val name: String,
    val os: Int,
    val appVersion: String,
    val nonce: ByteArray,
) {
    companion object {
        fun decode(p: ByteArray): ServerHello {
            val d = Dec(p)
            val magic = String(d.raw(4), Charsets.ISO_8859_1)
            if (d.ok && magic != Wire.MAGIC) {
                Wire.OLD_NAMES[magic]?.let { throw OldProgramException(it) }
                throw ProtocolException("firma inválida")
            }
            val m = ServerHello(
                version = d.u16(),
                serverId = d.raw(16),
                name = d.str(),
                os = d.u8(),
                appVersion = d.str(),
                nonce = d.raw(32),
            )
            d.check()
            return m
        }
    }
}

class Hello(
    val deviceId: ByteArray,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val widthMm: Float,
    val heightMm: Float,
    val refreshHz: Float,
    val caps: Int,
    val authKind: Int = 0,
    val hmac: ByteArray = ByteArray(32),
    val version: Int = Wire.VERSION,
) {
    fun encode(): ByteArray {
        val e = Enc(96)
        e.raw(Wire.MAGIC.toByteArray(Charsets.ISO_8859_1))
        e.u16(version)
        e.raw(deviceId, 0, 16)
        e.str(name)
        e.u16(widthPx.coerceIn(0, 65535))
        e.u16(heightPx.coerceIn(0, 65535))
        e.f32(widthMm)
        e.f32(heightMm)
        e.f32(refreshHz)
        e.u32(caps)
        e.u8(authKind)
        if (authKind == 1) e.raw(hmac, 0, 32)
        return e.bytes()
    }
}

/** HMAC con el que la tableta demuestra que tiene el token de emparejamiento. */
object Auth {
    private val LABEL = "DPPL-AUTH".toByteArray(Charsets.ISO_8859_1)

    fun mac(token: ByteArray, nonce: ByteArray, deviceId: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(token, "HmacSHA256"))
        m.update(LABEL)
        m.update(nonce)
        m.update(deviceId)
        return m.doFinal()
    }
}

data class Monitor(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val primary: Boolean,
    val name: String,
)

private fun decodeMonitors(d: Dec): Pair<Int, List<Monitor>> {
    val selected = d.u8()
    val n = d.u8()
    val list = ArrayList<Monitor>(n)
    for (i in 0 until n) {
        if (!d.ok) break
        list += Monitor(
            x = d.i32(),
            y = d.i32(),
            w = d.i32(),
            h = d.i32(),
            primary = (d.u8() and 1) != 0,
            name = d.str(),
        )
    }
    return selected to list
}

private fun encodeMonitors(e: Enc, selected: Int, monitors: List<Monitor>) {
    e.u8(selected)
    val list = monitors.take(255)
    e.u8(list.size)
    for (m in list) {
        e.i32(m.x)
        e.i32(m.y)
        e.i32(m.w)
        e.i32(m.h)
        e.u8(if (m.primary) 1 else 0)
        e.str(m.name)
    }
}

class Welcome(
    val udpToken: ByteArray,
    val udpPort: Int,
    val flags: Int,
    val selected: Int,
    val monitors: List<Monitor>,
) {
    val local: Boolean get() = flags and Wire.WELCOME_LOCAL != 0
    val nativePressure: Boolean get() = flags and Wire.WELCOME_NATIVE_PRESSURE != 0
    val touch: Boolean get() = flags and Wire.WELCOME_TOUCH != 0
    val screen: Boolean get() = flags and Wire.WELCOME_SCREEN != 0

    fun encode(): ByteArray {
        val e = Enc(64)
        e.raw(udpToken, 0, 8)
        e.u16(udpPort)
        e.u8(flags)
        encodeMonitors(e, selected, monitors)
        return e.bytes()
    }

    companion object {
        fun decode(p: ByteArray): Welcome {
            val d = Dec(p)
            val token = d.raw(8)
            val port = d.u16()
            val flags = d.u8()
            val (sel, mons) = decodeMonitors(d)
            d.check()
            return Welcome(token, port, flags, sel, mons)
        }
    }
}

class Screens(val selected: Int, val monitors: List<Monitor>) {
    fun encode(): ByteArray {
        val e = Enc(64)
        encodeMonitors(e, selected, monitors)
        return e.bytes()
    }

    companion object {
        fun decode(p: ByteArray): Screens {
            val d = Dec(p)
            val (sel, mons) = decodeMonitors(d)
            d.check()
            return Screens(sel, mons)
        }
    }
}

object Str {
    fun encode(s: String): ByteArray = Enc(s.length + 2).str(s).bytes()
    fun decode(p: ByteArray): String {
        val d = Dec(p)
        val s = d.str()
        d.check()
        return s
    }
}

class PairFail(val attempts: Int, val message: String) {
    companion object {
        fun decode(p: ByteArray): PairFail {
            val d = Dec(p)
            val m = PairFail(d.u8(), d.str())
            d.check()
            return m
        }
    }
}

class ErrorMsg(val code: Int, val message: String) {
    companion object {
        fun decode(p: ByteArray): ErrorMsg {
            val d = Dec(p)
            val m = ErrorMsg(d.u16(), d.str())
            d.check()
            return m
        }
    }
}

/**
 * Una muestra del lápiz. Cada muestra lleva el estado completo, así la PC
 * puede descartar copias repetidas (llegan por UDP y por TCP) y recuperarse
 * sola si se pierde algún paquete.
 */
class PenSample(
    val index: Int,
    val timeUs: Int,
    val x: Int,
    val y: Int,
    val pressure: Int,
    val tiltX: Int,
    val tiltY: Int,
    val flags: Int,
    val distance: Int = Wire.DISTANCE_UNKNOWN,
) {
    val inRange: Boolean get() = flags and (Wire.PEN_IN_RANGE or Wire.PEN_CONTACT) != 0
    val contact: Boolean get() = flags and Wire.PEN_CONTACT != 0

    override fun toString(): String =
        "PenSample(#$index $x,$y p=$pressure t=$tiltX,$tiltY f=0x${flags.toString(16)})"

    companion object {
        /** Codifica muestras con índices consecutivos (como EncodePenBatch). */
        fun encodeBatch(samples: List<PenSample>, from: Int = 0, to: Int = samples.size, e: Enc = Enc(5 + (to - from) * Wire.PEN_SAMPLE_SIZE)): ByteArray {
            val n = to - from
            require(n in 1..Wire.MAX_PEN_BATCH) { "lote de lápiz con $n muestras" }
            e.reset()
            val first = samples[from].index
            e.u32(first)
            e.u8(n)
            for (i in from until to) {
                val s = samples[i]
                require(s.index == first + (i - from)) { "índices de lápiz no consecutivos" }
                e.u32(s.timeUs)
                e.u16(s.x)
                e.u16(s.y)
                e.u16(s.pressure)
                e.i8(s.tiltX)
                e.i8(s.tiltY)
                e.u8(s.flags)
                e.u8(s.distance)
            }
            return e.bytes()
        }

        fun decodeBatch(p: ByteArray): List<PenSample> {
            val d = Dec(p)
            val first = d.i32()
            val n = d.u8()
            d.check()
            if (n == 0 || n > Wire.MAX_PEN_BATCH) throw ProtocolException("lote de lápiz con $n muestras")
            if (d.remaining < n * Wire.PEN_SAMPLE_SIZE) throw ProtocolException("mensaje incompleto")
            val out = ArrayList<PenSample>(n)
            for (i in 0 until n) {
                out += PenSample(
                    index = first + i,
                    timeUs = d.i32(),
                    x = d.u16(),
                    y = d.u16(),
                    pressure = d.u16(),
                    tiltX = d.i8(),
                    tiltY = d.i8(),
                    flags = d.u8(),
                    distance = d.u8(),
                )
            }
            d.check()
            return out
        }
    }
}

class TouchContact(
    val id: Int,
    val flags: Int,
    val x: Int,
    val y: Int,
    /** Tamaño en cuartos de milímetro (0..255). */
    val size: Int,
) {
    val canceled: Boolean get() = flags and Wire.TOUCH_CANCELED != 0
}

/** Cuadro táctil: lista todos los contactos activos (si falta uno, se levantó). */
class TouchFrame(val index: Int, val timeUs: Int, val contacts: List<TouchContact>) {
    fun encode(): ByteArray {
        require(contacts.size <= Wire.MAX_TOUCHES) { "cuadro táctil con ${contacts.size} contactos" }
        val e = Enc(9 + contacts.size * Wire.CONTACT_SIZE)
        e.u32(index)
        e.u32(timeUs)
        e.u8(contacts.size)
        for (c in contacts) {
            e.u8(c.id)
            e.u8(c.flags)
            e.u16(c.x)
            e.u16(c.y)
            e.u8(c.size.coerceIn(0, 255))
            e.u8(0)
        }
        return e.bytes()
    }

    companion object {
        fun decode(p: ByteArray): TouchFrame {
            val d = Dec(p)
            val index = d.i32()
            val time = d.i32()
            val n = d.u8()
            d.check()
            if (n > Wire.MAX_TOUCHES) throw ProtocolException("cuadro táctil con $n contactos")
            val list = ArrayList<TouchContact>(n)
            var seen = 0
            for (i in 0 until n) {
                val c = TouchContact(id = d.u8(), flags = d.u8(), x = d.u16(), y = d.u16(), size = d.u8())
                d.u8()
                if (c.id >= Wire.MAX_TOUCHES) throw ProtocolException("id de contacto inválido ${c.id}")
                if (seen and (1 shl c.id) != 0) throw ProtocolException("id de contacto repetido ${c.id}")
                seen = seen or (1 shl c.id)
                list += c
            }
            d.check()
            return TouchFrame(index, time, list)
        }
    }
}

class KeysMsg(val action: Int, val chord: String) {
    fun encode(): ByteArray = Enc(4 + chord.length).u8(action).str(chord).bytes()
}

class MouseMsg(val kind: Int, val button: Int = 0, val state: Int = 0, val a: Float = 0f, val b: Float = 0f) {
    fun encode(): ByteArray = Enc(12).u8(kind).u8(button).u8(state).u8(0).f32(a).f32(b).bytes()
}

class ConfigMsg(
    val monitor: Int,
    val x0: Int = 0,
    val y0: Int = 0,
    val x1: Int = Wire.FULL,
    val y1: Int = Wire.FULL,
) {
    fun encode(): ByteArray = Enc(10).u8(monitor).u8(0).u16(x0).u16(y0).u16(x1).u16(y1).bytes()
}

class PingMsg(val seq: Int, val lastRttUs: Int) {
    fun encode(): ByteArray = Enc(8).u32(seq).u32(lastRttUs).bytes()
}

/** Pide la pantalla de la PC con el tamaño en que se va a mostrar. */
class ScreenStartMsg(val maxW: Int, val maxH: Int, val fps: Int, val quality: Int, val flags: Int = 0) {
    fun encode(): ByteArray = Enc(8).u16(maxW).u16(maxH).u8(fps).u8(quality).u8(flags).u8(0).bytes()

    companion object {
        fun decode(p: ByteArray): ScreenStartMsg {
            val d = Dec(p)
            val m = ScreenStartMsg(d.u16(), d.u16(), d.u8(), d.u8(), d.u8())
            d.u8()
            d.check()
            return m
        }
    }
}

/** Anuncia una transmisión nueva de la pantalla de la PC. */
class ScreenFormat(
    val stream: Int,
    val w: Int,
    val h: Int,
    val tile: Int,
    val scale: Int,
    val method: Int,
    val srcX: Int,
    val srcY: Int,
    val srcW: Int,
    val srcH: Int,
) {
    fun encode(): ByteArray = Enc(28).u32(stream).u16(w).u16(h).u16(tile).u8(scale).u8(method)
        .i32(srcX).i32(srcY).i32(srcW).i32(srcH).bytes()

    companion object {
        fun decode(p: ByteArray): ScreenFormat {
            val d = Dec(p)
            val m = ScreenFormat(d.i32(), d.u16(), d.u16(), d.u16(), d.u8(), d.u8(), d.i32(), d.i32(), d.i32(), d.i32())
            d.check()
            if (m.w == 0 || m.h == 0 || m.tile == 0 || m.scale == 0) throw ProtocolException("formato de pantalla inválido")
            return m
        }
    }
}

/**
 * Un rectángulo de la imagen. Los datos no se copian: están en [payload]
 * desde [dataOff].
 */
class ScreenTile(
    val stream: Int,
    val frame: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val kind: Int,
    val payload: ByteArray,
    val dataOff: Int = Wire.SCREEN_TILE_HEADER,
    val dataLen: Int = payload.size - dataOff,
) {
    /** Color de un mosaico sólido, como 0xAARRGGBB. */
    val solidColor: Int
        get() = (payload[dataOff].toInt() and 0xFF) or
            ((payload[dataOff + 1].toInt() and 0xFF) shl 8) or
            ((payload[dataOff + 2].toInt() and 0xFF) shl 16) or
            ((payload[dataOff + 3].toInt() and 0xFF) shl 24)

    fun data(): ByteArray = payload.copyOfRange(dataOff, dataOff + dataLen)

    fun encode(): ByteArray = Enc(Wire.SCREEN_TILE_HEADER + dataLen).u32(stream).u32(frame)
        .u16(x).u16(y).u16(w).u16(h).u8(kind).raw(payload, dataOff, dataLen).bytes()

    companion object {
        fun decode(p: ByteArray): ScreenTile {
            val d = Dec(p)
            val stream = d.i32()
            val frame = d.i32()
            val x = d.u16()
            val y = d.u16()
            val w = d.u16()
            val h = d.u16()
            val kind = d.u8()
            d.check()
            val n = p.size - Wire.SCREEN_TILE_HEADER
            when {
                w == 0 || h == 0 -> throw ProtocolException("mosaico vacío")
                kind == Wire.TILE_SOLID && n != 4 -> throw ProtocolException("mosaico de color sólido inválido")
                kind == Wire.TILE_JPEG && n == 0 -> throw ProtocolException("mosaico sin imagen")
            }
            return ScreenTile(stream, frame, x, y, w, h, kind, p)
        }

        /** Para pruebas: un mosaico con sus datos aparte. */
        fun of(stream: Int, frame: Int, x: Int, y: Int, w: Int, h: Int, kind: Int, data: ByteArray): ScreenTile {
            val p = Enc(Wire.SCREEN_TILE_HEADER + data.size).u32(stream).u32(frame)
                .u16(x).u16(y).u16(w).u16(h).u8(kind).raw(data).bytes()
            return ScreenTile(stream, frame, x, y, w, h, kind, p)
        }
    }
}

/** Cierra un cuadro: ya llegaron sus mosaicos. Trae el cursor de la PC. */
class ScreenFrameMsg(
    val stream: Int,
    val frame: Int,
    val tiles: Int,
    val cursorX: Int,
    val cursorY: Int,
    val flags: Int,
) {
    val cursorVisible: Boolean get() = flags and Wire.FRAME_CURSOR_VISIBLE != 0

    fun encode(): ByteArray = Enc(20).u32(stream).u32(frame).u16(tiles).i32(cursorX).i32(cursorY).u8(flags).u8(0).bytes()

    companion object {
        fun decode(p: ByteArray): ScreenFrameMsg {
            val d = Dec(p)
            val m = ScreenFrameMsg(d.i32(), d.i32(), d.u16(), d.i32(), d.i32(), d.u8())
            d.u8()
            d.check()
            return m
        }
    }
}

/** Por qué no llega la pantalla (o que ya volvió, con SCREEN_OK). */
class ScreenStatus(val code: Int, val message: String) {
    fun encode(): ByteArray = Enc(4 + message.length).u8(code).str(message).bytes()

    companion object {
        fun decode(p: ByteArray): ScreenStatus {
            val d = Dec(p)
            val m = ScreenStatus(d.u8(), d.str())
            d.check()
            return m
        }
    }
}

object U32 {
    fun encode(v: Int): ByteArray = Enc(4).u32(v).bytes()
    fun decode(p: ByteArray): Int {
        val d = Dec(p)
        val v = d.i32()
        d.check()
        return v
    }
}

object Udp {
    fun encode(kind: Int, token: ByteArray, payload: ByteArray, off: Int = 0, len: Int = payload.size - off): ByteArray {
        val out = ByteArray(10 + len)
        out[0] = Wire.UDP_MAGIC.toByte()
        out[1] = kind.toByte()
        System.arraycopy(token, 0, out, 2, 8)
        System.arraycopy(payload, off, out, 10, len)
        return out
    }
}

/** Respuesta de una PC a la consulta de descubrimiento. */
class Announce(
    val tcpPort: Int,
    val os: Int,
    val serverId: ByteArray,
    val name: String,
    val appVersion: String,
) {
    fun encode(): ByteArray = Enc(64)
        .raw(Wire.DISCOVERY_MAGIC.toByteArray(Charsets.ISO_8859_1))
        .u8(1).u8(2)
        .u16(tcpPort)
        .u8(os)
        .raw(serverId, 0, 16)
        .str(name)
        .str(appVersion)
        .bytes()

    companion object {
        val QUERY: ByteArray = Wire.DISCOVERY_MAGIC.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(1, 1)

        fun decode(p: ByteArray, len: Int = p.size): Announce {
            val d = Dec(p, 0, len)
            val magic = String(d.raw(4), Charsets.ISO_8859_1)
            val ver = d.u8()
            val kind = d.u8()
            d.check()
            if (magic != Wire.DISCOVERY_MAGIC || ver != 1 || kind != 2) throw ProtocolException("firma inválida")
            val a = Announce(
                tcpPort = d.u16(),
                os = d.u8(),
                serverId = d.raw(16),
                name = d.str(),
                appVersion = d.str(),
            )
            d.check()
            return a
        }
    }
}
