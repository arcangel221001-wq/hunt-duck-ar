package io.github.arcangel221001wq.trazo.engine

import org.lwjgl.opengles.GLES20
import org.lwjgl.system.MemoryStack

/**
 * OpenGL ES 3.0 «al pie de la letra» para las pruebas. Mesa perdona cosas que la norma deja indefinidas y que en la GPU de
 * una tableta pueden dar basura o frenarla. Aquí, cualquiera de estas detiene la prueba:
 *
 *  - dibujar en una textura que también está puesta en un muestreador del programa (bucle de realimentación);
 *  - dibujar con un muestreador sin textura, o con una ya borrada;
 *  - dibujar en un nivel de mipmap que la norma no permite (textura sin tamaño fijo, fuera de BASE..MAX_LEVEL);
 *  - copiar una textura sobre sí misma;
 *  - borrar dos veces la misma textura;
 *  - cualquier error de OpenGL después de dibujar, copiar o limpiar.
 */
class StrictGL(private val d: GL) : GL by d {
    private class T(var immutable: Boolean = false, var base: Int = 0, var max: Int = 1000)
    private val tex = HashMap<Int, T>()
    private val bound = IntArray(32)
    private var unit = 0
    private val attached = HashMap<Int, Pair<Int, Int>>()
    private var drawFb = 0
    private var readFb = 0
    /** Muestreadores activos de cada programa: lugar → (nombre, unidad). */
    private val samplers = HashMap<Int, HashMap<Int, Pair<String, Int>>>()
    private var program = 0

    private fun bad(msg: String): Nothing = throw AssertionError("OpenGL estricto: $msg")
    private fun noError(where: String) { val e = d.getError(); if (e != 0) bad("error 0x${Integer.toHexString(e)} en $where") }

    override fun genTexture(): Int = d.genTexture().also { tex[it] = T() }
    override fun deleteTexture(id: Int) {
        if (id != 0 && tex.remove(id) == null) bad("se borra otra vez la textura $id")
        for (i in bound.indices) if (bound[i] == id) bound[i] = 0
        d.deleteTexture(id)
    }
    override fun activeTexture(unit: Int) { this.unit = unit - GL.TEXTURE0; d.activeTexture(unit) }
    override fun bindTexture(target: Int, id: Int) {
        if (id != 0 && id !in tex) bad("se usa la textura $id, que ya no existe")
        bound[unit] = id; d.bindTexture(target, id)
    }
    override fun texParameteri(target: Int, pname: Int, value: Int) {
        val t = tex[bound[unit]] ?: bad("texParameteri sin textura")
        if (pname == GL.TEXTURE_BASE_LEVEL) t.base = value
        if (pname == GL.TEXTURE_MAX_LEVEL) t.max = value
        d.texParameteri(target, pname, value)
    }
    override fun texStorage2D(target: Int, levels: Int, internalFormat: Int, w: Int, h: Int) {
        (tex[bound[unit]] ?: bad("texStorage2D sin textura")).immutable = true
        d.texStorage2D(target, levels, internalFormat, w, h)
    }

    override fun framebufferTexture2D(target: Int, attachment: Int, texTarget: Int, tex: Int, level: Int) {
        attached[if (target == GL.READ_FRAMEBUFFER) readFb else drawFb] = tex to level
        d.framebufferTexture2D(target, attachment, texTarget, tex, level)
    }
    override fun bindFramebuffer(target: Int, id: Int) {
        if (target != GL.READ_FRAMEBUFFER) drawFb = id
        if (target != GL.DRAW_FRAMEBUFFER) readFb = id
        d.bindFramebuffer(target, id)
    }
    override fun deleteFramebuffer(id: Int) {
        attached.remove(id); if (drawFb == id) drawFb = 0; if (readFb == id) readFb = 0
        d.deleteFramebuffer(id)
    }

    override fun linkProgram(program: Int) {
        d.linkProgram(program)
        val m = HashMap<Int, Pair<String, Int>>()
        MemoryStack.stackPush().use { s ->
            val size = s.mallocInt(1); val type = s.mallocInt(1)
            for (i in 0 until GLES20.glGetProgrami(program, GLES20.GL_ACTIVE_UNIFORMS)) {
                val n = GLES20.glGetActiveUniform(program, i, size, type)
                if (type[0] == GLES20.GL_SAMPLER_2D) m[GLES20.glGetUniformLocation(program, n)] = n to 0
            }
        }
        samplers[program] = m
    }
    override fun useProgram(program: Int) { this.program = program; d.useProgram(program) }
    override fun uniform1i(loc: Int, v: Int) {
        samplers[program]?.let { m -> m[loc]?.let { m[loc] = it.first to v } }
        d.uniform1i(loc, v)
    }

    private fun target(where: String): Pair<Int, Int>? {
        val a = attached[drawFb] ?: return null
        val t = tex[a.first] ?: bad("$where en una textura que ya no existe")
        if (!t.immutable && (a.second < t.base || a.second > t.max)) bad("$where en el nivel ${a.second} de una textura con niveles ${t.base}..${t.max} (framebuffer incompleto en ES 3.0)")
        return a
    }

    private fun check(where: String) {
        val a = target(where)
        for ((name, u) in samplers[program]?.values ?: bad("dibujar sin programa")) {
            val id = bound[u]
            if (id == 0) bad("$where: el muestreador $name no tiene textura")
            val t = tex.getValue(id)
            if (a != null && a.first == id && a.second in t.base..t.max) bad("$where: el muestreador $name lee la misma textura en la que se dibuja")
        }
    }

    override fun drawArrays(mode: Int, first: Int, count: Int) { check("drawArrays"); d.drawArrays(mode, first, count); noError("drawArrays") }
    override fun drawArraysInstanced(mode: Int, first: Int, count: Int, instances: Int) {
        check("drawArraysInstanced"); d.drawArraysInstanced(mode, first, count, instances); noError("drawArraysInstanced")
    }
    override fun clear(mask: Int) { target("clear"); d.clear(mask); noError("clear") }
    override fun blitFramebuffer(sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, mask: Int, filter: Int) {
        val a = target("blitFramebuffer"); val r = attached[readFb]
        if (a != null && a == r) bad("se copia una textura sobre sí misma")
        d.blitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, mask, filter); noError("blitFramebuffer")
    }
}
