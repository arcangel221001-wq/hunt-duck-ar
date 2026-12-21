package io.github.arcangel221001wq.trazo.gl

import android.opengl.GLES30
import io.github.arcangel221001wq.trazo.engine.GL
import java.nio.ByteBuffer
import java.nio.FloatBuffer

/** El motor sobre OpenGL ES 3.0 de Android. */
class AndroidGL : GL {
    private val i1 = IntArray(1)

    override fun genTexture(): Int { GLES30.glGenTextures(1, i1, 0); return i1[0] }
    override fun deleteTexture(id: Int) { i1[0] = id; GLES30.glDeleteTextures(1, i1, 0) }
    override fun bindTexture(target: Int, id: Int) = GLES30.glBindTexture(target, id)
    override fun activeTexture(unit: Int) = GLES30.glActiveTexture(unit)
    override fun texImage2D(target: Int, level: Int, internalFormat: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer?) =
        GLES30.glTexImage2D(target, level, internalFormat, w, h, 0, format, type, data)
    override fun texSubImage2D(target: Int, level: Int, x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, data: ByteBuffer) =
        GLES30.glTexSubImage2D(target, level, x, y, w, h, format, type, data)
    override fun texParameteri(target: Int, pname: Int, value: Int) = GLES30.glTexParameteri(target, pname, value)
    override fun generateMipmap(target: Int) = GLES30.glGenerateMipmap(target)
    override fun copyTexSubImage2D(target: Int, level: Int, dx: Int, dy: Int, x: Int, y: Int, w: Int, h: Int) =
        GLES30.glCopyTexSubImage2D(target, level, dx, dy, x, y, w, h)

