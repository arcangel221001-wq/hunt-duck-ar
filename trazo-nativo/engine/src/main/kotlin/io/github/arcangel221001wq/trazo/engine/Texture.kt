package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/** Formatos de textura del motor. [bpp]: bytes por píxel. */
enum class TexFmt(val internal: Int, val format: Int, val type: Int, val bpp: Int) {
    /** Color premultiplicado: capas, composición. */
    RGBA8(GL.RGBA8, GL.RGBA, GL.UNSIGNED_BYTE, 4),
    /** La cobertura de un trazo con media precisión (acumula sin escalones). */
    R16F(GL.R16F, GL.RED, GL.HALF_FLOAT, 2),
    /** Máscaras de selección, puntas y granos. */
    R8(GL.R8, GL.RED, GL.UNSIGNED_BYTE, 1),
    /** Desplazamientos: números con signo y con decimales. */
    RGBA16F(GL.RGBA16F, GL.RGBA, GL.HALF_FLOAT, 8),
    /** Imágenes sin transparencia que ocupan la mitad (los cuadros listos para reproducir). */
    RGB565(GL.RGB565, GL.RGB, GL.UNSIGNED_SHORT_5_6_5, 2),
}

/** Los primeros [n] bytes de [px] en memoria directa, como los pide OpenGL. */
internal fun directOf(px: ByteArray, n: Int = px.size): ByteBuffer {
    val b = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder())
    b.put(px, 0, n)
    b.flip()
    return b
}

/** La GPU no tiene memoria para lo que se pidió. El motor queda como estaba; la app avisa qué hacer. */
class GpuMemoryException(msg: String) : RuntimeException(msg)

/**
 * Una textura con sus framebuffers (para dibujar en ella). Su tamaño y sus niveles quedan fijos al crearla; el contenido
 * queda sin definir hasta que se limpia ([clear]) o se escribe.
 */
class Tex(val gl: GL, val w: Int, val h: Int, val fmt: TexFmt = TexFmt.RGBA8, filter: Int = GL.LINEAR, val mips: Boolean = false) {
    val id: Int
    /** Cantidad de niveles de mipmap (1 = solo la imagen). */
    val levels = if (mips) levelsOf(w, h) else 1
    private val fbos = IntArray(levels)
    var released = false
        private set

    init {
        require(w > 0 && h > 0) { "textura de $w × $h" }
        // los errores que hayan quedado de antes no son de esta textura
        var n = 0
        while (gl.getError() != GL.NO_ERROR && n < 16) n++
        id = gl.genTexture()
        var err = GL.NO_ERROR
        editing {
            gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
            gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
            filters(filter)
            gl.texStorage2D(GL.TEXTURE_2D, levels, fmt.internal, w, h)
            err = gl.getError()
        }
        if (err != GL.NO_ERROR) {
            gl.deleteTexture(id); released = true
            if (err == GL.OUT_OF_MEMORY) throw GpuMemoryException("sin memoria en la GPU para $w × $h ($fmt)")
            throw IllegalStateException("textura $w × $h ($fmt): error 0x${Integer.toHexString(err)}")
        }
    }

    /** Lo que ocupa en la memoria de la GPU (con sus mipmaps). */
    val bytes: Long get() { val b = w.toLong() * h * fmt.bpp; return if (mips) b + b / 3 else b }
    val full get() = IRect(0, 0, w, h)

    /** Modifica la textura en una unidad que ningún programa usa: no cambia las que están puestas para dibujar. */
    private inline fun editing(f: () -> Unit) {
        check(!released) { "textura ya liberada" }
        gl.activeTexture(GL.TEXTURE0 + EDIT_UNIT)
        gl.bindTexture(GL.TEXTURE_2D, id)
        f()
        gl.bindTexture(GL.TEXTURE_2D, 0)
        gl.activeTexture(GL.TEXTURE0)
    }

    // ---------- dibujar en ella ----------

