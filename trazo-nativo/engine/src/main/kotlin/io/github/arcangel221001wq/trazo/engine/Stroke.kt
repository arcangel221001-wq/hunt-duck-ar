package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * Simetría del trazo, con centro en el medio del lienzo: 0 ninguna, 1 vertical, 2 horizontal, 3 cuadrante, 4 radial
 * (8 partes). [rotational]: las copias giran en vez de reflejarse.
 */
data class Symmetry(val mode: Int = 0, val rotational: Boolean = false) {
    val on get() = mode != 0
    companion object { val OFF = Symmetry() }
}

/** Un punto del lápiz en px del documento; t en milisegundos. */
class PenPoint(val x: Float, val y: Float, val p: Float, val t: Long)

/**
 * Lo que deja un trazo al terminar: la capa, la zona pintada y cómo era antes (para deshacer; null si no pintó nada),
 * y la zona de pantalla que hay que volver a componer.
 */
class StrokeResult(val layer: Layer, val rect: IRect?, val before: Tex?, val area: IRect?)

/**
 * Pinta un trazo en la GPU, como la versión web pero sin copiar píxeles a la CPU:
 * las estampas se acumulan en una máscara (c = s + c·(1 − s)), y mientras dura el trazo se ve «live» = capa + trazo,
 * calculado solo en la zona que cambió. La capa se toca una sola vez, al soltar.
 * El dedo (difuminar) trabaja estampa por estampa sobre «live».
 */
class StrokeRenderer(private val g: Gfx) {
    private val gl = g.gl
    private var w = 0
    private var h = 0
    private var mask: Tex? = null
    private var pred: Tex? = null
    var live: Tex? = null
        private set
    private var snap: Tex? = null
    private var carry: Tex? = null
    private var maskUsed: IRect? = null
    private var predUsed: IRect? = null

    var layer: Layer? = null
        private set
    var kind = BrushKind.PAINT
        private set
    private var bs = Brushes.all[0].defaults.copy()
    private var cr = 0f; private var cg = 0f; private var cb = 0f
    private var lock = false
    private var sym = Symmetry.OFF
    /** Selección activa (máscara R8 del tamaño del documento) que recorta el trazo; la pone el motor. */
    var sel: Tex? = null
    /** Textura de grano (la pone el motor). */
    var grain: Tex? = null
    /** La textura [t] es la punta o el grano del trazo que se está pintando (no se puede soltar). */
    fun uses(t: Tex) = layer != null && (tipTex === t || grain === t)

    /** Imagen de la punta del trazo (null = redonda) y cuánto más grande que el radio es su cuadro. */
    private var tipTex: Tex? = null
    private var ext = 1f
    /** Copias de la simetría: por cada una, la matriz L (a, b, c, d) que lleva el punto relativo al centro a la copia. */
    private var symL = FloatArray(0)
    private var symN = 0
    private var gen: StrokeGen? = null
    private var bbox: IRect? = null
    private var dirty: IRect? = null
    /** Estampas pendientes: x, y, radio, tinta y la matriz de la punta (4 números). */
    private var buf = FloatArray(8 * 512)
    private var n = 0
    private var predPts: List<PenPoint>? = null
    private var predBuf = FloatArray(8 * 256)
    private var predN = 0
    private var predRect: IRect? = null
    private var carryN = 0

    // zonas de «live» que ya tienen la capa (para el dedo), en mosaicos de 128 px
    private var tilesW = 0
    private var valid = BooleanArray(0)
    private val validList = ArrayList<Int>()

    val active get() = layer != null
    /** Largo del trazo en px del documento (para distinguir un toque de un trazo). */
    val length get() = gen?.length ?: 0f

    fun ensure(dw: Int, dh: Int) {
        if (dw == w && dh == h && mask != null) return
        release()
        w = dw; h = dh
        mask = Tex(gl, w, h, g.maskFmt).also { it.clear() }
        pred = Tex(gl, w, h, g.maskFmt).also { it.clear() }
        live = Tex(gl, w, h)
        tilesW = (w + 127) / 128
        valid = BooleanArray(tilesW * ((h + 127) / 128))
        validList.clear()
    }

