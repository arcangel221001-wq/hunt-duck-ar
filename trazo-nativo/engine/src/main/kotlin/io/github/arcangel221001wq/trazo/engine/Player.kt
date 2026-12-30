package io.github.arcangel221001wq.trazo.engine

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Cómo va la reproducción: el cuadro que se ve y cuánto está preparado (con 1 ya corre). */
data class Playing(val at: Int, val ready: Float)

/**
 * Reproduce la animación en el lienzo. Antes prepara cada cuadro entero (todas sus capas, ya mezcladas) en una textura, y después los
 * muestra a su tiempo: así va a su velocidad aunque tenga muchas capas o un video. Lo preparado queda para la próxima vez; si un cuadro
 * cambia, se vuelve a hacer solo ese.
 *
 * Los cuadros preparados tienen un tope de memoria: si no entran, se hacen con menos colores (se nota poco) y después más chicos.
 */
internal class Player(private val e: Engine) {
    private val g = e.g

    private class Shot(val key: Long, val tex: Tex)
    private val shots = HashMap<Int, Shot>()
    /** Cómo son los que están hechos. */
    private var w = 0
    private var h = 0
    private var fmt = TexFmt.RGBA8
    /** Donde se arma cada uno. */
    private var canvas: Tex? = null

    /** Memoria de la GPU para los cuadros preparados. */
    var budget = 256L shl 20
    var active = false
        private set
    /** El cuadro que se está viendo (su lugar en la tira). */
    var at = 0
        private set
    /** Cuándo empezó a correr (ns), o [NOT_YET]. */
    private var began = NOT_YET
    /** El cuadro de cada tiempo de una vuelta, y en cuál empezó. */
    private var turn = IntArray(0)
    private var from = 0
    /** En cuántos ms hay que mostrar otro (0: ya). */
    var wait = 0L
        private set
    private var told: Playing? = null

    fun play() {
        val a = e.doc.anim ?: return
        if (a.frames.size < 2) { e.toast("Agrega otro cuadro para ver la animación"); return }
        e.settle()
        active = true
        at = a.at
        began = NOT_YET; wait = 0L
        fit(budget)
        e.publish()
    }

    /** Se detiene y queda a la vista el cuadro por el que iba. */
    fun pause() {
        if (!active) return
        stop()
        e.turnTo(at)
        e.invalidate(); e.publish()
    }

    /** Se detiene sin mostrar nada. */
    fun stop() {
        if (!active) return
        active = false
        canvas?.release(); canvas = null
        tell(null)
    }

    private fun tell(p: Playing?) { if (p != told) { told = p; e.listener?.onPlaying(p) } }

    /** Lo que hay que mostrar ahora en el lienzo. null: lo de siempre. */
    fun step(): Tex? {
        if (!active) return null
        val a = e.doc.anim
        if (a == null) { stop(); return null }
        val left = try { prepare(a) } catch (x: GpuMemoryException) { shrink(); a.frames.size }
        if (!active) return null
        if (left > 0) {
            began = NOT_YET; wait = 0L
            tell(Playing(at, 1f - left.toFloat() / a.frames.size))
            return null
        }
        val now = e.clock()
        if (began == NOT_YET) {
            began = now
            turn = a.turn()
            // desde el que se ve; si era el último y no se repite, desde el principio
            from = if (a.loop == Loop.ONCE && at == a.frames.size - 1) 0 else turn.indexOf(at)
        }
        val t = from + (now - began) / 1_000_000_000.0 * a.fps
        if (a.loop == Loop.ONCE && t >= turn.size) { at = a.frames.size - 1; pause(); return null }
        val tick = t.toLong()
        at = turn[(tick % turn.size).toInt()]
        var next = tick + 1
        while (next < tick + turn.size && turn[(next % turn.size).toInt()] == at && !(a.loop == Loop.ONCE && next >= turn.size)) next++
        wait = max(1L, ((next - t) * 1000.0 / a.fps).toLong())
        tell(Playing(at, 1f))
        return shots[a.frames[at].id]?.tex
    }

    // ---------- preparar ----------

