package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Un punto del lápiz; t en milisegundos. */
class PenPoint(val x: Float, val y: Float, val p: Float, val t: Long)

/**
 * Simetría del trazo, con centro en el medio del lienzo: 0 ninguna, 1 vertical, 2 horizontal, 3 cuadrante, 4 radial
 * (8 partes). [rotational]: las copias giran en vez de reflejarse.
 */
data class Symmetry(val mode: Int = 0, val rotational: Boolean = false) {
    val on get() = mode != 0

    /**
     * Las copias (sin contar el original), de a 4 números: la matriz (a b; c d) que lleva un punto, medido desde el centro, a
     * su copia.
     */
    internal fun copies(): FloatArray = when (mode) {
        1 -> if (rotational) HALF_TURN else MIRROR_X
        2 -> if (rotational) HALF_TURN else MIRROR_Y
        3 -> if (rotational) QUARTER_TURNS else MIRROR_X + MIRROR_Y + HALF_TURN
        // 8 partes: siete giros de 45°, o los giros de 90° del punto y los de su reflejo (una copia por octavo)
        4 -> if (rotational) FloatArray(28) { i ->
            val a = (i / 4 + 1) * Math.PI / 4
            when (i % 4) { 0, 3 -> cos(a); 1 -> -sin(a); else -> sin(a) }.toFloat()
        } else QUARTER_TURNS + MIRROR_X + floatArrayOf(0f, -1f, -1f, 0f) + MIRROR_Y + floatArrayOf(0f, 1f, 1f, 0f)
        else -> FloatArray(0)
    }

    companion object {
        val OFF = Symmetry()
        private val MIRROR_X = floatArrayOf(-1f, 0f, 0f, 1f)
        private val MIRROR_Y = floatArrayOf(1f, 0f, 0f, -1f)
        private val HALF_TURN = floatArrayOf(-1f, 0f, 0f, -1f)
        private val QUARTER_TURNS = floatArrayOf(0f, -1f, 1f, 0f) + HALF_TURN + floatArrayOf(0f, 1f, -1f, 0f)
    }
}

/**
 * Con qué se pinta un trazo. [tip]: la imagen de la punta (null = redonda); [grain]: la textura del grano (null = sin grano);
 * [sel]: la selección que lo recorta; [label]: el nombre del paso en el historial. [total]: el largo del camino, si ya se
 * conoce (las formas se afilan por los dos extremos), y [ends], lo que mide por lo menos cada punta.
 */
internal class StrokeStyle(
    val label: String, val kind: BrushKind, val settings: BrushSettings, val rgb: Int,
    val tip: Tex? = null, val grain: Tex? = null, val sel: Tex? = null, val symmetry: Symmetry = Symmetry.OFF,
    val gamma: Float = 1f, val seed: Long = System.nanoTime(), val total: Float = -1f, val ends: Float = 0f,
)

/**
 * Lo que deja un trazo al terminar: la capa, la zona pintada y cómo era antes (null si no pintó nada), y la zona de pantalla
 * que hay que volver a componer.
 */
internal class StrokeResult(val label: String, val layer: Layer, val rect: IRect?, val before: Tex?, val area: IRect?)

/**
 * Estampas que esperan a la GPU, de a 8 números: centro, radio, tinta y la matriz 2 × 2 que gira la punta. Las que caen fuera
 * del lienzo no se guardan.
 */
internal class DabBuffer(private val w: Int, private val h: Int) {
    var data = FloatArray(8 * 256)
        private set
    var count = 0
        private set
    private var x0 = 0f; private var y0 = 0f; private var x1 = 0f; private var y1 = 0f

    /** La zona que tapan las estampas guardadas. */
    val area: IRect? get() = if (count == 0) null else IRect.ofF(x0, y0, x1, y1).clip(w, h)

