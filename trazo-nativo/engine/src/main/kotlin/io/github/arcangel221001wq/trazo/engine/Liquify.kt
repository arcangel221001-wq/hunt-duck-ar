package io.github.arcangel221001wq.trazo.engine

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Lo que hace el pincel de licuar. [label]: el nombre que se ve; [key]: con el que se recuerda. */
enum class LiquifyMode(val key: String, val label: String, internal val code: Int) {
    PUSH("push", "Empujar", 0), BLOAT("bloat", "Inflar", 1), PINCH("pinch", "Encoger", 2), TWIRL("twirl", "Remolino", 3),
    /** Devuelve lo que toca a como estaba antes de licuar. */
    RESTORE("restore", "Restaurar", 4);

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: PUSH
    }
}

/** El pincel de licuar. [size]: su diámetro, en px del dibujo; [strength] 0..1; [reverse]: el remolino gira a la izquierda. */
data class LiquifyBrush(val mode: LiquifyMode = LiquifyMode.PUSH, val size: Float = 200f, val strength: Float = .6f, val reverse: Boolean = false)

/**
 * Licuar: un pincel que deforma la capa activa (o lo seleccionado) como si estuviera fresca.
 *
 * No se mueven los píxeles, sino un mapa que dice, para cada punto, cuánto hay que correrse para encontrar su color en la capa
 * original. La imagen sale siempre de la original, así que por más que se insista no se va poniendo borrosa. Se ve en vivo y
 * al aplicar es un solo paso del historial; mientras tanto, cada trazo se deshace y se rehace por separado.
 */
class Liquifier internal constructor(private val e: Engine) : LiveEdit {
    private val g = e.g
    override var layer: Layer? = null
        private set
    override var shown: Tex? = null
        private set
    /** La capa original, con mipmaps (para encogerla sin dientes). */
    private var source: Tex? = null
    /** El mapa, cómo era al empezar el trazo y una copia de lo que hay bajo el pincel (no se puede leer y escribir a la vez). */
    private var map: Tex? = null
    private var base: Tex? = null
    private var under: Tex? = null
    /** Px del documento por cada punto del mapa: en los lienzos grandes, 2 (lo que se corre cambia de a poco, y pesa la cuarta parte). */
    private var scale = 1
    private var lock = false

    /** Lo que tocó el trazo en curso, y lo que cambió desde la última vez que se dibujó [shown] (px del mapa). */
    private var touched = IRect.EMPTY
    private var stale = IRect.EMPTY

    /** Un trazo: la zona del mapa que cambió y cómo era antes (o después, si está deshecho). [cleared]: restableció todo. */
    private class Step(val r: IRect, val data: Tex, val cleared: Boolean)
    private val done = ArrayList<Step>()
    private val undone = ArrayList<Step>()
    /** Lo que tocaron los trazos que ya no se pueden deshacer. */
    private var older = IRect.EMPTY

    // ---------- empezar y terminar ----------

    internal fun begin(): Boolean {
        val l = e.doc.curLayer
        val t = l.tex
        if (!e.editable(l)) return false
        if (!g.renders(TexFmt.RGBA16F)) { e.toast("La GPU de esta tableta no puede licuar"); return false }
        if (g.boundsOf(t, Channel.ALPHA) == null) { e.toast("No hay nada que licuar en esta capa"); return false }
        scale = if (max(t.w, t.h) > FULL_MAP) 2 else 1
        val mw = (t.w + scale - 1) / scale; val mh = (t.h + scale - 1) / scale
        val n = ceil(MAX_SIZE / scale).toInt() + 4
        g.scope {
            val src = tex(t.w, t.h, mips = true)
            g.copyRect(t, src, t.full)
            src.updateMips()
            val m = tex(mw, mh, TexFmt.RGBA16F); val b = tex(mw, mh, TexFmt.RGBA16F)
            m.clear(); b.clear()
            val u = tex(min(n, mw), min(n, mh), TexFmt.RGBA16F)
            val s = cloneOf(t)
            source = keep(src); map = keep(m); base = keep(b); under = keep(u); shown = keep(s)
        }
        layer = l; lock = l.lockAlpha
        down = false; touched = IRect.EMPTY; stale = IRect.EMPTY; older = IRect.EMPTY
        return true
    }

