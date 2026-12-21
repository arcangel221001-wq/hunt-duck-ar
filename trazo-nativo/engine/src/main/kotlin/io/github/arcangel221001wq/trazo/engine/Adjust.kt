package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Filtros de la GPU que usan varios pasos (desenfoques). Guarda texturas de trabajo para no crearlas en cada cuadro. */
class Fx internal constructor(private val g: Gfx) {
    private val gl = g.gl
    private val pool = HashMap<String, Tex>()

    private fun tmp(w: Int, h: Int, fmt: TexFmt, slot: Int): Tex =
        pool.getOrPut("$w:$h:${fmt.name}:$slot") { Tex(gl, w, h, fmt) }

    fun release() { pool.values.forEach { it.release() }; pool.clear() }

    /** Dibuja src completa en dst (escalada, bilineal), sin mezclar. */
    private fun draw(src: Tex, dst: Tex) {
        dst.target(); g.noBlend()
        src.bind(0)
        val p = g.copy.use()
        p.i("u_tex", 0); p.f("u_op", 1f)
        p.m("u_m", Affine.pxToClip(dst.w, dst.h) * Affine.unitTo(0f, 0f, dst.w.toFloat(), dst.h.toFloat()))
        p.m("u_t", Affine.I)
        g.quad.draw()
    }

    private fun pass(src: Tex, dst: Tex, dx: Float, dy: Float, sigma: Float, n: Int) {
        dst.target(); g.noBlend()
        src.bind(0)
        val p = g.blur.use()
        p.i("u_tex", 0); p.f2("u_dir", dx, dy); p.f("u_sigma", sigma); p.i("u_n", n)
        p.m("u_m", Affine.pxToClip(dst.w, dst.h) * Affine.unitTo(0f, 0f, dst.w.toFloat(), dst.h.toFloat()))
        p.m("u_t", Affine.I)
        g.quad.draw()
    }

    /**
     * Desenfoque gaussiano de src en dst (mismo tamaño y formato), con desviación [sigma] px. Con sigma grande se trabaja
     * a menor resolución (cada nivel, la mitad) y se vuelve a ampliar: el resultado es casi igual y mucho más rápido.
     */
    fun gaussian(src: Tex, dst: Tex, sigma: Float) {
        if (sigma < .35f) { g.copyRect(src, dst, IRect(0, 0, src.w, src.h)); return }
        var k = 0
        while (sigma / (1 shl k) > 7f && k < 6) k++
        var cur = src
        var cw = src.w; var ch = src.h
        for (i in 1..k) {
            val nw = max(1, (cw + 1) / 2); val nh = max(1, (ch + 1) / 2)
            val t = tmp(nw, nh, src.fmt, 10 + i)
            draw(cur, t)
            cur = t; cw = nw; ch = nh
        }
        val s = sigma / (1 shl k)
        val n = min(40, ceil(s * 3f).toInt().coerceAtLeast(1))
        val a = tmp(cw, ch, src.fmt, 1)
        val b = tmp(cw, ch, src.fmt, 2)
        pass(cur, a, 1f / cw, 0f, s, n)
        pass(a, b, 0f, 1f / ch, s, n)
        if (b.w == dst.w && b.h == dst.h) g.copyRect(b, dst, IRect(0, 0, dst.w, dst.h)) else draw(b, dst)
    }

    /** Desenfoque de movimiento: [len] px en el ángulo [deg]. */
    fun motion(src: Tex, dst: Tex, len: Float, deg: Float) {
        if (len < .5f) { g.copyRect(src, dst, IRect(0, 0, src.w, src.h)); return }
        val a = Math.toRadians(deg.toDouble())
        val dx = (len * cos(a)).toFloat() / src.w; val dy = (len * sin(a)).toFloat() / src.h
        val t = tmp(src.w, src.h, src.fmt, 3)
        fun go(s: Tex, d: Tex, fx: Float, fy: Float) {
            d.target(); g.noBlend()
            s.bind(0)
            val p = g.motion.use()
            p.i("u_tex", 0); p.f2("u_dir", fx, fy)
            p.m("u_m", Affine.pxToClip(d.w, d.h) * Affine.unitTo(0f, 0f, d.w.toFloat(), d.h.toFloat()))
            p.m("u_t", Affine.I)
            g.quad.draw()
        }
        go(src, t, dx, dy)
        go(t, dst, dx / 24f, dy / 24f)
    }
}