    private val sink = DabSink { x, y, r, t, rot ->
        val c = kotlin.math.cos(rot); val sn = kotlin.math.sin(rot)
        put(x, y, r, t, c, sn, -sn, c)
        if (symN > 0 && kind != BrushKind.SMUDGE) images(x, y, c, sn, r, t, false)
    }

    /**
     * Copias de una estampa según la simetría (sin la original). La punta de cada copia es la original girada o reflejada
     * igual que su posición: si L lleva la posición, la matriz de la punta pasa de M a M·Lᵀ.
     */
    private fun images(x: Float, y: Float, c: Float, sn: Float, r: Float, t: Float, pred: Boolean) {
        val cx = w / 2f; val cy = h / 2f
        val dx = x - cx; val dy = y - cy
        val L = symL
        for (k in 0 until symN) {
            val a = L[k * 4]; val b = L[k * 4 + 1]; val cc = L[k * 4 + 2]; val d = L[k * 4 + 3]
            val ix = cx + a * dx + b * dy; val iy = cy + cc * dx + d * dy
            val m0 = c * a + sn * b; val m1 = c * cc + sn * d; val m2 = -sn * a + c * b; val m3 = -sn * cc + c * d
            if (pred) putPred(ix, iy, r, t, m0, m1, m2, m3) else put(ix, iy, r, t, m0, m1, m2, m3)
        }
    }

    /** Las matrices de las copias para la simetría [s] (como la versión web: centro en el medio del lienzo). */
    private fun symmetryMaps(s: Symmetry): FloatArray {
        val out = ArrayList<Float>()
        fun m(a: Float, b: Float, c: Float, d: Float) { out.add(a); out.add(b); out.add(c); out.add(d) }
        val rot = s.rotational
        when (s.mode) {
            1 -> if (rot) m(-1f, 0f, 0f, -1f) else m(-1f, 0f, 0f, 1f)
            2 -> if (rot) m(-1f, 0f, 0f, -1f) else m(1f, 0f, 0f, -1f)
            3 -> if (rot) { m(0f, -1f, 1f, 0f); m(-1f, 0f, 0f, -1f); m(0f, 1f, -1f, 0f) }
                 else { m(-1f, 0f, 0f, 1f); m(1f, 0f, 0f, -1f); m(-1f, 0f, 0f, -1f) }
            4 -> if (rot) {
                for (k in 1 until 8) m(RC[k], -RS[k], RS[k], RC[k])
            } else {
                // 4 giros de 90° del punto y de su reflejo: 8 copias, una por cada octavo
                m(0f, -1f, 1f, 0f); m(-1f, 0f, 0f, -1f); m(0f, 1f, -1f, 0f)
                m(-1f, 0f, 0f, 1f); m(0f, -1f, -1f, 0f); m(1f, 0f, 0f, -1f); m(0f, 1f, 1f, 0f)
            }
        }
        return out.toFloatArray()
    }

    private fun put(x: Float, y: Float, r: Float, t: Float, m0: Float, m1: Float, m2: Float, m3: Float) {
        if (n * 8 + 8 > buf.size) buf = buf.copyOf(buf.size * 2)
        val o = n * 8
        buf[o] = x; buf[o + 1] = y; buf[o + 2] = r; buf[o + 3] = t; buf[o + 4] = m0; buf[o + 5] = m1; buf[o + 6] = m2; buf[o + 7] = m3; n++
        val e = r * ext + 2f
        val rr = (if (kind == BrushKind.SMUDGE) IRect(floor(x).toInt() - ceil(r).toInt() - 1, floor(y).toInt() - ceil(r).toInt() - 1,
            floor(x).toInt() + ceil(r).toInt() + 2, floor(y).toInt() + ceil(r).toInt() + 2)
        else IRect.ofF(x - e, y - e, x + e, y + e)).clip(w, h)
        if (rr.empty) return
        bbox = rr.union(bbox); dirty = rr.union(dirty)
    }