    fun fbo(level: Int = 0): Int {
        check(!released) { "textura ya liberada" }
        if (fbos[level] == 0) {
            // se crea en DRAW_FRAMEBUFFER para no tocar el de lectura (blitFramebuffer)
            val f = gl.genFramebuffer()
            gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, f)
            gl.framebufferTexture2D(GL.DRAW_FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, id, level)
            val st = gl.checkFramebufferStatus(GL.DRAW_FRAMEBUFFER)
            if (st != GL.FRAMEBUFFER_COMPLETE) {
                gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, 0); gl.deleteFramebuffer(f)
                throw IllegalStateException("framebuffer incompleto 0x${Integer.toHexString(st)} ($fmt ${w}x$h)")
            }
            fbos[level] = f
        }
        return fbos[level]
    }

    /** Dibujar en esta textura (en todo su tamaño). */
    fun target() { gl.bindFramebuffer(GL.FRAMEBUFFER, fbo()); gl.viewport(0, 0, w, h) }

    /** Dibujar en el nivel de mipmap [level]. */
    fun targetLevel(level: Int) { gl.bindFramebuffer(GL.FRAMEBUFFER, fbo(level)); gl.viewport(0, 0, max(1, w shr level), max(1, h shr level)) }

    fun clear(r: IRect? = null, cr: Float = 0f, cg: Float = 0f, cb: Float = 0f, ca: Float = 0f) {
        if (r != null && r.empty) return
        target()
        if (r != null) { gl.enable(GL.SCISSOR_TEST); gl.scissor(r.x0, r.y0, r.w, r.h) }
        gl.clearColor(cr, cg, cb, ca)
        gl.clear(GL.COLOR_BUFFER_BIT)
        if (r != null) gl.disable(GL.SCISSOR_TEST)
        mipsDirty = true
    }

    // ---------- leer y escribir ----------

    /** Píxeles RGBA (premultiplicados) del rectángulo, fila 0 = arriba del documento. */
    fun read(r: IRect = full): ByteBuffer {
        require(r.inside(w, h)) { "leer $r de $w × $h" }
        val buf = ByteBuffer.allocateDirect(r.w * r.h * 4).order(ByteOrder.nativeOrder())
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo())
        gl.pixelStorei(GL.PACK_ALIGNMENT, 1)
        gl.readPixels(r.x0, r.y0, r.w, r.h, GL.RGBA, GL.UNSIGNED_BYTE, buf)
        return buf
    }

    /**
     * Como [read], pero sin esperar a la GPU: los píxeles se copian a un búfer de la GPU (PBO) y una valla avisa cuando
     * terminó. Mientras tanto el hilo de dibujo sigue con sus cuadros. Ver [PendingRead].
     */
    fun readAsync(r: IRect = full): PendingRead {
        require(r.inside(w, h)) { "leer $r de $w × $h" }
        val pbo = gl.genBuffer()
        gl.bindBuffer(GL.PIXEL_PACK_BUFFER, pbo)
        try {
            gl.bufferData(GL.PIXEL_PACK_BUFFER, r.w * r.h * 4, GL.STREAM_READ)
            gl.bindFramebuffer(GL.FRAMEBUFFER, fbo())
            gl.pixelStorei(GL.PACK_ALIGNMENT, 1)
            gl.readPixelsToPbo(r.x0, r.y0, r.w, r.h, GL.RGBA, GL.UNSIGNED_BYTE, 0)
        } finally {
            // siempre se suelta: con un PBO puesto, un read() común escribiría en él
            gl.bindBuffer(GL.PIXEL_PACK_BUFFER, 0)
        }
        val f = gl.fenceSync()
        // que la GPU empiece ya (si no, la copia espera al próximo cuadro)
        gl.flush()
        return PendingRead(gl, r.w, r.h, pbo, f)
    }

    /** Escribe [px] (en el formato de la textura) en [r]. */
    fun write(r: IRect, px: ByteBuffer) {
        require(r.inside(w, h)) { "escribir $r en $w × $h" }
        val src = px.duplicate().order(px.order())
        src.rewind()
        require(src.remaining() >= r.w * r.h * fmt.bpp) { "faltan píxeles: ${src.remaining()} de ${r.w * r.h * fmt.bpp}" }
        editing {
            gl.pixelStorei(GL.UNPACK_ALIGNMENT, 1)
            gl.texSubImage2D(GL.TEXTURE_2D, 0, r.x0, r.y0, r.w, r.h, fmt.format, fmt.type, src)
        }
        mipsDirty = true
    }

    // ---------- muestrear ----------

    fun bind(unit: Int) {
        check(!released) { "textura ya liberada" }
        gl.activeTexture(GL.TEXTURE0 + unit); gl.bindTexture(GL.TEXTURE_2D, id)
    }

    private fun filters(f: Int) {
        val min = if (!mips) f else if (f == GL.NEAREST) GL.NEAREST_MIPMAP_NEAREST else GL.LINEAR_MIPMAP_LINEAR
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, min)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, f)
    }

    /** Repetir la textura fuera de 0..1 (granos del papel). */
    fun repeat() = editing {
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.REPEAT)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.REPEAT)
    }

    /** Filtro al ampliar y al reducir: [GL.LINEAR] (suave) o [GL.NEAREST] (píxeles tal cual). */
    fun setFilter(filter: Int) = editing { filters(filter) }

    /** Filtro solo al ampliar (el lienzo de cerca se ve en píxeles). */
    fun setMag(filter: Int) = editing { gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, filter) }

    /** Se cambió la imagen y sus mipmaps están viejos. */
    var mipsDirty = true
    /** Los mipmaps ya se hicieron enteros alguna vez (y se pueden actualizar por partes). */
    var mipsReady = false
        private set

    /** Rehace todos los mipmaps si hace falta. */
    fun updateMips() {
        if (!mips || !mipsDirty) return
        editing { gl.generateMipmap(GL.TEXTURE_2D) }
        mipsDirty = false; mipsReady = true
    }

    /** Muestrear solo los niveles [base]..[max] (para calcular un nivel a partir del anterior). */
    fun setLevels(base: Int, max: Int) = editing {
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_BASE_LEVEL, base)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAX_LEVEL, max)
    }

    /** Suelta la memoria. Llamarlo otra vez no hace nada (el número de una textura borrada lo puede tener ya otra). */
    fun release() {
        if (released) return
        released = true
        for (f in fbos) if (f != 0) gl.deleteFramebuffer(f)
        gl.deleteTexture(id)
    }

    companion object {
        /** Unidad para modificar texturas (ES 3.0 garantiza 16 por lo menos; los programas usan las primeras). */
        const val EDIT_UNIT = 15
        fun levelsOf(w: Int, h: Int) = 32 - Integer.numberOfLeadingZeros(max(w, h))
    }
}