/** Ajustes de imagen. [label]: el nombre que se ve en la interfaz y en el historial. */
enum class AdjKind(val label: String) {
    OPACITY("Opacidad"), GAUSSIAN("Desenfoque gaussiano"), MOTION("Desenfoque de movimiento"), SHARPEN("Nitidez"),
    NOISE("Ruido"), BLOOM("Resplandor"), CHROMA("Aberración cromática"), HALFTONE("Semitono"), PIXELATE("Pixelar"),
    HSB("Tono, saturación y brillo"), BALANCE("Balance de color"), CURVES("Curvas"), GRADIENT("Mapa de degradado"),
    INVERT("Invertir colores"),
}

/**
 * Valores de un ajuste. [amount] 0..1 es el valor principal (el que se cambia deslizando el dedo por el lienzo);
 * [a], [b], [c]: valores extra según el ajuste; [lut]: 256 × RGBA (curvas: R, G, B y el general en A; degradado: colores).
 */
class AdjParams(
    val amount: Float = 0f,
    val a: FloatArray = FloatArray(4),
    val b: FloatArray = FloatArray(4),
    val c: FloatArray = FloatArray(4),
    val lut: ByteArray? = null,
)

/**
 * Un ajuste en curso sobre la capa activa: se ve en vivo y al final se aplica (un paso del historial) o se descarta.
 * Respeta la selección y el bloqueo de transparencia.
 */
class Adjuster internal constructor(private val e: Engine) {
    private val g = e.g
    private val gl = g.gl
    var kind: AdjKind? = null
        private set
    var layer: Layer? = null
        private set
    private var orig: Tex? = null
    private var fxT: Tex? = null
    private var out: Tex? = null
    private var aux: Tex? = null
    private var lutT: Tex? = null
    val active get() = kind != null

    internal fun begin(k: AdjKind): Boolean {
        if (active) end(false)
        val d = e.doc
        val l = d.curLayer
        if (!e.editable(l)) return false
        kind = k; layer = l
        val full = IRect(0, 0, d.w, d.h)
        orig = Tex(gl, d.w, d.h).also { g.copyRect(l.tex, it, full) }
        fxT = Tex(gl, d.w, d.h)
        out = Tex(gl, d.w, d.h).also { g.copyRect(l.tex, it, full) }
        e.fxLayer = l; e.fxTex = out
        e.invalidate()
        return true
    }

    internal fun set(p: AdjParams) {
        val k = kind ?: return
        val l = layer ?: return
        val o = orig!!; val f = fxT!!; val dst = out!!
        val w = o.w; val h = o.h
        val amt = p.amount.coerceIn(0f, 1f)
        val side = max(w, h).toFloat()
        var mix = 0; var mixAmt = 0f
        when (k) {
            AdjKind.GAUSSIAN -> e.fx.gaussian(o, f, amt * amt * side * .06f)
            AdjKind.MOTION -> e.fx.motion(o, f, amt * side * .12f, p.a[0])
            AdjKind.SHARPEN -> { e.fx.gaussian(o, f, 1.2f + amt * 2.5f); mix = 1; mixAmt = amt * 2.5f }
            AdjKind.BLOOM -> {
                val t = auxTex(w, h)
                adjust(o, t, 9, floatArrayOf(.55f - amt * .35f, 0f, 0f, 0f))
                e.fx.gaussian(t, f, 4f + amt * side * .02f)
                mix = 2; mixAmt = .4f + amt * 1.6f
            }
            AdjKind.OPACITY -> adjust(o, f, 7, floatArrayOf(amt, 0f, 0f, 0f))
            AdjKind.NOISE -> adjust(o, f, 6, floatArrayOf(amt, max(1f, p.a[0]), p.a[1], 0f))
            AdjKind.CHROMA -> adjust(o, f, 8, floatArrayOf(amt * .06f, 0f, 0f, 0f))
            AdjKind.HALFTONE -> adjust(o, f, 10, floatArrayOf(4f + amt * 28f, 1f, 0f, 0f))
            AdjKind.PIXELATE -> adjust(o, f, 11, floatArrayOf(1f + amt * amt * side * .05f, 0f, 0f, 0f))
            AdjKind.HSB -> adjust(o, f, 1, p.a)
            AdjKind.BALANCE -> adjust(o, f, 2, p.a, p.b, p.c)
            AdjKind.CURVES -> { setLut(p.lut ?: identityLut()); adjust(o, f, 3, p.a) }
            AdjKind.GRADIENT -> { setLut(p.lut ?: identityLut()); adjust(o, f, 4, floatArrayOf(amt, 0f, 0f, 0f)) }
            AdjKind.INVERT -> adjust(o, f, 5, p.a)
        }
        // resultado = original ↔ filtrado según la selección (y la transparencia original si está bloqueada)
        dst.target(); g.noBlend()
        val pm = g.mixFx.use()
        o.bind(0); f.bind(1)
        val sm = e.sel.mask
        sm?.bind(2)
        pm.i("u_orig", 0); pm.i("u_fx", 1); pm.i("u_sel", 2); pm.i("u_hasSel", if (sm != null) 1 else 0)
        pm.i("u_lock", if (l.lockAlpha) 1 else 0); pm.i("u_mode", mix); pm.f("u_amt", mixAmt)
        g.docPass(pm, IRect(0, 0, w, h), w, h)
        gl.activeTexture(GL.TEXTURE0)
        e.invalidate()
    }

