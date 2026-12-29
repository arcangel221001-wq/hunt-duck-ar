package com.doppel.tableta.net

import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Guarda los tokens de emparejamiento por PC. */
interface TokenStore {
    fun get(serverId: ByteArray): ByteArray?
    fun put(serverId: ByteArray, token: ByteArray)
}

/** Datos de la tableta que se mandan en HELLO. */
class DeviceInfo(
    val deviceId: ByteArray,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val widthMm: Float,
    val heightMm: Float,
    val refreshHz: Float,
    val stylus: Boolean,
)

/** Permite (en Android) atar los sockets a la red Wi-Fi correcta. */
interface SocketBinder {
    fun bind(socket: Socket, target: InetAddress)
    fun bind(socket: DatagramSocket, target: InetAddress)
}

class SessionInfo(
    val serverName: String,
    val serverId: ByteArray,
    val os: Int,
    val appVersion: String,
    val local: Boolean,
    val udpOffered: Boolean,
    val nativePressure: Boolean,
    val touch: Boolean,
    /** La PC puede mandar su pantalla. */
    val screen: Boolean,
    monitors: List<Monitor>,
    selected: Int,
) {
    @Volatile var monitors: List<Monitor> = monitors
    @Volatile var selected: Int = selected
    val serverKey: String get() = serverId.toHex()
}

/**
 * Una sesión con la PC. Un hilo hace el saludo y luego lee; otro hilo envía.
 * Lápiz y tacto viajan por UDP (con redundancia) cuando la PC lo confirma y,
 * siempre, por TCP como respaldo; la PC descarta las copias por su índice.
 */
