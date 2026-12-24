package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Cómo se junta una selección nueva con la que había. */
enum class SelMode(val code: Int) { REPLACE(0), ADD(1), SUBTRACT(2), INVERT(3), INTERSECT(4) }

/** Una selección guardada: su máscara (0..1, del tamaño del documento) y la caja exacta de lo seleccionado. */
internal class SelMask(val tex: Tex, val area: IRect)

/**
 * Selección. Sin máscara no hay selección y se puede editar todo el lienzo.
 *
 * Las máscaras no se cambian en su sitio: cada cambio crea una textura nueva y la anterior queda en el historial. Mientras se
 * ajusta algo (el umbral, el borde), lo que se ve es un borrador ([draft]) que se calcula siempre desde la selección guardada
 * y entra al historial una sola vez, al terminar.
 */
class Selection internal constructor(private val g: Gfx) {
    internal var saved: SelMask? = null
        set(v) { field = v; version++ }

    /** [tex] null: el borrador no selecciona nada. */
    internal class Draft(val label: String, val tex: Tex?)
    internal var draft: Draft? = null
        private set

    /** Sube con cada cambio (para la interfaz). */
    var version = 0L
        private set

    /** La máscara que se ve y que recorta lo que se pinta. */
    val mask: Tex? get() = draft.let { if (it != null) it.tex else saved?.tex }
    val has get() = mask != null
    val pending get() = draft != null
    /** Fuera de aquí no hay nada seleccionado (null: no hay selección). */
    internal val area: IRect? get() = saved?.area

    /** Cambia (o quita, con null) lo que se está ajustando. */
    internal fun preview(d: Draft?) {
        draft?.tex?.let { if (it !== d?.tex) it.release() }
        draft = d; version++
    }

    /** Deja de ajustar y devuelve la máscara del borrador (ya es de quien llama). */
    internal fun takeDraft(): Draft? { val d = draft; draft = null; return d }

    /** Rectángulo exacto que encierra lo seleccionado, o null si no hay nada. */
    fun bounds(): IRect? = if (draft == null) saved?.area else mask?.let { g.boundsOf(it, Channel.RED) }

    /** Olvida todo sin pasar por el historial (al abrir otro documento). */
    internal fun reset() { preview(null); saved?.tex?.release(); saved = null }
}

/** Un cambio de selección en el historial: deshacer y rehacer cambian una máscara por la otra. */
internal class SelEdit(label: String, private val sel: Selection, private val before: SelMask?, private val after: SelMask?) : Edit(label) {
    override fun undo(c: EditCtx) { sel.saved = before }
    override fun redo(c: EditCtx) { sel.saved = after }
    override fun bytes(applied: Boolean) = (if (applied) before else after)?.tex?.bytes ?: 0L
    override fun discard(applied: Boolean) { (if (applied) before else after)?.tex?.release() }
    override val area get() = IRect.EMPTY
}

// ---------- poner una selección ----------

private const val NOTHING_SELECTED = "No queda nada seleccionado"

/**
 * La máscara [m] pasa a ser la selección (null: ninguna). Con [final] = false solo se ve (mientras se arrastra el umbral o el
 * borde); al terminar se guarda un solo paso desde la selección que había al empezar.
 */
private fun Engine.setSelection(m: Tex?, label: String, final: Boolean) {
    if (!final) sel.preview(Selection.Draft(label, m)) else {
        sel.preview(null)
        val after = m?.let { t ->
            val b = g.boundsOf(t, Channel.RED)
            // con una selección vacía no se podría pintar en ningún lado, y no se vería por qué
            if (b == null) { t.release(); toast(NOTHING_SELECTED); null } else SelMask(t, b)
        }
        val before = sel.saved
        if (before != null || after != null) {
            sel.saved = after
            record(SelEdit(label, sel, before, after))
        }
    }
    redraw(); publish()
}

/** Junta la cobertura [cov] (null: nada) con la selección guardada y la pone. [cov] se suelta. */
private fun Engine.applyCoverage(cov: Tex?, mode: SelMode, label: String, final: Boolean) {
    val old = sel.saved?.tex
    if (cov == null) {
        // una zona vacía: al reemplazar o cruzar no queda nada; añadirla o quitarla no cambia la que había
        if (mode == SelMode.INTERSECT && final) toast(NOTHING_SELECTED)
        if (mode == SelMode.REPLACE || mode == SelMode.INTERSECT) setSelection(null, label, final)
        else { sel.preview(null); redraw(); publish() }
        return
    }
    val out = try { if (mode == SelMode.REPLACE) cov else combine(old, cov, mode) } catch (e: RuntimeException) { cov.release(); throw e }
    if (out !== cov) cov.release()
    setSelection(out, label, final)
}

/**
 * Máscara nueva = [old] combinada con [cov] según [mode]. Sin selección todo se puede editar, así que «quitar» y «cruzar»
 * parten de que todo está seleccionado.
 */
private fun Engine.combine(old: Tex?, cov: Tex?, mode: SelMode): Tex = g.scope {
    val out = tex(doc.w, doc.h, TexFmt.R8)
    out.target(); g.noBlend()
    val p = g.selComb.use()
    g.sampler(p, "u_old", 0, old)
    g.sampler(p, "u_cov", 1, cov)
    p.f("u_none", if (mode == SelMode.SUBTRACT || mode == SelMode.INTERSECT) 1f else 0f)
    p.i("u_hasOld", if (old != null) 1 else 0); p.i("u_mode", mode.code)
    g.fullPass(p, out)
    keep(out)
}