    private fun auxTex(w: Int, h: Int): Tex = aux ?: Tex(gl, w, h).also { aux = it }

    private fun adjust(src: Tex, dst: Tex, mode: Int, a: FloatArray, b: FloatArray = FloatArray(4), c: FloatArray = FloatArray(4)) {
        dst.target(); g.noBlend()
        src.bind(0)
        lutT?.bind(1)
        val p = g.adj.use()
        p.i("u_tex", 0); p.i("u_lut", 1); p.i("u_mode", mode)
        p.f4("u_a", a[0], a[1], a[2], a[3]); p.f4("u_b", b[0], b[1], b[2], b[3]); p.f4("u_c", c[0], c[1], c[2], c[3])
        p.f2("u_px", 1f / src.w, 1f / src.h)
        g.docPass(p, IRect(0, 0, src.w, src.h), src.w, src.h)
        gl.activeTexture(GL.TEXTURE0)
    }

    private fun setLut(bytes: ByteArray) {
        val t = lutT ?: Tex(gl, 256, 1).also { lutT = it }
        val buf = ByteBuffer.allocateDirect(1024).order(ByteOrder.nativeOrder())
        buf.put(bytes, 0, min(1024, bytes.size)); buf.flip()
        t.write(IRect(0, 0, 256, 1), buf)
    }

    /** Termina: [apply] lo pasa a la capa (un paso del historial); si no, la capa queda como estaba. */
    internal fun end(apply: Boolean) {
        val k = kind ?: return
        val l = layer!!
        val o = orig!!
        val d = e.doc
        if (apply && d.layers.contains(l)) {
            val full = IRect(0, 0, d.w, d.h)
            g.copyRect(out!!, l.tex, full)
            l.touch()
            e.hist.push(PixelEdit(k.label, l, full, o))
            e.queueThumb(l.id)
        } else o.release()
        fxT?.release(); out?.release(); aux?.release()
        orig = null; fxT = null; out = null; aux = null
        kind = null; layer = null
        e.fxLayer = null; e.fxTex = null
        e.invalidate(); e.publish()
    }

    fun release() {
        orig?.release(); fxT?.release(); out?.release(); aux?.release(); lutT?.release()
        orig = null; fxT = null; out = null; aux = null; lutT = null; kind = null; layer = null
    }

    companion object {
        fun identityLut(): ByteArray = ByteArray(1024) { (it / 4).toByte() }
    }
}

fun Engine.adjustBegin(k: AdjKind): Boolean { commitProps(); if (stroke.active) strokeEnd(); return adj.begin(k) }
fun Engine.adjustSet(p: AdjParams) = adj.set(p)
fun Engine.adjustEnd(apply: Boolean) = adj.end(apply)

/** Aplica un ajuste de una vez (p. ej. «Invertir» desde las opciones de capa). */
fun Engine.adjustNow(k: AdjKind, p: AdjParams = AdjParams(1f)) { if (adjustBegin(k)) { adjustSet(p); adjustEnd(true) } }
