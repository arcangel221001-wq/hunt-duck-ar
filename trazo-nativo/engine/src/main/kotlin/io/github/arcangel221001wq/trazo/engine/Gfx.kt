package io.github.arcangel221001wq.trazo.engine

/** Programas, geometría y operaciones básicas de la GPU, compartidos por todo el motor. */
class Gfx(val gl: GL) {
    val quad = Quad(gl)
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
    val dabs = quad.instanced(8, 4096)
    val dots = quad.instanced(8, 1024)
    val lines = quad.instanced(12, 2048)

    // selección, transformar y ajustes (se compilan la primera vez que hacen falta)
    val copySel by lazy { Program(gl, FxShaders.QUAD2_VS, FxShaders.COPY_SEL_FS) }
    val fillSel by lazy { Program(gl, FxShaders.QUAD2_VS, FxShaders.FILL_SEL_FS) }
    val selComb by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.SEL_FS) }
    val selView by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.SEL_VIEW_FS) }
    val alpha by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.ALPHA_FS) }
    val blur by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.BLUR_FS) }
    val motion by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.MOTION_FS) }
    val adj by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.ADJ_FS) }
    val mixFx by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.MIX_FS) }
    val warp by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.WARP_FS) }
    val grid by lazy { Program(gl, Shaders.QUAD_VS, FxShaders.GRID_FS) }

    /** Grano del papel: ruido suave que se repite cada 256 px (lo usan los pinceles con textura). */
    val grain: Tex by lazy {
        val n = 256
        val acc = FloatArray(n * n)
        val rnd = java.util.Random(11)
        var amp = 1f
        for (per in intArrayOf(32, 16, 8, 4, 2, 1)) {
            val cells = n / per
            val v = FloatArray(cells * cells) { rnd.nextFloat() }
            for (y in 0 until n) for (x in 0 until n) {
                val fx = x.toFloat() / per; val fy = y.toFloat() / per
                val ix = fx.toInt(); val iy = fy.toInt()
                val x0 = ix % cells; val y0 = iy % cells; val x1 = (x0 + 1) % cells; val y1 = (y0 + 1) % cells
                val tx = fx - ix; val ty = fy - iy
                val sx = tx * tx * (3 - 2 * tx); val sy = ty * ty * (3 - 2 * ty)
                val a = v[y0 * cells + x0] + (v[y0 * cells + x1] - v[y0 * cells + x0]) * sx
                val c = v[y1 * cells + x0] + (v[y1 * cells + x1] - v[y1 * cells + x0]) * sx
                acc[y * n + x] += (a + (c - a) * sy) * amp
            }
            amp *= .7f
        }
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (f in acc) { if (f < lo) lo = f; if (f > hi) hi = f }
        val buf = java.nio.ByteBuffer.allocateDirect(n * n).order(java.nio.ByteOrder.nativeOrder())
        for (f in acc) {
            val u = ((f - lo) / (hi - lo)).coerceIn(0f, 1f)
            // más contraste: el papel tiene valles marcados
            val c = (u * u * (3 - 2 * u))
            buf.put((c * 255f + .5f).toInt().toByte())
        }
        buf.flip()
        Tex(gl, n, n, TexFmt.R8).also { it.write(IRect(0, 0, n, n), buf); it.repeat() }
    }

    val maxTex: Int = gl.getInteger(GL.MAX_TEXTURE_SIZE).coerceAtLeast(2048)
    val renderer: String = gl.getString(GL.RENDERER) ?: "?"
    val version: String = gl.getString(GL.VERSION) ?: "?"

    /** Máscara del trazo: media precisión si la GPU la admite (así el aerógrafo acumula sin escalones). */
    val maskFmt: TexFmt = run {
        val ext = gl.getString(GL.EXTENSIONS) ?: ""
        val ver = gl.getString(GL.VERSION) ?: ""
        val maybe = "color_buffer_half_float" in ext || "color_buffer_float" in ext || "OpenGL ES 3.2" in ver
        if (maybe && works(TexFmt.R16F)) TexFmt.R16F else TexFmt.R8
    }

    private fun works(f: TexFmt): Boolean = try {
        val t = Tex(gl, 4, 4, f)
        t.fbo(); t.release(); gl.getError(); true
    } catch (e: Exception) { gl.getError(); false }

    /** Dibuja el cuadrado unidad sobre el rectángulo r (px) de un destino W×H; las texturas fuente son del mismo tamaño. */
    fun docPass(p: Program, r: IRect, w: Int, h: Int) {
        val u = Affine.unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat())
        p.m("u_m", Affine.pxToClip(w, h) * u)
        p.m("u_t", Affine.scale(1f / w, 1f / h) * u)
        quad.draw()
    }

    /** Igual que [docPass], con u_s = coordenadas del documento (0..1) para leer la selección. */
    fun docPassSel(p: Program, r: IRect, w: Int, h: Int) {
        val u = Affine.unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat())
        val t = Affine.scale(1f / w, 1f / h) * u
        p.m("u_m", Affine.pxToClip(w, h) * u)
        p.m("u_t", t)
        p.m("u_s", t)
        quad.draw()
    }

    /** Copia un rectángulo entre dos texturas del mismo tamaño (sin mezclar). */
    fun copyRect(src: Tex, dst: Tex, r: IRect) = blit(src, r, dst, r.x0, r.y0)

    /** Copia el rectángulo sr de src a dst en (dx, dy), sin escalar. */
    fun blit(src: Tex, sr: IRect, dst: Tex, dx: Int, dy: Int) {
        if (sr.empty) return
        val sf = src.fbo(); val df = dst.fbo()
        gl.bindFramebuffer(GL.READ_FRAMEBUFFER, sf)
        gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, df)
        gl.blitFramebuffer(sr.x0, sr.y0, sr.x1, sr.y1, dx, dy, dx + sr.w, dy + sr.h, GL.COLOR_BUFFER_BIT, GL.NEAREST)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        if (dst.mips) dst.mipsDirty = true
    }

    /** Copia todo src en dst escalado (para miniaturas). */
    fun drawScaled(src: Tex, dst: Tex, op: Float = 1f) {
        dst.target()
        gl.disable(GL.BLEND)
        src.bind(0)
        copy.use(); copy.i("u_tex", 0); copy.f("u_op", op)
        copy.m("u_m", Affine.pxToClip(dst.w, dst.h) * Affine.unitTo(0f, 0f, dst.w.toFloat(), dst.h.toFloat()))
        copy.m("u_t", Affine.I)
        quad.draw()
    }

    /** Rellena r de dst con un color premultiplicado, con la mezcla que esté puesta. */
    fun fillRect(dst: Tex, r: IRect, cr: Float, cg: Float, cb: Float, ca: Float) {
        dst.target()
        fill.use(); fill.f4("u_col", cr, cg, cb, ca)
        docPass(fill, r, dst.w, dst.h)
    }

    /**
     * Vuelve a calcular los mipmaps de t solo dentro de r (en vez de toda la textura): así alejar la vista
     * mientras se pinta sigue siendo fluido aun en lienzos grandes.
     */
    fun updateMips(t: Tex, r0: IRect) {
        if (!t.mips) return
        if (!t.mipsReady) { t.mipsDirty = true; t.updateMips(); return }
        var r = r0.clip(t.w, t.h)
        if (r.empty) return
        var lw = t.w; var lh = t.h; var lvl = 0
        gl.disable(GL.BLEND)
        mip.use(); mip.i("u_tex", 0)
        t.bind(0)
        while (lw > 1 || lh > 1) {
            val nw = maxOf(1, lw / 2); val nh = maxOf(1, lh / 2)
            r = IRect(r.x0 / 2 - 1, r.y0 / 2 - 1, (r.x1 + 1) / 2 + 1, (r.y1 + 1) / 2 + 1).clip(nw, nh)
            if (r.empty) break
            gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_BASE_LEVEL, lvl)
            gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAX_LEVEL, lvl)
            val fb = t.levelFbo(lvl + 1)
            gl.bindFramebuffer(GL.FRAMEBUFFER, fb)
            gl.viewport(0, 0, nw, nh)
            mip.f("u_lod", 0f)
            val u = Affine.unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat())
            mip.m("u_m", Affine.pxToClip(nw, nh) * u)
            // centro de cada bloque de 2×2 del nivel anterior = centro del píxel del nivel nuevo
            mip.m("u_t", Affine.scale(1f / nw, 1f / nh) * u)
            quad.draw()
            lw = nw; lh = nh; lvl++
        }
        gl.bindTexture(GL.TEXTURE_2D, t.id)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_BASE_LEVEL, 0)
        gl.texParameteri(GL.TEXTURE_2D, GL.TEXTURE_MAX_LEVEL, 1000)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
        t.mipsDirty = false
    }

    fun blendNormal() { gl.enable(GL.BLEND); gl.blendEquation(GL.FUNC_ADD); gl.blendFunc(GL.ONE, GL.ONE_MINUS_SRC_ALPHA) }
    fun blendAtop() { gl.enable(GL.BLEND); gl.blendEquation(GL.FUNC_ADD); gl.blendFuncSeparate(GL.DST_ALPHA, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE) }
    fun blendErase() { gl.enable(GL.BLEND); gl.blendEquation(GL.FUNC_ADD); gl.blendFuncSeparate(GL.ZERO, GL.ONE_MINUS_SRC_ALPHA, GL.ZERO, GL.ONE_MINUS_SRC_ALPHA) }
    /** Cobertura de la máscara: c = s + c·(1 − s). */
    fun blendCover() { gl.enable(GL.BLEND); gl.blendEquation(GL.FUNC_ADD); gl.blendFunc(GL.ONE, GL.ONE_MINUS_SRC_COLOR) }
    fun noBlend() = gl.disable(GL.BLEND)
}