class Connection(
    val host: String,
    val port: Int,
    private val device: DeviceInfo,
    private val tokens: TokenStore,
    private val listener: Listener,
    private val options: Options = Options(),
) {
    class Options(
        val useUdp: Boolean = true,
        val connectTimeoutMs: Int = 3000,
        /** Muestras anteriores que repite cada datagrama de lápiz. */
        val udpRedundancy: Int = 4,
        val binder: SocketBinder? = null,
        /** Se llama al iniciar cada hilo (en Android sube su prioridad). */
        val threadSetup: ((String) -> Unit)? = null,
    )

    sealed class Status {
        object Connecting : Status()
        class NeedPin(val serverName: String, val attemptsLeft: Int, val error: String?) : Status()
        class Connected(val session: SessionInfo) : Status()
        class Closed(val reason: String, val retry: Boolean, val userInitiated: Boolean) : Status()
    }

    /** Recibe la pantalla de la PC (se llama desde el hilo de red). */
    interface ScreenSink {
        fun onScreenFormat(f: ScreenFormat)
        fun onScreenTile(t: ScreenTile)
        fun onScreenFrame(f: ScreenFrameMsg)
        fun onScreenStatus(s: ScreenStatus)
    }

    /** A quién se entregan los mensajes de pantalla (null: se ignoran). */
    @Volatile var screenSink: ScreenSink? = null

    interface Listener {
        fun onStatus(conn: Connection, status: Status)
        fun onScreens(conn: Connection, selected: Int, monitors: List<Monitor>) {}
        fun onNotice(conn: Connection, message: String) {}
        fun onStats(conn: Connection, rttUs: Int, udp: Boolean) {}
    }

    private sealed class Out {
        class Pen(val samples: List<PenSample>) : Out()
        class Touch(val frame: TouchFrame) : Out()
        class Raw(val type: Int, val payload: ByteArray) : Out()
        object Bye : Out()
    }

    private class Fatal(val reason: String, val retry: Boolean) : Exception(reason)

    private val queue = LinkedBlockingQueue<Out>(QUEUE_CAPACITY)
    private val closed = AtomicBoolean(false)
    private val writeLock = Any()

    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var udp: DatagramSocket? = null
    @Volatile private var udpToken = ByteArray(8)
    @Volatile private var udpConfirmed = false
    @Volatile private var udpBroken = false
    @Volatile private var acceptInput = false
    @Volatile private var sender: Thread? = null
    @Volatile private var lastNotice: String? = null
    @Volatile private var lastNoticeAt = 0L
    private val pingSent = LongArray(8)

    @Volatile var session: SessionInfo? = null
        private set
    @Volatile var rttUs: Int = 0
        private set
    val connected: Boolean get() = acceptInput && !closed.get()
    val udpActive: Boolean get() = udp != null && udpConfirmed && !udpBroken
    val isLocal: Boolean get() = isLoopback(host)

    fun start() {
        thread(name = "doppel-red", isDaemon = true) { runSession() }
    }

    // ------------------------------------------------------------------
    // Envío (desde cualquier hilo; nunca bloquea)

    fun sendPen(samples: List<PenSample>) {
        if (acceptInput && samples.isNotEmpty()) queue.offer(Out.Pen(samples))
    }

    fun sendTouch(frame: TouchFrame) {
        if (acceptInput) queue.offer(Out.Touch(frame))
    }

    fun sendKeys(action: Int, chord: String) {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_KEYS, KeysMsg(action, chord).encode()))
    }

    fun sendMouse(m: MouseMsg) {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_MOUSE, m.encode()))
    }

    fun sendConfig(c: ConfigMsg) {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_CONFIG, c.encode()))
    }

    /** Pide la pantalla de la PC (o cambia el tamaño o la calidad). */
    fun startScreen(m: ScreenStartMsg) {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_SCREEN_START, m.encode()))
    }

    fun stopScreen() {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_SCREEN_STOP, Frames.EMPTY))
    }

    /** El cuadro [frame] ya está en pantalla: la PC puede mandar más. */
    fun ackScreen(frame: Int) {
        if (acceptInput) queue.offer(Out.Raw(Wire.MSG_SCREEN_ACK, U32.encode(frame)))
    }

    /** Envía el PIN que el usuario escribió (durante el emparejamiento). */
    fun submitPin(pin: String) {
        thread(name = "doppel-pin", isDaemon = true) {
            try {
                write(Frames.frame(Wire.MSG_PAIR, Str.encode(pin.filter { it.isDigit() })))
            } catch (e: IOException) {
                finish("No se pudo enviar el PIN: se perdió la conexión.", retry = true)
            }
        }
    }

    /**
     * El usuario pidió cerrar. Se marca antes de mandar BYE: la PC cierra en
     * cuanto lo recibe, y si el hilo lector ve ese cierre antes que el de envío,
     * no debe informarlo como «la PC cerró la conexión» (ni reintentar).
     */
    @Volatile private var userClosing = false

    /** Cierra la sesión avisando a la PC (suelta lápiz, dedos y teclas allá). */
    fun close() {
        if (closed.get()) return
        userClosing = true
        if (acceptInput && queue.offer(Out.Bye)) {
            // Por si el envío está trabado: cerrar de todos modos.
            thread(name = "doppel-cierre", isDaemon = true) {
                Thread.sleep(700)
                finish("Desconectado.", retry = false, user = true)
            }
        } else {
            finish("Desconectado.", retry = false, user = true)
        }
    }

    // ------------------------------------------------------------------
    // Saludo y lectura

    private fun runSession() {
        options.threadSetup?.invoke("red")
        var serverName = host
        var lastPairFail: String? = null
        var handshakeDone = false
        var gotHello = false
        try {
            listener.onStatus(this, Status.Connecting)
            val addr = try {
                InetAddress.getByName(host)
            } catch (e: UnknownHostException) {
                throw Fatal("No se encontró la dirección «$host».", retry = false)
            }
            val s = Socket()
            options.binder?.let { b -> runCatching { b.bind(s, addr) } }
            s.tcpNoDelay = true
            runCatching { s.trafficClass = TOS_LOW_DELAY }
            socket = s
            if (closed.get()) return
            s.connect(InetSocketAddress(addr, port), options.connectTimeoutMs)
            s.soTimeout = HANDSHAKE_TIMEOUT_MS
            out = s.getOutputStream()
            val reader = MessageReader(BufferedInputStream(s.getInputStream(), 64 * 1024))

            val sh = try {
                val first = reader.read()
                if (first.type != Wire.MSG_SERVER_HELLO) throw ProtocolException("saludo inesperado (${first.type})")
                ServerHello.decode(first.payload)
            } catch (e: OldProgramException) {
                throw Fatal(
                    if (e.oldName == "Dopler") {
                        "En $host sigue abierto «Dopler», el nombre anterior de Doppel. Abre Doppel en la PC: al abrirse, cierra al viejo."
                    } else {
                        "En $host está abierto el programa viejo «${e.oldName}». Ciérralo y abre Doppel en la PC."
                    },
                    retry = false,
                )
            } catch (e: ProtocolException) {
                throw Fatal("En $host respondió un programa que no es Doppel. Ciérralo y abre Doppel en la PC.", retry = false)
            }
            gotHello = true
            serverName = sh.name.ifBlank { host }
            if (sh.version != Wire.VERSION) {
                throw Fatal(
                    "La PC tiene otra versión de Doppel (protocolo v${sh.version}, esta app usa v${Wire.VERSION}). Actualiza la app o el programa de la PC.",
                    retry = false,
                )
            }

            val token = tokens.get(sh.serverId)
            val hello = Hello(
                deviceId = device.deviceId,
                name = device.name,
                widthPx = device.widthPx,
                heightPx = device.heightPx,
                widthMm = device.widthMm,
                heightMm = device.heightMm,
                refreshHz = device.refreshHz,
                caps = (if (device.stylus) Wire.CAP_STYLUS else 0) or (if (options.useUdp) Wire.CAP_UDP else 0),
                authKind = if (token != null) 1 else 0,
                hmac = if (token != null) Auth.mac(token, sh.nonce, device.deviceId) else ByteArray(32),
            )
            write(Frames.frame(Wire.MSG_HELLO, hello.encode()))

            var welcome: Welcome? = null
            while (welcome == null) {
                val m = reader.read()
                when (m.type) {
                    Wire.MSG_PAIR_NEEDED -> {
                        val attempts = if (m.payload.isNotEmpty()) m.payload[0].toInt() and 0xFF else 3
                        s.soTimeout = PAIR_TIMEOUT_MS
                        listener.onStatus(this, Status.NeedPin(serverName, attempts, null))
                    }
                    Wire.MSG_PAIR_FAIL -> {
                        val f = PairFail.decode(m.payload)
                        lastPairFail = f.message
                        if (f.attempts > 0) listener.onStatus(this, Status.NeedPin(serverName, f.attempts, f.message))
                    }
                    Wire.MSG_PAIRED -> {
                        if (m.payload.size >= 32) tokens.put(sh.serverId, m.payload.copyOf(32))
                        lastPairFail = null
                        s.soTimeout = HANDSHAKE_TIMEOUT_MS
                    }
                    Wire.MSG_WELCOME -> welcome = Welcome.decode(m.payload)
                    Wire.MSG_ERROR -> {
                        val e = ErrorMsg.decode(m.payload)
                        throw Fatal(e.message.ifBlank { "La PC rechazó la conexión." }, retry = e.code == Wire.ERR_BUSY)
                    }
                    Wire.MSG_NOTICE -> listener.onNotice(this, Str.decode(m.payload))
                }
            }

            val w = welcome
            udpToken = w.udpToken
            if (options.useUdp && w.udpPort != 0 && !w.local) {
                runCatching {
                    val u = DatagramSocket()
                    options.binder?.let { b -> runCatching { b.bind(u, addr) } }
                    runCatching { u.trafficClass = TOS_LOW_DELAY }
                    u.connect(addr, w.udpPort)
                    udp = u
                }
            }
            val info = SessionInfo(
                serverName = serverName,
                serverId = sh.serverId,
                os = sh.os,
                appVersion = sh.appVersion,
                local = w.local,
                udpOffered = w.udpPort != 0,
                nativePressure = w.nativePressure,
                touch = w.touch,
                screen = w.screen,
                monitors = w.monitors,
                selected = w.selected,
            )
            session = info
            s.soTimeout = READ_TIMEOUT_MS
            handshakeDone = true
            if (closed.get()) return
            acceptInput = true
            sender = Sender().also { it.start() }
            listener.onStatus(this, Status.Connected(info))

            readLoop(reader)
        } catch (e: Fatal) {
            finish(e.reason, e.retry)
        } catch (e: EOFException) {
            when {
                lastPairFail != null -> finish(lastPairFail, retry = false)
                recentNotice() != null -> finish(recentNotice()!!, retry = false)
                !gotHello && isLocal -> finish("El cable USB está listo, pero el programa Doppel no está abierto en la PC.", retry = true)
                handshakeDone -> finish("La PC cerró la conexión.", retry = true)
                else -> finish("La PC cerró la conexión durante el saludo.", retry = true)
            }
        } catch (e: SocketTimeoutException) {
            finish(
                when {
                    handshakeDone -> "La PC dejó de responder."
                    gotHello -> "La PC no terminó el saludo a tiempo."
                    else -> "La PC $host no respondió (tiempo agotado). Revisa la red Wi-Fi y el firewall de la PC."
                },
                retry = true,
            )
        } catch (e: ConnectException) {
            finish(
                if (isLocal) "No responde el programa de la PC por USB. Revisa el cable, la depuración USB y que Doppel esté abierto en la PC."
                else "La PC $host no responde en el puerto $port. Abre Doppel en la PC y revisa que ambas estén en la misma red.",
                retry = true,
            )
        } catch (e: NoRouteToHostException) {
            finish("No hay ruta hacia $host. ¿La tableta está en la misma red que la PC?", retry = true)
        } catch (e: ProtocolException) {
            finish("Respuesta inválida de la PC: ${e.message}", retry = false)
        } catch (e: IOException) {
            finish(
                recentNotice() ?: if (handshakeDone) "Se perdió la conexión con la PC." else "No se pudo conectar con $host: ${e.message ?: "error de red"}",
                retry = recentNotice() == null,
            )
        } catch (e: RuntimeException) {
            finish("Error interno: ${e.message ?: e.javaClass.simpleName}", retry = false)
        }
    }

    private fun recentNotice(): String? =
        lastNotice?.takeIf { System.nanoTime() - lastNoticeAt < 3_000_000_000L }

    private fun readLoop(reader: MessageReader) {
        while (!closed.get()) {
            val m = reader.read()
            when (m.type) {
                Wire.MSG_PONG -> {
                    val seq = U32.decode(m.payload)
                    val sent = pingSent[seq and 7]
                    if (sent != 0L) {
                        rttUs = ((System.nanoTime() - sent) / 1000).coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
                        listener.onStats(this, rttUs, udpActive)
                    }
                }
                Wire.MSG_UDP_OK -> {
                    udpConfirmed = true
                    listener.onStats(this, rttUs, udpActive)
                }
                Wire.MSG_SCREENS -> {
                    val sc = Screens.decode(m.payload)
                    session?.let {
                        it.monitors = sc.monitors
                        it.selected = sc.selected
                    }
                    listener.onScreens(this, sc.selected, sc.monitors)
                }
                Wire.MSG_SCREEN_TILE -> screenSink?.onScreenTile(ScreenTile.decode(m.payload))
                Wire.MSG_SCREEN_FRAME -> screenSink?.onScreenFrame(ScreenFrameMsg.decode(m.payload))
                Wire.MSG_SCREEN_FORMAT -> screenSink?.onScreenFormat(ScreenFormat.decode(m.payload))
                Wire.MSG_SCREEN_STATUS -> screenSink?.onScreenStatus(ScreenStatus.decode(m.payload))
                Wire.MSG_NOTICE -> {
                    val msg = Str.decode(m.payload)
                    lastNotice = msg
                    lastNoticeAt = System.nanoTime()
                    listener.onNotice(this, msg)
                }
                Wire.MSG_ERROR -> {
                    val e = ErrorMsg.decode(m.payload)
                    throw Fatal(e.message, retry = e.code == Wire.ERR_BUSY)
                }
            }
        }
    }

    private fun write(frame: ByteArray, len: Int = frame.size) {
        val o = out ?: throw IOException("sin conexión")
        synchronized(writeLock) { o.write(frame, 0, len) }
    }

    private fun finish(reason: String, retry: Boolean, user: Boolean = false) {
        if (!closed.compareAndSet(false, true)) return
        acceptInput = false
        sender?.interrupt()
        runCatching { socket?.close() }
        runCatching { udp?.close() }
        queue.clear()
        val status = if (userClosing) Status.Closed("Desconectado.", retry = false, userInitiated = true)
        else Status.Closed(reason, retry, user)
        listener.onStatus(this, status)
    }

    // ------------------------------------------------------------------
    // Hilo de envío

    private inner class Sender : Thread("doppel-envio") {
        private val tcp = Enc(4096)
        private val scratch = Enc(1024)
        private val ring = ArrayDeque<PenSample>(RING)
        private var lastPen: PenSample? = null
        private var lastPenSentAt = 0L
        private var penTailAt = 0L
        private val tcpPen = ArrayList<PenSample>(256)
        private var tcpFlushAt = 0L
        private var lastTouch: TouchFrame? = null
        private var lastTouchBytes: ByteArray? = null
        private var lastTouchSentAt = 0L
        private var touchTailAt = 0L
        /** Copias TCP pendientes de cada cuadro táctil, en orden (no solo el último: un toque rápido son dos cuadros). */
        private val tcpTouch = ArrayList<ByteArray>()
        private var pingSeq = 0
        private var nextPingAt = 0L
        private var nextProbeAt = 0L
        private var udpErrors = 0

        init {
            isDaemon = true
        }

        override fun run() {
            options.threadSetup?.invoke("envio")
            val start = System.nanoTime()
            nextPingAt = start
            nextProbeAt = start
            try {
                while (!closed.get()) {
                    val now = System.nanoTime()
                    val wait = nextDeadline(now) - now
                    val item = if (wait > 0) queue.poll(wait, TimeUnit.NANOSECONDS) else queue.poll()
                    if (item != null) {
                        if (!handle(item)) return
                        while (true) {
                            val more = queue.poll() ?: break
                            if (!handle(more)) return
                        }
                    }
                    val t = System.nanoTime()
                    flushCopies(t, force = !udpActive)
                    timers(t)
                    commit()
                }
            } catch (e: InterruptedException) {
                // cierre normal
            } catch (e: IOException) {
                finish(recentNotice() ?: "Se perdió la conexión con la PC.", retry = recentNotice() == null)
            }
        }

        private fun nextDeadline(now: Long): Long {
            var d = nextPingAt
            if (udp != null && !udpConfirmed && !udpBroken) d = minOf(d, nextProbeAt)
            if (tcpFlushAt != 0L) d = minOf(d, tcpFlushAt)
            if (penTailAt != 0L) d = minOf(d, penTailAt)
            if (touchTailAt != 0L) d = minOf(d, touchTailAt)
            if (lastPen?.inRange == true) d = minOf(d, lastPenSentAt + KEEPALIVE_NS)
            if (lastTouch?.contacts?.isNotEmpty() == true) d = minOf(d, lastTouchSentAt + KEEPALIVE_NS)
            return maxOf(d, now)
        }

        /** Devuelve false si la sesión terminó. */
        private fun handle(item: Out): Boolean {
            val now = System.nanoTime()
            when (item) {
                is Out.Pen -> {
                    for (s in item.samples) {
                        ring.addLast(s)
                        if (ring.size > RING) ring.removeFirst()
                    }
                    val last = item.samples.last()
                    lastPen = last
                    lastPenSentAt = now
                    if (udpActive) sendUdpPen()
                    tcpPen.addAll(item.samples)
                    if (tcpPen.size > MAX_TCP_PENDING) tcpPen.subList(0, tcpPen.size - MAX_TCP_PENDING).clear()
                    if (tcpFlushAt == 0L) tcpFlushAt = now + TCP_COPY_DELAY_NS
                    penTailAt = if (!last.inRange) now + TAIL_RESEND_NS else 0L
                }
                is Out.Touch -> {
                    val bytes = item.frame.encode()
                    lastTouch = item.frame
                    lastTouchBytes = bytes
                    lastTouchSentAt = now
                    if (udpActive) sendUdp(Wire.UDP_TOUCH, bytes)
                    tcpTouch.add(bytes)
                    if (tcpTouch.size > MAX_TCP_PENDING_TOUCH) tcpTouch.removeAt(0)
                    if (tcpFlushAt == 0L) tcpFlushAt = now + TCP_COPY_DELAY_NS
                    touchTailAt = if (item.frame.contacts.isEmpty()) now + TAIL_RESEND_NS else 0L
                }
                is Out.Raw -> {
                    // Mantener el orden respecto al lápiz y el tacto pendientes.
                    flushCopies(now, force = true)
                    frame(item.type, item.payload)
                }
                Out.Bye -> {
                    flushCopies(now, force = true)
                    frame(Wire.MSG_BYE, Frames.EMPTY)
                    commit()
                    finish("Desconectado.", retry = false, user = true)
                    return false
                }
            }
            return true
        }

        private fun flushCopies(now: Long, force: Boolean) {
            if (tcpPen.isEmpty() && tcpTouch.isEmpty()) return
            if (!force && now < tcpFlushAt) return
            var i = 0
            while (i < tcpPen.size) {
                var j = i + 1
                while (j < tcpPen.size && j - i < Wire.MAX_PEN_BATCH && tcpPen[j].index == tcpPen[j - 1].index + 1) j++
                frame(Wire.MSG_PEN, PenSample.encodeBatch(tcpPen, i, j, scratch))
                i = j
            }
            tcpPen.clear()
            for (b in tcpTouch) frame(Wire.MSG_TOUCH, b)
            tcpTouch.clear()
            tcpFlushAt = 0L
        }

        private fun timers(now: Long) {
            val lp = lastPen
            if (lp != null && lp.inRange && now - lastPenSentAt >= KEEPALIVE_NS) {
                // Repetir el estado actual (mismos índices): la PC solo renueva su vigilancia.
                if (udpActive) sendUdpPen()
                val (from, to) = tailRun()
                if (to > from) frame(Wire.MSG_PEN, PenSample.encodeBatch(ring, from, to, scratch))
                lastPenSentAt = now
            }
            if (penTailAt != 0L && now >= penTailAt) {
                if (udpActive) sendUdpPen()
                penTailAt = 0L
            }
            val lt = lastTouch
            val ltb = lastTouchBytes
            if (lt != null && ltb != null && lt.contacts.isNotEmpty() && now - lastTouchSentAt >= KEEPALIVE_NS) {
                if (udpActive) sendUdp(Wire.UDP_TOUCH, ltb)
                frame(Wire.MSG_TOUCH, ltb)
                lastTouchSentAt = now
            }
            if (touchTailAt != 0L && now >= touchTailAt) {
                if (udpActive && ltb != null) sendUdp(Wire.UDP_TOUCH, ltb)
                touchTailAt = 0L
            }
            if (now >= nextPingAt) {
                pingSeq++
                pingSent[pingSeq and 7] = now
                frame(Wire.MSG_PING, PingMsg(pingSeq, rttUs).encode())
                nextPingAt = now + PING_INTERVAL_NS
            }
            if (udp != null && !udpConfirmed && !udpBroken && now >= nextProbeAt) {
                sendUdp(Wire.UDP_PROBE, Frames.EMPTY)
                nextProbeAt = now + PROBE_INTERVAL_NS
            }
        }

        /** Las últimas muestras consecutivas del anillo (para redundancia). */
        private fun tailRun(): Pair<Int, Int> {
            val n = ring.size
            if (n == 0) return 0 to 0
            var k = 1
            val limit = maxOf(1, options.udpRedundancy)
            while (k < limit && k < n && ring[n - 1 - k].index == ring[n - k].index - 1) k++
            return (n - k) to n
        }

        private fun sendUdpPen() {
            val (from, to) = tailRun()
            if (to > from) sendUdp(Wire.UDP_PEN, PenSample.encodeBatch(ring, from, to, scratch))
        }

        private fun sendUdp(kind: Int, payload: ByteArray) {
            val u = udp ?: return
            try {
                val b = Udp.encode(kind, udpToken, payload)
                u.send(DatagramPacket(b, b.size))
                udpErrors = 0
            } catch (e: IOException) {
                if (++udpErrors >= 20) udpBroken = true // la red no deja pasar UDP: seguir solo por TCP
            }
        }

        private fun frame(type: Int, payload: ByteArray) {
            val n = 1 + payload.size
            tcp.u32(n).u8(type).raw(payload)
        }

        private fun commit() {
            if (tcp.size == 0) return
            write(tcp.buf, tcp.size)
            tcp.reset()
        }
    }

    companion object {
        const val HANDSHAKE_TIMEOUT_MS = 10_000
        const val PAIR_TIMEOUT_MS = 200_000
        const val READ_TIMEOUT_MS = 5_000
        const val TOS_LOW_DELAY = 0xB8 // DSCP EF: cola de voz en Wi-Fi (WMM)
        const val QUEUE_CAPACITY = 4096
        const val RING = 64
        const val MAX_TCP_PENDING = 1024
        const val MAX_TCP_PENDING_TOUCH = 128
        const val KEEPALIVE_NS = 100_000_000L
        const val TCP_COPY_DELAY_NS = 12_000_000L
        const val TAIL_RESEND_NS = 25_000_000L
        const val PING_INTERVAL_NS = 1_000_000_000L
        const val PROBE_INTERVAL_NS = 250_000_000L

        fun isLoopback(host: String): Boolean =
            host == "localhost" || host.startsWith("127.") || host == "::1"
    }
}
