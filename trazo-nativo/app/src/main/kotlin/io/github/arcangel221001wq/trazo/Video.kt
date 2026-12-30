package io.github.arcangel221001wq.trazo

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.Surface
import io.github.arcangel221001wq.trazo.gl.EglGpu
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeSet
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Lo que se necesita de un video: mirarlo en cualquier momento y leerlo de corrido. Se usa desde un solo hilo. */
interface Video : Closeable {
    /** Lo que mide, ya derecho. */
    val w: Int
    val h: Int
    /** Cuánto dura, en ms. */
    val ms: Long

    /** Lo que se ve en el momento [at] (ms), para que quepa en [side] × [side] px. Con [exact], justo ahí; si no, cerca, que es más rápido. */
    fun peek(at: Long, side: Int, exact: Boolean): Bitmap?

    /**
     * Lee lo que se ve en cada momento de [at] (µs, del primero al último), a [w] × [h] px. [each] recibe cuál es y su imagen, que pasa a ser
     * suya; null, si el video no cambió desde la anterior. Cuando [each] devuelve false, se deja de leer.
     */
    fun read(at: LongArray, w: Int, h: Int, each: (Int, Bitmap?) -> Boolean)
}

/** Un video de la tableta, o que da otra app. */
internal class FileVideo private constructor(
    private val source: () -> AssetFileDescriptor, private val copy: File?, private val track: Int, private val turn: Int,
    override val w: Int, override val h: Int, override val ms: Long,
) : Video {
    private val still = MediaMetadataRetriever()
    init { source().use { still.source(it) } }

    /** Con el que se mira: queda listo para el próximo momento. */
    private var eye: Reader? = null
    /** Lo que ya falló una vez no se vuelve a probar: puede tardar varios segundos en decir que no. */
    private var noEye = false
    private var noStill = false

    override fun close() { shut(); runCatching { still.release() }; copy?.delete() }
    private fun shut() { eye?.close(); eye = null }

    override fun peek(at: Long, side: Int, exact: Boolean): Bitmap? {
        // para una miniatura alcanza con lo que trae Android, que es rápido pero no da el cuadro justo
        if (!exact && !noStill) shot(at * 1000, side, side, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { return it } ?: run { noStill = true }
        if (!noEye) try {
            val k = min(1f, side / max(w, h).toFloat())
            val pw = max(1, (w * k).roundToInt()); val ph = max(1, (h * k).roundToInt())
            val r = eye?.takeIf { it.w >= pw } ?: run { shut(); Reader(pw, ph).also { eye = it } }
            return sized(r.look(at * 1000), pw, ph)
        } catch (x: Exception) { Log.w("Trazo", "mirar el video", x); shut(); noEye = true }
        return shot(at * 1000, side, side, MediaMetadataRetriever.OPTION_CLOSEST)
    }

    /** Le pide a Android un solo cuadro, en el momento [us], que quepa en [w] × [h]. */
    private fun shot(us: Long, w: Int, h: Int, how: Int): Bitmap? =
        try { still.getScaledFrameAtTime(us, how, w, h) } catch (x: RuntimeException) { Log.w("Trazo", "un cuadro del video", x); null }

    override fun read(at: LongArray, w: Int, h: Int, each: (Int, Bitmap?) -> Boolean) {
        var next = 0
        var theirs: Throwable? = null
        val give = { b: Bitmap? -> try { each(next++, b) } catch (t: Throwable) { theirs = t; throw t } }
        // de corrido, con el decodificador de la tableta
        shut()
        try { Reader(w, h).use { r -> for (t in at) if (!give(if (r.go(t)) r.image() else null)) return }; return }
        catch (x: Exception) { theirs?.let { throw it }; Log.w("Trazo", "leer el video de corrido", x) }
        // no pudo: lo que falta se pide de a uno. Tarda más, pero lo resuelve todo Android
        var lost = 0
        while (next < at.size) {
            val b = shot(at[next], w, h, MediaMetadataRetriever.OPTION_CLOSEST)
            if (b != null) lost = 0 else if (next == 0 || ++lost > 3) throw Problem(if (next == 0) UNREADABLE else BROKEN)
            if (!give(b?.let { sized(it, w, h) })) return
        }
    }

    /** [b] a [w] × [h] justos (Android redondea a su manera). */
    private fun sized(b: Bitmap, w: Int, h: Int): Bitmap =
        if (b.width == w && b.height == h && b.config == Bitmap.Config.ARGB_8888) b else Images.bitmap(Images.pixels(b, w, h), w, h).also { b.recycle() }

    /** El decodificador de la tableta, andando: da a [w] × [h] px lo que se ve en cada momento. Cada cuadro se ve hasta que empieza el que sigue. */
    private inner class Reader(val w: Int, val h: Int) : Closeable {
        private val ex = MediaExtractor()
        private val info = MediaCodec.BufferInfo()
        private var codec: MediaCodec? = null
        private var view: Catcher? = null
        /** Cómo vienen los colores (si después el decodificador no dice otra cosa). */
        private var light = MediaFormat.COLOR_TRANSFER_SDR_VIDEO
        /** Desde cuándo se ve (µs) el cuadro que tiene [view]. −1: ninguno. */
        private var since = -1L
        /** El que sigue, que espera su momento (−1: ninguno), y desde cuándo se ve. */
        private var next = -1
        private var until = -1L
        /** De cuándo son los que ya se le dieron al decodificador y todavía no devolvió. */
        private val given = TreeSet<Long>()
        /** Ya se le dio todo; ya devolvió todo. */
        private var fed = false
        private var ended = false

        init {
            try {
                source().use(ex::setDataSource)
                ex.selectTrack(track)
                val f = ex.getTrackFormat(track)
                // derecho lo pone [Catcher]: no todos los decodificadores giran igual
                f.setInteger(MediaFormat.KEY_ROTATION, 0)
                f.setInteger("allow-frame-drop", 0)
                light = f.getInteger(MediaFormat.KEY_COLOR_TRANSFER, light)
                // un video HDR se pide con los colores de siempre; si el decodificador no sabe, los pasa [Catcher]
                if (Build.VERSION.SDK_INT >= 31 && light != MediaFormat.COLOR_TRANSFER_SDR_VIDEO) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                val v = Catcher(w, h, turn, max(this@FileVideo.w / w.toFloat(), this@FileVideo.h / h.toFloat())).also { view = it }
                v.light = light
                val c = decoder(f).also { codec = it }
                c.configure(f, v.surface, null, 0)
                c.start()
            } catch (t: Throwable) { close(); throw t }
        }

        override fun close() {
            codec?.let { runCatching { it.stop() }; it.release() }; codec = null
            view?.close(); view = null
            ex.release()
        }

        /** Pasa a lo que se ve en el momento [t] (µs), que es ese o uno de más adelante. false: es lo mismo que antes. */
        fun go(t: Long): Boolean {
            val c = codec!!
            if (since < 0 && next < 0) ex.seekTo(t, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var moved = false
            while (true) {
                if (next < 0 && !ended) decode(c)
                if (next < 0 || since >= 0 && until > t) break
                // si ya vienen otros a tiempo, este no hace falta. Uno solo no alcanza para saberlo: hay cuadros que el decodificador no
                // devuelve. Y no se lo retiene hasta estar seguros: los que tienen poco lugar no siguen hasta que se les devuelve el que dieron
                val skip = until < t && given.subSet(until, false, t, true).size > 1
                c.releaseOutputBuffer(next, !skip); next = -1
                if (!skip) { view!!.take(); since = until; moved = true }
            }
            if (since < 0) throw IOException("no trae ningún cuadro")
            return moved
        }

        /** Lo que se ve en el momento al que se pasó. */
        fun image(): Bitmap = view!!.image()

        /** Lo que se ve en el momento [t], para adelante o para atrás. */
        fun look(t: Long): Bitmap {
            if (since >= 0 && (t < since || t > since + 1_000_000)) {
                // desde el cuadro entero anterior, que es donde se puede empezar
                codec!!.flush()
                since = -1; next = -1; given.clear(); fed = false; ended = false
            }
            go(t)
            return image()
        }

        /** Espera el cuadro que sigue. */
        private fun decode(c: MediaCodec) {
            val t0 = SystemClock.elapsedRealtime()
            while (true) {
                while (!fed) {
                    val i = c.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true }
                    else { given.add(ex.sampleTime); c.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) view!!.light = c.outputFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER, light)
                if (o < 0) { if (SystemClock.elapsedRealtime() - t0 > STUCK) throw IOException("el decodificador no contesta"); continue }
                ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.size > 0) { next = o; until = info.presentationTimeUs; given.headSet(until, true).clear(); return }
                c.releaseOutputBuffer(o, false)
                if (ended) return
            }
        }
    }

    companion object {
        const val UNREADABLE = "Trazo no pudo leer ese video. Prueba con otro, o conviértelo a MP4 con una app de videos."
        private const val UNKNOWN = "Esta tableta no sabe leer ese tipo de video. Conviértelo a MP4 (H.264) con una app de videos y vuelve a intentarlo."
        private const val BROKEN = "El video está dañado: no se pudo leer completo. Prueba con un tramo más corto o con otro video."
        /** Lo que se espera a un decodificador que no contesta (ms). */
        private const val STUCK = 8000L
        private const val DOLBY = "video/dolby-vision"

        private fun MediaMetadataRetriever.source(a: AssetFileDescriptor) =
            if (a.declaredLength < 0) setDataSource(a.fileDescriptor) else setDataSource(a.fileDescriptor, a.startOffset, a.declaredLength)

        private fun MediaFormat.mime() = getString(MediaFormat.KEY_MIME).orEmpty()

        /** Si la tableta tiene con qué leer videos del tipo [mime]. */
        private fun reads(mime: String): Boolean = mime == DOLBY && reads(MediaFormat.MIMETYPE_VIDEO_HEVC) ||
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { c -> !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } }

        private fun known(f: MediaFormat) = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(f) }.getOrNull()

        private fun decoder(f: MediaFormat): MediaCodec {
            known(f)?.let { return MediaCodec.createByCodecName(it) }
            // Dolby Vision es, por dentro, un HEVC que otros decodificadores también entienden
            if (f.mime() == DOLBY) { f.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC); f.removeKey(MediaFormat.KEY_PROFILE); f.removeKey(MediaFormat.KEY_LEVEL) }
            return MediaCodec.createDecoderByType(f.mime())
        }

        /** Abre el video de [uri]. Si solo se puede leer de corrido (algunos de la nube, y a veces una sola vez), antes se copia a [dir]. */
        fun open(ctx: Context, uri: Uri, dir: File): Video {
            fun there() = ctx.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("nada en $uri")
            var copy: File? = null
            try {
                there().use { a ->
                    val once = runCatching { Os.lseek(a.fileDescriptor, 0, OsConstants.SEEK_CUR) }.isFailure
                    if (once) copy = a.createInputStream().use { ImportFiles.copyTo(it, dir) }
                        ?: throw Problem("No hay espacio en la tableta para copiar ese video. Libera un poco y vuelve a intentarlo.")
                }
                val f = copy
                val source = { if (f == null) there() else AssetFileDescriptor(ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY), 0, AssetFileDescriptor.UNKNOWN_LENGTH) }
                return read(source, f)
            } catch (x: Problem) { copy?.delete(); throw x } catch (x: Exception) { copy?.delete(); throw Problem(UNREADABLE, x) }
        }

        private fun read(source: () -> AssetFileDescriptor, copy: File?): Video {
            val ex = MediaExtractor()
            try {
                source().use(ex::setDataSource)
                val tracks = List(ex.trackCount) { ex.getTrackFormat(it) }
                val all = tracks.indices.filter { tracks[it].mime().startsWith("video/") }
                if (all.isEmpty()) throw Problem("Ese archivo no tiene video, o es de un tipo que esta tableta no lee.")
                val t = all.firstOrNull { known(tracks[it]) != null } ?: all.firstOrNull { reads(tracks[it].mime()) } ?: throw Problem(UNKNOWN)
                val f = tracks[t]
                // hay videos guardados con píxeles más anchos que altos, y girados
                val sw = f.getInteger("sar-width", 1).coerceAtLeast(1); val sh = f.getInteger("sar-height", 1).coerceAtLeast(1)
                val w = (f.getInteger(MediaFormat.KEY_WIDTH).toFloat() * sw / sh).roundToInt(); val h = f.getInteger(MediaFormat.KEY_HEIGHT)
                if (w <= 0 || h <= 0) throw Problem(UNREADABLE)
                val turn = Math.floorMod(f.getInteger(MediaFormat.KEY_ROTATION, 0), 360)
                val us = f.getLong(MediaFormat.KEY_DURATION, 0L).takeIf { it > 0 } ?: length(ex, t)
                return if (turn % 180 == 0) FileVideo(source, copy, t, turn, w, h, max(1, us / 1000)) else FileVideo(source, copy, t, turn, h, w, max(1, us / 1000))
            } finally { ex.release() }
        }

        /** Cuánto dura un video que no lo dice (µs): hasta su último cuadro. */
        private fun length(ex: MediaExtractor, t: Int): Long {
            ex.selectTrack(t)
            ex.seekTo(Long.MAX_VALUE / 2, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (ex.sampleTime < 0) ex.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var last = 0L
            while (ex.sampleTime >= 0) { last = max(last, ex.sampleTime); if (!ex.advance()) break }
            return last
        }
    }
}