/**
 * Junta las capas en una textura del tamaño del documento, solo en el rectángulo que cambió.
 * Mientras se pinta, la capa activa se reemplaza por «live» (la capa con el trazo encima).
 * Igual que la versión web: una capa con recorte se ve solo donde la capa base tiene color, y se mezcla
 * con su propio modo y opacidad sobre todo lo de abajo.
 */
class Compositor(private val g: Gfx) {
    private val gl = g.gl
    var comp: Tex? = null
        private set
    private var tmp: Tex? = null
    var w = 0
        private set
    var h = 0
        private set

    fun ensure(nw: Int, nh: Int) {
        if (nw == w && nh == h && comp != null) return
        release()
        w = nw; h = nh
        comp = Tex(gl, w, h).also { it.useMips(true) }
        tmp = Tex(gl, w, h)
    }

    private fun scratch(): Tex = tmp ?: Tex(gl, w, h).also { tmp = it }

    /**
     * Recompone r. [liveLayer]/[liveTex]: la capa que se está pintando y su versión con el trazo.
     * [target]: dónde (por defecto la textura de pantalla); [paper]: incluir el color del papel.
     */
    fun recomposite(doc: Doc, r0: IRect, liveLayer: Layer? = null, liveTex: Tex? = null, target: Tex? = null, paper: Boolean = doc.paperOn) {
        val dst = target ?: comp ?: return
        val r = r0.clip(doc.w, doc.h)
        if (r.empty) return
        if (paper) dst.clear(r, doc.paperR, doc.paperG, doc.paperB, 1f) else dst.clear(r)
        fun img(l: Layer) = if (l === liveLayer && liveTex != null) liveTex else l.tex
        var base: Layer? = null
        for (l in doc.layers) {
            val isClip = l.clip && base != null
            if (!isClip) base = l
            val b = base!!
            if (!l.visible || (isClip && !b.visible) || l.opacity <= 0f) continue
            drawLayer(dst, img(l), if (l.maskOn) l.mask else null,
                if (isClip) img(b) else null, if (isClip && b.maskOn) b.mask else null, l.blend, l.opacity, r)
        }
        dst.mipsDirty = true
    }

