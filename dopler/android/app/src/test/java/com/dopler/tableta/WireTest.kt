package com.dopler.tableta

import com.dopler.tableta.net.Announce
import com.dopler.tableta.net.Auth
import com.dopler.tableta.net.ConfigMsg
import com.dopler.tableta.net.ErrorMsg
import com.dopler.tableta.net.Frames
import com.dopler.tableta.net.Hello
import com.dopler.tableta.net.KeysMsg
import com.dopler.tableta.net.MessageReader
import com.dopler.tableta.net.Monitor
import com.dopler.tableta.net.MouseMsg
import com.dopler.tableta.net.PairFail
import com.dopler.tableta.net.PenSample
import com.dopler.tableta.net.PingMsg
import com.dopler.tableta.net.ProtocolException
import com.dopler.tableta.net.ScreenFormat
import com.dopler.tableta.net.ScreenFrameMsg
import com.dopler.tableta.net.ScreenStartMsg
import com.dopler.tableta.net.ScreenStatus
import com.dopler.tableta.net.ScreenTile
import com.dopler.tableta.net.Screens
import com.dopler.tableta.net.ServerHello
import com.dopler.tableta.net.Str
import com.dopler.tableta.net.TouchContact
import com.dopler.tableta.net.TouchFrame
import com.dopler.tableta.net.U32
import com.dopler.tableta.net.Udp
import com.dopler.tableta.net.Welcome
import com.dopler.tableta.net.Wire
import com.dopler.tableta.net.hexToBytes
import com.dopler.tableta.net.toHex
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Comprueba que la app codifica y decodifica exactamente igual que el
 * servidor en Go, usando los vectores que genera Go (protocolo/vectores.json).
 */