/**
 * Recibe en la GPU lo que decodifica la tableta y lo devuelve derecho y a [w] × [h] px. [turn]: cuánto hay que girarlo, como las agujas
 * del reloj; [shrink]: cuántas veces más chico queda. Tiene su propio OpenGL, en el hilo que lo crea.
 */
private class Catcher(private val w: Int, private val h: Int, turn: Int, shrink: Float) : Closeable {
    /** Cómo vienen los colores: los de siempre, o uno de los dos tipos de HDR. */
    var light = MediaFormat.COLOR_TRANSFER_SDR_VIDEO

    private val gpu = EglGpu()
    private val bell = HandlerThread("trazo-video-gpu")
    private val came = Semaphore(0)
    private val px: ByteBuffer = Images.buffer(w, h)
    private var frames: SurfaceTexture? = null
    private var into: Surface? = null
    /** Donde dibuja el decodificador. */
    val surface get() = into!!
    private var prog = 0
    /** Se toman cuatro muestras por píxel cuando se achica: con una sola, los bordes finos saltan. */
    private val step = if (shrink > 1.25f) .25f else 0f

    /** De la imagen derecha (x hacia la derecha e y hacia abajo, 0..1) a la del video (y hacia arriba). Va por columnas. */
    private val upright = when (turn) {
        90 -> floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        180 -> floatArrayOf(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f, 0f, 1f)
        270 -> floatArrayOf(0f, -1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        else -> floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
    }
    private val st = FloatArray(16)
    private val at = FloatArray(16)

    init {
        try {
            gpu.start()
            bell.start()
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id[0])
            for ((k, v) in listOf(GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_LINEAR, GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_LINEAR,
                GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE, GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE)) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
            val t = SurfaceTexture(id[0]).also { frames = it }
            // avisa desde otro hilo: este se queda esperando
            t.setOnFrameAvailableListener({ came.release() }, Handler(bell.looper))
            into = Surface(t)
            prog = GLES30.glCreateProgram()
            for ((type, src) in listOf(GLES30.GL_VERTEX_SHADER to VERT, GLES30.GL_FRAGMENT_SHADER to FRAG)) {
                val s = GLES30.glCreateShader(type)
                GLES30.glShaderSource(s, src); GLES30.glCompileShader(s)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, id, 0)
                if (id[0] == 0) throw IOException("shader del video: ${GLES30.glGetShaderInfoLog(s)}")
                GLES30.glAttachShader(prog, s)
            }
            GLES30.glBindAttribLocation(prog, 0, "aPos")
            GLES30.glLinkProgram(prog)
            GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, id, 0)
            if (id[0] == 0) throw IOException("shader del video: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glGenRenderbuffers(1, id, 0)
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, id[0])
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, w, h)
            val rb = id[0]
            GLES30.glGenFramebuffers(1, id, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, id[0])
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, rb)
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw IOException("no hay dónde dibujar el video")
            GLES30.glViewport(0, 0, w, h)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, QUAD)
            GLES30.glEnableVertexAttribArray(0)
            check("preparar el video")
        } catch (t: Throwable) { close(); throw t }
    }

    private fun check(what: String) { val e = GLES30.glGetError(); if (e != 0) throw IOException("$what: GL 0x${Integer.toHexString(e)}") }

    /** Toma el cuadro que el decodificador acaba de mostrar. */
    fun take() {
        if (!came.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("el cuadro no llegó")
        frames!!.run { updateTexImage(); getTransformMatrix(st) }
    }

    /** El último que se tomó. */
    fun image(): Bitmap {
        Matrix.multiplyMM(at, 0, st, 0, upright, 0)
        GLES30.glUseProgram(prog)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(prog, "uAt"), 1, false, at, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(prog, "uStep"), step / w, step / h)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(prog, "uHdr"), when (light) { MediaFormat.COLOR_TRANSFER_HLG -> 1; MediaFormat.COLOR_TRANSFER_ST2084 -> 2; else -> 0 })
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        px.position(0)
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
        check("leer el cuadro")
        return Images.bitmap(px, w, h)
    }

    override fun close() {
        into?.release()
        frames?.release()
        bell.quitSafely()
        gpu.stop()
    }

    private companion object {
        val QUAD = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).also { it.position(0) }!!
        // (la primera fila que se lee es la de abajo de OpenGL: ahí va la de arriba de la imagen)
        const val VERT = """
attribute vec2 aPos;
varying vec2 vPos;
void main() { vPos = aPos * .5 + .5; gl_Position = vec4(aPos, 0., 1.); }"""
        const val FRAG = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES uTex;
