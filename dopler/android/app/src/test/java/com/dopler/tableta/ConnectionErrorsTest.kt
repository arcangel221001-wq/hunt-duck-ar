package com.dopler.tableta

import com.dopler.tableta.net.Connection
import com.dopler.tableta.net.DeviceInfo
import com.dopler.tableta.net.Frames
import com.dopler.tableta.net.TokenStore
import com.dopler.tableta.net.Wire
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Mensajes cuando en el puerto de Dopler responde otra cosa: el programa viejo
 * («Trazo», con otra firma) u otro programa cualquiera.
 */
class ConnectionErrorsTest {
    private val tokens = object : TokenStore {
        override fun get(serverId: ByteArray): ByteArray? = null
        override fun put(serverId: ByteArray, token: ByteArray) {}
    }
    private val device = DeviceInfo(ByteArray(16) { 3 }, "Tableta", 2560, 1600, 249f, 155f, 120f, true)

    /** Abre un servidor que responde `reply` y devuelve el motivo con el que se cierra la conexión. */
    private fun closeReason(reply: ByteArray): Connection.Status.Closed {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { ss ->
            thread(isDaemon = true) {
                runCatching {
                    ss.accept().use { s ->
                        s.getOutputStream().write(reply)
                        s.getOutputStream().flush()
                        Thread.sleep(3000)
                    }
                }
            }
            val q = LinkedBlockingQueue<Connection.Status>()
            val listener = object : Connection.Listener {
                override fun onStatus(conn: Connection, status: Connection.Status) {
                    q += status
                }
            }
            val conn = Connection("127.0.0.1", ss.localPort, device, tokens, listener, Connection.Options(useUdp = false))
            conn.start()
            try {
                while (true) {
                    val s = q.poll(8, TimeUnit.SECONDS) ?: throw AssertionError("la conexión no se cerró")
                    if (s is Connection.Status.Closed) return s
                    if (s is Connection.Status.Connected) fail("no debía conectar")
                }
            } finally {
                conn.close()
            }
        }
    }

    @Test
    fun oldTrazoProgramIsExplained() {
        // Saludo como el del programa viejo: misma forma, firma «TRZO».
        val hello = "TRZO".toByteArray() + byteArrayOf(1, 0) + ByteArray(16) + byteArrayOf(2, 0) + "PC".toByteArray() +
            byteArrayOf(1, 5, 0) + "1.0.0".toByteArray() + ByteArray(32)
        val closed = closeReason(Frames.frame(Wire.MSG_SERVER_HELLO, hello))
        assertTrue(closed.reason, closed.reason.contains("no es Dopler") && closed.reason.contains("Trazo"))
        assertFalse("no tiene caso reintentar solo", closed.retry)
    }

    @Test
    fun otherProgramOnThePortIsExplained() {
        val closed = closeReason("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray())
        assertTrue(closed.reason, closed.reason.contains("no es Dopler"))
    }
}
