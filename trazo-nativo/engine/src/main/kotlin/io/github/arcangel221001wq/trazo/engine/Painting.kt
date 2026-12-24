package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// ---------- trazos ----------

/** Un punto de la pantalla, en el documento. Si la presión no es un número, cuenta como la mayor. */
fun Engine.docPoint(sx: Float, sy: Float, p: Float, t: Long) =
    PenPoint(view.toDocX(sx, sy), view.toDocY(sx, sy), if (p.isFinite()) p else 1f, t)

/** Hay un trazo en curso, o una forma pendiente. */
val Engine.stroking get() = stroke.active

/** Un estilo con la punta, el grano, la selección, la simetría y el color de ahora. */
private fun Engine.styleOf(label: String, kind: BrushKind, s: BrushSettings, seed: Long, total: Float = -1f, ends: Float = 0f): StrokeStyle {
    val smudge = kind == BrushKind.SMUDGE
    return StrokeStyle(label, kind, s.copy(), color, if (smudge) null else textures.tip(s.tip), if (smudge) null else textures.grain(s),
        sel.mask, symmetry, gamma, seed, total, ends)
}

/** Empieza un trazo con la herramienta activa en (sx, sy) de la pantalla. false si no se puede pintar. */
fun Engine.strokeBegin(sx: Float, sy: Float, p: Float, t: Long, toolId: String = tool, kind: BrushKind? = null): Boolean {
    if (stroke.active) strokeEnd()
    if (!ready || live != null || !Brushes.isBrush(toolId) || !sx.isFinite() || !sy.isFinite()) return false
    settle()
    val l = doc.curLayer
    if (!editable(l)) return false
    val def = Brushes.def(toolId)
    stroke.begin(l, styleOf(def.name, kind ?: def.kind, brushes[toolId] ?: def.defaults, System.nanoTime()), docPoint(sx, sy, p, t))
    publish()
    return true
}

fun Engine.strokeMove(sx: Float, sy: Float, p: Float, t: Long) {
    if (!stroke.active || !sx.isFinite() || !sy.isFinite()) return
    stroke.move(docPoint(sx, sy, p, t))
    redraw()
}

/** Los puntos que el sistema predice (px de la pantalla): se ven hasta el cuadro siguiente. */
fun Engine.strokePredict(pts: List<PenPoint>?) {
    if (!stroke.active) return
    stroke.predict(pts?.filter { it.x.isFinite() && it.y.isFinite() }?.map { docPoint(it.x, it.y, it.p, it.t) })
    redraw()
}

/** Termina el trazo (o la forma pendiente): entra a la capa y al historial. */
fun Engine.strokeEnd() {
    if (!stroke.active) return
    val r = try { stroke.end() } finally { drop = null }
    if (r == null) return
    r.area?.let(::dirtyRect)
    if (r.rect != null && r.before != null) record(PixelEdit(r.label, r.layer, r.rect, r.before)) else publish()
}

/** Descarta el trazo (o la forma pendiente). */
fun Engine.strokeCancel() {
    drop = null
    if (!stroke.active) return
    stroke.cancel()?.let(::dirtyRect)
    publish()
}

// ---------- formas ----------

/**
 * La capa de una forma que se está ajustando: la de la versión anterior (que se descarta) o, si es la primera, la activa.
 * null (y un aviso) si no se puede pintar en ella.
 */
private fun Engine.shapeLayer(): Layer? {
    if (!ready) return null
    if (drop != null) strokeEnd()
    val before = stroke.layer
    if (before != null) strokeCancel() else settle()
    return (before ?: doc.curLayer).takeIf { it in doc.layers && editable(it) }
}

/**
 * Pinta una forma como trazo pendiente: se ve, pero no entra a la capa ni al historial hasta [strokeEnd] (o se descarta con
 * [strokeCancel]). Si ya había una pendiente la reemplaza, en la misma capa.
 * [pts]: el contorno (px del documento), pintado con el pincel [toolId] (o con [settings]) a presión fija.
 * Extremos: con [pointed] terminan en punta (con el afilado del pincel, o uno según el tamaño si el pincel no lo tiene); si no,
 * redondos. Una figura cerrada no tiene extremos. false si no se puede pintar en esa capa.
 */
