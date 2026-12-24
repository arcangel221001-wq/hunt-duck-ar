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
    val l = doc.newLayer(doc.nextLayerName())
    l.clip = doc.layers.getOrNull(at)?.clip == true
    record(insertLayer("Nueva capa", l, at), 0L)
    return l
}

/** Una capa nueva con estos píxeles (RGBA premultiplicado del tamaño del documento), encima de la activa. */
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

/** Combina la capa activa con la de abajo (con su modo, opacidad, máscara y recorte). */
fun Engine.mergeDown() {
    settle()
    val i = doc.cur
    if (i <= 0) { toast("No hay una capa debajo"); return }
    val up = doc.layers[i]; val lo = doc.layers[i - 1]
    if (up.locked || lo.locked) { toast("Desbloquea las dos capas para combinarlas"); return }
    val upBase = doc.baseOf(i); val loBase = doc.baseOf(i - 1)
    // si las dos se recortan con la misma base, el resultado también: entre ellas no se recortan
    val together = upBase != null && upBase === loBase
    if (!up.visible || !lo.visible || (!together && loBase?.visible == false)) {
        toast("Las dos capas tienen que verse para combinarlas"); return
    }
    // lo que la capa de abajo tenía de propio y el resultado no puede conservar se aplica a sus píxeles
    val fade = lo.blend == Blend.NORMAL
    val out = g.scope {
        val t = tex(doc.w, doc.h)
        t.clear()
        val cut = loBase.takeIf { !together }
        comp.drawLayer(t, lo.tex, lo.shownMask, cut?.tex, cut?.shownMask, Blend.NORMAL, if (fade) lo.opacity else 1f, doc.full)
        val cutUp = upBase.takeIf { !together }
        comp.drawLayer(t, up.tex, up.shownMask, cutUp?.tex, cutUp?.shownMask, up.blend, up.opacity, doc.full)
        keep(t)
    }
    val steps = ArrayList<() -> Edit>()
    steps.add { replacePixels("", lo, out, doc.full) }
    if (lo.mask != null) steps.add { perform(MaskEdit("", lo, null)) }
    val before = LayerProps.of(lo)
    val after = before.copy(opacity = if (fade) 1f else lo.opacity, clip = lo.clip && (together || loBase == null))
    if (after != before) steps.add { perform(PropsEdit("", lo, before, after)) }
    steps.add { doc.layers.removeAt(i); doc.cur = i - 1; DeleteLayerEdit("", up, i, i - 1) }
    record(together("Combinar hacia abajo", steps))
}