    override fun end(apply: Boolean) {
        val l = layer ?: return
        if (apply) { lift(); refresh() }
        val moved = moved(); val t = shown!!
        val seen = onDoc(moved.union(touched).union(stale))
        layer = null; shown = null; down = false
        source?.release(); map?.release(); base?.release(); under?.release()
        source = null; map = null; base = null; under = null
        (done + undone).forEach { it.data.release() }
        done.clear(); undone.clear()
        if (apply && !moved.empty && l in e.doc.layers) e.record(e.replacePixels("Licuar", l, t, seen)) else {
            t.release()
            e.dirtyRect(seen); e.publish()
        }
    }

    // ---------- el pincel ----------

    private var brush = LiquifyBrush()
    /** Las copias de la simetría (ver [Symmetry.copies]) y por cuál se empezó la última vez. */
    private var copies = FloatArray(0)
    private var backwards = false
    /** El lápiz está apoyado, y dónde (px del documento). */
    internal var down = false
        private set
    internal var x = 0f
        private set
    internal var y = 0f
        private set
    /** Dónde se hizo el último paso, con cuánta presión va y el tiempo que falta aplicar (s). */
    private var atX = 0f
    private var atY = 0f
    private var press = 1f
    private var time = 0L
    private var wait = 0f

    /** Lo que cuenta la presión: con un toque suave se deforma poco, y apoyando normal ya es casi todo. */
    private fun force(p: Float) = min(1f, 1.6f * p.coerceIn(0f, 1f).pow(e.gamma)).coerceAtLeast(.05f)

    internal fun press(q: PenPoint, b: LiquifyBrush) {
        if (layer == null) return
        lift()
        brush = b.copy(size = b.size.coerceIn(MIN_SIZE, MAX_SIZE), strength = b.strength.coerceIn(.01f, 1f))
        copies = e.symmetry.copies()
        down = true
        x = q.x; y = q.y; atX = x; atY = y
        press = force(q.p); time = q.t
        // tocar y soltar ya hace algo
        wait = if (brush.mode == LiquifyMode.PUSH) 0f else TAP
    }

    internal fun move(q: PenPoint) {
        if (!down) return
        x = q.x; y = q.y; press = force(q.p)
        hold(q.t)
    }

    /** Pasó el tiempo con el lápiz apoyado: inflar, encoger, girar y restaurar siguen aunque esté quieto. */
    internal fun hold(t: Long) {
        if (!down) return
        // un freno (de la app, o del sistema) no se cobra de golpe
        if (t > time) { wait += min(t - time, 100L) / 1000f; time = t }
        // lo que falte se junta y se hace al dibujar el cuadro; si la mano va lejos, ya, para seguir su curva
        if (hypot(x - atX, y - atY) > max(brush.size * .1f, least)) advance() else e.redraw()
    }

    /** Cada paso vuelve a muestrear el mapa: muchos muy cortos lo irían suavizando. */
    private val least get() = 2f * scale

    /** Hace los pasos que faltan hasta donde está el lápiz. Si falta muy poco, espera a que se junte ([all]: no espera). */
    private fun advance(all: Boolean = false) {
        val r = brush.size / 2f
        val dx = x - atX; val dy = y - atY
        val d = hypot(dx, dy)
        val n: Int; val push: Float; val turn: Float
        if (brush.mode == LiquifyMode.PUSH) {
            if (d == 0f || (d < least && !all)) return
            n = ceil(d / max(r * .2f, least)).toInt().coerceIn(1, MAX_STAMPS)
            // con la fuerza al máximo lo de abajo sigue al lápiz tal cual
            push = (1f - (1f - brush.strength).pow(2)) * press / n
            turn = 0f
        } else {
            val s = wait + d / r * SWEEP
            if (s <= 0f || (wait < SHORT && d < least && !all)) return
            val a = s * brush.strength * press * when (brush.mode) { LiquifyMode.TWIRL -> 2f; LiquifyMode.RESTORE -> 6f; else -> 1.2f }
            n = max(ceil(d / max(r * .25f, least)), ceil(a / .15f)).toInt().coerceIn(1, MAX_STAMPS)
            push = 0f
            // en la pantalla gira siempre para el mismo lado, también con la vista volteada
            turn = a / n * if (brush.mode == LiquifyMode.TWIRL && brush.reverse == (e.view.f > 0)) -1f else 1f
        }
        for (i in 1..n) stamp(atX + dx * i / n, atY + dy * i / n, dx * push, dy * push, turn)
        atX = x; atY = y; wait = 0f
    }

