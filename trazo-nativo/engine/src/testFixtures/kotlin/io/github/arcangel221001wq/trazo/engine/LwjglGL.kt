package io.github.arcangel221001wq.trazo.engine

import org.lwjgl.egl.EGL
import org.lwjgl.egl.EGL10
import org.lwjgl.egl.EGL12
import org.lwjgl.egl.EGL14
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES20
import org.lwjgl.opengles.GLES30
import org.lwjgl.system.MemoryStack
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ByteBuffer
import java.nio.FloatBuffer
import javax.imageio.ImageIO

/** OpenGL ES 3 real en la computadora (Mesa, sin pantalla) para probar el motor tal como corre en Android. */
class LwjglGL : GL {
    override fun genTexture() = GLES20.glGenTextures()
    override fun deleteTexture(id: Int) = GLES20.glDeleteTextures(id)
    override fun bindTexture(target: Int, id: Int) = GLES20.glBindTexture(target, id)
    override fun activeTexture(unit: Int) = GLES20.glActiveTexture(unit)
    override fun texStorage2D(target: Int, levels: Int, internalFormat: Int, w: Int, h: Int) =
        GLES30.glTexStorage2D(target, levels, internalFormat, w, h)
    override fun texSubImage2D(target: Int, level: Int, x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer) =
        GLES20.glTexSubImage2D(target, level, x, y, w, h, format, type, data)
    override fun texParameteri(target: Int, pname: Int, value: Int) = GLES20.glTexParameteri(target, pname, value)
    override fun generateMipmap(target: Int) = GLES20.glGenerateMipmap(target)

