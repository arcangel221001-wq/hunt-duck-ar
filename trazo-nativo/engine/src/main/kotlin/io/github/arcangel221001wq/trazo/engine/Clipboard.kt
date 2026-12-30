package io.github.arcangel221001wq.trazo.engine

/** Lo copiado: los píxeles de la caja [rect] de un lienzo de [docW] × [docH]. */
internal class Clip(val tex: Tex, val rect: IRect, val docW: Int, val docH: Int)

/** [src] (del tamaño del documento) por la selección, o por fuera de ella con [inverse], solo en [r]. */
internal fun Engine.drawSelected(src: Tex, dst: Tex, r: IRect, inverse: Boolean = false) {
    dst.target(); g.noBlend()
    val p = g.copySel.use()
    g.sampler(p, "u_tex", 0, src)
    g.selection(p, 1, sel.mask)
    p.i("u_inv", if (inverse) 1 else 0)
    g.docPass(p, r, dst.w, dst.h)
}

val Engine.hasClipboard get() = clipboard != null

/** Copiar: lo seleccionado de la capa activa (o de todo el lienzo con [merged]). false si no hay nada que copiar. */
fun Engine.copySelection(merged: Boolean = false): Boolean {
    settle()
    if (!takeCopy(merged)) return false
    toast(if (merged) "Lienzo copiado" else "Copiado")
    return true
}

/** Guarda la copia en [Engine.clipboard]. false (y un aviso) si está vacía: queda lo que se había copiado antes. */
private fun Engine.takeCopy(merged: Boolean): Boolean {
    val c = g.scope {
        val src = if (!merged) doc.curLayer.tex else
            tex(doc.w, doc.h).also { flushComposite(); comp.recomposite(doc, doc.full, it, paper = false) { l -> l.tex } }
        val cut = tex(doc.w, doc.h)
        cut.clear()
        drawSelected(src, cut, sel.area ?: doc.full)
        val b = g.boundsOf(cut, Channel.ALPHA)
        if (b == null) null else {
            val t = tex(b.w, b.h)
            g.blit(cut, b, t, 0, 0)
            Clip(keep(t), b, doc.w, doc.h)
        }
    }
    if (c == null) { toast("No hay nada que copiar"); return false }
    clipboard?.tex?.release()
    clipboard = c
    return true
}

/** Cortar: copia y borra lo seleccionado de la capa activa. */
fun Engine.cutSelection(): Boolean {
    settle()
    if (!editable(doc.curLayer) || !takeCopy(false)) return false
    record(erase("Cortar", doc.curLayer))
    toast("Cortado")
    return true
}

/** Pegar: lo copiado como capa nueva encima de la activa, en el mismo lugar (o en el medio, si el lienzo cambió de tamaño). */
fun Engine.paste(): Boolean {
    settle()
    val c = clipboard ?: run { toast("No hay nada copiado"); return false }
    record(pasteEdit("Pegar", c), 0L)
    return true
}

/**
 * Pegar en la capa activa, encima de lo que tiene: en una animación, para llevar algo de un cuadro a otro sin que quede en una capa aparte.
 * Con la transparencia bloqueada, solo se ve sobre lo que ya había.
 */
fun Engine.pasteInto(): Boolean {
    settle()
    val c = clipboard ?: run { toast("No hay nada copiado"); return false }
    val l = doc.curLayer
    if (!editable(l)) return false
    g.scope {
        val t = tex(doc.w, doc.h)
        t.clear()
        val r = lay(c, t)
        record(paintLayer("Pegar en la capa", l, r) {
            if (l.lockAlpha) g.blendAtop() else g.blendNormal()
            val p = g.copySel.use()
            g.sampler(p, "u_tex", 0, t)
            g.selection(p, 1, null)
            p.i("u_inv", 0)
            g.docPass(p, r, doc.w, doc.h)
        })
    }
    return true
}

/** Copia [c] en [dst] (del tamaño del lienzo), en el mismo lugar o en el medio. Devuelve dónde quedó. */
private fun Engine.lay(c: Clip, dst: Tex): IRect {
    val same = c.docW == doc.w && c.docH == doc.h
    val dx = if (same) c.rect.x0 else (doc.w - c.rect.w) / 2
    val dy = if (same) c.rect.y0 else (doc.h - c.rect.h) / 2
    // la parte que entra en el lienzo
    val r = IRect(dx, dy, dx + c.rect.w, dy + c.rect.h).clip(doc.w, doc.h)
    g.blit(c.tex, IRect(r.x0 - dx, r.y0 - dy, r.x1 - dx, r.y1 - dy), dst, r.x0, r.y0)
    return r
}

private fun Engine.pasteEdit(label: String, c: Clip): Edit {
    // en una animación, solo en el cuadro que se ve
    val l = animatedLayer("Pegado")
    lay(c, l.tex)
    return insertLayer(label, l, doc.aboveGroup())
}

/** Duplicar lo seleccionado en una capa nueva (copiar y pegar en un paso). */
fun Engine.duplicateSelection(): Boolean {
    settle()
    if (!takeCopy(false)) return false
    record(pasteEdit("Duplicar selección", clipboard!!), 0L)
    return true
}

/** Cortar y pegar: lo seleccionado pasa a una capa nueva. */
fun Engine.cutAndPaste(): Boolean {
    settle()
    val l = doc.curLayer
    if (!editable(l) || !takeCopy(false)) return false
    record(together("Cortar y pegar", listOf({ erase("", l) }, { pasteEdit("", clipboard!!) })), 0L)
    return true
}
