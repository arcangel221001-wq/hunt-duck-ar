package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Cómo se junta una selección nueva con la que había. */
enum class SelMode(val code: Int) { REPLACE(0), ADD(1), SUBTRACT(2), INVERT(3), INTERSECT(4) }

/**
 * Selección: una máscara (0..1) del tamaño del documento. Sin máscara no hay selección y todo se puede editar.
 * Las máscaras no se cambian en su sitio: cada cambio crea una textura nueva y la anterior queda en el historial.
 */
class Selection internal constructor(private val g: Gfx) {
    private val gl = g.gl
    var mask: Tex? = null
        internal set
    var w = 0
        private set
    var h = 0
        private set
    /** Sube con cada cambio (para la interfaz). */
    var version = 0L
        internal set
    /** Mientras se ajusta algo (umbral, desvanecer): la máscara de antes, para guardar un solo paso al final. */
    internal var pendingBefore: Tex? = null
    internal var pending = false

    val has get() = mask != null

    internal fun reset(nw: Int, nh: Int) {
        if (pending && pendingBefore !== mask) pendingBefore?.release()
        pending = false; pendingBefore = null
        mask?.release(); mask = null
        w = nw; h = nh; version++
    }

    internal fun resize(nw: Int, nh: Int) { w = nw; h = nh; version++ }

    /** Textura R8 del documento con [cov] (0..255) en [r] y 0 en el resto. */
    internal fun coverageTex(r: IRect, cov: ByteBuffer): Tex? {
        if (r.empty || r.x0 < 0 || r.y0 < 0 || r.x1 > w || r.y1 > h) return null
        val t = Tex(gl, w, h, TexFmt.R8)
        t.clear()
        cov.position(0)
        t.write(r, cov)
        return t
    }

    /** Máscara nueva = [old] combinada con [cov] según [mode] (cov puede faltar al invertir). */
    internal fun combine(old: Tex?, cov: Tex?, mode: SelMode): Tex {
        val out = Tex(gl, w, h, TexFmt.R8)
        if (mode == SelMode.INVERT && old == null) { out.clear(null, 1f, 1f, 1f, 1f); return out }
        out.target()
        g.noBlend()
        val p = g.selComb.use()
        val o = old ?: cov
        o?.bind(0)
        (cov ?: old)?.bind(1)
        p.i("u_old", 0); p.i("u_cov", 1); p.i("u_hasOld", if (old != null) 1 else 0); p.i("u_mode", mode.code)
        g.docPass(p, IRect(0, 0, w, h), w, h)
        gl.activeTexture(GL.TEXTURE0)
        return out
    }

    /** Rectángulo que encierra lo seleccionado (lee la máscara de la GPU), o null si no hay nada. */
    fun bounds(): IRect? {
        val m = mask ?: return null
        return alphaBounds(m.read(), w, h, channel = 0)
    }

    companion object {
        /** Caja de los píxeles con valor > 0 en el canal [channel] (RGBA de w × h). */
        fun alphaBounds(px: ByteBuffer, w: Int, h: Int, channel: Int = 3): IRect? {
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            for (y in 0 until h) {
                var row = y * w * 4 + channel
                for (x in 0 until w) {
                    if (px.get(row).toInt() != 0) {
                        if (x < x0) x0 = x; if (x > x1) x1 = x
                        if (y < y0) y0 = y; y1 = y
                    }
                    row += 4
                }
            }
            return if (x1 < 0) null else IRect(x0, y0, x1 + 1, y1 + 1)
        }
    }
}

/** Un cambio de selección en el historial: deshacer y rehacer cambian una máscara por la otra. */
class SelEdit(label: String, private val sel: Selection, private val before: Tex?, private val after: Tex?) : Edit(label) {
    override fun undo(c: EditCtx) { sel.mask = before; sel.version++ }
    override fun redo(c: EditCtx) { sel.mask = after; sel.version++ }
    override val bytes get() = (before?.bytes ?: 0) + (after?.bytes ?: 0)
    override fun discard(applied: Boolean) { if (applied) before?.release() else after?.release() }
    override val area: IRect? get() = IRect(0, 0, 0, 0)
}

// ---------- selección ----------

/**
 * Pone una máscara nueva. Con [final] = false (mientras se arrastra el umbral o el desvanecido) no entra al historial;
 * al terminar se guarda un solo paso desde la máscara que había al empezar.
 */
internal fun Engine.setSelection(m: Tex?, label: String, final: Boolean) {
    val s = sel
    if (!s.pending) { s.pending = true; s.pendingBefore = s.mask }
    else if (s.mask !== s.pendingBefore && s.mask !== m) s.mask?.release()
    s.mask = m
    s.version++
    if (final) {
        s.pending = false
        val b = s.pendingBefore
        s.pendingBefore = null
        if (b !== m) hist.push(SelEdit(label, s, b, m))
    }
    stroke.sel = s.mask
    redraw(); publish()
}

