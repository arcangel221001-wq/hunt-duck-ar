package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max

/** Programas, geometría y operaciones básicas de la GPU, compartidos por todo el motor. */
class Gfx(val gl: GL) {
    val quad = Quad(gl)

    // los de pintar y mostrar se compilan al empezar, para que el primer trazo no se frene
    val copy = Program(gl, Shaders.QUAD_VS, Shaders.COPY_FS)
    val fill = Program(gl, Shaders.QUAD_VS, Shaders.FILL_FS)
    val check = Program(gl, Shaders.QUAD_VS, Shaders.CHECK_FS)
    val layer = Program(gl, Shaders.QUAD_VS, Shaders.LAYER_FS)
    val mip = Program(gl, Shaders.QUAD_VS, Shaders.MIP_FS)
    val paint = Program(gl, Shaders.QUAD_VS, Shaders.PAINT_FS)
    val dab = Program(gl, Shaders.DAB_VS, Shaders.DAB_FS, listOf("a_p", "a_d", "a_m"))
    val smudge = Program(gl, Shaders.SMUDGE_VS, Shaders.SMUDGE_FS)
    val dot = Program(gl, Shaders.DOT_VS, Shaders.DOT_FS, listOf("a_p", "a_d", "a_c"))
    val line = Program(gl, Shaders.LINE_VS, Shaders.LINE_FS, listOf("a_p", "a_s", "a_w", "a_c"))