    override fun genFramebuffer() = GLES20.glGenFramebuffers()
    override fun deleteFramebuffer(id: Int) = GLES20.glDeleteFramebuffers(id)
    override fun bindFramebuffer(target: Int, id: Int) = GLES20.glBindFramebuffer(target, id)
    override fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int) =
        GLES20.glFramebufferTexture2D(target, attachment, texTarget, tex, level)
    override fun checkFramebufferStatus(target: Int) = GLES20.glCheckFramebufferStatus(target)
    override fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int) =
        GLES30.glBlitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter)

    override fun genBuffer() = GLES20.glGenBuffers()
    override fun deleteBuffer(id: Int) = GLES20.glDeleteBuffers(id)
    override fun bindBuffer(target: Int, id: Int) = GLES20.glBindBuffer(target, id)
    override fun bufferData(target: Int, size: Int, usage: Int) = GLES20.glBufferData(target, size.toLong(), usage)
    override fun bufferData(target: Int, data: FloatBuffer, usage: Int) = GLES20.glBufferData(target, data, usage)
    override fun bufferSubData(target: Int, offset: Int, data: FloatBuffer) = GLES20.glBufferSubData(target, offset.toLong(), data)
    override fun mapBufferRangeRead(target: Int, offset: Int, length: Int): ByteBuffer? =
        GLES30.glMapBufferRange(target, offset.toLong(), length.toLong(), GLES30.GL_MAP_READ_BIT)
    override fun unmapBuffer(target: Int) = GLES30.glUnmapBuffer(target)

    override fun genVertexArray() = GLES30.glGenVertexArrays()
    override fun deleteVertexArray(id: Int) = GLES30.glDeleteVertexArrays(id)
    override fun bindVertexArray(id: Int) = GLES30.glBindVertexArray(id)
    override fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) =
        GLES20.glVertexAttribPointer(index, size, type, normalized, stride, offset.toLong())
    override fun enableVertexAttribArray(index: Int) = GLES20.glEnableVertexAttribArray(index)
    override fun vertexAttribDivisor(index: Int, divisor: Int) = GLES30.glVertexAttribDivisor(index, divisor)
    override fun drawArrays(mode: Int, first: Int, count: Int) = GLES20.glDrawArrays(mode, first, count)
    override fun drawArraysInstanced(mode: Int, first: Int, count: Int, instances: Int) = GLES30.glDrawArraysInstanced(mode, first, count, instances)

    override fun createShader(type: Int) = GLES20.glCreateShader(type)
    override fun shaderSource(shader: Int, src: String) = GLES20.glShaderSource(shader, src)
    override fun compileShader(shader: Int) = GLES20.glCompileShader(shader)
    override fun getShaderiv(shader: Int, pname: Int) = GLES20.glGetShaderi(shader, pname)
    override fun getShaderInfoLog(shader: Int): String = GLES20.glGetShaderInfoLog(shader)
    override fun deleteShader(shader: Int) = GLES20.glDeleteShader(shader)
    override fun createProgram() = GLES20.glCreateProgram()
    override fun attachShader(program: Int, shader: Int) = GLES20.glAttachShader(program, shader)
    override fun bindAttribLocation(program: Int, index: Int, name: String) = GLES20.glBindAttribLocation(program, index, name)
    override fun linkProgram(program: Int) = GLES20.glLinkProgram(program)
    override fun getProgramiv(program: Int, pname: Int) = GLES20.glGetProgrami(program, pname)
    override fun getProgramInfoLog(program: Int): String = GLES20.glGetProgramInfoLog(program)
    override fun useProgram(program: Int) = GLES20.glUseProgram(program)
    override fun deleteProgram(program: Int) = GLES20.glDeleteProgram(program)
    override fun getUniformLocation(program: Int, name: String) = GLES20.glGetUniformLocation(program, name)
    override fun uniform1i(loc: Int, v: Int) = GLES20.glUniform1i(loc, v)
    override fun uniform1f(loc: Int, v: Float) = GLES20.glUniform1f(loc, v)
    override fun uniform2f(loc: Int, a: Float, b: Float) = GLES20.glUniform2f(loc, a, b)
    override fun uniform4f(loc: Int, a: Float, b: Float, c: Float, d: Float) = GLES20.glUniform4f(loc, a, b, c, d)
    override fun uniformMatrix3fv(loc: Int, m: FloatArray) = GLES20.glUniformMatrix3fv(loc, false, m)

    override fun viewport(x: Int, y: Int, w: Int, h: Int) = GLES20.glViewport(x, y, w, h)
    override fun scissor(x: Int, y: Int, w: Int, h: Int) = GLES20.glScissor(x, y, w, h)
    override fun enable(cap: Int) = GLES20.glEnable(cap)
    override fun disable(cap: Int) = GLES20.glDisable(cap)
    override fun blendFunc(src: Int, dst: Int) = GLES20.glBlendFunc(src, dst)
    override fun blendFuncSeparate(srcRgb: Int, dstRgb: Int, srcA: Int, dstA: Int) = GLES20.glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA)
    override fun blendEquation(mode: Int) = GLES20.glBlendEquation(mode)
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) = GLES20.glClearColor(r, g, b, a)
    override fun clear(mask: Int) = GLES20.glClear(mask)
    override fun pixelStorei(pname: Int, v: Int) = GLES20.glPixelStorei(pname, v)
    override fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, dst: ByteBuffer) = GLES20.glReadPixels(x, y, w, h, format, type, dst)
    override fun readPixelsToPbo(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, offset: Int) = GLES20.glReadPixels(x, y, w, h, format, type, offset.toLong())
    override fun fenceSync(): Long = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
    override fun clientWaitSync(sync: Long, timeoutNs: Long): Boolean {
        val r = GLES30.glClientWaitSync(sync, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, timeoutNs)
        return r == GLES30.GL_ALREADY_SIGNALED || r == GLES30.GL_CONDITION_SATISFIED
    }
    override fun deleteSync(sync: Long) = GLES30.glDeleteSync(sync)
    override fun flush() = GLES20.glFlush()
    override fun finish() = GLES20.glFinish()
    override fun getInteger(pname: Int) = GLES20.glGetInteger(pname)
    override fun getString(name: Int): String? = GLES20.glGetString(name)
    override fun getError() = GLES20.glGetError()
}

