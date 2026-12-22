package com.dopler.tableta

import com.dopler.tableta.net.Discovery
import com.dopler.tableta.net.FoundPc
import com.dopler.tableta.net.Frames
import com.dopler.tableta.net.Wire
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** La PC por el cable USB (127.0.0.1, lo que deja `adb reverse`). */
class DiscoveryTest {

    /** Una «PC» que solo saluda, como Dopler en la PC al otro lado del cable. */
    private fun fakePc(port: Int): ServerSocket {
        val name = "PC por cable".toByteArray()
        val ver = "1.1.0".toByteArray()
        val hello = Wire.MAGIC.toByteArray() + byteArrayOf(Wire.VERSION.toByte(), 0) + ByteArray(16) { 3 } +
            byteArrayOf(name.size.toByte(), 0) + name + byteArrayOf(Wire.OS_WINDOWS.toByte()) +
            byteArrayOf(ver.size.toByte(), 0) + ver + ByteArray(32)
        val frame = Frames.frame(Wire.MSG_SERVER_HELLO, hello)
        val ss = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching { c.use { it.getOutputStream().write(frame) } }
            }
        }
        return ss
    }

    private fun waitList(q: LinkedBlockingQueue<List<FoundPc>>, timeoutMs: Long, what: String, ok: (List<FoundPc>) -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) fail(what)
            val list = q.poll(left, TimeUnit.MILLISECONDS) ?: fail(what)
            if (ok(list as List<FoundPc>)) return
        }
    }

    @Test
    fun cableShowsUpAtOnceAndGoesAwayWhenUnplugged() {
        val port = ServerSocket(0).use { it.localPort }
        val lists = LinkedBlockingQueue<List<FoundPc>>()
        val d = Discovery({ lists += it }, usbPort = port, targets = { emptyList() })
        d.start()
        try {
            Thread.sleep(200) // sin cable todavía: la primera prueba falla
            val pc = fakePc(port)
            val t0 = System.nanoTime()
            d.probeUsbNow() // como cuando Android avisa que se conectó el cable
            waitList(lists, 2000, "no apareció la PC por el cable") { l -> l.any { it.usb && it.name == "PC por cable" && it.host == "127.0.0.1" } }
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("tardó $ms ms en aparecer", ms < 600)

            pc.close() // se desconecta el cable
            val t1 = System.nanoTime()
            waitList(lists, 4000, "la PC del cable no desapareció") { l -> l.none { it.usb } }
            val gone = (System.nanoTime() - t1) / 1_000_000
            assertTrue("tardó $gone ms en desaparecer", gone < 3000)
        } finally {
            d.stop()
        }
    }
}