    /** [reach]: hasta dónde llega la estampa desde su centro. */
    fun add(reach: Float, x: Float, y: Float, r: Float, ink: Float, m0: Float, m1: Float, m2: Float, m3: Float) {
        // escrito así también descarta lo que no es un número
        if (!(ink > 0f && x + reach > 0f && x - reach < w && y + reach > 0f && y - reach < h)) return
        if (count == 0) { x0 = x - reach; y0 = y - reach; x1 = x + reach; y1 = y + reach } else {
            x0 = min(x0, x - reach); y0 = min(y0, y - reach); x1 = max(x1, x + reach); y1 = max(y1, y + reach)
        }
        val o = count * 8
        if (o + 8 > data.size) data = data.copyOf(data.size * 2)
        data[o] = x; data[o + 1] = y; data[o + 2] = r; data[o + 3] = ink
        data[o + 4] = m0; data[o + 5] = m1; data[o + 6] = m2; data[o + 7] = m3
        count++
    }

    fun clear() { count = 0 }
}

/**
 * Pinta un trazo en la GPU sin copiar píxeles a la CPU: las estampas se acumulan en una máscara (c = s + c·(1 − s)) y,
 * mientras dura, se ve [live] = capa + trazo, calculado solo en la zona que cambió. La capa se toca una sola vez, al soltar.
 * El dedo (difuminar) trabaja estampa por estampa sobre [live]: ver [Smudge].
 */
internal class StrokeRenderer(private val g: Gfx) {
    private var w = 0
    private var h = 0
    /** Lo pintado hasta ahora y lo provisional. Entre trazos están vacías. */
    private var mask: Tex? = null
    private var ahead: Tex? = null
    /** La capa con el trazo encima. Solo vale en las zonas que se pusieron al día: ver [render] y [syncLive]. */
    var live: Tex? = null
        private set
    private val smudge = Smudge(g)

    /** Un trazo en curso. */
    private inner class Run(val layer: Layer, val style: StrokeStyle, val gen: StrokeGen?) {
        val kind = style.kind
        val bs = style.settings
        val lock = layer.lockAlpha && kind == BrushKind.PAINT
        val copies = if (kind == BrushKind.SMUDGE) NONE else style.symmetry.copies()
        /** Cuánto más grande que el radio es el cuadro de la estampa: una imagen girada se sale del círculo. */
        val ext = if (style.tip != null) 1.42f else 1f
        /** Estampas de verdad (se quedan) y provisionales (se rehacen en cada cuadro). */
        val dabs = DabBuffer(w, h)
        val guess = DabBuffer(w, h)
        val sink = stamps(dabs)
        val guessSink = stamps(guess)
        /** Toda la zona pintada, y lo que cambió desde el último [render]. */
        var box: IRect? = null
        var fresh: IRect? = null
        var predicted: List<PenPoint>? = null
        var guessBox: IRect? = null

        fun grow(r: IRect?) { if (r != null) { box = r.union(box); fresh = r.union(fresh) } }

        /** Cada estampa, con sus copias de la simetría. */
        private fun stamps(out: DabBuffer): DabSink {
            if (kind == BrushKind.SMUDGE) return DabSink { x, y, r, t, _ -> out.add(r + 3f, x, y, r, t, 1f, 0f, 0f, 1f) }
            val cx = w / 2f; val cy = h / 2f
            return DabSink { x, y, r, t, rot ->
                // la punta redonda acumula igual con cualquier separación; con una imagen (que puede tener huecos y detalles
                // finos), el flujo es la tinta de cada estampa
                val ink = if (style.tip != null) min(t, 1f) else dabAlpha(t, bs.spacing)
                val reach = r * ext + 2f
                val c = cos(rot); val s = sin(rot)
                out.add(reach, x, y, r, ink, c, s, -s, c)
                var i = 0
                while (i < copies.size) {
                    // si L lleva la posición a su copia, la matriz de la punta pasa de M a M·Lᵀ: gira o se refleja igual
                    val l0 = copies[i]; val l1 = copies[i + 1]; val l2 = copies[i + 2]; val l3 = copies[i + 3]
                    out.add(reach, cx + l0 * (x - cx) + l1 * (y - cy), cy + l2 * (x - cx) + l3 * (y - cy), r, ink,
                        c * l0 + s * l1, c * l2 + s * l3, -s * l0 + c * l1, -s * l2 + c * l3)
                    i += 4
                }
            }
        }
    }
    private var run: Run? = null

    val active get() = run != null
    val layer: Layer? get() = run?.layer
    /** [t] es la punta o el grano del trazo que se está pintando (no se puede soltar). */
    fun uses(t: Tex) = run?.let { it.style.tip === t || it.style.grain === t } ?: false