/**
 * Un contexto de OpenGL ES 3.0 sin pantalla (Mesa «surfaceless»). Queda puesto en el hilo que lo crea; puede haber varios a la vez,
 * cada uno en su hilo.
 */
class MesaContext : AutoCloseable {
    private val config: Long
    private val context: Long
    private var surface: Long

    init {
        MemoryStack.stackPush().use { s ->
            val attrs = s.ints(
                EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT, EGL12.EGL_RENDERABLE_TYPE, 0x40 /* ES3 */,
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_ALPHA_SIZE, 8, EGL10.EGL_NONE)
            val cfgs = s.mallocPointer(1); val n = s.mallocInt(1)
            check(EGL12.eglBindAPI(EGL14.EGL_OPENGL_ES_API)) { "eglBindAPI falló" }
            check(EGL10.eglChooseConfig(display, attrs, cfgs, n) && n[0] > 0) { "sin configuración EGL" }
            config = cfgs[0]
            context = EGL10.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, s.ints(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL10.EGL_NONE))
            check(context != EGL10.EGL_NO_CONTEXT) { "sin contexto ES3" }
        }
        surface = buffer(16, 16)
        GLES.createCapabilities()
    }

    /** Crea una superficie de [w] × [h] px y la deja puesta. */
    private fun buffer(w: Int, h: Int): Long = MemoryStack.stackPush().use { s ->
        val b = EGL10.eglCreatePbufferSurface(display, config, s.ints(EGL10.EGL_WIDTH, w, EGL10.EGL_HEIGHT, h, EGL10.EGL_NONE))
        check(b != EGL10.EGL_NO_SURFACE && EGL10.eglMakeCurrent(display, b, b, context)) { "eglMakeCurrent falló" }
        b
    }

    /** La «pantalla» (el framebuffer 0) pasa a medir [w] × [h] px. */
    fun screen(w: Int, h: Int) {
        val old = surface
        surface = buffer(w, h)
        EGL10.eglDestroySurface(display, old)
    }

    override fun close() {
        EGL10.eglMakeCurrent(display, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
        EGL10.eglDestroySurface(display, surface)
        EGL10.eglDestroyContext(display, context)
        GLES.setCapabilities(null)
    }

    private companion object {
        val display: Long by lazy {
            val d = EGL10.eglGetDisplay(0L)
            check(d != EGL10.EGL_NO_DISPLAY) { "sin pantalla EGL" }
            MemoryStack.stackPush().use { s ->
                val maj = s.mallocInt(1); val min = s.mallocInt(1)
                check(EGL10.eglInitialize(d, maj, min)) { "eglInitialize falló" }
                EGL.createDisplayCapabilities(d, maj[0], min[0])
            }
            d
        }
    }
}

/** El contexto de las pruebas del motor: uno por proceso, en el hilo de JUnit. */
object TestGL {
    val gl: GL by lazy {
        MesaContext()
        info = "${GLES20.glGetString(GLES20.GL_RENDERER)} · ${GLES20.glGetString(GLES20.GL_VERSION)}"
        StrictGL(LwjglGL())
    }
    var info = ""
        private set

    val outDir: File by lazy { File(System.getProperty("trazo.out") ?: "build/test-out").also { it.mkdirs() } }

    /** Guarda píxeles RGBA (premultiplicados, fila 0 abajo como los da OpenGL) como PNG para mirarlos. */
    fun savePng(name: String, w: Int, h: Int, px: ByteBuffer, flip: Boolean = true) {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until h) for (x in 0 until w) {
            val i = ((if (flip) h - 1 - y else y) * w + x) * 4
            val a = px.get(i + 3).toInt() and 255
            fun un(c: Int) = if (a == 0) 0 else minOf(255, (c * 255 + a / 2) / a)
            val r = un(px.get(i).toInt() and 255); val g = un(px.get(i + 1).toInt() and 255); val b = un(px.get(i + 2).toInt() and 255)
            img.setRGB(x, y, (a shl 24) or (r shl 16) or (g shl 8) or b)
        }
        ImageIO.write(img, "png", File(outDir, "$name.png"))
    }
}