uniform mat4 uAt;
uniform vec2 uStep;
uniform int uHdr;
varying vec2 vPos;
vec3 at(vec2 d) { return texture2D(uTex, (uAt * vec4(vPos + d * uStep, 0., 1.)).xy).rgb; }
// de HDR a los colores de siempre: el blanco del papel sigue blanco, y solo las luces más fuertes se comprimen
vec3 sdr(vec3 v) {
    vec3 y;
    if (uHdr == 1) {
        vec3 e = mix(v * v / 3., (exp((v - .55991073) / .17883277) + .28466892) / 12., step(.5, v));
        y = e * pow(max(dot(e, vec3(.2627, .678, .0593)), 1e-4), .2) * 1000.;
    } else {
        vec3 p = pow(v, vec3(1. / 78.84375));
        y = pow(max(p - .8359375, 0.) / (18.8515625 - 18.6875 * p), vec3(1. / .1593017578125)) * 10000.;
    }
    y /= 203.;
    float top = max(y.r, max(y.g, y.b));
    if (top > .75) y *= (1. - .25 * exp((.75 - top) * 4.)) / top;
    y = mat3(1.6605, -.1246, -.0182, -.5876, 1.1329, -.1006, -.0728, -.0083, 1.1187) * y;
    return pow(clamp(y, 0., 1.), vec3(1. / 2.2));
}
void main() {
    vec3 c = (at(vec2(-1., -1.)) + at(vec2(1., -1.)) + at(vec2(-1., 1.)) + at(vec2(1., 1.))) * .25;
    gl_FragColor = vec4(uHdr == 0 ? c : sdr(c), 1.);
}"""
    }
}
