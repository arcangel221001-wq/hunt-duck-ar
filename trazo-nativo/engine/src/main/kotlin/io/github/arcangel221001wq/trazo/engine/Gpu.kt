package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/** Rectángulo entero en píxeles del documento (x0,y0 incluidos; x1,y1 excluidos). */
data class IRect(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val w get() = x1 - x0
    val h get() = y1 - y0
    val empty get() = x1 <= x0 || y1 <= y0
    fun union(o: IRect?): IRect = if (o == null || o.empty) this else if (empty) o else IRect(min(x0, o.x0), min(y0, o.y0), max(x1, o.x1), max(y1, o.y1))
    fun clip(w: Int, h: Int) = IRect(x0.coerceIn(0, w), y0.coerceIn(0, h), x1.coerceIn(0, w), y1.coerceIn(0, h))
    fun grow(d: Int) = IRect(x0 - d, y0 - d, x1 + d, y1 + d)
    companion object {
        fun ofF(x0: Float, y0: Float, x1: Float, y1: Float) =
            IRect(kotlin.math.floor(x0).toInt(), kotlin.math.floor(y0).toInt(), kotlin.math.ceil(x1).toInt(), kotlin.math.ceil(y1).toInt())
    }
}

/** Transformación afín 2D: x' = a·x + c·y + e ; y' = b·x + d·y + f (como setTransform de un lienzo). */
data class Affine(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
    /** this ∘ o: primero o, después this. */
    operator fun times(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.e + c * o.f + e, b * o.e + d * o.f + f)
    fun mapX(x: Float, y: Float) = a * x + c * y + e
    fun mapY(x: Float, y: Float) = b * x + d * y + f
    fun inverse(): Affine {
        val det = a * d - b * c
        val ia = d / det; val ib = -b / det; val ic = -c / det; val id = a / det
        return Affine(ia, ib, ic, id, -(ia * e + ic * f), -(ib * e + id * f))
    }
    /** En orden de columnas, para uniformMatrix3fv. */
    fun mat3(out: FloatArray = FloatArray(9)): FloatArray {
        out[0] = a; out[1] = b; out[2] = 0f; out[3] = c; out[4] = d; out[5] = 0f; out[6] = e; out[7] = f; out[8] = 1f; return out
    }
    companion object {
        val I = Affine()
        fun translate(x: Float, y: Float) = Affine(e = x, f = y)
        fun scale(sx: Float, sy: Float = sx) = Affine(a = sx, d = sy)
        fun rotate(r: Float): Affine { val cs = kotlin.math.cos(r); val sn = kotlin.math.sin(r); return Affine(cs, sn, -sn, cs) }
        /** De un rectángulo (px) del destino a coordenadas de recorte; fila 0 = y 0 (sin invertir). */
        fun pxToClip(tw: Int, th: Int) = Affine(a = 2f / tw, d = 2f / th, e = -1f, f = -1f)
        /** Para la pantalla: y hacia abajo. */
        fun screenToClip(sw: Int, sh: Int) = Affine(a = 2f / sw, d = -2f / sh, e = -1f, f = 1f)
        /** Cuadrado unidad → rectángulo. */
        fun unitTo(x: Float, y: Float, w: Float, h: Float) = Affine(a = w, d = h, e = x, f = y)
    }
}

enum class TexFmt(val internal: Int, val format: Int, val type: Int, val bpp: Int) {
    RGBA8(GL.RGBA8, GL.RGBA, GL.UNSIGNED_BYTE, 4),
    R16F(GL.R16F, GL.RED, GL.HALF_FLOAT, 2),
    R8(GL.R8, GL.RED, GL.UNSIGNED_BYTE, 1),
}

/** Textura con su framebuffer (para dibujar en ella). */
class Tex(val gl: GL, val w: Int, val h: Int, val fmt: TexFmt = TexFmt.RGBA8, filter: Int = GL.LINEAR) {
    val id: Int = gl.genTexture()
    private var fb = 0
    var mips = false
        private set

