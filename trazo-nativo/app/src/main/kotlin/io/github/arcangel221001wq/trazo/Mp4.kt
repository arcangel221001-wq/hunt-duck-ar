package io.github.arcangel221001wq.trazo

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt

/** Lo que guarda los cuadros de una animación, en orden, en un archivo. */
internal interface FilmFile : Closeable {
    /** Agrega un cuadro ([px]: RGBA premultiplicado, la fila 0 arriba) que se ve por [ticks] tiempos. */
    fun add(px: ByteBuffer, ticks: Int)
    /** Ya no hay más: termina de escribir. */
    fun finish()
}

/** Un video MP4 (H.264, sin sonido) de [w] × [h] px (ver [size]), a [fps] cuadros por segundo. Lo transparente queda blanco. */
internal class Mp4(file: File, private val w: Int, private val h: Int, private val fps: Int) : FilmFile {
    /** Cuántas veces va cada cuadro: con menos de 24 por segundo, hay programas y redes que no toman el video. */
    private val each = (LEAST + fps - 1) / fps
    private val codec: MediaCodec = start()
    private val muxer = try { MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) } catch (x: Exception) { codec.release(); throw x }
    private var track = -1
    private val info = MediaCodec.BufferInfo()
    private var count = 0L
    private val y = ByteArray(w * h)
    private val u = ByteArray(w * h / 4)
    private val v = ByteArray(w * h / 4)

    /** Prende el primer codificador que pueda con el tamaño, empezando por el que prefiere la tableta. */
    private fun start(): MediaCodec {
        val rate = fps * each
        for ((name, can) in encoders()) {
            if (!can.isSizeSupported(w, h)) continue
            val f = MediaFormat.createVideoFormat(TYPE, w, h)
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, YUV)
            f.setInteger(MediaFormat.KEY_BIT_RATE, can.bitrateRange.clamp((w * h * rate * .18f).coerceIn(2e6f, 32e6f).toInt()))
            f.setInteger(MediaFormat.KEY_FRAME_RATE, rate)
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            var c: MediaCodec? = null
            try {
                c = MediaCodec.createByCodecName(name)
                c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                c.start()
                return c
            } catch (x: Exception) { Log.w("Trazo", "el codificador $name", x); c?.release() }
        }
        throw Problem("Esta tableta no puede hacer un video de $w × $h px. Prueba con un tamaño más chico, o guárdala como GIF.")
    }

    override fun add(px: ByteBuffer, ticks: Int) {
        convert(px)
        repeat(ticks * each) { feed(0) }
    }

    override fun finish() {
        feed(MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        val t0 = SystemClock.elapsedRealtime()
        while (!drain(10_000)) if (SystemClock.elapsedRealtime() - t0 > STUCK) throw IOException("el codificador no termina")
        codec.stop()
        muxer.stop()
    }

    override fun close() { runCatching { codec.release() }; runCatching { muxer.release() } }

    /** Le da al codificador el cuadro que está en [y], [u] y [v], o el aviso de que no hay más. */
    private fun feed(flags: Int) {
        val t0 = SystemClock.elapsedRealtime()
        while (true) {
            drain(0)
            val i = codec.dequeueInputBuffer(10_000)
            if (i < 0) { if (SystemClock.elapsedRealtime() - t0 > STUCK) throw IOException("el codificador no contesta"); continue }
            val at = count * 1_000_000 / (fps * each)
            if (flags != 0) { codec.queueInputBuffer(i, 0, 0, at, flags); return }
            val size = codec.getInputBuffer(i)!!.capacity()
            val im = codec.getInputImage(i) ?: throw IOException("el codificador no da una imagen")
            val (py, pu, pv) = im.planes
            put(py, y, w, h); put(pu, u, w / 2, h / 2); put(pv, v, w / 2, h / 2)
            codec.queueInputBuffer(i, 0, size, at, 0)
            count++
            return
        }
    }

    private fun put(p: Image.Plane, from: ByteArray, w: Int, h: Int) {
        val b = p.buffer; val line = p.rowStride; val step = p.pixelStride
        for (r in 0 until h) {
            if (step == 1) { b.position(r * line); b.put(from, r * w, w) } else { var o = r * line; for (i in r * w until r * w + w) { b.put(o, from[i]); o += step } }
        }
    }

    /** Pasa al archivo lo que ya esté listo. true: era lo último. */
    private fun drain(wait: Long): Boolean {
        while (true) {
            val i = codec.dequeueOutputBuffer(info, wait)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start(); continue }
            if (i < 0) return false
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
            codec.releaseOutputBuffer(i, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    private val top = IntArray(w)
    private val low = IntArray(w)

    /** De RGBA a como lo guarda un video: el brillo de cada punto y, cada cuatro, su color (BT.709). */
    private fun convert(px: ByteBuffer) {
        val s = px.duplicate().order(ByteOrder.LITTLE_ENDIAN).also { it.rewind() }.asIntBuffer()
        for (j in 0 until h step 2) {
            s.get(top); s.get(low)
            var c = j / 2 * (w / 2)
            for (i in 0 until w step 2) {
                var r = 0; var g = 0; var b = 0
                for (k in 0 until 4) {
                    val p = if (k < 2) top[i + k] else low[i + k - 2]
                    val white = 255 - (p ushr 24)
                    val pr = (p and 255) + white; val pg = (p ushr 8 and 255) + white; val pb = (p ushr 16 and 255) + white
                    y[(j + k / 2) * w + i + k % 2] = ((11966 * pr + 40254 * pg + 4064 * pb + 32768 shr 16) + 16).toByte()
                    r += pr; g += pg; b += pb
                }
                u[c] = ((-6596 * r - 22189 * g + 28785 * b + 131072 shr 18) + 128).toByte()
                v[c++] = ((28784 * r - 26145 * g - 2639 * b + 131072 shr 18) + 128).toByte()
            }
        }
    }

    companion object {
        private const val TYPE = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val YUV = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        private const val LEAST = 24
        private const val STUCK = 10_000L

        /** Los codificadores que toman los cuadros desde la memoria, en el orden en que los prefiere la tableta. */
        private fun encoders(): List<Pair<String, MediaCodecInfo.VideoCapabilities>> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && TYPE in it.supportedTypes }
            .mapNotNull { c -> c.getCapabilitiesForType(TYPE).takeIf { YUV in it.colorFormats }?.videoCapabilities?.let { c.name to it } }

        /** El tamaño más parecido a [w] × [h] que la tableta sabe hacer: par, y con la misma forma. */
        fun size(w: Int, h: Int): Pair<Int, Int> {
            fun even(v: Float) = max(2, (v / 2).roundToInt() * 2)
            val all = runCatching { encoders() }.getOrDefault(emptyList())
            // muy grande se achica; muy chico (un lienzo de pocos píxeles) se agranda
            for (k in generateSequence(1f) { it * .92f }.takeWhile { it > .1f } + generateSequence(2f) { it + 1 }.take(15)) {
                val a = even(w * k); val b = even(h * k)
                if (all.any { it.second.isSizeSupported(a, b) }) return a to b
            }
            return even(w.toFloat()) to even(h.toFloat())
        }
    }
}
