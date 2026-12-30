package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.math.max
import kotlin.math.min

/*
 * La animación. Un dibujo animado es una tira de cuadros, y cada capa es fija (tiene lo mismo en todos) o animada (tiene algo
 * distinto en cada uno).
 *
 * En la textura de una capa está siempre lo que tiene en el cuadro que se ve: pintar, licuar, deshacer… trabajan ahí y no saben de
 * cuadros. Lo de los demás está guardado fuera de la GPU ([Cel]) y no cambia nunca: para cambiar un cuadro hay que mostrarlo.
 */

/** Un cuadro. [hold]: cuántos tiempos dura. */
data class Frame(val id: Int, val hold: Int = 1)

/** Qué pasa cuando la animación llega al final. */
enum class Loop(val key: String, val label: String) {
    REPEAT("repeat", "Repetir"), BOUNCE("bounce", "Ida y vuelta"), ONCE("once", "Una vez");

    companion object { fun of(key: String?) = entries.firstOrNull { it.key == key } ?: REPEAT }
}

/** La tira: los cuadros en orden, el que se ve ([at]) y la velocidad ([fps]: tiempos por segundo). No cambia: se reemplaza entera. */
data class Anim(val frames: List<Frame>, val at: Int = 0, val fps: Int = FPS, val loop: Loop = Loop.REPEAT) {
    init { require(at in frames.indices) { "el cuadro $at de ${frames.size}" } }

    /** El cuadro que se ve. */
    val frame get() = frames[at]
    /** Cuántos tiempos dura. */
    val ticks get() = frames.sumOf { it.hold }
    /** El lugar del cuadro [id] (−1: no está). */
    fun indexOf(id: Int) = frames.indexOfFirst { it.id == id }
    /** En qué tiempo empieza el cuadro del lugar [i]. */
    fun tickOf(i: Int) = (0 until i).sumOf { frames[it].hold }

    /** El cuadro que se ve en cada tiempo de una vuelta entera. De ida y vuelta, el primero y el último no se ven dos veces seguidas. */
    fun turn(): IntArray {
        val order = if (loop == Loop.BOUNCE) frames.indices + (frames.size - 2 downTo 1) else frames.indices.toList()
        val out = IntArray(order.sumOf { frames[it].hold })
        var t = 0
        for (i in order) repeat(frames[i].hold) { out[t++] = i }
        return out
    }

    companion object {
        /** Hasta dónde llega una animación. */
        const val MAX_FRAMES = 999
        const val MAX_HOLD = 99
        const val MAX_FPS = 60
        /** La velocidad con que se empieza: la de casi todo lo que se dibuja cuadro por cuadro. */
        const val FPS = 12
    }
}

// ---------- lo que no está en la GPU ----------

/** Una imagen guardada fuera de la GPU (en la app, un archivo del dibujo). No cambia nunca y se puede leer desde cualquier hilo. */
interface Box {
    val w: Int
    val h: Int
    /** Sus píxeles: RGBA premultiplicado, fila 0 arriba. null: no se pudieron leer. */
    fun read(): ByteBuffer?
    /** Leerla no hace esperar. */
    val near: Boolean get() = true
}

/** Dónde se guardan. */
interface Boxes {
    /** Guarda los píxeles [px] (RGBA premultiplicado de [w] × [h]), que desde ahora no son de quien llama. */
    fun put(px: ByteBuffer, w: Int, h: Int): Box
    /** Estas se van a leer pronto: conviene irlas trayendo. */
    fun expect(l: List<Box>) {}
}

/** Las guarda en la memoria, comprimidas (para usar el motor sin la app). */
class MemBoxes : Boxes {
    override fun put(px: ByteBuffer, w: Int, h: Int): Box = MemBox(px, w, h)

    private class MemBox(px: ByteBuffer, override val w: Int, override val h: Int) : Box {
        private val data: ByteArray

        init {
            val src = ByteArray(w * h * 4)
            px.duplicate().also { it.rewind() }.get(src)
            val d = Deflater(1)
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(1 shl 14)
            d.setInput(src); d.finish()
            while (!d.finished()) out.write(chunk, 0, d.deflate(chunk))
            d.end()
            data = out.toByteArray()
        }

        override fun read(): ByteBuffer {
            val i = Inflater()
            i.setInput(data)
            val out = ByteArray(w * h * 4)
            var n = 0
            while (n < out.size) n += i.inflate(out, n, out.size - n)
            i.end()
            return directOf(out)
        }
    }
}

/**
 * Dónde va una imagen guardada: la parte ([sx], [sy], [sw], [sh]) de ella, en el rectángulo ([x], [y], [w], [h]) del lienzo, volteada
 * de lado ([fx]) o de cabeza ([fy]). Voltear, recortar o estirar el lienzo es cambiar esto: no hay que volver a guardar las imágenes de
 * todos los cuadros, y al deshacer no se perdió nada.
 */
