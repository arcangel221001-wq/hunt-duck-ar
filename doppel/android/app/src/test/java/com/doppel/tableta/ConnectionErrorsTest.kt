package com.doppel.tableta

import com.doppel.tableta.net.Connection
import com.doppel.tableta.net.DeviceInfo
import com.doppel.tableta.net.Frames
import com.doppel.tableta.net.TokenStore
import com.doppel.tableta.net.Wire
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
 * Mensajes cuando en el puerto de Doppel responde otra cosa: el programa con un
 * nombre anterior («Dopler» o «Trazo», con otra firma) u otro programa cualquiera.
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

    /** Saludo como el del programa de la PC con un nombre anterior: misma forma, otra firma. */
    private fun oldHello(magic: String) =
        Frames.frame(
            Wire.MSG_SERVER_HELLO,
            magic.toByteArray() + byteArrayOf(1, 0) + ByteArray(16) + byteArrayOf(2, 0) + "PC".toByteArray() +
                byteArrayOf(1, 5, 0) + "1.3.0".toByteArray() + ByteArray(32),
        )

    @Test
    fun oldDoplerProgramIsExplained() {
        val closed = closeReason(oldHello("DPLR"))
        assertTrue(closed.reason, closed.reason.contains("«Dopler», el nombre anterior de Doppel") && closed.reason.contains("Abre Doppel en la PC"))
        assertFalse("no tiene caso reintentar solo", closed.retry)
    }

    @Test
    fun oldTrazoProgramIsExplained() {
        val closed = closeReason(oldHello("TRZO"))
        assertTrue(closed.reason, closed.reason.contains("programa viejo «Trazo»") && closed.reason.contains("abre Doppel en la PC"))
        assertFalse("no tiene caso reintentar solo", closed.retry)
    }

    @Test
    fun otherProgramOnThePortIsExplained() {
        val closed = closeReason("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray())
        assertTrue(closed.reason, closed.reason.contains("no es Doppel"))
    }
}