/**
 * Una lectura de píxeles en camino desde la GPU (ver [Tex.readAsync]): RGBA premultiplicado, fila 0 = arriba.
 * Todo se llama en el hilo de OpenGL. Lo que devuelve [map] es memoria común: se puede leer desde otro hilo (p. ej.,
 * el de disco) hasta [release], que vuelve a ser en el hilo de OpenGL.
 */
class PendingRead internal constructor(private val gl: GL, val w: Int, val h: Int, private var pbo: Int, private var fence: Long) {
    val bytes get() = w * h * 4
    private var mapped: ByteBuffer? = null
    val released get() = pbo == 0

    /** La GPU ya terminó de copiar (no espera). */
    fun ready(): Boolean {
        if (pbo == 0 || fence == 0L) return true
        if (!gl.clientWaitSync(fence, 0L)) return false
        gl.deleteSync(fence); fence = 0L
        return true
    }

    /** Los píxeles, sin copiarlos (si la GPU no terminó, espera). Valen hasta [release]; null si falló. */
    fun map(): ByteBuffer? {
        mapped?.let { return it }
        if (pbo == 0) return null
        gl.bindBuffer(GL.PIXEL_PACK_BUFFER, pbo)
        val b = try { gl.mapBufferRangeRead(GL.PIXEL_PACK_BUFFER, 0, bytes) } finally { gl.bindBuffer(GL.PIXEL_PACK_BUFFER, 0) }
        if (b == null || b.capacity() < bytes) { gl.getError(); return null }
        b.position(0)
        mapped = b
        return b
    }

    /** Copia los píxeles a un búfer propio y suelta el de la GPU (para lecturas chicas, como las miniaturas). */
    fun take(): ByteBuffer? {
        val src = map()
        val out = if (src == null) null else ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder()).also {
            src.position(0); src.limit(bytes); it.put(src); it.flip()
        }
        release()
        return out
    }

    /** Suelta el búfer (llamarlo otra vez no hace nada). */
    fun release() {
        if (pbo == 0) return
        if (mapped != null) {
            gl.bindBuffer(GL.PIXEL_PACK_BUFFER, pbo); gl.unmapBuffer(GL.PIXEL_PACK_BUFFER); gl.bindBuffer(GL.PIXEL_PACK_BUFFER, 0)
            mapped = null
        }
        if (fence != 0L) { gl.deleteSync(fence); fence = 0L }
        gl.deleteBuffer(pbo); pbo = 0
    }
}