    private val predSink = DabSink { x, y, r, t, rot ->
        val c = kotlin.math.cos(rot); val sn = kotlin.math.sin(rot)
        putPred(x, y, r, t, c, sn, -sn, c)
        if (symN > 0) images(x, y, c, sn, r, t, true)
    }

    private fun putPred(x: Float, y: Float, r: Float, t: Float, m0: Float, m1: Float, m2: Float, m3: Float) {
        if (predN * 8 + 8 > predBuf.size) predBuf = predBuf.copyOf(predBuf.size * 2)
        val o = predN * 8
        predBuf[o] = x; predBuf[o + 1] = y; predBuf[o + 2] = r; predBuf[o + 3] = t
        predBuf[o + 4] = m0; predBuf[o + 5] = m1; predBuf[o + 6] = m2; predBuf[o + 7] = m3; predN++
        val e = r * ext + 2f
        val rr = IRect.ofF(x - e, y - e, x + e, y + e).clip(w, h)
        if (!rr.empty) predRect = rr.union(predRect)
    }

    /**
     * Empieza un trazo en la capa [l]. [rgb]: color (0xRRGGBB). [symmetry]: copias en espejo o giradas.
     */
    fun begin(l: Layer, k: BrushKind, settings: BrushSettings, rgb: Int, symmetry: Symmetry, gamma: Float, p0: PenPoint,
              seed: Long = System.nanoTime(), tip: Tex? = null, total: Float = -1f, ends: Float = 0f) {
        reset(l, k, settings, rgb, symmetry)
        tipTex = if (k == BrushKind.SMUDGE || settings.tip.isEmpty()) null else tip
        ext = if (tipTex != null) 1.42f else 1f
        // [total]: el largo del camino si ya se conoce (formas: se afilan los dos extremos)
        val sg = StrokeGen(bs, gamma, seed, total, ends, tail = k != BrushKind.SMUDGE)
        gen = sg
        if (k == BrushKind.SMUDGE) startCarry(p0, sg)
        sg.start(p0.x, p0.y, p0.p, p0.t, sink)
    }

    private fun reset(l: Layer, k: BrushKind, settings: BrushSettings, rgb: Int, symmetry: Symmetry) {
        layer = l; kind = k; bs = settings.copy(); sym = symmetry
        symL = symmetryMaps(symmetry); symN = symL.size / 4
        tipTex = null; ext = 1f
        cr = ((rgb shr 16) and 255) / 255f; cg = ((rgb shr 8) and 255) / 255f; cb = (rgb and 255) / 255f
        lock = l.lockAlpha && k == BrushKind.PAINT
        bbox = null; dirty = null; n = 0; predPts = null; predN = 0; predRect = null; gen = null
        maskUsed?.let { mask!!.clear(it) }; maskUsed = null
        predUsed?.let { pred!!.clear(it) }; predUsed = null
        for (i in validList) valid[i] = false
        validList.clear()
    }

    /**
     * Un trazo que ya viene hecho: cobertura 0..255 (un byte por píxel, fila 0 arriba) en [r], pintada con el color y la
     * opacidad. Se ve y se aplica igual que un trazo (lo usan las formas rellenas).
     */
    fun beginCoverage(l: Layer, rgb: Int, opacity: Float, r: IRect, cov: java.nio.ByteBuffer) {
        reset(l, BrushKind.PAINT, Brushes.all[0].defaults.copy(opacity = opacity.coerceIn(0f, 1f), grain = 0f), rgb, Symmetry.OFF)
        if (r.empty || r.x0 < 0 || r.y0 < 0 || r.x1 > w || r.y1 > h) return
        val px = java.nio.ByteBuffer.allocateDirect(r.w * r.h * 4).order(java.nio.ByteOrder.nativeOrder())
        for (i in 0 until r.w * r.h) { val a = cov.get(i); px.put(a); px.put(a); px.put(a); px.put(a) }
        px.flip()
        val t = Tex(gl, r.w, r.h)
        t.write(IRect(0, 0, r.w, r.h), px)
        mask!!.target()
        g.noBlend()
        t.bind(0)
        val p = g.copy.use()
        p.i("u_tex", 0); p.f("u_op", 1f)
        p.m("u_m", Affine.pxToClip(w, h) * Affine.unitTo(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat()))
        p.m("u_t", Affine.I)
        g.quad.draw()
        t.release()
        bbox = r; dirty = r
    }

