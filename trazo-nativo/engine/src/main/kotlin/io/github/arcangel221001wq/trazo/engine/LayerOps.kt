package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer

/** La capa se puede editar (visible y sin candado); si no, avisa. */
internal fun Engine.editable(l: Layer): Boolean {
    if (!l.visible) { toast("Esta capa está oculta: actívala para trabajar en ella"); return false }
    if (l.locked) { toast("La capa está bloqueada"); return false }
    return true
}

// ---------- cambiar píxeles ----------
// Ninguna de estas guarda el paso en el historial: lo devuelven, para poder juntar varios en uno solo.

/** Dibuja con [paint] en la textura de [l] (que ya es el destino), solo dentro de [r]. */
internal inline fun Engine.paintLayer(label: String, l: Layer, r: IRect, paint: () -> Unit): Edit {
    val before = g.tex(r.w, r.h)
    g.blit(l.tex, r, before, 0, 0)
    l.tex.target()
    paint()
    g.noBlend()
    return PixelEdit(label, l, r, before)
}

/** La capa [l] pasa a ser [t], que solo es distinta dentro de [r]. [t] deja de ser de quien llama. */
internal fun Engine.replacePixels(label: String, l: Layer, t: Tex, r: IRect): Edit {
    if (r.w * r.h >= t.w * t.h / 2) {
        // cambió casi todo: se pone una textura en lugar de la otra, sin copiar nada
        val old = l.tex
        l.tex = t
        return PixelEdit(label, l, old.full, old)
    }
    try { return paintLayer(label, l, r) { g.copyRect(t, l.tex, r) } } finally { t.release() }
}

/** Borra lo seleccionado de [l] (sin selección, toda la capa). */
internal fun Engine.erase(label: String, l: Layer): Edit {
    val r = sel.area ?: return replacePixels(label, l, g.tex(doc.w, doc.h).also { it.clear() }, doc.full)
    return paintLayer(label, l, r) { g.blendErase(); fillSelected(r, 0) }
}

/** Un color por la selección, en el destino y con la mezcla que estén puestos. */
private fun Engine.fillSelected(r: IRect, rgb: Int) {
    val p = g.fillSel.use()
    p.rgb("u_col", rgb, 1f)
    g.selection(p, 0, sel.mask)
    g.docPass(p, r, doc.w, doc.h)
}

/** Borra el contenido de la capa activa (con selección: solo lo seleccionado). */
fun Engine.clearLayer() {
    settle()
    if (editable(doc.curLayer)) record(erase("Borrar contenido", doc.curLayer))
}

/** Rellena la capa activa con el color (con selección: solo lo seleccionado; respeta el bloqueo de transparencia). */
fun Engine.fillLayer(rgb: Int = color) {
    settle()
    val l = doc.curLayer
    if (!editable(l)) return
    val r = sel.area ?: doc.full
    record(paintLayer(if (sel.has) "Rellenar selección" else "Rellenar capa", l, r) {
        if (l.lockAlpha) g.blendAtop() else g.blendNormal()
        fillSelected(r, rgb)
    })
}

// ---------- la lista de capas ----------

/** Pone [l] en el lugar [at] de la lista y la deja activa. */
internal fun Engine.insertLayer(label: String, l: Layer, at: Int): Edit {
    val prev = doc.cur
    doc.layers.add(at, l); doc.cur = at
    return AddLayerEdit(label, l, at, prev)
}

/** Capa nueva encima de la activa. En medio de unas máscaras de recorte, es una más (si no, las de arriba quedarían recortadas a una capa vacía). */
fun Engine.addLayer(): Layer {
    settle()
    val at = doc.cur + 1
    val l = animatedLayer(doc.nextLayerName())
    l.clip = doc.layers.getOrNull(at)?.clip == true
    record(insertLayer("Nueva capa", l, at), 0L)
    return l
}

/** Una capa nueva con estos píxeles (RGBA premultiplicado del tamaño del documento), encima de la activa. En una animación, se ve en todos los cuadros. */
fun Engine.addImageLayer(name: String, px: ByteBuffer) {
    settle()
    val l = doc.newLayer(name)
    try { l.tex.write(doc.full, px) } catch (e: RuntimeException) { l.release(); throw e }
    record(insertLayer("Colocar imagen", l, doc.aboveGroup()), 0L)
}

fun Engine.duplicateLayer() {
    settle()
    val s = doc.curLayer
    val l = doc.newLayer(s.name + " copia")
    try { s.mask?.let { l.mask = g.cloneOf(it) } } catch (e: RuntimeException) { l.release(); throw e }
    g.copyRect(s.tex, l.tex, doc.full)
    LayerProps.of(s).copy(name = l.name, locked = false).applyTo(l)
    l.extra = s.extra; l.source = s.source
    if (s.animated) { l.home = stow(s); l.back(s.version); l.cels = s.cels; l.video = s.video }
    record(insertLayer("Duplicar capa", l, doc.cur + 1), 0L)
}

fun Engine.deleteLayer() {
    settle()
    if (doc.layers.size <= 1) { toast("Debe quedar al menos una capa"); return }
    val i = doc.cur
    val after = maxOf(0, i - 1)
    val l = doc.layers.removeAt(i)
    doc.cur = after
    record(DeleteLayerEdit("Borrar capa", l, i, after))
}