fun Engine.shapeStroke(pts: List<P2>, pressure: Float, toolId: String, settings: BrushSettings? = null, label: String = "Forma",
                       seed: Long = 1L, pointed: Boolean = false): Boolean {
    val l = shapeLayer() ?: return false
    if (pts.isEmpty()) return true
    val def = Brushes.def(toolId)
    val kind = if (def.kind == BrushKind.SMUDGE) BrushKind.PAINT else def.kind
    var s = (settings ?: brushes[toolId] ?: def.defaults).copy(smoothing = 0f)
    var len = 0.0
    for (i in 1 until pts.size) len += hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
    val closed = pts.size > 2 && hypot(pts[0].x - pts.last().x, pts[0].y - pts.last().y) < 1.0
    var ends = 0f
    if (closed || !pointed) s = s.copy(taperIn = 0f, taperOut = 0f)
    else ends = min(len.toFloat() * .4f, max(24f, s.size * 5f))
    val p = if (pressure.isFinite()) pressure.coerceIn(.01f, 1f) else 1f
    fun point(i: Int) = PenPoint(pts[i].x.toFloat(), pts[i].y.toFloat(), p, i.toLong())
    stroke.begin(l, styleOf(label, kind, s, seed, if (closed) -1f else len.toFloat(), ends), point(0))
    for (i in 1 until pts.size) stroke.move(point(i))
    publish()
    return true
}

/** Igual que [shapeStroke], pero rellena el polígono [poly] (regla par-impar) con el color. Uno fuera del lienzo no se ve, y ya. */
fun Engine.shapeFill(poly: List<P2>, opacity: Float = 1f, label: String = "Forma"): Boolean {
    val l = shapeLayer() ?: return false
    val parts = withCopies(poly).mapNotNull { Shapes.coverage(it, doc.w, doc.h) }
    if (parts.isEmpty()) return true
    stroke.beginCoverage(l, coverStyle(label, color, opacity), parts)
    publish()
    return true
}

/** El polígono y sus copias de la simetría. */
private fun Engine.withCopies(poly: List<P2>): List<List<P2>> {
    val m = symmetry.copies()
    val cx = doc.w / 2.0; val cy = doc.h / 2.0
    return listOf(poly) + (m.indices step 4).map { k ->
        poly.map { val x = it.x - cx; val y = it.y - cy; P2(cx + m[k] * x + m[k + 1] * y, cy + m[k + 2] * x + m[k + 3] * y) }
    }
}

// ---------- zonas rellenas ----------

/** Pintar una cobertura con un color liso. */
private fun Engine.coverStyle(label: String, rgb: Int, opacity: Float) =
    StrokeStyle(label, BrushKind.PAINT, Brushes.all[0].defaults.copy(opacity = opacity.coerceIn(0f, 1f), grain = 0f), rgb, sel = sel.mask)

/** Pinta en la capa activa una cobertura (un byte por píxel de [r]) con el color dado. Respeta la selección. */
internal fun Engine.paintCoverage(r: IRect, cov: ByteBuffer, rgb: Int, opacity: Float, label: String) {
    stroke.beginCoverage(doc.curLayer, coverStyle(label, rgb, opacity), listOf(r to cov))
    strokeEnd()
}

/** El color que se está soltando en el lienzo: en qué capa y en qué píxel cayó. */
internal class Drop(val layer: Layer, val x: Int, val y: Int)

/**
 * Arrastrar el color al lienzo: rellena la zona contigua parecida al punto ([xf], [yf]) del documento. Mientras se sostiene se
 * puede llamar otra vez con otro umbral ([final] = false): se ve la zona nueva, y a la capa entra una sola vez, al final.
 * [threshold] 0..100.
 */
fun Engine.colorDrop(xf: Float, yf: Float, rgb: Int, threshold: Float, final: Boolean) {
    if (!ready) return
    val d = drop ?: run {
        settle()
        val x = floor(xf).toInt(); val y = floor(yf).toInt()
        if (!doc.contains(x, y) || !editable(doc.curLayer)) return
        Drop(doc.curLayer, x, y)
    }
    strokeCancel()
    val zone = Fill.flood(sourcePixels(), doc.w, doc.h, d.x, d.y, threshold.toInt().coerceIn(0, 100), true) ?: return
    val grown = Fill.dilate(zone, doc.h, 1)
    stroke.beginCoverage(d.layer, coverStyle("Rellenar con color", rgb, 1f), listOf(grown.rect to grown.coverage()))
    drop = d
    if (final) strokeEnd() else publish()
}