    // los demás, la primera vez que hacen falta
    val copySel by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.COPY_SEL_FS) }
    val fillSel by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.FILL_SEL_FS) }
    val selComb by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.SEL_FS) }
    val selView by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.SEL_VIEW_FS) }
    val alpha by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.ALPHA_FS) }
    val blur by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.BLUR_FS) }
    val motion by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.MOTION_FS) }
    val adj by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.ADJ_FS) }
    val mixFx by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.MIX_FS) }
    val warp by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.WARP_FS) }
    val liquify by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.LIQUIFY_FS) }
    val liquified by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.LIQUIFIED_FS) }
    val grid by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.GRID_FS) }
    val any by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.ANY_FS) }
    val place by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.PLACE_FS) }
    val tinted by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.TINTED_FS) }
    val dither by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.DITHER_FS) }

    val dabs = quad.instanced(8, 4096)
    val dots = quad.instanced(8, 1024)
    val lines = quad.instanced(12, 2048)

    /** La llama [tex] cuando la GPU se queda sin memoria: suelta algo que se pueda soltar y devuelve true, o false si no hay nada. */
    var freeMemory: () -> Boolean = { false }

    /** Una textura nueva, sin limpiar. Si no entra en la memoria de la GPU, se suelta lo que se pueda y se intenta otra vez. */
    fun tex(w: Int, h: Int, fmt: TexFmt = TexFmt.RGBA8, filter: Int = GL.LINEAR, mips: Boolean = false): Tex {
        while (true) {
            try { return Tex(gl, w, h, fmt, filter, mips) } catch (e: GpuMemoryException) { if (!freeMemory()) throw e }
        }
    }

    val maxTex: Int = gl.getInteger(GL.MAX_TEXTURE_SIZE).coerceAtLeast(2048)
    val renderer: String = gl.getString(GL.RENDERER) ?: "?"
    val version: String = gl.getString(GL.VERSION) ?: "?"

    /**
     * Un píxel blanco. Va en los muestreadores que un paso no usa: así nunca queda puesta la textura de un paso anterior,
     * que podría ser justo aquella en la que se está dibujando (leer y escribir la misma no está definido en OpenGL ES).
     */
    private val none = Tex(gl, 1, 1, filter = GL.NEAREST).also { it.clear(null, 1f, 1f, 1f, 1f) }

    /** Máscara del trazo: media precisión si la GPU puede dibujar en ella (así el aerógrafo acumula sin escalones). */
    val maskFmt: TexFmt = if (renders(TexFmt.R16F)) TexFmt.R16F else TexFmt.R8

    /** La GPU puede dibujar en texturas de este formato (lo normal, pero en ES 3.0 no es obligatorio con las de coma flotante). */
    fun renders(f: TexFmt): Boolean {
        var t: Tex? = null
        return try {
            t = Tex(gl, 4, 4, f)
            t.clear()
            gl.getError() == GL.NO_ERROR
        } catch (e: RuntimeException) { gl.getError(); false } finally { t?.release() }
    }

    /** El grano del papel (se repite cada [PaperGrain.N] px). */
    val grain: Tex by lazy { byteTex(PaperGrain.N, PaperGrain.N, PaperGrain.make()).also { it.repeat() } }

    /** Una textura de un byte por píxel con [px] (fila 0 arriba). */
    fun byteTex(w: Int, h: Int, px: ByteArray, mips: Boolean = false): Tex {
        val t = tex(w, h, TexFmt.R8, mips = mips)
        try { t.write(t.full, directOf(px, w * h)); t.updateMips() } catch (e: RuntimeException) { t.release(); throw e }
        return t
    }

    // ---------- pasos ----------

    /**
     * Pone [t] en el muestreador [name] del programa, en la unidad [unit]; sin textura, la neutra (hay que ponerla siempre, aunque
     * el programa no la vaya a leer).
     */
    fun sampler(p: Program, name: String, unit: Int, t: Tex?) { (t ?: none).bind(unit); p.i(name, unit) }

    /** La selección (o ninguna) en u_sel y u_hasSel. */
    fun selection(p: Program, unit: Int, sel: Tex?) { sampler(p, "u_sel", unit, sel); p.i("u_hasSel", if (sel != null) 1 else 0) }

    /**
     * Dibuja con [p] el rectángulo [r] (px) de un destino de [w] × [h]. En v_t llegan las coordenadas del documento (0..1),
     * iguales para todas las texturas de su tamaño.
     */
    fun docPass(p: Program, r: IRect, w: Int, h: Int) {
        val u = Affine.unitTo(r)
        p.m("u_m", Affine.pxToClip(w, h) * u)
        p.m("u_t", Affine.scale(1f / w, 1f / h) * u)
        quad.draw()
    }

    /** Dibuja con [p] en todo [dst] (que ya es el destino), con v_t de 0 a 1. */
    fun fullPass(p: Program, dst: Tex) = docPass(p, dst.full, dst.w, dst.h)

    /** Copia un rectángulo entre dos texturas del mismo tamaño (sin mezclar). */
    fun copyRect(src: Tex, dst: Tex, r: IRect) = blit(src, r, dst, r.x0, r.y0)

    /** Copia el rectángulo [sr] de [src] a [dst] en ([dx], [dy]), sin escalar. */
    fun blit(src: Tex, sr: IRect, dst: Tex, dx: Int, dy: Int) {
        if (sr.empty) return
        blitTo(src, dst, sr.x0, sr.y0, sr.x1, sr.y1, dx, dy, dx + sr.w, dy + sr.h, GL.NEAREST)
    }

    /** Copia un rectángulo a otro (estirado o volteado si hace falta). */
    fun blitTo(src: Tex, dst: Tex, sx0: Int, sy0: Int, sx1: Int, sy1: Int, dx0: Int, dy0: Int, dx1: Int, dy1: Int, filter: Int) {
        val sf = src.fbo(); val df = dst.fbo()
        gl.bindFramebuffer(GL.READ_FRAMEBUFFER, sf)
        gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, df)
        gl.blitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, GL.COLOR_BUFFER_BIT, filter)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        dst.mipsDirty = true
    }

    /** Una textura nueva del tamaño y formato de [src] con su contenido. */
    fun cloneOf(src: Tex): Tex = tex(src.w, src.h, src.fmt).also { copyRect(src, it, src.full) }

    /** Dibuja [src] entera en [dst], estirada (bilineal) y sin mezclar. */
    fun drawScaled(src: Tex, dst: Tex) {
        dst.target(); noBlend()
        copy.use()
        sampler(copy, "u_tex", 0, src); copy.f("u_op", 1f)
        fullPass(copy, dst)
        dst.mipsDirty = true
    }

    /**
     * [src] a otro tamaño, en una textura nueva. Al achicar se baja a la mitad varias veces (promediando): con una sola
     * pasada bilineal se saltarían píxeles y los bordes quedarían dentados.
     */
    fun resized(src: Tex, tw: Int, th: Int): Tex {
        var cur = src
        fun step(w: Int, h: Int) {
            val n = try { tex(w, h, src.fmt) } catch (e: RuntimeException) { if (cur !== src) cur.release(); throw e }
            drawScaled(cur, n)
            if (cur !== src) cur.release()
            cur = n
        }
        while (cur.w > tw * 2 || cur.h > th * 2) step(max(tw, (cur.w + 1) / 2), max(th, (cur.h + 1) / 2))
        step(tw, th)
        return cur
    }

    /**
     * Vuelve a calcular los mipmaps de [t] solo dentro de [r0] (en vez de toda la textura): así alejar la vista
     * mientras se pinta sigue siendo fluido aun en lienzos grandes.
     */
    fun updateMips(t: Tex, r0: IRect) {
        if (!t.mips) return
        if (!t.mipsReady) { t.mipsDirty = true; t.updateMips(); return }
        var r = r0.clip(t.w, t.h)
        noBlend()
        mip.use()
        for (lvl in 1 until t.levels) {
            val nw = max(1, t.w shr lvl); val nh = max(1, t.h shr lvl)
            r = IRect(r.x0 / 2 - 1, r.y0 / 2 - 1, (r.x1 + 1) / 2 + 1, (r.y1 + 1) / 2 + 1).clip(nw, nh)
            if (r.empty) break
            // solo se puede leer el nivel anterior mientras se dibuja en este
            t.setLevels(lvl - 1, lvl - 1)
            t.targetLevel(lvl)
            sampler(mip, "u_tex", 0, t); mip.f("u_lod", 0f)
            // el centro de cada bloque de 2×2 del nivel anterior es el centro del píxel de este
            docPass(mip, r, nw, nh)
        }
        t.setLevels(0, t.levels - 1)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        t.mipsDirty = false
    }

    // ---------- mezclas ----------

    private fun blend() { gl.enable(GL.BLEND); gl.blendEquation(GL.FUNC_ADD) }
    fun blendNormal() { blend(); gl.blendFunc(GL.ONE, GL.ONE_MINUS_SRC_ALPHA) }
    /** Solo donde ya hay color (bloqueo de transparencia). */
    fun blendAtop() { blend(); gl.blendFuncSeparate(GL.DST_ALPHA, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE) }
    fun blendErase() { blend(); gl.blendFuncSeparate(GL.ZERO, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE_MINUS_SRC_ALPHA) }
    /** Cobertura de la máscara: c = s + c·(1 − s). */
    fun blendCover() { blend(); gl.blendFunc(GL.ONE, GL.ONE_MINUS_SRC_COLOR) }
    fun noBlend() = gl.disable(GL.BLEND)

    /**
     * Después de un error a mitad de un paso: deja OpenGL como lo espera cualquier paso (sin mezcla ni recorte, sin búfer de
     * lectura puesto, en la unidad 0 y sin errores guardados).
     */
    fun recover() {
        gl.disable(GL.BLEND); gl.disable(GL.SCISSOR_TEST)
        gl.bindBuffer(GL.PIXEL_PACK_BUFFER, 0)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        gl.activeTexture(GL.TEXTURE0)
        dabs.reset(); dots.reset(); lines.reset()
        var n = 0
        while (gl.getError() != GL.NO_ERROR && n < 16) n++
    }

    fun release() { none.release() }
}