/** La máscara contra la que se combina lo nuevo (si se está ajustando algo, la de antes de empezar). */
private fun Engine.selBase(): Tex? = if (sel.pending) sel.pendingBefore else sel.mask

/** Selecciona un polígono (px del documento): mano alzada, rectángulo, elipse. */
fun Engine.selectPolygon(pts: List<P2>, mode: SelMode, label: String = "Selección", final: Boolean = true) {
    commitProps()
    val cov = Shapes.coverage(pts, doc.w, doc.h)
    val ct = cov?.let { sel.coverageTex(it.first, it.second) }
    if (ct == null) {
        if (mode == SelMode.REPLACE || mode == SelMode.INTERSECT) setSelection(null, label, final) else if (final) setSelection(selBase(), label, true)
        return
    }
    val out = sel.combine(selBase(), ct, mode)
    ct.release()
    setSelection(out, label, final)
}

fun Engine.selectRect(x0: Float, y0: Float, x1: Float, y1: Float, mode: SelMode, final: Boolean = true) {
    val a = minOf(x0, x1).toDouble(); val b = maxOf(x0, x1).toDouble()
    val c = minOf(y0, y1).toDouble(); val d = maxOf(y0, y1).toDouble()
    selectPolygon(listOf(P2(a, c), P2(b, c), P2(b, d), P2(a, d)), mode, "Selección rectangular", final)
}

fun Engine.selectEllipse(x0: Float, y0: Float, x1: Float, y1: Float, mode: SelMode, final: Boolean = true) {
    val cx = (x0 + x1) / 2.0; val cy = (y0 + y1) / 2.0
    val rx = kotlin.math.abs(x1 - x0) / 2.0; val ry = kotlin.math.abs(y1 - y0) / 2.0
    val n = 144
    val pts = (0 until n).map { val a = it * 2 * PI / n; P2(cx + rx * cos(a), cy + ry * sin(a)) }
    selectPolygon(pts, mode, "Selección elíptica", final)
}

/** Píxeles (sin premultiplicar) en los que se basa la selección automática y el relleno: capa de referencia o activa. */
internal class PixelCache(val key: String, val px: ByteArray)

internal fun Engine.sourcePixels(): Pair<Layer, ByteArray> {
    val ref = doc.layers.firstOrNull { it.id == refLayerId } ?: doc.curLayer
    val key = "${ref.id}:${ref.version}:${doc.w}x${doc.h}"
    val c = pxCache
    if (c != null && c.key == key) return ref to c.px
    val src = readLayer(ref)
    val px = ByteArray(doc.w * doc.h * 4)
    src.position(0); src.get(px)
    Fill.unpremultiply(px)
    pxCache = PixelCache(key, px)
    return ref to px
}

/**
 * Selección automática: toca un color y se selecciona la zona parecida y contigua. [threshold] 0..100.
 * Con [final] = false se puede volver a llamar con otro umbral (arrastrar a los lados) sin llenar el historial.
 */
fun Engine.selectAuto(xf: Float, yf: Float, threshold: Float, mode: SelMode, final: Boolean = true) {
    commitProps()
    val x = floor(xf).toInt(); val y = floor(yf).toInt()
    if (x < 0 || y < 0 || x >= doc.w || y >= doc.h) { if (final && sel.pending) setSelection(sel.mask, "Selección automática", true); return }
    val (_, px) = sourcePixels()
    val reg = Fill.flood(px, doc.w, doc.h, x, y, threshold.toInt().coerceIn(0, 100), true)
    if (reg == null) return
    val r = IRect(reg.x0, reg.y0, reg.x1 + 1, reg.y1 + 1)
    val cov = ByteBuffer.allocateDirect(r.w * r.h).order(ByteOrder.nativeOrder())
    for (yy in r.y0 until r.y1) {
        val row = yy * doc.w
        for (xx in r.x0 until r.x1) cov.put(if (reg.mask[row + xx].toInt() != 0) 255.toByte() else 0)
    }
    cov.flip()
    val ct = sel.coverageTex(r, cov) ?: return
    val out = sel.combine(selBase(), ct, mode)
    ct.release()
    setSelection(out, "Selección automática", final)
}

fun Engine.selectAll() { commitProps(); setSelection(Tex(gl, doc.w, doc.h, TexFmt.R8).also { it.clear(null, 1f, 1f, 1f, 1f) }, "Seleccionar todo", true) }

fun Engine.selectNone() { commitProps(); if (sel.mask != null || sel.pending) setSelection(null, "Deseleccionar", true) }

fun Engine.selectInvert() { commitProps(); setSelection(sel.combine(selBase(), null, SelMode.INVERT), "Invertir selección", true) }