    /** Un paso en ([px], [py]) y en sus copias de la simetría. */
    private fun stamp(px: Float, py: Float, vx: Float, vy: Float, a: Float) {
        val n = copies.size / 4
        // donde se tapan, una vez queda encima una y la vez siguiente la otra: así salen iguales
        backwards = !backwards
        for (k in 0..n) {
            val i = if (backwards) n - k else k
            if (i == 0) { dab(px, py, vx, vy, a); continue }
            val o = (i - 1) * 4
            val m0 = copies[o]; val m1 = copies[o + 1]; val m2 = copies[o + 2]; val m3 = copies[o + 3]
            val cx = e.doc.w / 2f; val cy = e.doc.h / 2f
            val qx = px - cx; val qy = py - cy
            // en un reflejo se gira para el otro lado
            val s = if (brush.mode == LiquifyMode.TWIRL && m0 * m3 - m1 * m2 < 0f) -1f else 1f
            dab(cx + m0 * qx + m1 * qy, cy + m2 * qx + m3 * qy, m0 * vx + m1 * vy, m2 * vx + m3 * vy, a * s)
        }
    }

    private fun dab(cx: Float, cy: Float, vx: Float, vy: Float, a: Float) {
        val m = map!!; val u = under!!
        val r = brush.size / 2f
        val b = IRect.ofF((cx - r) / scale, (cy - r) / scale, (cx + r) / scale, (cy + r) / scale).clip(m.w, m.h)
        if (b.empty) return
        val c = b.grow(1).clip(m.w, m.h)
        g.blit(m, c, u, 0, 0)
        m.target(); g.noBlend()
        val p = g.liquify.use()
        g.sampler(p, "u_map", 0, u)
        p.f2("u_lo", c.x0.toFloat(), c.y0.toFloat()); p.f2("u_hi", c.x1 - 1f, c.y1 - 1f)
        p.f("u_scale", scale.toFloat()); p.i("u_mode", brush.mode.code)
        p.f2("u_c", cx, cy); p.f("u_r", r); p.f2("u_v", vx, vy); p.f("u_a", a)
        g.docPass(p, b, m.w, m.h)
        touched = b.union(touched); stale = b.union(stale)
    }

    /** Se levantó el lápiz: el trazo queda hecho y se puede deshacer. */
    internal fun lift() {
        if (!down) return
        advance(all = true)
        down = false
        keepStep(false)
        e.redraw()
    }

    /** No era un trazo: como si no hubiera pasado. */
    internal fun drop() {
        if (!down) return
        down = false
        g.copyRect(base!!, map!!, touched)
        stale = touched.union(stale); touched = IRect.EMPTY
        e.redraw()
    }

    /** Todo vuelve a como estaba antes de licuar (también se puede deshacer). */
    internal fun reset() {
        if (layer == null) return
        lift()
        val r = moved()
        if (r.empty) return
        map!!.clear(r)
        touched = r; stale = r.union(stale)
        keepStep(true)
    }

    // ---------- deshacer dentro de licuar ----------

    override val canUndo get() = !down && done.isNotEmpty()
    override val canRedo get() = !down && undone.isNotEmpty()

    /** Lo que está deformado (px del mapa): lo que se tocó desde la última vez que se restableció todo. */
    private fun moved(): IRect {
        val from = done.indexOfLast { it.cleared }
        var r = if (from < 0) older else IRect.EMPTY
        for (i in from + 1 until done.size) r = done[i].r.union(r)
        return r
    }

    /** Guarda cómo era antes lo que tocó el trazo. Si falta memoria, se olvidan los trazos de antes, pero no lo que hicieron. */
    private fun keepStep(cleared: Boolean) {
        val r = touched
        touched = IRect.EMPTY
        if (r.empty) return
        undone.forEach { it.data.release() }; undone.clear()
        val was = roomFor(r)
        if (was == null) { while (done.isNotEmpty()) forgetFirst(); older = if (cleared) IRect.EMPTY else r.union(older) } else {
            g.blit(base!!, r, was, 0, 0)
            done.add(Step(r, was, cleared))
            while (done.size > 1 && (done.size > MAX_STEPS || done.sumOf { it.data.bytes } > BUDGET)) forgetFirst()
        }
        g.copyRect(map!!, base!!, r)
        e.publish()
    }

    private fun roomFor(r: IRect): Tex? = try { g.tex(r.w, r.h, TexFmt.RGBA16F) } catch (x: GpuMemoryException) { null }

