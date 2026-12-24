package io.github.arcangel221001wq.trazo.engine

/**
 * Las texturas de una operación. Al salir de [Gfx.scope] se sueltan todas menos las que se guardaron con [keep]; así, si algo
 * falla a la mitad (lo normal: que falte memoria en la GPU), no queda nada perdido. Las operaciones primero preparan todo
 * aquí y solo al final cambian el documento: o se hacen enteras o no se hacen.
 */
internal class TexScope(private val g: Gfx) {
    private val owned = ArrayList<Tex>()

    fun tex(w: Int, h: Int, fmt: TexFmt = TexFmt.RGBA8, mips: Boolean = false): Tex = own(g.tex(w, h, fmt, mips = mips))
    fun cloneOf(t: Tex): Tex = own(g.cloneOf(t))
    fun own(t: Tex): Tex { owned.add(t); return t }
    /** La textura sigue viva después de la operación. */
    fun keep(t: Tex): Tex { owned.remove(t); return t }
    fun release() { owned.forEach { it.release() }; owned.clear() }
}

internal inline fun <T> Gfx.scope(f: TexScope.() -> T): T {
    val s = TexScope(this)
    try { return s.f() } finally { s.release() }
}