    /** Mezcla una capa (con su máscara y su base de recorte) sobre dst en r. */
    fun drawLayer(dst: Tex, src: Tex, mask: Tex?, base: Tex?, bmask: Tex?, mode: Blend, op: Float, r: IRect) {
        val p = g.layer.use()
        src.bind(0); mask?.bind(1); base?.bind(2); bmask?.bind(3)
        p.i("u_src", 0); p.i("u_mask", 1); p.i("u_base", 2); p.i("u_bmask", 3); p.i("u_dst", 4)
        p.i("u_hasMask", if (mask != null) 1 else 0)
        p.i("u_hasBase", if (base != null) 1 else 0)
        p.i("u_hasBMask", if (bmask != null) 1 else 0)
        p.f("u_op", op)
        p.i("u_mode", mode.code)
        if (mode == Blend.NORMAL) {
            dst.target()
            g.blendNormal()
            g.docPass(p, r, dst.w, dst.h)
            g.noBlend()
        } else {
            val t = scratch()
            dst.bind(4)
            t.target()
            g.noBlend()
            g.docPass(p, r, dst.w, dst.h)
            g.copyRect(t, dst, r)
        }
        gl.activeTexture(GL.TEXTURE0)
    }

    fun release() {
        comp?.release(); tmp?.release()
        comp = null; tmp = null; w = 0; h = 0
    }
}