class WireTest {
    private val vectors: List<JSONObject> by lazy {
        val f = listOf("../../protocolo/vectores.json", "../protocolo/vectores.json", "protocolo/vectores.json")
            .map { File(it) }.firstOrNull { it.exists() } ?: error("no se encontró protocolo/vectores.json")
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun vec(name: String) = vectors.first { it.getString("name") == name }

    private fun monitors(arr: JSONArray) = (0 until arr.length()).map {
        val m = arr.getJSONObject(it)
        Monitor(m.getInt("x"), m.getInt("y"), m.getInt("w"), m.getInt("h"), m.getBoolean("primary"), m.getString("name"))
    }

    private fun sample(o: JSONObject) = PenSample(
        index = o.getLong("index").toInt(),
        timeUs = o.getLong("timeUs").toInt(),
        x = o.getInt("x"),
        y = o.getInt("y"),
        pressure = o.getInt("pressure"),
        tiltX = o.getInt("tiltX"),
        tiltY = o.getInt("tiltY"),
        flags = o.getInt("flags"),
        distance = o.getInt("distance"),
    )

    @Test
    fun everyVectorIsChecked() {
        val checked = setOf(
            "server_hello", "hello", "welcome", "screens", "pen_batch", "touch_frame", "keys", "mouse",
            "config", "ping", "udp", "announce", "discovery_query", "pair_fail", "error", "str", "frame",
            "screen_start", "screen_ack", "screen_format", "screen_tile", "screen_frame", "screen_status",
        )
        for (v in vectors) assertTrue("tipo sin prueba: ${v.getString("kind")}", v.getString("kind") in checked)
    }

    @Test
    fun serverHello() {
        val v = vec("server_hello")
        val f = v.getJSONObject("fields")
        val m = ServerHello.decode(v.getString("hex").hexToBytes())
        assertEquals(f.getInt("version"), m.version)
        assertEquals(f.getString("serverId"), m.serverId.toHex())
        assertEquals(f.getString("name"), m.name)
        assertEquals(f.getInt("os"), m.os)
        assertEquals(f.getString("appVersion"), m.appVersion)
        assertEquals(f.getString("nonce"), m.nonce.toHex())
    }

    @Test
    fun hello() {
        for (name in listOf("hello_sin_auth", "hello_con_hmac")) {
            val v = vec(name)
            val f = v.getJSONObject("fields")
            var hmac = ByteArray(32)
            if (f.getInt("authKind") == 1) {
                hmac = Auth.mac(f.getString("token").hexToBytes(), f.getString("nonce").hexToBytes(), f.getString("deviceId").hexToBytes())
                assertEquals("HMAC", f.getString("hmac"), hmac.toHex())
            }
            val h = Hello(
                deviceId = f.getString("deviceId").hexToBytes(),
                name = f.getString("name"),
                widthPx = f.getInt("widthPx"),
                heightPx = f.getInt("heightPx"),
                widthMm = f.getDouble("widthMm").toFloat(),
                heightMm = f.getDouble("heightMm").toFloat(),
                refreshHz = f.getDouble("refreshHz").toFloat(),
                caps = f.getInt("caps"),
                authKind = f.getInt("authKind"),
                hmac = hmac,
                version = f.getInt("version"),
            )
            assertEquals(name, v.getString("hex"), h.encode().toHex())
        }
    }

    @Test
    fun welcomeAndScreens() {
        val v = vec("welcome")
        val f = v.getJSONObject("fields")
        val w = Welcome.decode(v.getString("hex").hexToBytes())
        assertEquals(f.getString("udpToken"), w.udpToken.toHex())
        assertEquals(f.getInt("udpPort"), w.udpPort)
        assertEquals(f.getInt("flags"), w.flags)
        assertEquals(f.getInt("selected"), w.selected)
        assertEquals(monitors(f.getJSONArray("monitors")), w.monitors)
        assertEquals(v.getString("hex"), w.encode().toHex())

        val s = vec("screens")
        val sf = s.getJSONObject("fields")
        val sc = Screens.decode(s.getString("hex").hexToBytes())
        assertEquals(sf.getInt("selected"), sc.selected)
        assertEquals(monitors(sf.getJSONArray("monitors")), sc.monitors)
        assertEquals(s.getString("hex"), sc.encode().toHex())
    }

    @Test
    fun penBatch() {
        val v = vec("lote_lapiz")
        val arr = v.getJSONObject("fields").getJSONArray("samples")
        val samples = (0 until arr.length()).map { sample(arr.getJSONObject(it)) }
        assertEquals(v.getString("hex"), PenSample.encodeBatch(samples).toHex())
        val back = PenSample.decodeBatch(v.getString("hex").hexToBytes())
        assertEquals(samples.map { it.toString() }, back.map { it.toString() })
        assertEquals(samples.map { it.timeUs }, back.map { it.timeUs })
        assertEquals(samples.map { it.distance }, back.map { it.distance })
    }

    @Test
    fun touchFrames() {
        for (name in listOf("cuadro_tactil", "cuadro_tactil_vacio")) {
            val v = vec(name)
            val f = v.getJSONObject("fields")
            val arr = f.getJSONArray("contacts")
            val contacts = (0 until arr.length()).map {
                val c = arr.getJSONObject(it)
                TouchContact(c.getInt("id"), c.getInt("flags"), c.getInt("x"), c.getInt("y"), c.getInt("size"))
            }
            val frame = TouchFrame(f.getInt("index"), f.getInt("timeUs"), contacts)
            assertEquals(name, v.getString("hex"), frame.encode().toHex())
            val back = TouchFrame.decode(v.getString("hex").hexToBytes())
            assertEquals(frame.index, back.index)
            assertEquals(contacts.size, back.contacts.size)
        }
    }

    @Test
    fun smallMessages() {
        vec("teclas").let { v ->
            val f = v.getJSONObject("fields")
            assertEquals(v.getString("hex"), KeysMsg(f.getInt("action"), f.getString("chord")).encode().toHex())
        }
        vec("mouse_rueda").let { v ->
            val f = v.getJSONObject("fields")
            val m = MouseMsg(f.getInt("kind"), f.getInt("button"), f.getInt("state"), f.getDouble("a").toFloat(), f.getDouble("b").toFloat())
            assertEquals(v.getString("hex"), m.encode().toHex())
        }
        vec("config").let { v ->
            val f = v.getJSONObject("fields")
            val c = ConfigMsg(f.getInt("monitor"), f.getInt("x0"), f.getInt("y0"), f.getInt("x1"), f.getInt("y1"))
            assertEquals(v.getString("hex"), c.encode().toHex())
        }
        vec("ping").let { v ->
            val f = v.getJSONObject("fields")
            assertEquals(v.getString("hex"), PingMsg(f.getInt("seq"), f.getInt("lastRttUs")).encode().toHex())
        }
        vec("udp_lapiz").let { v ->
            val f = v.getJSONObject("fields")
            val b = Udp.encode(f.getInt("udpKind"), f.getString("token").hexToBytes(), f.getString("payload").hexToBytes())
            assertEquals(v.getString("hex"), b.toHex())
        }
        vec("pair").let { v ->
            assertEquals(v.getString("hex"), Str.encode(v.getJSONObject("fields").getString("value")).toHex())
        }
        vec("marco_ping").let { v ->
            val f = v.getJSONObject("fields")
            val fr = Frames.frame(f.getInt("type"), f.getString("payload").hexToBytes())
            assertEquals(v.getString("hex"), fr.toHex())
            val m = MessageReader(ByteArrayInputStream(fr)).read()
            assertEquals(f.getInt("type"), m.type)
            assertEquals(f.getString("payload"), m.payload.toHex())
        }
        vec("consulta_descubrimiento").let { v ->
            assertEquals(v.getString("hex"), Announce.QUERY.toHex())
        }
    }

    @Test
    fun decodedFromPc() {
        vec("anuncio").let { v ->
            val f = v.getJSONObject("fields")
            val a = Announce.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("tcpPort"), a.tcpPort)
            assertEquals(f.getInt("os"), a.os)
            assertEquals(f.getString("serverId"), a.serverId.toHex())
            assertEquals(f.getString("name"), a.name)
            assertEquals(f.getString("appVersion"), a.appVersion)
            assertEquals(v.getString("hex"), a.encode().toHex())
        }
        vec("pair_fail").let { v ->
            val f = v.getJSONObject("fields")
            val p = PairFail.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("attempts"), p.attempts)
            assertEquals(f.getString("message"), p.message)
        }
        vec("error").let { v ->
            val f = v.getJSONObject("fields")
            val e = ErrorMsg.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("code"), e.code)
            assertEquals(f.getString("message"), e.message)
        }
    }

    @Test
    fun screenMessages() {
        vec("pantalla_pedir").let { v ->
            val f = v.getJSONObject("fields")
            val m = ScreenStartMsg(f.getInt("maxW"), f.getInt("maxH"), f.getInt("fps"), f.getInt("quality"), f.getInt("flags"))
            assertEquals(v.getString("hex"), m.encode().toHex())
            val back = ScreenStartMsg.decode(v.getString("hex").hexToBytes())
            assertEquals(2560, back.maxW)
            assertEquals(80, back.quality)
        }
        vec("pantalla_acuse").let { v ->
            val frame = v.getJSONObject("fields").getLong("frame")
            assertEquals(v.getString("hex"), U32.encode(frame.toInt()).toHex())
        }
        vec("pantalla_formato").let { v ->
            val f = v.getJSONObject("fields")
            val m = ScreenFormat.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("stream"), m.stream)
            assertEquals(f.getInt("w"), m.w)
            assertEquals(f.getInt("h"), m.h)
            assertEquals(f.getInt("tile"), m.tile)
            assertEquals(f.getInt("scale"), m.scale)
            assertEquals(f.getInt("method"), m.method)
            assertEquals(f.getInt("srcX"), m.srcX)
            assertEquals(f.getInt("srcY"), m.srcY)
            assertEquals(f.getInt("srcW"), m.srcW)
            assertEquals(f.getInt("srcH"), m.srcH)
            assertEquals(v.getString("hex"), m.encode().toHex())
        }
        for (name in listOf("pantalla_mosaico_jpeg", "pantalla_mosaico_solido")) {
            val v = vec(name)
            val f = v.getJSONObject("fields")
            val m = ScreenTile.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("stream"), m.stream)
            assertEquals(f.getInt("frame"), m.frame)
            assertEquals(f.getInt("x"), m.x)
            assertEquals(f.getInt("y"), m.y)
            assertEquals(f.getInt("w"), m.w)
            assertEquals(f.getInt("h"), m.h)
            assertEquals(f.getInt("kind"), m.kind)
            assertEquals(f.getString("data"), m.data().toHex())
            assertEquals(v.getString("hex"), m.encode().toHex())
            if (m.kind == Wire.TILE_SOLID) assertEquals(0xFF336699.toInt(), m.solidColor)
        }
        vec("pantalla_cuadro").let { v ->
            val f = v.getJSONObject("fields")
            val m = ScreenFrameMsg.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("stream"), m.stream)
            assertEquals(f.getInt("frame"), m.frame)
            assertEquals(f.getInt("tiles"), m.tiles)
            assertEquals(f.getInt("cursorX"), m.cursorX)
            assertEquals(f.getInt("cursorY"), m.cursorY)
            assertEquals(f.getInt("flags"), m.flags)
            assertTrue(m.cursorVisible)
            assertEquals(v.getString("hex"), m.encode().toHex())
        }
        vec("pantalla_estado").let { v ->
            val f = v.getJSONObject("fields")
            val m = ScreenStatus.decode(v.getString("hex").hexToBytes())
            assertEquals(f.getInt("code"), m.code)
            assertEquals(f.getString("message"), m.message)
            assertEquals(v.getString("hex"), m.encode().toHex())
        }
    }

    @Test
    fun rejectsMalformed() {
        val bad = listOf(
            { ServerHello.decode("44504c5201".hexToBytes()) },
            { ServerHello.decode("58585858010000".hexToBytes()) },
            { Welcome.decode("0102".hexToBytes()) },
            { PenSample.decodeBatch("e803000000".hexToBytes()) },
            { PenSample.decodeBatch("e803000041".hexToBytes()) },
            { TouchFrame.decode("4d00000040e20100020a006400c8002800".hexToBytes()) },
            { Announce.decode("44504c440101".hexToBytes()) },
            { MessageReader(ByteArrayInputStream("00000000".hexToBytes() + byteArrayOf(0))).read() },
            { MessageReader(ByteArrayInputStream("ffffff7f20".hexToBytes())).read() },
            // pantalla: formato sin tamaño, mosaico vacío, sólido sin color, JPEG sin datos, cuadro corto
            { ScreenFormat.decode(ScreenFormat(1, 0, 10, 256, 1, 0, 0, 0, 10, 10).encode()) },
            { ScreenTile.decode(ScreenTile.of(1, 1, 0, 0, 0, 16, Wire.TILE_JPEG, byteArrayOf(1)).encode()) },
            { ScreenTile.decode(ScreenTile.of(1, 1, 0, 0, 16, 16, Wire.TILE_SOLID, byteArrayOf(1, 2, 3)).encode()) },
            { ScreenTile.decode(ScreenTile.of(1, 1, 0, 0, 16, 16, Wire.TILE_JPEG, ByteArray(0)).encode()) },
            { ScreenFrameMsg.decode("0100000002000000".hexToBytes()) },
        )
        for ((i, f) in bad.withIndex()) {
            try {
                f()
                fail("el caso $i debía fallar")
            } catch (e: ProtocolException) {
                // bien
            } catch (e: java.io.EOFException) {
                // bien
            }
        }
    }

    @Test
    fun longStringsAreTruncatedOnCharBoundary() {
        val s = "ñ".repeat(600) // 1200 bytes
        val enc = Str.encode(s)
        val back = Str.decode(enc)
        assertTrue(back.length <= 512)
        assertTrue(back.all { it == 'ñ' })
    }
}