/** Termina un ajuste de selección que quedó a medias (p. ej. el umbral). */
fun Engine.selectCommit() { if (sel.pending) setSelection(sel.mask, "Selección", true) }

/** Desvanecer: suaviza el borde de la selección [radius] px. */
fun Engine.selectFeather(radius: Float, final: Boolean = true) {
    commitProps()
    val base = selBase() ?: return
    val out = Tex(gl, doc.w, doc.h, TexFmt.R8)
    fx.gaussian(base, out, radius / 2f)
    setSelection(out, "Desvanecer selección", final)
}

/** El contenido de la capa [id] (su transparencia) pasa a ser la selección. */
fun Engine.selectFromLayer(id: Int, mode: SelMode = SelMode.REPLACE) {
    commitProps()
    val l = doc.layer(id) ?: return
    val t = Tex(gl, doc.w, doc.h, TexFmt.R8)
    t.target(); g.noBlend()
    l.tex.bind(0)
    val p = g.alpha.use(); p.i("u_tex", 0)
    g.docPass(p, IRect(0, 0, doc.w, doc.h), doc.w, doc.h)
    val out = if (mode == SelMode.REPLACE) t else sel.combine(selBase(), t, mode).also { t.release() }
    setSelection(out, "Seleccionar capa", true)
}

// ---------- contenido de la selección ----------

/** Copia (capa o lienzo) × selección a una textura nueva del tamaño del documento. */
internal fun Engine.selectedContent(src: Tex, inverse: Boolean = false): Tex {
    val t = Tex(gl, doc.w, doc.h)
    t.target(); g.noBlend()
    val p = g.copySel.use()
    src.bind(0)
    val m = sel.mask
    m?.bind(1)
    p.i("u_tex", 0); p.i("u_sel", 1); p.i("u_hasSel", if (m != null) 1 else 0); p.i("u_inv", if (inverse) 1 else 0); p.f("u_op", 1f)
    g.docPassSel(p, IRect(0, 0, doc.w, doc.h), doc.w, doc.h)
    gl.activeTexture(GL.TEXTURE0)
    return t
}

/** Copiar: lo seleccionado de la capa activa (o de todo el lienzo con [merged]). */
fun Engine.copySelection(merged: Boolean = false): Boolean {
    commitProps()
    val src: Tex
    var tmp: Tex? = null
    if (merged) {
        flushComposite()
        tmp = Tex(gl, doc.w, doc.h)
        comp.recomposite(doc, IRect(0, 0, doc.w, doc.h), target = tmp, paper = false)
        src = tmp
    } else src = doc.curLayer.tex
    val c = selectedContent(src)
    tmp?.release()
    val px = c.read()
    val b = Selection.alphaBounds(px, doc.w, doc.h)
    if (b == null) { c.release(); toast("No hay nada que copiar"); return false }
    clipboard?.release()
    clipboard = c
    toast(if (merged) "Lienzo copiado" else "Copiado")
    return true
}

/** Cortar: copia y borra lo seleccionado de la capa activa. */
fun Engine.cutSelection(): Boolean {
    if (!copySelection(false)) return false
    eraseSelection("Cortar")
    return true
}

/** Borra lo seleccionado de la capa activa (sin selección: toda la capa). */
fun Engine.eraseSelection(label: String = "Borrar") {
    commitProps()
    val l = doc.curLayer
    if (!editable(l)) return
    val full = IRect(0, 0, doc.w, doc.h)
    val before = Tex(gl, doc.w, doc.h)
    g.copyRect(l.tex, before, full)
    val m = sel.mask
    if (m == null) l.tex.clear() else {
        l.tex.target(); g.blendErase()
        val p = g.fillSel.use()
        m.bind(1)
        p.f4("u_col", 0f, 0f, 0f, 1f); p.i("u_sel", 1); p.i("u_hasSel", 1)
        g.docPassSel(p, full, doc.w, doc.h)
        g.noBlend()
        gl.activeTexture(GL.TEXTURE0)
    }
    l.touch()
    hist.push(PixelEdit(label, l, full, before))
    queueThumb(l.id); invalidate(); publish()
}

/** Pegar: lo copiado como capa nueva encima de la activa, en el mismo lugar. */
fun Engine.paste(): Boolean {
    commitProps()
    val c = clipboard ?: run { toast("No hay nada copiado"); return false }
    if (c.w != doc.w || c.h != doc.h) { toast("Lo copiado es de otro tamaño de lienzo"); return false }
    val l = doc.newLayer("Pegado")
    g.copyRect(c, l.tex, IRect(0, 0, doc.w, doc.h))
    val i = doc.cur + 1
    val prev = doc.cur
    doc.layers.add(i, l); doc.cur = i
    hist.push(AddLayerEdit("Pegar", l, i, prev))
    queueThumb(l.id, 0L); invalidate(); publish()
    return true
}