    /** Prepara las texturas para un lienzo de [dw] × [dh]. */
    fun ensure(dw: Int, dh: Int) {
        if (dw == w && dh == h && live != null) return
        release()
        mask = g.tex(dw, dh, g.maskFmt).also { it.clear() }
        live = g.tex(dw, dh)
        w = dw; h = dh
    }

    // ---------- empezar ----------

    /** Empieza un trazo en [l]. Antes hay que llamar a [ensure]. */
    fun begin(l: Layer, style: StrokeStyle, p0: PenPoint) {
        cancel()
        val smudging = style.kind == BrushKind.SMUDGE
        val gen = StrokeGen(style.settings, style.gamma, style.seed, style.total, style.ends, tail = !smudging)
        if (smudging) smudge.begin(l.tex, live!!, style, l.lockAlpha, p0.x, p0.y, gen.radius(p0.p))
        val s = Run(l, style, gen)
        run = s
        gen.start(p0.x, p0.y, p0.p, p0.t, s.sink)
    }

    /**
     * Un trazo que ya viene hecho: coberturas (un byte por píxel de su zona), pintadas con el color y la opacidad del estilo.
     * Se ve y se aplica igual que un trazo (formas rellenas, bote de pintura, color arrastrado).
     */
    fun beginCoverage(l: Layer, style: StrokeStyle, parts: List<Pair<IRect, ByteBuffer>>) {
        cancel()
        val s = Run(l, style, null)
        run = s
        for ((r, cov) in parts) g.scope {
            val t = tex(r.w, r.h, TexFmt.R8)
            t.write(t.full, cov)
            s.grow(r)
            mask!!.target(); g.blendCover()
            val p = g.copy.use()
            g.sampler(p, "u_tex", 0, t); p.f("u_op", 1f)
            p.m("u_m", Affine.pxToClip(w, h) * Affine.unitTo(r)); p.m("u_t", Affine.I)
            g.quad.draw()
            g.noBlend()
        }
    }

    fun move(p: PenPoint) { run?.let { it.gen?.add(p.x, p.y, p.p, p.t, it.sink) } }

    /** Puntos que el sistema predice: se dibujan aparte y se borran en el cuadro siguiente. */
    fun predict(pts: List<PenPoint>?) { run?.let { if (it.kind != BrushKind.SMUDGE) it.predicted = pts } }

    // ---------- mostrar ----------

    /** Pinta lo pendiente y actualiza [live]. Devuelve la zona que hay que recomponer en pantalla (o null). */
    fun render(): IRect? {
        val s = run ?: return null
        val dabs = s.dabs
        if (s.kind == BrushKind.SMUDGE) for (i in 0 until dabs.count) smudge.dab(dabs.data, i * 8)
        else drawDabs(mask!!, s, dabs)
        s.grow(dabs.area)
        dabs.clear()
        var r = s.fresh
        s.fresh = null
        if (s.kind == BrushKind.SMUDGE) { if (r != null) smudge.cover(r); return r }

        // lo provisional: la predicción y, con afilado al final, el último tramo (se pinta de verdad al soltar). Se borra lo
        // del cuadro anterior y se dibuja de nuevo
        s.guessBox?.let { ahead!!.clear(it); r = it.union(r) }
        s.guessBox = null
        val soon = s.predicted
        s.predicted = null
        val gen = s.gen
        if (gen != null && (gen.hasHeld || !soon.isNullOrEmpty())) {
            val c = gen.copy()
            c.walkHeld(s.guessSink)
            soon?.forEach { c.add(it.x, it.y, it.p, it.t, s.guessSink) }
            s.guess.area?.let { a ->
                val t = ahead ?: g.tex(w, h, g.maskFmt).also { it.clear(); ahead = it }
                s.guessBox = a
                drawDabs(t, s, s.guess)
                r = a.union(r)
            }
            s.guess.clear()
        }
        r?.let { refresh(s, it) }
        return r
    }

    /** [live] = la capa con el trazo encima, en [r]. */
    private fun refresh(s: Run, r: IRect) {
        g.copyRect(s.layer.tex, live!!, r)
        paint(live!!, r, s, s.guessBox != null)
    }

