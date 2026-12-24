package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max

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
 * Respeta la selección y el bloqueo de transparencia. Cada cambio se calcula desde la capa original.
 */
class Adjuster internal constructor(private val e: Engine) : LiveEdit {
    private val g = e.g
    private var kind: AdjKind? = null
    override var layer: Layer? = null
        private set
    override var shown: Tex? = null
        private set
    /** La capa ya filtrada, antes de mezclarla con la original por la selección. */
    private var filtered: Tex? = null
    /** Las zonas claras, para el resplandor. */
    private var lights: Tex? = null
    private var lut: Tex? = null
    /** Fuera de aquí no cambia nada (la caja de la selección). */
    private var area = IRect.EMPTY
    private var changed = false

    internal fun begin(k: AdjKind): Boolean {
        val l = e.doc.curLayer
        if (!e.editable(l)) return false
        g.scope {
            val f = tex(l.tex.w, l.tex.h); val s = cloneOf(l.tex)
            filtered = keep(f); shown = keep(s)
        }
        kind = k; layer = l; changed = false
        area = e.sel.area ?: e.doc.full
        return true
    }

    internal fun set(p: AdjParams) {
        val k = kind ?: return
        val l = layer!!; val o = l.tex; val f = filtered!!
        val amt = p.amount.coerceIn(0f, 1f)
        val side = max(o.w, o.h).toFloat()
        var mix = 0; var mixAmt = 0f
        when (k) {
            AdjKind.GAUSSIAN -> e.blurs.gaussian(o, f, amt * amt * side * .06f)
            AdjKind.MOTION -> e.blurs.motion(o, f, amt * side * .12f, p.a[0])
            AdjKind.SHARPEN -> { e.blurs.gaussian(o, f, 1.2f + amt * 2.5f); mix = 1; mixAmt = amt * 2.5f }
            AdjKind.BLOOM -> {
                val t = lights ?: g.tex(o.w, o.h).also { lights = it }
                point(o, t, 9, t.full, floatArrayOf(.55f - amt * .35f, 0f, 0f, 0f))
                e.blurs.gaussian(t, f, 4f + amt * side * .02f)
                mix = 2; mixAmt = .4f + amt * 1.6f
            }
            AdjKind.OPACITY -> point(o, f, 7, area, floatArrayOf(amt, 0f, 0f, 0f))
            AdjKind.NOISE -> point(o, f, 6, area, floatArrayOf(amt, max(1f, p.a[0]), p.a[1], 0f))
            AdjKind.CHROMA -> point(o, f, 8, area, floatArrayOf(amt * .06f, 0f, 0f, 0f))
            AdjKind.HALFTONE -> point(o, f, 10, area, floatArrayOf(4f + amt * 28f, 1f, 0f, 0f))
            AdjKind.PIXELATE -> point(o, f, 11, area, floatArrayOf(1f + amt * amt * side * .05f, 0f, 0f, 0f))
            AdjKind.HSB -> point(o, f, 1, area, p.a)
            AdjKind.BALANCE -> point(o, f, 2, area, p.a, p.b, p.c)
            AdjKind.CURVES -> { setLut(p.lut); point(o, f, 3, area, p.a) }
            AdjKind.GRADIENT -> { setLut(p.lut); point(o, f, 4, area, floatArrayOf(amt, 0f, 0f, 0f)) }
            AdjKind.INVERT -> point(o, f, 5, area, p.a)
        }
        // resultado = original ↔ filtrado según la selección (y la transparencia original si está bloqueada)
        val dst = shown!!
        dst.target(); g.noBlend()
        val pm = g.mixFx.use()
        g.sampler(pm, "u_orig", 0, o)
        g.sampler(pm, "u_fx", 1, f)
        g.selection(pm, 2, e.sel.mask)
        pm.i("u_lock", if (l.lockAlpha) 1 else 0); pm.i("u_mode", mix); pm.f("u_amt", mixAmt)
        g.docPass(pm, area, dst.w, dst.h)
        changed = true
        e.liveChanged(area)
    }

    /** Un ajuste punto a punto (los números son los de ADJ_FS) de [src] en [dst], solo en [r]. */
    private fun point(src: Tex, dst: Tex, mode: Int, r: IRect, a: FloatArray, b: FloatArray = ZERO, c: FloatArray = ZERO) {
        dst.target(); g.noBlend()
        val p = g.adj.use()
        g.sampler(p, "u_tex", 0, src)
        g.sampler(p, "u_lut", 1, lut)
        p.i("u_mode", mode)
        p.f4("u_a", a); p.f4("u_b", b); p.f4("u_c", c)
        p.f2("u_px", 1f / src.w, 1f / src.h)
        g.docPass(p, r, dst.w, dst.h)
    }

    private fun setLut(bytes: ByteArray?) {
        val t = lut ?: g.tex(256, 1).also { lut = it }
        t.write(t.full, directOf(if (bytes != null && bytes.size >= LUT_BYTES) bytes else identityLut(), LUT_BYTES))
    }

    override fun end(apply: Boolean) {
        val k = kind ?: return
        val l = layer!!; val t = shown!!
        kind = null; layer = null; shown = null
        filtered?.release(); filtered = null
        lights?.release(); lights = null
        lut?.release(); lut = null
        e.blurs.release()
        if (apply && changed && l in e.doc.layers) e.record(e.replacePixels(k.label, l, t, area)) else {
            t.release()
            e.dirtyRect(area); e.publish()
        }
    }

    companion object {
        private const val LUT_BYTES = 1024
        private val ZERO = FloatArray(4)
        /** La que deja los colores como están: 256 × RGBA. */
        fun identityLut(): ByteArray = ByteArray(LUT_BYTES) { (it / 4).toByte() }
    }
}

/** Empieza un ajuste en la capa activa (o lo seleccionado). false si no se puede editar. */
fun Engine.adjustBegin(k: AdjKind): Boolean {
    settle()
    if (!adj.begin(k)) return false
    openLive(adj)
    return true
}
fun Engine.adjustSet(p: AdjParams) = adj.set(p)
fun Engine.adjustEnd(apply: Boolean) { if (live === adj) closeLive(apply) }

/** Aplica un ajuste de una vez (p. ej. «Invertir» desde las opciones de capa). */
fun Engine.adjustNow(k: AdjKind, p: AdjParams = AdjParams(1f)) { if (adjustBegin(k)) { adjustSet(p); adjustEnd(true) } }
