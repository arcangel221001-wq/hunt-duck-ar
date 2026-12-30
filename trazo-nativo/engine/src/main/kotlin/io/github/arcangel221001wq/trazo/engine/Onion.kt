package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max

/**
 * El papel cebolla: los cuadros de antes ([before], cuántos) y de después ([after]) se ven debajo del que se dibuja, cada vez más
 * tenues. [opacity]: la del más cercano. [tint]: teñidos, para saber cuál es cuál.
 */
data class Onion(val on: Boolean = true, val before: Int = 2, val after: Int = 1, val opacity: Float = .4f, val tint: Boolean = true) {
    companion object {
        const val MAX = 5
        const val BEFORE = 0xFF5A36
        const val AFTER = 0x3B85FF
        /** Cuánto se tiñen: queda algo de sus colores. */
        const val TINT = .75f
    }
}

/** El papel cebolla ya dibujado, y la capa debajo de la que va: encima de las que se ven en todos los cuadros y del video. */
class Ghost(val tex: Tex, val under: Layer)

/** Dibuja el papel cebolla cuando hace falta: al cambiar de cuadro, o si cambia algo de los de al lado. */
internal class OnionSkin(private val e: Engine) {
    private val g = e.g
    var ghost: Ghost? = null
        private set
    /** De qué está hecho (0: no se ve). */
    private var key = 0L

    private class Near(val id: Int, val strength: Float, val rgb: Int)

    private fun drawn(l: Layer) = l.animated && !l.video

    /** Lo pone al día. true: ahora se ve distinto. */
    fun refresh(): Boolean {
        val under = if (e.onion.on && e.animated) e.doc.layers.firstOrNull(::drawn) else null
        val near = if (under == null) emptyList() else around()
        var k = if (near.isEmpty()) 0L else under!!.id * 31L + e.onion.hashCode()
        for (n in near) k = k * 1000003L + n.id * 31L + e.frameKey(n.id, ::drawn)
        if (k == key) return false
        val had = ghost != null
        clear()
        if (near.isNotEmpty()) ghost = try { draw(near)?.let { Ghost(it, under!!) } } catch (x: GpuMemoryException) {
            e.toast("La tableta no tiene memoria para el papel cebolla con un lienzo de este tamaño"); null
        }
        key = k
        return had || ghost != null
    }

    /** Los de al lado: primero los más lejanos, que quedan debajo. */
    private fun around(): List<Near> {
        val a = e.doc.anim!!; val o = e.onion
        val out = ArrayList<Near>()
        fun add(i: Int, d: Int, n: Int, rgb: Int) { if (d <= n) a.frames.getOrNull(i)?.let { out.add(Near(it.id, o.opacity * (1f - (d - 1f) / n), rgb)) } }
        for (d in max(o.before, o.after) downTo 1) { add(a.at + d, d, o.after, Onion.AFTER); add(a.at - d, d, o.before, Onion.BEFORE) }
        return out
    }

    /** null: no hay nada que ver en ninguno. */
    private fun draw(near: List<Near>): Tex? = g.scope {
        val some = near.filter { n -> e.doc.layers.any { drawn(it) && it.visible && it.cels!![n.id]?.blank == false } }
        if (some.isEmpty()) return@scope null
        val out = tex(e.doc.w, e.doc.h)
        val one = tex(e.doc.w, e.doc.h)
        out.clear()
        for (n in some) {
            e.paintFrame(n.id, one, false, ::drawn)
            out.target(); g.blendNormal()
            val p = g.tinted.use()
            g.sampler(p, "u_tex", 0, one)
            p.rgb("u_tint", n.rgb, if (e.onion.tint) Onion.TINT else 0f)
            p.f("u_op", n.strength)
            g.fullPass(p, out)
            g.noBlend()
        }
        keep(out)
    }

    fun clear() { ghost?.tex?.release(); ghost = null; key = 0L }
}