val Engine.hasClipboard get() = clipboard != null

/** Duplicar lo seleccionado en una capa nueva (copiar y pegar en un paso). */
fun Engine.duplicateSelection(): Boolean = copySelection(false) && paste()

/** Cortar y pegar: lo seleccionado pasa a una capa nueva. */
fun Engine.cutAndPaste(): Boolean {
    if (!copySelection(false)) return false
    eraseSelection("Cortar y pegar")
    return paste()
}

/** La capa se puede editar (visible y sin candado); si no, avisa. */
internal fun Engine.editable(l: Layer): Boolean {
    if (!l.visible) { toast("Esta capa está oculta: actívala para trabajar en ella"); return false }
    if (l.locked) { toast("La capa está bloqueada"); return false }
    return true
}

// ---------- relleno por arrastre del color ----------

/**
 * Arrastrar el color al lienzo: rellena la zona contigua parecida al punto. Mientras se sostiene, se puede llamar otra vez
 * con otro umbral ([final] = false): se rehace desde la capa de antes. [threshold] 0..100.
 */
fun Engine.colorDrop(xf: Float, yf: Float, rgb: Int, threshold: Float, final: Boolean) {
    commitProps()
    val l = doc.curLayer
    val x = floor(xf).toInt(); val y = floor(yf).toInt()
    var d = drop
    if (d == null) {
        if (!editable(l)) return
        if (x < 0 || y < 0 || x >= doc.w || y >= doc.h) return
        val before = Tex(gl, doc.w, doc.h)
        g.copyRect(l.tex, before, IRect(0, 0, doc.w, doc.h))
        d = DropSession(l, before, x, y)
        drop = d
    } else {
        // vuelve a la capa de antes en la zona pintada la última vez
        d.last?.let { r -> g.copyRect(d.before, l.tex, r); dirtyRect(r) }
        d.last = null
    }
    val (_, px) = sourcePixels()
    val reg = Fill.flood(px, doc.w, doc.h, d.x, d.y, threshold.toInt().coerceIn(0, 100), true)
    if (reg != null) {
        val g1 = Fill.dilate(reg, doc.w, doc.h, 1)
        val r = IRect(g1.x0, g1.y0, g1.x1 + 1, g1.y1 + 1)
        val cov = ByteBuffer.allocateDirect(r.w * r.h).order(ByteOrder.nativeOrder())
        for (yy in r.y0 until r.y1) {
            val row = yy * doc.w
            for (xx in r.x0 until r.x1) cov.put(if (g1.mask[row + xx].toInt() != 0) 255.toByte() else 0)
        }
        cov.flip()
        paintCoverageRaw(l, r, cov, rgb, 1f)
        d.last = r
        dirtyRect(r)
    }
    if (final) {
        drop = null
        val r = d.last
        if (r != null) {
            val b = Tex(gl, r.w, r.h)
            g.blit(d.before, r, b, 0, 0)
            hist.push(PixelEdit("Rellenar con color", l, r, b))
            queueThumb(l.id)
        }
        d.before.release()
    }
    l.touch()
    publish()
}

internal class DropSession(val layer: Layer, val before: Tex, val x: Int, val y: Int) { var last: IRect? = null }

/** Pinta una cobertura (un byte por píxel de [r]) con el color, por la selección y respetando el bloqueo alfa. */
internal fun Engine.paintCoverageRaw(l: Layer, r: IRect, cov: ByteBuffer, rgb: Int, opacity: Float) {
    if (r.empty || r.x0 < 0 || r.y0 < 0 || r.x1 > doc.w || r.y1 > doc.h) return
    var ct = covTex
    if (ct == null || ct.w != doc.w || ct.h != doc.h) {
        ct?.release()
        ct = Tex(gl, doc.w, doc.h, TexFmt.R8).also { it.clear() }
        covTex = ct
    }
    cov.position(0)
    ct.write(r, cov)
    l.tex.target()
    if (l.lockAlpha) g.blendAtop() else g.blendNormal()
    val p = g.paint.use()
    ct.bind(0); ct.bind(1)
    p.i("u_mask", 0); p.i("u_pred", 1); p.f("u_hasPred", 0f)
    p.f4("u_col", ((rgb shr 16) and 255) / 255f, ((rgb shr 8) and 255) / 255f, (rgb and 255) / 255f, 0f)
    p.f("u_op", opacity.coerceIn(0f, 1f))
    val m = sel.mask
    m?.bind(2)
    p.i("u_sel", 2); p.i("u_hasSel", if (m != null) 1 else 0)
    p.i("u_grain", 3); p.f("u_grainAmt", 0f)
    g.docPass(p, r, doc.w, doc.h)
    g.noBlend()
    gl.activeTexture(GL.TEXTURE0)
    ct.clear(r)
}