    /**
     * Pone [live] al día en [r0]. Hace falta antes de volver a componer una zona que el trazo no tocó en este cuadro: ahí puede
     * quedar lo de antes (la versión anterior de una forma que cambió, un trazo que se deshizo) y se vería como un fantasma.
     */
    fun syncLive(r0: IRect) {
        val s = run ?: return
        val r = r0.clip(w, h)
        if (r.empty) return
        if (s.kind == BrushKind.SMUDGE) smudge.cover(r) else refresh(s, r)
    }

    // ---------- terminar ----------

    /** Termina: pinta lo que falta, guarda cómo estaba la capa y aplica el trazo. */
    fun end(): StrokeResult? {
        val s = run ?: return null
        try {
            s.gen?.end(s.sink)
            s.predicted = null
            val last = render()
            val r = s.box ?: return StrokeResult(s.style.label, s.layer, null, null, last)
            val before = g.tex(r.w, r.h)
            g.blit(s.layer.tex, r, before, 0, 0)
            if (s.kind == BrushKind.SMUDGE) { smudge.cover(r); g.copyRect(live!!, s.layer.tex, r) } else paint(s.layer.tex, r, s, false)
            return StrokeResult(s.style.label, s.layer, r, before, r.union(last))
        } finally { close() }
    }

    /** Descarta el trazo. Devuelve la zona que hay que volver a componer sin él. */
    fun cancel(): IRect? {
        val s = run ?: return null
        val r = s.box?.union(s.guessBox) ?: s.guessBox
        close()
        return r
    }

    /** Deja las máscaras vacías para el próximo trazo. */
    private fun close() {
        val s = run ?: return
        run = null
        s.box?.let { if (s.kind != BrushKind.SMUDGE) mask?.clear(it) }
        s.guessBox?.let { ahead?.clear(it) }
        smudge.end()
    }

    // ---------- dibujar ----------

    private fun drawDabs(t: Tex, s: Run, b: DabBuffer) {
        if (b.count == 0) return
        t.target(); g.blendCover()
        val p = g.dab.use()
        p.m("u_m", Affine.pxToClip(w, h)); p.f("u_hard", s.bs.hardness); p.f("u_ext", s.ext)
        p.f("u_round", s.bs.roundness.coerceIn(.05f, 1f))
        g.sampler(p, "u_tip", 0, s.style.tip)
        p.i("u_img", if (s.style.tip != null) 1 else 0)
        var i = 0
        while (i < b.count) {
            val n = min(g.dabs.max, b.count - i)
            g.dabs.put(b.data, i, n)
            g.dabs.draw()
            i += n
        }
        g.noBlend()
    }

    /** El trazo (y lo provisional, con [guess]) sobre [t] en [r], con la mezcla de la herramienta. */
    private fun paint(t: Tex, r: IRect, s: Run, guess: Boolean) {
        t.target()
        when {
            s.kind == BrushKind.ERASE -> g.blendErase()
            s.lock -> g.blendAtop()
            else -> g.blendNormal()
        }
        val p = g.paint.use()
        g.sampler(p, "u_mask", 0, mask)
        g.sampler(p, "u_pred", 1, if (guess) ahead else null); p.f("u_hasPred", if (guess) 1f else 0f)
        g.selection(p, 2, s.style.sel)
        val gr = s.style.grain
        g.sampler(p, "u_grain", 3, gr)
        p.f("u_grainAmt", if (gr != null) s.bs.grain.coerceIn(0f, 1f) else 0f)
        if (gr != null) {
            // el grano se repite cada (lado de su imagen × escala) px del dibujo
            val k = s.bs.grainScale.coerceIn(.05f, 10f)
            p.f2("u_grainK", w / (gr.w * k), h / (gr.h * k))
        }
        p.rgb("u_col", s.style.rgb, 0f)
        p.f("u_op", s.bs.opacity)
        g.docPass(p, r, w, h)
        g.noBlend()
    }

    fun release() {
        run = null
        mask?.release(); ahead?.release(); live?.release(); smudge.release()
        mask = null; ahead = null; live = null
        w = 0; h = 0
    }

    private companion object { val NONE = FloatArray(0) }
}