fun Engine.moveLayer(from: Int, to: Int) {
    settle()
    if (from !in doc.layers.indices || to !in doc.layers.indices || from == to) return
    record(perform(MoveLayerEdit("Mover capa", doc.layers[from], from, to)))
}

fun Engine.selectLayer(i: Int) {
    if (i !in doc.layers.indices || i == doc.cur) return
    settle()
    doc.cur = i
    publish()
}

// ---------- propiedades ----------

/**
 * Cambia propiedades de una capa. Con [final] = false (mientras se arrastra un control) no se guarda en el historial hasta el
 * final, y así un deslizador cuenta como un solo paso.
 */
fun Engine.setProps(id: Int, final: Boolean = true, f: (Layer) -> Unit) {
    val l = doc.layer(id) ?: return
    if (pendingProps?.first !== l) commitProps()
    if (pendingProps == null) pendingProps = l to LayerProps.of(l)
    f(l)
    invalidate()
    if (final) commitProps() else publish()
}

/** Guarda en el historial el cambio de propiedades que estaba a medias. */
internal fun Engine.commitProps() {
    val (l, before) = pendingProps ?: return
    pendingProps = null
    val now = LayerProps.of(l)
    if (now != before) record(PropsEdit(before.labelTo(now), l, before, now)) else publish()
}

// ---------- combinar ----------

/** Cómo se combinan dos capas: [up], con la que tiene debajo, [lo]. */
internal class MergePlan(val up: Layer, val lo: Layer, upBase: Layer?, private val loBase: Layer?) {
    /** Si las dos se recortan con la misma base, el resultado también: entre ellas no se recortan. */
    val together = upBase != null && upBase === loBase
    private val cut = loBase.takeIf { !together }
    private val cutUp = upBase.takeIf { !together }
    /** Lo que la capa de abajo tenía de propio y el resultado no puede conservar se aplica a sus píxeles. */
    private val fade = lo.blend == Blend.NORMAL

    val visible get() = up.visible && lo.visible && cut?.visible != false
    /** Cómo quedan las propiedades de la de abajo. */
    val props get() = LayerProps.of(lo).copy(opacity = if (fade) 1f else lo.opacity, clip = lo.clip && (together || loBase == null))

    /** Combinar cada una con nada la deja como está. */
    val loPlain get() = cut == null && lo.shownMask == null && (!fade || lo.opacity == 1f)
    val upPlain get() = cutUp == null && up.shownMask == null && up.opacity == 1f

    /** Las dos juntas, en una textura nueva. [img]: lo que tiene cada capa (null: nada). */
    fun merged(e: Engine, img: (Layer) -> Tex?): Tex = e.g.scope {
        val t = tex(e.doc.w, e.doc.h)
        t.clear()
        fun put(l: Layer, base: Layer?, mode: Blend, op: Float) {
            val src = img(l) ?: return
            val b = if (base == null) null else img(base) ?: return
            e.comp.drawLayer(t, src, l.shownMask, b, base?.shownMask, mode, op, e.doc.full)
        }
        put(lo, cut, Blend.NORMAL, if (fade) lo.opacity else 1f)
        put(up, cutUp, up.blend, up.opacity)
        keep(t)
    }
}

/** El paso de combinar, con lo que [pixels] hace en la capa de abajo. */
internal fun Engine.mergeEdit(p: MergePlan, pixels: () -> Edit): Edit {
    val lo = p.lo; val i = doc.layers.indexOf(p.up)
    val steps = arrayListOf(pixels)
    if (lo.mask != null) steps.add { perform(MaskEdit("", lo, null)) }
    val before = LayerProps.of(lo); val after = p.props
    if (after != before) steps.add { perform(PropsEdit("", lo, before, after)) }
    steps.add { doc.layers.removeAt(i); doc.cur = i - 1; DeleteLayerEdit("", p.up, i, i - 1) }
    return together("Combinar hacia abajo", steps)
}

/** Combina la capa activa con la de abajo (con su modo, opacidad, máscara y recorte). */
fun Engine.mergeDown() { val m = mergeBegin() ?: return; for (i in 0 until m.size) m.step(i); m.finish() }

/** Como [mergeDown], pero si alguna es animada devuelve el trabajo, que va cuadro por cuadro. null: ya está hecho (o no se puede). */
fun Engine.mergeBegin(): FrameMerge? {
    settle()
    val i = doc.cur
    if (i <= 0) { toast("No hay una capa debajo"); return null }
    val up = doc.layers[i]; val lo = doc.layers[i - 1]
    if (up.locked || lo.locked) { toast("Desbloquea las dos capas para combinarlas"); return null }
    val p = MergePlan(up, lo, doc.baseOf(i), doc.baseOf(i - 1))
    if (!p.visible) { toast("Las dos capas tienen que verse para combinarlas"); return null }
    if (up.animated || lo.animated) return FrameMerge(this, p)
    record(mergeEdit(p) { replacePixels("", lo, p.merged(this) { it.tex }, doc.full) })
    return null
}