    init {
        gl.bindTexture(GL.TEXTURE_2D, id)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, filter)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, filter)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.CLAMP_TO_EDGE)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.CLAMP_TO_EDGE)
        gl.texImage2D(GL.TEXTURE_2D, 0, fmt.internal, w, h, fmt.format, fmt.type, null)
    }

    val bytes get() = w.toLong() * h * fmt.bpp

    fun fbo(): Int {
        if (fb == 0) {
            // se crea en DRAW_FRAMEBUFFER para no tocar el de lectura (blitFramebuffer)
            fb = gl.genFramebuffer()
            gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, fb)
            gl.framebufferTexture2D(GL.DRAW_FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, id, 0)
            val st = gl.checkFramebufferStatus(GL.DRAW_FRAMEBUFFER)
            check(st == GL.FRAMEBUFFER_COMPLETE) { "framebuffer incompleto ${Integer.toHexString(st)} ($fmt ${w}x$h)" }
        }
        return fb
    }

    /** Dibujar en esta textura (viewport completo). */
    fun target() { gl.bindFramebuffer(GL.FRAMEBUFFER, fbo()); gl.viewport(0, 0, w, h) }

    fun bind(unit: Int) { gl.activeTexture(GL.TEXTURE0 + unit); gl.bindTexture(GL.TEXTURE_2D, id) }

    fun clear(r: IRect? = null, cr: Float = 0f, cg: Float = 0f, cb: Float = 0f, ca: Float = 0f) {
        target()
        if (r != null) { gl.enable(GL.SCISSOR_TEST); gl.scissor(r.x0, r.y0, r.w, r.h) }
        gl.clearColor(cr, cg, cb, ca); gl.clear(GL.COLOR_BUFFER_BIT)
        if (r != null) gl.disable(GL.SCISSOR_TEST)
    }

    /** Píxeles RGBA (premultiplicados) del rectángulo, fila 0 = arriba del documento. */
    fun read(r: IRect = IRect(0, 0, w, h)): ByteBuffer {
        val buf = ByteBuffer.allocateDirect(r.w * r.h * 4).order(ByteOrder.nativeOrder())
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo())
        gl.pixelStorei(GL.PACK_ALIGNMENT, 1)
        gl.readPixels(r.x0, r.y0, r.w, r.h, GL.RGBA, GL.UNSIGNED_BYTE, buf)
        return buf
    }

    /**
     * Como [read], pero sin esperar a la GPU: los píxeles se copian a un búfer de la GPU (PBO) y una valla avisa
     * cuando terminó. Mientras tanto el hilo de dibujo sigue con sus cuadros. Ver [PendingRead].
     */
    fun readAsync(r: IRect = IRect(0, 0, w, h)): PendingRead {
        val n = r.w * r.h * 4
        val pbo = gl.genBuffer()
        gl.bindBuffer(GL.PIXEL_PACK_BUFFER, pbo)
        gl.bufferData(GL.PIXEL_PACK_BUFFER, n, GL.STREAM_READ)
        gl.bindFramebuffer(GL.FRAMEBUFFER, fbo())
        gl.pixelStorei(GL.PACK_ALIGNMENT, 1)
        gl.readPixelsToPbo(r.x0, r.y0, r.w, r.h, GL.RGBA, GL.UNSIGNED_BYTE, 0)
        // siempre se suelta: con un PBO puesto, un read() común escribiría en él
        gl.bindBuffer(GL.PIXEL_PACK_BUFFER, 0)
        val f = gl.fenceSync()
        // que la GPU empiece ya (si no, la copia espera al próximo cuadro)
        gl.flush()
        return PendingRead(gl, r.w, r.h, pbo, f)
    }

    fun write(r: IRect, px: ByteBuffer) {
        gl.bindTexture(GL.TEXTURE_2D, id)
        gl.pixelStorei(GL.UNPACK_ALIGNMENT, 1)
        px.position(0)
        gl.texSubImage2D(GL.TEXTURE_2D, 0, r.x0, r.y0, r.w, r.h, fmt.format, fmt.type, px)
        if (mips) mipsDirty = true
    }

    /** Repetir la textura fuera de 0..1 (granos del papel). */
    fun repeat() {
        gl.bindTexture(GL.TEXTURE_2D, id)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_S, GL.REPEAT)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_WRAP_T, GL.REPEAT)
    }

    /** Filtro al ampliar y al reducir (vecino más próximo o bilineal). */
    fun setFilter(filter: Int) {
        gl.bindTexture(GL.TEXTURE_2D, id)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, filter)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, filter)
    }

    var mipsDirty = true
    /** Ya se generaron los niveles una vez (la textura está completa para muestrear con mipmaps). */
    var mipsReady = false
        private set
    private var levelFbs: IntArray? = null
    fun useMips(on: Boolean) {
        if (on == mips) return
        mips = on
        gl.bindTexture(GL.TEXTURE_2D, id)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MIN_FILTER, if (on) GL.LINEAR_MIPMAP_LINEAR else GL.LINEAR)
        mipsDirty = true
        if (on) updateMips()
    }
    fun updateMips() {
        if (!mips || !mipsDirty) return
        gl.bindTexture(GL.TEXTURE_2D, id); gl.generateMipmap(GL.TEXTURE_2D); mipsDirty = false; mipsReady = true
    }
    /** Framebuffer de un nivel de mipmap (para actualizar solo una parte). */
    fun levelFbo(level: Int): Int {
        var a = levelFbs
        if (a == null) { a = IntArray(32); levelFbs = a }
        if (a[level] == 0) {
            val fb = gl.genFramebuffer()
            gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, fb)
            gl.framebufferTexture2D(GL.DRAW_FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, id, level)
            a[level] = fb
        }
        return a[level]
    }
    fun setMag(filter: Int) { gl.bindTexture(GL.TEXTURE_2D, id); gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAG_FILTER, filter) }

    fun release() {
        if (fb != 0) gl.deleteFramebuffer(fb)
        levelFbs?.forEach { if (it != 0) gl.deleteFramebuffer(it) }
        levelFbs = null
        gl.deleteTexture(id)
        fb = 0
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

class Program(private val gl: GL, vs: String, fs: String, attribs: List<String> = listOf("a_p")) {
    val id: Int
    private val locs = HashMap<String, Int>()

    init {
        fun compile(type: Int, src: String): Int {
            val s = gl.createShader(type)
            gl.shaderSource(s, src); gl.compileShader(s)
            if (gl.getShaderiv(s, GL.COMPILE_STATUS) == 0) {
                val log = gl.getShaderInfoLog(s); gl.deleteShader(s)
                throw IllegalStateException("shader: $log\n$src")
            }
            return s
        }
        val v = compile(GL.VERTEX_SHADER, vs); val f = compile(GL.FRAGMENT_SHADER, fs)
        id = gl.createProgram()
        gl.attachShader(id, v); gl.attachShader(id, f)
        attribs.forEachIndexed { i, n -> gl.bindAttribLocation(id, i, n) }
        gl.linkProgram(id)
        if (gl.getProgramiv(id, GL.LINK_STATUS) == 0) throw IllegalStateException("programa: " + gl.getProgramInfoLog(id))
        gl.deleteShader(v); gl.deleteShader(f)
    }

    fun use(): Program { gl.useProgram(id); return this }
    fun loc(n: String) = locs.getOrPut(n) { gl.getUniformLocation(id, n) }
    fun i(n: String, v: Int) = gl.uniform1i(loc(n), v)
    fun f(n: String, v: Float) = gl.uniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = gl.uniform2f(loc(n), a, b)
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = gl.uniform4f(loc(n), a, b, c, d)
    private val m9 = FloatArray(9)
    fun m(n: String, a: Affine) = gl.uniformMatrix3fv(loc(n), a.mat3(m9))
    /** Matriz 3×3 cualquiera (en orden de columnas), p. ej. una homografía. */
    fun mat(n: String, v: FloatArray) = gl.uniformMatrix3fv(loc(n), v)
    fun release() = gl.deleteProgram(id)
}

/** Cuadrado unidad (0..1) para dibujar rectángulos, y un búfer de estampas para el pincel. */
class Quad(private val gl: GL) {
    val vao = gl.genVertexArray()
    private val vbo = gl.genBuffer()

    init {
        gl.bindVertexArray(vao)
        gl.bindBuffer(GL.ARRAY_BUFFER, vbo)
        gl.bufferData(GL.ARRAY_BUFFER, floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f), GL.STATIC_DRAW)
        gl.vertexAttribPointer(0, 2, GL.FLOAT, false, 8, 0)
        gl.enableVertexAttribArray(0)
        gl.bindVertexArray(0)
    }

    fun draw() { gl.bindVertexArray(vao); gl.drawArrays(GL.TRIANGLE_STRIP, 0, 4) }

    /** VAO para dibujar muchas estampas de una vez: atributo 1 = (x, y, radio, alfa), atributo 2 = extra. */
    fun instanced(perInstance: Int, maxInstances: Int): Instanced = Instanced(gl, vbo, perInstance, maxInstances)

    class Instanced(private val gl: GL, quadVbo: Int, private val per: Int, val max: Int) {
        val vao = gl.genVertexArray()
        private val ibo = gl.genBuffer()
        val data: FloatBuffer = ByteBuffer.allocateDirect(per * max * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        var count = 0
            private set

        init {
            gl.bindVertexArray(vao)
            gl.bindBuffer(GL.ARRAY_BUFFER, quadVbo)
            gl.vertexAttribPointer(0, 2, GL.FLOAT, false, 8, 0)
            gl.enableVertexAttribArray(0)
            gl.bindBuffer(GL.ARRAY_BUFFER, ibo)
            gl.bufferData(GL.ARRAY_BUFFER, per * max * 4, GL.STREAM_DRAW)
            var off = 0; var idx = 1; var left = per
            while (left > 0) {
                val n = min(4, left)
                gl.vertexAttribPointer(idx, n, GL.FLOAT, false, per * 4, off * 4)
                gl.enableVertexAttribArray(idx); gl.vertexAttribDivisor(idx, 1)
                off += n; left -= n; idx++
            }
            gl.bindVertexArray(0)
        }

        fun reset() { data.clear(); count = 0 }
        fun full() = count >= max
        fun put(vararg v: Float) { data.put(v); count++ }
        fun put4(a: Float, b: Float, c: Float, d: Float) { data.put(a); data.put(b); data.put(c); data.put(d); count++ }
        fun put8(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float) {
            data.put(a); data.put(b); data.put(c); data.put(d); data.put(e); data.put(f); data.put(g); data.put(h); count++
        }
        fun draw() {
            if (count == 0) return
            data.flip()
            gl.bindVertexArray(vao)
            gl.bindBuffer(GL.ARRAY_BUFFER, ibo)
            gl.bufferData(GL.ARRAY_BUFFER, per * max * 4, GL.STREAM_DRAW) // se descarta lo anterior (sin esperar a la GPU)
            gl.bufferSubData(GL.ARRAY_BUFFER, 0, data)
            gl.drawArraysInstanced(GL.TRIANGLE_STRIP, 0, 4, count)
            reset()
        }
    }

    companion object {
        fun floats(vararg v: Float): FloatBuffer {
            val b = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            b.put(v); b.flip(); return b
        }
    }
}