    fun move(pt: PenPoint) { gen?.add(pt.x, pt.y, pt.p, pt.t, sink) }

    /** Puntos que el sistema predice (se dibujan aparte y se borran en el cuadro siguiente). */
    fun predict(pts: List<PenPoint>?) { if (kind != BrushKind.SMUDGE) predPts = pts }

    /**
     * Pinta lo pendiente y actualiza «live». Devuelve la zona que hay que recomponer en pantalla (o null).
     */
    fun render(): IRect? {
        val l = layer ?: return null
        val lv = live!!
        if (kind == BrushKind.SMUDGE) {
            for (i in 0 until n) smudgeDab(buf[i * 8], buf[i * 8 + 1], buf[i * 8 + 2], buf[i * 8 + 3])
            n = 0
            val d = dirty; dirty = null
            return d
        }
        if (n > 0) { drawDabs(mask!!, buf, n); n = 0 }
        var r = dirty
        dirty = null
        // lo provisional: la predicción y, con afilado al final, el último tramo (se pinta de verdad al soltar).
        // Se borra lo del cuadro anterior y se dibuja de nuevo.
        val pp = predPts
        predPts = null
        val sg = gen
        val tail = sg?.hasHeld == true
        if (pp != null || predUsed != null || tail) {
            predUsed?.let { pred!!.clear(it); r = it.union(r) }
            predUsed = null
            if (sg != null && (tail || !pp.isNullOrEmpty())) {
                predN = 0; predRect = null
                val c = sg.copy()
                c.walkHeld(predSink)
                if (pp != null) for (q in pp) c.add(q.x, q.y, q.p, q.t, predSink)
                if (predN > 0) {
                    drawDabs(pred!!, predBuf, predN)
                    predUsed = predRect
                    r = predRect?.union(r) ?: r
                }
            }
        }
        val rr = r ?: return null
        g.copyRect(l.tex, lv, rr)
        paintInto(lv, rr, predUsed != null)
        return rr
    }

    /**
     * Pone «live» al día en [r0] (la capa más el trazo de ahora). Hace falta antes de volver a componer una zona que el
     * trazo no tocó en este cuadro: «live» solo se renueva donde pinta el trazo, y en el resto puede quedar lo de antes
     * (la versión anterior de una forma que cambió, o un trazo que se deshizo), que se vería como un fantasma.
     */
    fun syncLive(r0: IRect) {
        val l = layer ?: return
        val r = r0.clip(w, h)
        if (r.empty) return
        // el dedo trabaja sobre «live»: solo se copian de la capa los mosaicos que todavía no tocó
        if (kind == BrushKind.SMUDGE) { ensureLive(r); return }
        g.copyRect(l.tex, live!!, r)
        paintInto(live!!, r, predUsed != null)
    }

    /** Termina: pinta lo que falta, guarda cómo estaba la capa y aplica el trazo. */
    fun end(): StrokeResult? {
        val l = layer ?: return null
        gen?.end(sink)
        predPts = null
        val tail = render()
        val r = bbox
        val res = if (r != null && !r.empty) {
            val before = Tex(gl, r.w, r.h)
            g.blit(l.tex, r, before, 0, 0)
            if (kind == BrushKind.SMUDGE) g.copyRect(live!!, l.tex, r) else paintInto(l.tex, r, false)
            l.touch()
            StrokeResult(l, r, before, r.union(tail))
        } else StrokeResult(l, null, null, tail)
        maskUsed = r?.union(maskUsed) ?: maskUsed
        finish()
        return res
    }

    /** Descarta el trazo. Devuelve la zona que hay que volver a componer sin él. */
    fun cancel(): IRect? {
        if (layer == null) return null
        val r = bbox?.union(predUsed) ?: predUsed
        maskUsed = bbox?.union(maskUsed) ?: maskUsed
        finish()
        return r
    }