data class Place(val x: Float, val y: Float, val w: Float, val h: Float, val sx: Float, val sy: Float, val sw: Float, val sh: Float,
                 val fx: Boolean = false, val fy: Boolean = false) {
    /** Sirve para una imagen de [iw] × [ih]: tiene tamaño, y la parte que pide está en ella. */
    fun fits(iw: Int, ih: Int): Boolean {
        val all = floatArrayOf(x, y, w, h, sx, sy, sw, sh)
        return all.all { it.isFinite() && it > -65536f && it < 65536f } && w > 0f && h > 0f && sw > 0f && sh > 0f &&
            sx >= 0f && sy >= 0f && sx + sw <= iw + .01f && sy + sh <= ih + .01f
    }

    /** En un lienzo de [cw] × [ch] que se volteó. */
    fun flipped(horizontal: Boolean, cw: Int, ch: Int) =
        if (horizontal) copy(x = cw - x - w, fx = !fx) else copy(y = ch - y - h, fy = !fy)

    /** En un lienzo que se estiró. */
    fun scaled(kx: Float, ky: Float) = copy(x = x * kx, y = y * ky, w = w * kx, h = h * ky)

    /** En un lienzo que ahora mide [nw] × [nh] y tiene la esquina del de antes en ([ox], [oy]). Lo de afuera se corta (null: todo). */
    fun moved(ox: Int, oy: Int, nw: Int, nh: Int): Place? {
        val x0 = max(x + ox, 0f); val y0 = max(y + oy, 0f)
        val x1 = min(x + ox + w, nw.toFloat()); val y1 = min(y + oy + h, nh.toFloat())
        if (x1 <= x0 || y1 <= y0) return null
        // lo que se corta de cada lado, en píxeles de la imagen
        val left = (x0 - (x + ox)) * sw / w; val right = (x + ox + w - x1) * sw / w
        val top = (y0 - (y + oy)) * sh / h; val bottom = (y + oy + h - y1) * sh / h
        return copy(x = x0, y = y0, w = x1 - x0, h = y1 - y0, sx = sx + if (fx) right else left, sy = sy + if (fy) bottom else top,
            sw = sw - left - right, sh = sh - top - bottom)
    }

    /** Los píxeles van uno a uno, sin estirar. */
    val exact get() = w == sw && h == sh && listOf(x, y, w, h, sx, sy).all { it == Math.rint(it.toDouble()).toFloat() }
    val rect get() = IRect(x.toInt(), y.toInt(), (x + w).toInt(), (y + h).toInt())
    val part get() = IRect(sx.toInt(), sy.toInt(), (sx + sw).toInt(), (sy + sh).toInt())

    companion object {
        /** Una imagen entera, tal cual, en [r]. */
        fun at(r: IRect) = Place(r.x0.toFloat(), r.y0.toFloat(), r.w.toFloat(), r.h.toFloat(), 0f, 0f, r.w.toFloat(), r.h.toFloat())
        /** Una imagen entera de [iw] × [ih], estirada en ([x], [y], [w], [h]). */
        fun of(x: Float, y: Float, w: Float, h: Float, iw: Int, ih: Int) = Place(x, y, w, h, 0f, 0f, iw.toFloat(), ih.toFloat())
        val NONE = Place(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }
}

/**
 * Lo que tiene una capa en un cuadro que no se está viendo ([box] null: nada). No cambia nunca. [version] es de este contenido y de
 * ningún otro: otro igual (o una capa) con la misma tiene los mismos píxeles. [source]: como en [Layer.source].
 */
class Cel(val box: Box?, val place: Place, val source: String? = null, val version: Long = Layer.nextVersion()) {
    val blank get() = box == null

    internal companion object { fun empty() = Cel(null, Place.NONE) }
}

/** Lo que las capas tienen en cada cuadro, después de cambiar todos los lugares con [f] (null: queda fuera del lienzo). */
internal fun Map<Layer, Map<Int, Cel>>.placed(f: (Place) -> Place?): Map<Layer, Map<Int, Cel>> {
    // un contenido que está en varios cuadros sigue siendo uno solo
    val done = IdentityHashMap<Cel, Cel?>()
    fun change(c: Cel): Cel? = if (c in done) done[c] else (if (c.box == null) null else f(c.place)?.let { Cel(c.box, it) }).also { done[c] = it }
    return mapValues { (_, m) -> buildMap { for ((id, c) in m) change(c)?.let { put(id, it) } } }
}

/**
 * Las texturas de lo que está guardado: copias, para no volver a leerlo cada vez que se pasa por un cuadro. Se pueden soltar cuando
 * haga falta memoria (primero, las que hace más que no se usan).
 */
internal class CelCache(private val e: Engine) {
    private val g = e.g
    private val all = LinkedHashMap<Cel, Tex>(32, .75f, true)
    /** Las que se están usando en este paso: no se sueltan. */
    private val held = HashSet<Cel>()
    private var depth = 0
    /** Cuánta memoria de la GPU pueden ocupar. */
    var budget = 192L shl 20

    val bytes get() = all.values.sumOf { it.bytes }
    /** Está a mano: dibujarla no hace esperar. */
    fun near(c: Cel) = c.box == null || c.box.near || c in all

    /** Un paso que usa texturas de [of]: valen hasta que termina. */
    inline fun <T> use(f: () -> T): T { depth++; try { return f() } finally { depth--; if (depth == 0) { held.clear(); trim() } } }

    fun of(c: Cel): Tex {
        check(depth > 0) { "fuera de use" }
        held.add(c)
        return all[c] ?: load(c).also { all[c] = it }
    }

    /** La textura de [c], que pasa a ser de quien llama. */
    fun take(c: Cel): Tex = (if (c in held) null else all.remove(c)) ?: load(c)

    /** [t] tiene lo mismo que [c] y ya no la usa nadie: queda por si hace falta otra vez. */
    fun give(c: Cel?, t: Tex) {
        if (c == null || c.blank || c in all || t.w != e.doc.w || t.h != e.doc.h) { t.release(); return }
        all[c] = t
        if (depth == 0) trim()
    }

    private fun trim() { while (bytes > budget && drop()) Unit }

    /** Suelta la que hace más que no se usa. false: no hay ninguna que se pueda soltar. */
    fun drop(): Boolean {
        val c = all.keys.firstOrNull { it !in held } ?: return false
        all.remove(c)?.release()
        return true
    }

    fun clear() { all.values.forEach { it.release() }; all.clear(); held.clear() }

    // ---------- leer ----------

    /** Una textura nueva del tamaño del lienzo con lo que tiene [c]. */
    private fun load(c: Cel): Tex {
        val t = g.tex(e.doc.w, e.doc.h)
        try { t.clear(); c.box?.let { draw(it, c.place, t) } } catch (x: Throwable) { t.release(); throw x }
        return t
    }

    private fun draw(b: Box, p: Place, dst: Tex) {
        val px = b.read()
        if (px == null) { e.unreadable(); return }
        if (p.exact && p.part == IRect(0, 0, b.w, b.h) && !p.fx && !p.fy) { dst.write(p.rect, px); return }
        g.scope {
            val t = tex(b.w, b.h)
            t.write(t.full, px)
            if (p.exact) {
                val s = p.part; val r = p.rect
                g.blitTo(t, dst, s.x0, s.y0, s.x1, s.y1, if (p.fx) r.x1 else r.x0, if (p.fy) r.y1 else r.y0,
                    if (p.fx) r.x0 else r.x1, if (p.fy) r.y0 else r.y1, GL.NEAREST)
            } else {
                // achicada a menos de la mitad: antes se promedia (una sola pasada se saltaría píxeles)
                val kx = min(1f, 2f * p.w / p.sw); val ky = min(1f, 2f * p.h / p.sh)
                val small = if (kx == 1f && ky == 1f) t else own(g.resized(t, max(1, (t.w * kx).toInt()), max(1, (t.h * ky).toInt())))
                stretch(small, p, small.w.toFloat() / t.w, small.h.toFloat() / t.h, dst)
            }
        }
    }

    /**
     * Dibuja estirada la parte de [src] que dice [p] (que mide [kx] y [ky] veces la original). Como si se estirara el lienzo entero: los
     * lados que no tocan el borde del lienzo se funden con lo transparente que tienen al lado.
     */
    private fun stretch(src: Tex, p: Place, kx: Float, ky: Float, dst: Tex) {
        val x0 = p.sx * kx; val y0 = p.sy * ky; val x1 = (p.sx + p.sw) * kx; val y1 = (p.sy + p.sh) * ky
        // medio píxel de la imagen, en el lienzo
        val mx = .5f * p.w / (x1 - x0); val my = .5f * p.h / (y1 - y0)
        dst.target(); g.noBlend()
        val q = g.place.use()
        g.sampler(q, "u_tex", 0, src)
        q.f4("u_part", x0, y0, x1, y1)
        val near = .01f
        val left = p.x <= near; val right = p.x + p.w >= dst.w - near; val top = p.y <= near; val bottom = p.y + p.h >= dst.h - near
        // al derecho o volteada, qué lado de la imagen es cada lado del lienzo
        q.f4("u_firm", b(if (p.fx) right else left), b(if (p.fy) bottom else top), b(if (p.fx) left else right), b(if (p.fy) top else bottom))
        q.m("u_m", Affine.pxToClip(dst.w, dst.h) * Affine.unitTo(p.x - mx, p.y - my, p.w + 2 * mx, p.h + 2 * my))
        val w = x1 - x0 + 1f; val h = y1 - y0 + 1f
        q.m("u_t", Affine.unitTo(if (p.fx) x1 + .5f else x0 - .5f, if (p.fy) y1 + .5f else y0 - .5f, if (p.fx) -w else w, if (p.fy) -h else h))
        g.quad.draw()
    }

    private fun b(v: Boolean) = if (v) 1f else 0f
}