    override fun genFramebuffer(): Int { GLES30.glGenFramebuffers(1, i1, 0); return i1[0] }
    override fun deleteFramebuffer(id: Int) { i1[0] = id; GLES30.glDeleteFramebuffers(1, i1, 0) }
    override fun bindFramebuffer(target: Int, id: Int) = GLES30.glBindFramebuffer(target, id)
    override fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int) =
        GLES30.glFramebufferTexture2D(target, attachment, texTarget, tex, level)
    override fun checkFramebufferStatus(target: Int) = GLES30.glCheckFramebufferStatus(target)
    override fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int) =
        GLES30.glBlitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter)

    override fun genBuffer(): Int { GLES30.glGenBuffers(1, i1, 0); return i1[0] }
    override fun deleteBuffer(id: Int) { i1[0] = id; GLES30.glDeleteBuffers(1, i1, 0) }
    override fun bindBuffer(target: Int, id: Int) = GLES30.glBindBuffer(target, id)
    override fun bufferData(target: Int, size: Int, usage: Int) = GLES30.glBufferData(target, size, null, usage)
    override fun bufferData(target: Int, data: FloatBuffer, usage: Int) = GLES30.glBufferData(target, data.remaining() * 4, data, usage)
    override fun bufferSubData(target: Int, offset: Int, data: FloatBuffer) = GLES30.glBufferSubData(target, offset, data.remaining() * 4, data)
    override fun mapBufferRangeRead(target: Int, offset: Int, length: Int): ByteBuffer? =
        GLES30.glMapBufferRange(target, offset, length, GLES30.GL_MAP_READ_BIT) as ByteBuffer?
    override fun unmapBuffer(target: Int) = GLES30.glUnmapBuffer(target)

    override fun genVertexArray(): Int { GLES30.glGenVertexArrays(1, i1, 0); return i1[0] }
    override fun deleteVertexArray(id: Int) { i1[0] = id; GLES30.glDeleteVertexArrays(1, i1, 0) }
    override fun bindVertexArray(id: Int) = GLES30.glBindVertexArray(id)
    override fun vertexAttribPointer(index: Int, size: Int, type: Int, normalized: Boolean, stride: Int, offset: Int) =
        GLES30.glVertexAttribPointer(index, size, type, normalized, stride, offset)
    override fun enableVertexAttribArray(index: Int) = GLES30.glEnableVertexAttribArray(index)
    override fun vertexAttribDivisor(index: Int, divisor: Int) = GLES30.glVertexAttribDivisor(index, divisor)
    override fun drawArrays(mode: Int, first: Int, count: Int) = GLES30.glDrawArrays(mode, first, count)
    override fun drawArraysInstanced(mode: Int, first: Int, count: Int, instances: Int) = GLES30.glDrawArraysInstanced(mode, first, count, instances)

    override fun createShader(type: Int) = GLES30.glCreateShader(type)
    override fun shaderSource(shader: Int, src: String) = GLES30.glShaderSource(shader, src)
    override fun compileShader(shader: Int) = GLES30.glCompileShader(shader)
    override fun getShaderiv(shader: Int, pname: Int): Int { GLES30.glGetShaderiv(shader, pname, i1, 0); return i1[0] }
    override fun getShaderInfoLog(shader: Int): String = GLES30.glGetShaderInfoLog(shader)
    override fun deleteShader(shader: Int) = GLES30.glDeleteShader(shader)
    override fun createProgram() = GLES30.glCreateProgram()
    override fun attachShader(program: Int, shader: Int) = GLES30.glAttachShader(program, shader)
    override fun bindAttribLocation(program: Int, index: Int, name: String) = GLES30.glBindAttribLocation(program, index, name)
    override fun linkProgram(program: Int) = GLES30.glLinkProgram(program)
    override fun getProgramiv(program: Int, pname: Int): Int { GLES30.glGetProgramiv(program, pname, i1, 0); return i1[0] }
    override fun getProgramInfoLog(program: Int): String = GLES30.glGetProgramInfoLog(program)
    override fun useProgram(program: Int) = GLES30.glUseProgram(program)
    override fun deleteProgram(program: Int) = GLES30.glDeleteProgram(program)
    override fun getUniformLocation(program: Int, name: String) = GLES30.glGetUniformLocation(program, name)
    override fun uniform1i(loc: Int, v: Int) = GLES30.glUniform1i(loc, v)
    override fun uniform1f(loc: Int, v: Float) = GLES30.glUniform1f(loc, v)
    override fun uniform2f(loc: Int, a: Float, b: Float) = GLES30.glUniform2f(loc, a, b)
    override fun uniform4f(loc: Int, a: Float, b: Float, c: Float, d: Float) = GLES30.glUniform4f(loc, a, b, c, d)
    override fun uniformMatrix3fv(loc: Int, m: FloatArray) = GLES30.glUniformMatrix3fv(loc, 1, false, m, 0)

    override fun viewport(x: Int, y: Int, w: Int, h: Int) = GLES30.glViewport(x, y, w, h)
    override fun scissor(x: Int, y: Int, w: Int, h: Int) = GLES30.glScissor(x, y, w, h)
    override fun enable(cap: Int) = GLES30.glEnable(cap)
    override fun disable(cap: Int) = GLES30.glDisable(cap)
    override fun blendFunc(src: Int, dst: Int) = GLES30.glBlendFunc(src, dst)
    override fun blendFuncSeparate(srcRgb: Int, dstRgb: Int, srcA: Int, dstA: Int) = GLES30.glBlendFuncSeparate(srcRgb, dstRgb, srcA, dstA)
    override fun blendEquation(mode: Int) = GLES30.glBlendEquation(mode)
    override fun clearColor(r: Float, g: Float, b: Float, a: Float) = GLES30.glClearColor(r, g, b, a)
    override fun clear(mask: Int) = GLES30.glClear(mask)
    override fun colorMask(r: Boolean, g: Boolean, b: Boolean, a: Boolean) = GLES30.glColorMask(r, g, b, a)
    override fun pixelStorei(pname: Int, v: Int) = GLES30.glPixelStorei(pname, v)
    override fun readPixels(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, dst: ByteBuffer) =
        GLES30.glReadPixels(x, y, w, h, format, type, dst)
    override fun readPixelsToPbo(x: Int, y: Int, w: Int, h: Int, format: Int, type: Int, offset: Int) =
        GLES30.glReadPixels(x, y, w, h, format, type, offset)
    override fun fenceSync(): Long = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
    override fun clientWaitSync(sync: Long, timeoutNs: Long): Boolean {
        val r = GLES30.glClientWaitSync(sync, GLES30.GL_SYNC_FLUSH_COMMANDS_BIT, timeoutNs)
        return r == GLES30.GL_ALREADY_SIGNALED || r == GLES30.GL_CONDITION_SATISFIED
    }
    override fun deleteSync(sync: Long) = GLES30.glDeleteSync(sync)
    override fun flush() = GLES30.glFlush()
    override fun finish() = GLES30.glFinish()
    override fun getInteger(pname: Int): Int { GLES30.glGetIntegerv(pname, i1, 0); return i1[0] }
    override fun getString(name: Int): String? = GLES30.glGetString(name)
    override fun getError() = GLES30.glGetError()
}