    private fun finish() {
        layer = null; gen = null; n = 0; predPts = null; dirty = null; bbox = null
    }

    private fun drawDabs(t: Tex, b: FloatArray, count: Int) {
        t.target()
        g.blendCover()
        val p = g.dab.use()
        p.m("u_m", Affine.pxToClip(w, h)); p.f("u_hard", bs.hardness)
        p.f("u_round", bs.roundness.coerceIn(.05f, 1f))
        val tt = tipTex
        if (tt != null) { tt.bind(0); p.i("u_img", 1) } else p.i("u_img", 0)
        p.i("u_tip", 0); p.f("u_ext", ext)
        val d = g.dabs
        d.reset()
        // la punta redonda acumula igual con cualquier separación; con una imagen (que puede tener huecos y detalles
        // finos), el flujo es la tinta de cada estampa
        val img = tt != null
        for (i in 0 until count) {
            val o = i * 8
            val a = if (img) min(b[o + 3], 1f) else dabAlpha(b[o + 3], bs.spacing)
            d.put8(b[o], b[o + 1], b[o + 2], a, b[o + 4], b[o + 5], b[o + 6], b[o + 7])
            if (d.full()) d.draw()
        }
        d.draw()
        g.noBlend()
    }

    /** Color del trazo (máscara + predicción) sobre t en r, con la mezcla de la herramienta. */
    private fun paintInto(t: Tex, r: IRect, withPred: Boolean) {
        t.target()
        when {
            kind == BrushKind.ERASE -> g.blendErase()
            lock -> g.blendAtop()
            else -> g.blendNormal()
        }
        val p = g.paint.use()
        mask!!.bind(0); pred!!.bind(1)
        p.i("u_mask", 0); p.i("u_pred", 1); p.f("u_hasPred", if (withPred) 1f else 0f)
        p.f4("u_col", cr, cg, cb, 0f)
        p.f("u_op", bs.opacity)
        val sm = sel
        if (sm != null) sm.bind(2)
        p.i("u_sel", 2); p.i("u_hasSel", if (sm != null) 1 else 0)
        val gt = grain
        if (gt != null && bs.grain > 0f && kind != BrushKind.SMUDGE) {
            gt.bind(3)
            // el grano se repite cada (lado de su imagen × escala) px del dibujo
            val k = bs.grainScale.coerceIn(.05f, 10f)
            p.i("u_grain", 3); p.f("u_grainAmt", bs.grain.coerceIn(0f, 1f)); p.f2("u_grainK", w / (gt.w * k), h / (gt.h * k))
        } else { p.i("u_grain", 3); p.f("u_grainAmt", 0f) }
        g.docPass(p, r, w, h)
        g.noBlend()
        gl.activeTexture(GL.TEXTURE0)
    }

    // ---------- dedo ----------

    private fun ensureLive(r: IRect) {
        val l = layer ?: return
        val tx0 = r.x0 / 128; val ty0 = r.y0 / 128; val tx1 = (r.x1 - 1) / 128; val ty1 = (r.y1 - 1) / 128
        for (ty in ty0..ty1) for (tx in tx0..tx1) {
            val i = ty * tilesW + tx
            if (i < 0 || i >= valid.size || valid[i]) continue
            valid[i] = true; validList.add(i)
            g.copyRect(l.tex, live!!, IRect(tx * 128, ty * 128, min(w, tx * 128 + 128), min(h, ty * 128 + 128)))
        }
    }

    private fun startCarry(p0: PenPoint, sg: StrokeGen) {
        if (snap == null) snap = Tex(gl, SMUDGE_MAX, SMUDGE_MAX)
        if (carry == null) carry = Tex(gl, SMUDGE_MAX, SMUDGE_MAX)
        val R = ceil(sg.radius(p0.p)).toInt() + 1
        carryN = min(SMUDGE_MAX, 2 * R + 1)
        val x0 = floor(p0.x).toInt() - R; val y0 = floor(p0.y).toInt() - R
        pickUp(IRect(x0, y0, x0 + carryN, y0 + carryN))
    }