/** Textura del documento con [cov] (0..255) en [r] y 0 en el resto. */
private fun Engine.coverageTex(r: IRect, cov: ByteBuffer): Tex = g.scope {
    val t = tex(doc.w, doc.h, TexFmt.R8)
    t.clear(); t.write(r, cov)
    keep(t)
}

// ---------- formas de seleccionar ----------

/** Selecciona un polígono (px del documento): mano alzada, rectángulo, elipse. */
fun Engine.selectPolygon(pts: List<P2>, mode: SelMode, label: String = "Selección", final: Boolean = true) {
    settle(keepDraft = true)
    applyCoverage(Shapes.coverage(pts, doc.w, doc.h)?.let { (r, cov) -> coverageTex(r, cov) }, mode, label, final)
}

fun Engine.selectRect(x0: Float, y0: Float, x1: Float, y1: Float, mode: SelMode, final: Boolean = true) {
    val a = min(x0, x1).toDouble(); val b = max(x0, x1).toDouble()
    val c = min(y0, y1).toDouble(); val d = max(y0, y1).toDouble()
    selectPolygon(listOf(P2(a, c), P2(b, c), P2(b, d), P2(a, d)), mode, "Selección rectangular", final)
}

fun Engine.selectEllipse(x0: Float, y0: Float, x1: Float, y1: Float, mode: SelMode, final: Boolean = true) {
    val cx = (x0 + x1) / 2.0; val cy = (y0 + y1) / 2.0
    val rx = abs(x1 - x0) / 2.0; val ry = abs(y1 - y0) / 2.0
    val n = 144
    val pts = List(n) { val a = it * 2 * PI / n; P2(cx + rx * cos(a), cy + ry * sin(a)) }
    selectPolygon(pts, mode, "Selección elíptica", final)
}

/**
 * Selección automática: toca un color y se selecciona la zona parecida y contigua. [threshold] 0..100.
 * Con [final] = false se puede volver a llamar con otro umbral (arrastrar a los lados) sin llenar el historial.
 */
fun Engine.selectAuto(xf: Float, yf: Float, threshold: Float, mode: SelMode, final: Boolean = true) {
    settle(keepDraft = true)
    val x = floor(xf).toInt(); val y = floor(yf).toInt()
    if (!doc.contains(x, y)) { if (final) selectCommit(); return }
    val reg = Fill.flood(sourcePixels(), doc.w, doc.h, x, y, threshold.toInt().coerceIn(0, 100), true)
    applyCoverage(reg?.let { coverageTex(it.rect, it.coverage()) }, mode, "Selección automática", final)
}

fun Engine.selectAll() {
    settle()
    setSelection(g.tex(doc.w, doc.h, TexFmt.R8).also { it.clear(null, 1f, 1f, 1f, 1f) }, "Seleccionar todo", true)
}

fun Engine.selectNone() { settle(); if (sel.has) setSelection(null, "Deseleccionar", true) }

/** Invertir la selección (sin ninguna, selecciona todo). */
fun Engine.selectInvert() {
    settle()
    val old = sel.saved?.tex
    if (old == null) selectAll() else setSelection(combine(old, null, SelMode.INVERT), "Invertir selección", true)
}

/** Termina (y guarda) un ajuste de selección que quedó a medias, p. ej. el umbral. */
fun Engine.selectCommit() { sel.takeDraft()?.let { setSelection(it.tex, it.label, true) } }

/** Descarta un ajuste de selección a medias: vuelve la que había. */
fun Engine.selectCancel() { if (sel.pending) { sel.preview(null); redraw(); publish() } }

/** Desvanecer: suaviza el borde de la selección [radius] px. */
fun Engine.selectFeather(radius: Float, final: Boolean = true) {
    settle(keepDraft = true)
    val base = sel.saved?.tex ?: return
    val out = g.scope {
        val t = tex(doc.w, doc.h, TexFmt.R8)
        blurs.gaussian(base, t, radius / 2f)
        keep(t)
    }
    setSelection(out, "Desvanecer selección", final)
    if (final) blurs.release()
}

/** El contenido de la capa [id] (su transparencia) pasa a ser la selección. */
fun Engine.selectFromLayer(id: Int, mode: SelMode = SelMode.REPLACE) {
    settle()
    val l = doc.layer(id) ?: return
    val t = g.scope {
        val t = tex(doc.w, doc.h, TexFmt.R8)
        t.target(); g.noBlend()
        val p = g.alpha.use()
        g.sampler(p, "u_tex", 0, l.tex)
        g.fullPass(p, t)
        keep(t)
    }
    applyCoverage(t, mode, "Seleccionar capa", true)
}

// ---------- los píxeles que miran la selección automática y el relleno ----------

/** Píxeles sin premultiplicar de una capa, para no volver a traerlos de la GPU en cada cambio del umbral. */
internal class PixelCache(val layer: Layer, val version: Long, val px: ByteArray)

/** Los de la capa de referencia, o los de la activa si no hay. */
internal fun Engine.sourcePixels(): ByteArray {
    val l = doc.layer(refLayerId) ?: doc.curLayer
    pxCache?.let { if (it.layer === l && it.version == l.version) return it.px }
    pxCache = null
    val px = Fill.pixels(l.tex.read())
    pxCache = PixelCache(l, l.version, px)
    return px
}
