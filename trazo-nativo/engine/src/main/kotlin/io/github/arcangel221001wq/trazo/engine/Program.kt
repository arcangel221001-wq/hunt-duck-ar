package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min

/** Un programa de la GPU (vértices + píxeles) y sus uniformes por nombre. */
class Program(private val gl: GL, vs: String, fs: String, attribs: List<String> = listOf("a_p")) {
    val id: Int
    private val locs = HashMap<String, Int>()
    private val m9 = FloatArray(9)

    init {
        val v = compile(GL.VERTEX_SHADER, vs)
        val f = try { compile(GL.FRAGMENT_SHADER, fs) } catch (e: IllegalStateException) { gl.deleteShader(v); throw e }
        id = gl.createProgram()
        gl.attachShader(id, v); gl.attachShader(id, f)
        attribs.forEachIndexed { i, n -> gl.bindAttribLocation(id, i, n) }
        gl.linkProgram(id)
        // ya enlazados, los shaders sueltos no hacen falta
        gl.deleteShader(v); gl.deleteShader(f)
        if (gl.getProgramiv(id, GL.LINK_STATUS) == 0) {
            val log = gl.getProgramInfoLog(id); gl.deleteProgram(id)
            throw IllegalStateException("programa: $log")
        }
    }

    private fun compile(type: Int, src: String): Int {
        val s = gl.createShader(type)
        gl.shaderSource(s, src); gl.compileShader(s)
        if (gl.getShaderiv(s, GL.COMPILE_STATUS) == 0) {
            val log = gl.getShaderInfoLog(s); gl.deleteShader(s)
            throw IllegalStateException("shader: $log\n$src")
        }
        return s
    }

    fun use(): Program { gl.useProgram(id); return this }
    /** −1 si el programa no tiene ese uniforme (OpenGL ignora lo que se le ponga). */
    fun loc(n: String) = locs.getOrPut(n) { gl.getUniformLocation(id, n) }
    fun i(n: String, v: Int) = gl.uniform1i(loc(n), v)
    fun f(n: String, v: Float) = gl.uniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = gl.uniform2f(loc(n), a, b)
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = gl.uniform4f(loc(n), a, b, c, d)
    fun f4(n: String, v: FloatArray) = gl.uniform4f(loc(n), v[0], v[1], v[2], v[3])
    /** Un color 0xRRGGBB con su alfa (sin premultiplicar). */
    fun rgb(n: String, c: Int, a: Float) = gl.uniform4f(loc(n), Rgb.r(c), Rgb.g(c), Rgb.b(c), a)
    fun m(n: String, a: Affine) = gl.uniformMatrix3fv(loc(n), a.mat3(m9))
    /** Matriz 3×3 cualquiera (en orden de columnas), p. ej. una homografía. */
    fun mat(n: String, v: FloatArray) = gl.uniformMatrix3fv(loc(n), v)
    fun release() = gl.deleteProgram(id)
}

/** Los canales (0..1) de un color 0xRRGGBB. */
object Rgb {
    fun r(c: Int) = ((c shr 16) and 255) / 255f
    fun g(c: Int) = ((c shr 8) and 255) / 255f
    fun b(c: Int) = (c and 255) / 255f
}

/** Cuadrado unidad (0..1) para dibujar rectángulos, y búferes de estampas para el pincel. */
class Quad(private val gl: GL) {
    private val vao = gl.genVertexArray()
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

    /** Para dibujar muchos cuadrados de una vez, con [per] números por cada uno (atributos de a 4: 1, 2, 3…). */
    fun instanced(per: Int, max: Int): Instanced = Instanced(gl, vbo, per, max)

    class Instanced(private val gl: GL, quadVbo: Int, private val per: Int, val max: Int) {
        private val vao = gl.genVertexArray()
        private val ibo = gl.genBuffer()
        private val data: FloatBuffer = ByteBuffer.allocateDirect(per * max * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        var count = 0
            private set
        val full get() = count >= max

        init {
            gl.bindVertexArray(vao)
            gl.bindBuffer(GL.ARRAY_BUFFER, quadVbo)
            gl.vertexAttribPointer(0, 2, GL.FLOAT, false, 8, 0)
            gl.enableVertexAttribArray(0)
            gl.bindBuffer(GL.ARRAY_BUFFER, ibo)
            gl.bufferData(GL.ARRAY_BUFFER, per * max * 4, GL.STREAM_DRAW)
            var off = 0; var idx = 1
            while (off < per) {
                val n = min(4, per - off)
                gl.vertexAttribPointer(idx, n, GL.FLOAT, false, per * 4, off * 4)
                gl.enableVertexAttribArray(idx); gl.vertexAttribDivisor(idx, 1)
                off += n; idx++
            }
            gl.bindVertexArray(0)
        }

        fun reset() { data.clear(); count = 0 }

        /** [n] instancias seguidas de [src] (sus números, desde la instancia [from]). Entran como mucho [max] − [count]. */
        fun put(src: FloatArray, from: Int, n: Int) { data.put(src, from * per, n * per); count += n }

        fun put8(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float) {
            data.put(a); data.put(b); data.put(c); data.put(d); data.put(e); data.put(f); data.put(g); data.put(h); count++
        }

        fun put12(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float, g: Float, h: Float, i: Float, j: Float, k: Float, l: Float) {
            data.put(a); data.put(b); data.put(c); data.put(d); data.put(e); data.put(f); data.put(g); data.put(h)
            data.put(i); data.put(j); data.put(k); data.put(l); count++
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

    private companion object {
        fun floats(vararg v: Float): FloatBuffer {
            val b = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            b.put(v); b.flip()
            return b
        }
    }
}