    /** El dedo recoge lo que hay en la caja (escalado al tamaño de lo que arrastra). */
    private fun pickUp(box: IRect) {
        val c = carry!!
        val cbx = box.clip(w, h)
        if (cbx != box) c.clear(IRect(0, 0, carryN, carryN))
        if (cbx.empty) return
        ensureLive(cbx)
        val k = carryN.toFloat() / box.w
        val sf = live!!.fbo(); val df = c.fbo()
        gl.bindFramebuffer(GL.READ_FRAMEBUFFER, sf)
        gl.bindFramebuffer(GL.DRAW_FRAMEBUFFER, df)
        val dx0 = ((cbx.x0 - box.x0) * k).toInt(); val dy0 = ((cbx.y0 - box.y0) * k).toInt()
        val dx1 = ((cbx.x1 - box.x0) * k).toInt(); val dy1 = ((cbx.y1 - box.y0) * k).toInt()
        gl.blitFramebuffer(cbx.x0, cbx.y0, cbx.x1, cbx.y1, dx0, dy0, dx1, dy1, GL.COLOR_BUFFER_BIT,
            if (box.w == carryN) GL.NEAREST else GL.LINEAR)
        gl.bindFramebuffer(GL.FRAMEBUFFER, 0)
    }

    private fun smudgeDab(x: Float, y: Float, r: Float, t: Float) {
        val al = min(1f, t * bs.opacity)
        if (al <= 0f) return
        val R = ceil(r).toInt() + 1
        val x0 = floor(x).toInt() - R; val y0 = floor(y).toInt() - R
        val nn = min(SMUDGE_MAX, 2 * R + 1)
        val box = IRect(x0, y0, x0 + nn, y0 + nn)
        val cbx = box.clip(w, h)
        if (cbx.empty) return
        ensureLive(cbx)
        val lv = live!!; val sn = snap!!; val c = carry!!
        g.blit(lv, cbx, sn, cbx.x0 - x0, cbx.y0 - y0)
        lv.target()
        g.noBlend()
        val p = g.smudge.use()
        sn.bind(0); c.bind(1)
        p.i("u_base", 0); p.i("u_carry", 1)
        val sm = sel
        if (sm != null) sm.bind(2)
        p.i("u_sel", 2); p.i("u_hasSel", if (sm != null) 1 else 0)
        p.m("u_s", Affine.scale(1f / w, 1f / h) * Affine.unitTo(cbx.x0.toFloat(), cbx.y0.toFloat(), cbx.w.toFloat(), cbx.h.toFloat()))
        p.f("u_alpha", al); p.f("u_r", r); p.f("u_hard", bs.hardness)
        val u = Affine.unitTo(cbx.x0.toFloat(), cbx.y0.toFloat(), cbx.w.toFloat(), cbx.h.toFloat())
        val toBox = Affine.translate(-x0.toFloat(), -y0.toFloat()) * u
        p.m("u_m", Affine.pxToClip(w, h) * u)
        p.m("u_t", Affine.scale(1f / SMUDGE_MAX) * toBox)
        p.m("u_c", Affine.scale(carryN.toFloat() / nn / SMUDGE_MAX) * toBox)
        p.m("u_q", Affine.translate(-x, -y) * u)
        g.quad.draw()
        gl.activeTexture(GL.TEXTURE0)
        pickUp(box)
    }

    fun release() {
        mask?.release(); pred?.release(); live?.release(); snap?.release(); carry?.release()
        mask = null; pred = null; live = null; snap = null; carry = null
        maskUsed = null; predUsed = null; layer = null; w = 0; h = 0
    }

    companion object {
        const val SMUDGE_MAX = 1030
        private val RC = FloatArray(8) { kotlin.math.cos(it * Math.PI / 4).toFloat() }
        private val RS = FloatArray(8) { kotlin.math.sin(it * Math.PI / 4).toFloat() }
    }
}
