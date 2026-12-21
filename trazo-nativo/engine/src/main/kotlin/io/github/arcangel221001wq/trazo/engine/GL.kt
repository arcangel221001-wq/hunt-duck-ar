package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.FloatBuffer

/**
 * Lo que el motor usa de OpenGL ES 3.0. En Android lo implementa GLES30; en las pruebas, LWJGL sobre Mesa.
 * Así el mismo código de dibujo (y los mismos shaders) se prueba en la computadora con OpenGL ES real.
 */
interface GL {
    fun genTexture(): Int
    fun deleteTexture(id: Int)
    fun bindTexture(target: Int, id: Int)
    fun activeTexture(unit: Int)
    fun texImage2D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer?)
    fun texSubImage2D(target: Int, level: Int, x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer)
    fun texParameteri(target: Int, pname: Int, value: Int)
    fun generateMipmap(target: Int)
    fun copyTexSubImage2D(target: Int, level: Int, dx: Int, dy: Int, x: Int, y: Int, w: Int, h: Int)

    fun genFramebuffer(): Int
    fun deleteFramebuffer(id: Int)
    fun bindFramebuffer(target: Int, id: Int)
    fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int)
    fun checkFramebufferStatus(target: Int): Int
    fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int)

    fun genBuffer(): Int
    fun deleteBuffer(id: Int)
    fun bindBuffer(target: Int, id: Int)
    fun bufferData(target: Int, size: Int, usage: Int)
    fun bufferData(target: Int, data: FloatBuffer, usage: Int)
    fun bufferSubData(target: Int, offset: Int, data: FloatBuffer)
    /** Devuelve una vista de solo lectura del búfer mapeado (o null si falla). */
    fun mapBufferRangeRead(target: Int, offset: Int, length: Int): ByteBuffer?
    fun unmapBuffer(target: Int): Boolean

    fun genVertexArray(): Int
    fun deleteVertexArray(id: Int)
    fun bindVertexArray(id: Int)
    fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int)
    fun enableVertexAttribArray(index: Int)
    fun vertexAttribDivisor(index: Int, divisor: Int)
    fun drawArrays(mode: Int, first: Int, count: Int)
    fun drawArraysInstanced(mode: Int, first: Int, count: Int, instances: Int)

    fun createShader(type: Int): Int
    fun shaderSource(shader: Int, src: String)
    fun compileShader(shader: Int)
    fun getShaderiv(shader: Int, pname: Int): Int
    fun getShaderInfoLog(shader: Int): String
    fun deleteShader(shader: Int)
    fun createProgram(): Int
    fun attachShader(program: Int, shader: Int)
    fun bindAttribLocation(program: Int, index: Int, name: String)
    fun linkProgram(program: Int)
    fun getProgramiv(program: Int, pname: Int): Int
    fun getProgramInfoLog(program: Int): String
    fun useProgram(program: Int)
    fun deleteProgram(program: Int)
    fun getUniformLocation(program: Int, name: String): Int
    fun uniform1i(loc: Int, v: Int)
    fun uniform1f(loc: Int, v: Float)
    fun uniform2f(loc: Int, a: Float, b: Float)
    fun uniform4f(loc: Int, a: Float, b: Float, c: Float, d: Float)
    fun uniformMatrix3fv(loc: Int, m: FloatArray)

    fun viewport(x: Int, y: Int, w: Int, h: Int)
    fun scissor(x: Int, y: Int, w: Int, h: Int)
    fun enable(cap: Int)
    fun disable(cap: Int)
    fun blendFunc(src: Int, dst: Int)
    fun blendFuncSeparate(srcRgb: Int, dstRgb: Int, srcA: Int, dstA: Int)
    fun blendEquation(mode: Int)
    fun clearColor(r: Float, g: Float, b: Float, a: Float)
    fun clear(mask: Int)
    fun colorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean)
    fun pixelStorei(pname: Int, v: Int)
    fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, dst: ByteBuffer)
    /** Lectura hacia el búfer de empaquetado (PBO) que esté enlazado, sin esperar a la GPU. */
    fun readPixelsToPbo(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, offset: Int)
    fun fenceSync(): Long
    /** true si la GPU ya pasó la valla (sin bloquear si timeoutNs = 0). */
    fun clientWaitSync(sync: Long, timeoutNs: Long): Boolean
    fun deleteSync(sync: Long)
    fun flush()
    fun finish()
    fun getInteger(pname: Int): Int
    fun getString(name: Int): String?
    fun getError(): Int

    companion object {
        const val TEXTURE_2D = 0x0DE1
        const val TEXTURE0 = 0x84C0
        const val TEXTURE_MIN_FILTER = 0x2801
        const val TEXTURE_MAG_FILTER = 0x2800
        const val TEXTURE_WRAP_S = 0x2802
        const val TEXTURE_WRAP_T = 0x2803
        const val TEXTURE_BASE_LEVEL = 0x813C
        const val TEXTURE_MAX_LEVEL = 0x813D
        const val NEAREST = 0x2600
        const val LINEAR = 0x2601
        const val LINEAR_MIPMAP_LINEAR = 0x2703
        const val CLAMP_TO_EDGE = 0x812F
        const val REPEAT = 0x2901
        const val RGBA = 0x1908
        const val RGBA8 = 0x8058
        const val RED = 0x1903
        const val R8 = 0x8229
        const val R16F = 0x822D
        const val RGBA16F = 0x881A
        const val HALF_FLOAT = 0x140B
        const val UNSIGNED_BYTE = 0x1401
        const val FLOAT = 0x1406

        const val FRAMEBUFFER = 0x8D40
        const val READ_FRAMEBUFFER = 0x8CA8
        const val DRAW_FRAMEBUFFER = 0x8CA9
        const val COLOR_ATTACHMENT0 = 0x8CE0
        const val FRAMEBUFFER_COMPLETE = 0x8CD5
        const val COLOR_BUFFER_BIT = 0x4000

        const val ARRAY_BUFFER = 0x8892
        const val PIXEL_PACK_BUFFER = 0x88EB
        const val STATIC_DRAW = 0x88E4
        const val DYNAMIC_DRAW = 0x88E8
        const val STREAM_DRAW = 0x88E0
        const val STREAM_READ = 0x88E1

        const val TRIANGLES = 0x0004
        const val TRIANGLE_STRIP = 0x0005
        const val LINES = 0x0001

        const val VERTEX_SHADER = 0x8B31
        const val FRAGMENT_SHADER = 0x8B30
        const val COMPILE_STATUS = 0x8B81
        const val LINK_STATUS = 0x8B82

        const val BLEND = 0x0BE2
        const val SCISSOR_TEST = 0x0C11
        const val ZERO = 0
        const val ONE = 1
        const val SRC_ALPHA = 0x0302
        const val ONE_MINUS_SRC_ALPHA = 0x0303
        const val DST_ALPHA = 0x0304
        const val ONE_MINUS_DST_ALPHA = 0x0305
        const val DST_COLOR = 0x0306
        const val ONE_MINUS_SRC_COLOR = 0x0301
        const val ONE_MINUS_DST_COLOR = 0x0307
        const val FUNC_ADD = 0x8006
        const val FUNC_REVERSE_SUBTRACT = 0x800B
        const val MIN = 0x8007
        const val MAX = 0x8008

        const val PACK_ALIGNMENT = 0x0D05
        const val UNPACK_ALIGNMENT = 0x0CF5
        const val MAX_TEXTURE_SIZE = 0x0D33
        const val EXTENSIONS = 0x1F03
        const val RENDERER = 0x1F01
        const val VERSION = 0x1F02
        const val NO_ERROR = 0
    }
}