    /** Prepara cuadros durante un rato corto. Devuelve cuántos faltan. */
    private fun prepare(a: Anim): Int {
        val n = a.frames.size
        // desde el que se ve en adelante
        val todo = (0 until n).map { a.frames[(at + it) % n].id }.map { it to e.frameKey(it) }.filterTo(ArrayList()) { (id, k) -> shots[id]?.key != k }
        if (todo.isEmpty()) { canvas?.release(); canvas = null; return 0 }
        shots.keys.filter { a.indexOf(it) < 0 }.forEach { shots.remove(it)?.tex?.release() }
        e.boxes.expect(todo.take(AHEAD).flatMap { (id, _) -> e.doc.layers.mapNotNull { l -> l.cels?.get(id)?.takeIf { !e.cels.near(it) }?.box } })
        val until = e.clock() + SLICE
        do {
            val one = todo.take(AHEAD).firstOrNull { (id, _) -> e.doc.layers.all { l -> l.cels?.get(id)?.let(e.cels::near) != false } } ?: todo[0]
            make(one.first, one.second)
            todo.remove(one)
        } while (todo.isNotEmpty() && e.clock() < until)
        return todo.size
    }

    private fun make(id: Int, key: Long) {
        val full = canvas ?: g.tex(e.doc.w, e.doc.h).also { canvas = it }
        e.paintFrame(id, full, e.doc.paperOn)
        val t = shots.remove(id)?.tex ?: room()
        try {
            g.scope { put(if (w == full.w && h == full.h) full else own(g.resized(full, w, h)), t) }
        } catch (x: Throwable) { t.release(); throw x }
        shots[id] = Shot(key, t)
    }

    /** Copia [src] a [dst], del mismo tamaño. Con menos colores, los que faltan se imitan con una trama fina. */
    private fun put(src: Tex, dst: Tex) {
        if (dst.fmt == src.fmt) { g.copyRect(src, dst, src.full); return }
        dst.target(); g.noBlend()
        val p = g.dither.use()
        g.sampler(p, "u_tex", 0, src)
        g.fullPass(p, dst)
    }

    /** Una textura para un cuadro preparado. Para esto no se sueltan pasos del historial. */
    private fun room(): Tex {
        while (true) try { return Tex(g.gl, w, h, fmt) } catch (x: GpuMemoryException) { if (!e.cels.drop()) throw x }
    }

    /** Elige cómo van a ser los cuadros para que entren todos en [memory]. */
    private fun fit(memory: Long) {
        val d = e.doc
        val each = memory.toDouble() / d.anim!!.frames.size / d.w / d.h
        // de lejos no hace falta más detalle que el que se ve
        val seen = SIZES.last { it >= min(1f, e.view.s) }
        fun size(bpp: Int) = SIZES.firstOrNull { it <= sqrt(each / bpp) } ?: SIZES.last()
        val fine = size(TexFmt.RGBA8.bpp)
        val f = if (fine >= seen || !d.paperOn) TexFmt.RGBA8 else TexFmt.RGB565
        val k = min(seen, size(f.bpp))
        val nw = max(1, (d.w * k).roundToInt()); val nh = max(1, (d.h * k).roundToInt())
        if (nw == w && nh == h && f == fmt) return
        clear()
        w = nw; h = nh; fmt = f
    }

    /** No entraron: se intenta otra vez con la mitad, y si no hay caso se avisa. */
    private fun shrink() {
        g.recover()
        val had = shots.values.sumOf { it.tex.bytes }
        clear()
        if (had < 4L shl 20) {
            val i = at
            stop()
            at = i
            e.toast("La tableta no tiene memoria para reproducir una animación de este tamaño")
        } else fit(had / 2)
    }

    /** Suelta los cuadros preparados, si no se están usando. false: no había. */
    fun drop(): Boolean {
        if (active || shots.isEmpty()) return false
        clear()
        return true
    }

    fun clear() {
        shots.values.forEach { it.tex.release() }; shots.clear()
        canvas?.release(); canvas = null
        w = 0; h = 0
    }

    private companion object {
        const val NOT_YET = Long.MIN_VALUE
        /** Cuánto se prepara antes de volver a atender al resto (ns). */
        const val SLICE = 24_000_000L
        /** Cuántos cuadros se van trayendo del disco por adelantado. */
        const val AHEAD = 8
        /** Los tamaños de los cuadros preparados, de a escalones: agregar un cuadro no obliga a hacerlos todos de nuevo. */
        val SIZES = floatArrayOf(1f, .85f, .7f, .6f, .5f, .42f, .35f, .3f, .25f, .2f, .16f, .13f, .1f)
    }
}

val Engine.playing get() = player.active
/** Reproduce la animación desde el cuadro que se ve. Cualquier cambio del dibujo la detiene. */
fun Engine.play() { if (ready && !playing) player.play() }
fun Engine.pause() = player.pause()