    private fun forgetFirst() {
        val s = done.removeAt(0)
        s.data.release()
        older = if (s.cleared) IRect.EMPTY else s.r.union(older)
    }

    override fun undo() { if (canUndo) swap(done, undone) }
    override fun redo() { if (canRedo) swap(undone, done) }

    /** El último de [from] cambia lo que guarda por lo que hay en el mapa, y pasa a [to]. */
    private fun swap(from: ArrayList<Step>, to: ArrayList<Step>) {
        val s = from.removeAt(from.size - 1)
        // entre trazos, [base] es igual al mapa: sirve para no pedir más memoria
        g.blit(s.data, s.data.full, map!!, s.r.x0, s.r.y0)
        g.blit(base!!, s.r, s.data, 0, 0)
        g.copyRect(map!!, base!!, s.r)
        to.add(s)
        stale = s.r.union(stale)
        e.publish()
    }

    // ---------- lo que se ve ----------

    /** Los px del documento que dependen de [r] (px del mapa). */
    private fun onDoc(r: IRect): IRect {
        if (r.empty) return r
        val b = r.grow(1)
        return IRect(b.x0 * scale, b.y0 * scale, b.x1 * scale, b.y1 * scale).clip(e.doc.w, e.doc.h)
    }

    override fun refresh() {
        val l = layer ?: return
        if (down) advance()
        if (lock != l.lockAlpha) { lock = l.lockAlpha; stale = moved().union(touched).union(stale) }
        if (stale.empty) return
        val r = onDoc(stale)
        stale = IRect.EMPTY
        val t = shown!!; val m = map!!
        t.target(); g.noBlend()
        val p = g.liquified.use()
        g.sampler(p, "u_src", 0, source)
        g.sampler(p, "u_map", 1, m)
        g.selection(p, 2, e.sel.mask)
        p.i("u_lock", if (lock) 1 else 0)
        p.f2("u_size", t.w.toFloat(), t.h.toFloat())
        p.f2("u_last", m.w - 1f, m.h - 1f); p.f("u_scale", scale.toFloat())
        g.docPass(p, r, t.w, t.h)
        e.liveChanged(r)
    }

    companion object {
        /** El pincel, en px del dibujo. */
        const val MIN_SIZE = 10f
        const val MAX_SIZE = 1000f
        /** Hasta este lado, el mapa tiene un punto por píxel. */
        private const val FULL_MAP = 2048
        private const val MAX_STAMPS = 4096
        /** Segundos que cuenta un toque, y los que cuenta barrer un radio del pincel. */
        private const val TAP = .04f
        private const val SWEEP = .15f
        /** Con menos que esto (s) no vale la pena otro paso. */
        private const val SHORT = .012f
        private const val MAX_STEPS = 60
        private const val BUDGET = 128L shl 20
    }
}

/** Empieza a licuar la capa activa (o lo seleccionado). false si no se puede. */
fun Engine.liquifyBegin(): Boolean {
    settle()
    if (!liq.begin()) return false
    openLive(liq)
    return true
}

/** Se está licuando. */
val Engine.liquifying get() = live === liq

/** El pincel de licuar se apoya en ([sx], [sy]) de la pantalla, en el momento [t] (ms). */
fun Engine.liquifyDown(sx: Float, sy: Float, p: Float, t: Long, brush: LiquifyBrush = liquify) {
    if (!liquifying || !sx.isFinite() || !sy.isFinite()) return
    liq.press(docPoint(sx, sy, p, t), brush)
    publish()
}

fun Engine.liquifyMove(sx: Float, sy: Float, p: Float, t: Long) {
    if (!liquifying || !sx.isFinite() || !sy.isFinite()) return
    liq.move(docPoint(sx, sy, p, t))
    redraw()
}

/** Sigue apoyado en el momento [t], aunque no se mueva. */
fun Engine.liquifyHold(t: Long) { if (liquifying) liq.hold(t) }
fun Engine.liquifyUp() { if (liquifying) { liq.lift(); publish() } }
/** Descarta el trazo en curso. */
fun Engine.liquifyCancel() { if (liquifying) { liq.drop(); publish() } }
/** Deja la capa como antes de licuar, sin salir. */
fun Engine.liquifyReset() { if (liquifying) liq.reset() }
fun Engine.liquifyEnd(apply: Boolean) { if (liquifying) closeLive(apply) }
