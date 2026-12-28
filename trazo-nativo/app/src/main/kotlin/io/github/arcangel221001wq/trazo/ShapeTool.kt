package io.github.arcangel221001wq.trazo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Formas: «formas rápidas» (mantener el lápiz quieto al final de un trazo), las herramientas Rectángulo, Elipse, Línea y
 * Polígono, y Vértices. Mientras se edita, la forma es un trazo pendiente del motor: se ve, pero no está en la capa ni en
 * el historial hasta que se aplica (al empezar otra cosa, cambiar de herramienta o tocar ✓).
 * El estado vive en el hilo principal; al motor se le habla con rt.post.
 */
class ShapeTool(private val m: AppModel) {
    /** La forma en edición (px del documento), o null. */
    var geo by mutableStateOf<Geo?>(null)
        private set
    /** De dónde salió: "qs" (formas rápidas), "tool" (herramientas de formas) o "vtx" (Vértices). */
    var mode by mutableStateOf("")
        private set
    /** Hay algo que deshacer en la forma (si no hay pasos, deshacer la descarta). */
    var canUndo by mutableStateOf(false)
        private set
    /** El motor tiene un trazo pendiente que es nuestro (forma sostenida, en edición o en creación). */
    var ownsStroke = false
        private set

    private var brushId = "pluma"
    private var pressure = .7f
    private val pressures = ArrayList<Float>()
    private var seed = 1L
    private val past = ArrayList<Geo>()
    /** Lo que está pintado ahora (la forma en edición, sostenida o en creación). */
    private var live: Geo? = null
    /** El nodo elegido (el último que se tocó o se puso), o −1. */
    var sel by mutableIntStateOf(-1)
        private set
    private var lastTapI = -1
    private var lastTapT = 0L

    // mantener el lápiz después de reconocer
    private var holding = false
    private var hold0: Geo? = null
    private var holdPiv = P2(0.0, 0.0)
    private var holdRef: P2? = null
    private var holdSx = 0f
    private var holdSy = 0f
    private var holdMoved = false
    private var holdS = 1.0
    private var holdA = 0.0

    // ---------- coordenadas (con la vista del último cuadro) ----------

    private fun mtx(): Affine = m.eng?.screenM ?: Affine.I
    private fun toDoc(x: Float, y: Float): P2 { val i = mtx().inverse(); return P2(i.mapX(x, y).toDouble(), i.mapY(x, y).toDouble()) }
    private fun toScr(p: P2): FloatArray { val a = mtx(); val x = p.x.toFloat(); val y = p.y.toFloat(); return floatArrayOf(a.mapX(x, y), a.mapY(x, y)) }
    private fun scale(): Double { val a = mtx(); val s = hypot(a.a, a.b).toDouble(); return if (s > 0) s else 1.0 }

    // ---------- pintar en el motor ----------

    private class Job(val g: Geo, val brush: String, val settings: BrushSettings?, val p: Float, val seed: Long, val fill: Boolean,
                      val pointed: Boolean)

    private var seq = 0L
    @Volatile private var latest = 0L
    @Volatile private var drawn: Job? = null
    private var last: Job? = null

    private fun job(g: Geo): Job {
        val tool = mode == "tool"
        val fill = tool && m.shFill && !g.open
        val st = if (tool) BrushSettings(m.shWidth.coerceIn(1f, 200f), 1f, .96f, 1f, 0f, false, false, 1f, .05f) else null
        return Job(g, if (tool) "pluma" else brushId, st, if (tool) 1f else pressure, seed, fill, g.open && m.shPointed)
    }

    /** Vuelve a pintar la forma (si llegan muchos cambios en un cuadro, solo se pinta el último). */
    private fun render(g: Geo) {
        live = g
        val j = job(g)
        last = j
        val s = ++seq
        latest = s
        ownsStroke = true
        m.rt.post { e -> if (s == latest) draw(e, j) }
        overlay()
    }

    private fun draw(e: Engine, j: Job) {
        drawn = j
        if (!e.ready) return
        val pts = Shapes.outline(j.g)
        val ok = if (j.fill) e.shapeFill(pts) else e.shapeStroke(pts, j.p, j.brush, j.settings, seed = j.seed, pointed = j.pointed)
        // en una capa oculta o bloqueada no se puede (el motor ya lo dijo): no se deja en edición una forma que no se ve
        if (!ok) m.main.post { if (last === j) discard() }
    }

    /** Aplica la forma pendiente: entra a la capa y al historial. */
    fun commit() {
        if (!ownsStroke) { if (geo != null || mode != "") clear(); return }
        val j = last
        latest = ++seq
        m.rt.post { e -> if (j != null && drawn !== j) draw(e, j); e.strokeEnd() }
        if (j != null && !j.fill && Brushes.def(j.brush).kind == BrushKind.PAINT || j?.fill == true) m.addRecent(m.color)
        clear()
    }

    /** Descarta la forma (y el trazo del que salió). */
    fun discard() {
        if (ownsStroke) { latest = ++seq; m.rt.post { it.strokeCancel() } }
        clear()
    }

    private fun clear() {
        geo = null; mode = ""; live = null; last = null; holding = false; hold0 = null; ownsStroke = false
        past.clear(); canUndo = false; sel = -1; pressures.clear()
        overlay()
    }

    /** Cambió el color, el pincel o una opción de formas: se vuelve a pintar. */
    fun refresh() { val g = live ?: return; if (ownsStroke) render(g) }

    // ---------- formas rápidas ----------

    /** El lápiz se quedó quieto al final de un trazo: si parece una forma, el trazo se vuelve esa forma. */
    fun fromStroke(id: String, pts: List<PenPoint>) {
        if (pts.size < 4 || holding || ownsStroke) return
        val g = Shapes.recognize(pts.map { toDoc(it.x, it.y) }, scale()) ?: return
        brushId = id
        val ps = pts.map { it.p }.sorted()
        pressure = ps[ps.size / 2]
        seed = System.nanoTime()
        holding = true; hold0 = g; holdMoved = false; holdS = 1.0; holdA = 0.0
        holdPiv = if (g.open) g.p.first() else Shapes.center(g)
        val q = pts.last()
        holdSx = q.x; holdSy = q.y; holdRef = toDoc(q.x, q.y)
        render(g)
    }

    /** Con la forma ya hecha y el lápiz todavía abajo: moverlo gira y cambia el tamaño. */
    fun holdMove(x: Float, y: Float) {
        if (!holding) return
        val g0 = hold0 ?: return
        val r = holdRef ?: return
        if (!holdMoved) { if (hypot(x - holdSx, y - holdSy) < 10 * m.dp) return; holdMoved = true }
        val q = toDoc(x, y)
        val d0 = Shapes.d(r, holdPiv)
        if (d0 < 1e-6) return
        holdS = (Shapes.d(q, holdPiv) / d0).coerceIn(.05, 20.0)
        holdA = atan2(q.y - holdPiv.y, q.x - holdPiv.x) - atan2(r.y - holdPiv.y, r.x - holdPiv.x)
        render(Shapes.sim(g0, holdPiv, holdS, holdA))
    }

    /** Un dedo en la pantalla mientras se sostiene la forma: la versión perfecta (círculo, cuadrado, pasos de 15°…). */
    fun fingerTouch() {
        if (!holding) return
        val g0 = hold0 ?: return
        val cur = Shapes.sim(g0, holdPiv, holdS, holdA)
        val p = perfectOf(cur)
        // la nueva base es la forma perfecta sin el giro y la escala de ahora
        hold0 = Shapes.sim(p, holdPiv, 1 / holdS, -holdA)
        render(p)
        m.main.post { m.say("Forma perfecta") }
    }

    private fun perfectOf(g: Geo): Geo {
        val k = g.kind
        if (k == "line" || k == "arc") {
            val piv = g.p.first()
            return Shapes.sim(g, piv, 1.0, Shapes.snapAngle(Shapes.baseAngle(g)))
        }
        return Shapes.perfect(g)
    }

    /** Se levantó el lápiz con una forma sostenida: queda en edición. */
    fun strokeUp() {
        if (!holding) return
        holding = false
        val g = live ?: return
        mode = "qs"; geo = g; past.clear(); canUndo = true
        overlay()
    }

    /** Se canceló el trazo (palma, otro dedo): si era una forma sostenida, se olvida. */
    fun cancelStroke() {
        if (holding || (ownsStroke && geo == null && mode == "")) { latest = ++seq; clear() }
    }

    // ---------- edición ----------

    private fun push(g: Geo) { past.add(g); if (past.size > 80) past.removeAt(0); canUndo = true }
    private fun set(g: Geo) {
        if (sel >= Shapes.handles(g).size) sel = -1
        geo = g; render(g)
    }

    fun convert(k: String) { val g = geo ?: return; val n = Shapes.convert(g, k, m.shSides) ?: return; push(g); sel = -1; set(n) }
    fun perfect() { val g = geo ?: return; val n = perfectOf(g); if (n == g) return; push(g); set(n) }

    /**
     * Curva o punta: el vértice elegido o, si no hay uno elegido, todos (y al dibujar con Vértices, también los que se
     * pongan después).
     */
    fun setCurve(on: Boolean) {
        val g = geo ?: return
        val i = sel
        val one = g.vertexKind && i in g.p.indices
        if (!one && mode == "vtx") m.vtxCurve = on
        val n = if (one) g.withCurve(i, on) else g.withAllCurves(on)
        if (n == g) { overlay(); return }
        push(g); set(n)
    }

    /** Todos los vértices como el elegido. */
    fun curveAll() {
        val g = geo ?: return
        val i = sel
        if (i !in g.p.indices) return
        val n = g.withAllCurves(g.curveAt(i))
        if (n == g) return
        push(g); set(n)
    }

    /** Se puede quitar el vértice elegido (quedan al menos 2 puntos, o 3 en una figura cerrada). */
    val canRemove: Boolean get() {
        val g = geo ?: return false
        return g.vertexKind && sel in g.p.indices && g.p.size > (if (g.t == "poly") 3 else 2)
    }

    fun removeVertex() {
        val g = geo ?: return
        if (!canRemove) return
        val i = sel
        push(g)
        val p = g.p.toMutableList().apply { removeAt(i) }
        val cv = MutableList(g.p.size) { g.curveAt(it) }.apply { removeAt(i) }
        sel = -1
        set(g.copy(p = p, cv = cv, k = ""))
    }

    /** Extremos de una forma abierta: redondos o en punta (queda para las formas siguientes). */
    fun setPointed(on: Boolean) {
        if (m.shPointed == on) return
        m.shPointed = on
        geo?.let { render(it) }
    }
    fun toggleClosed() {
        val g = geo ?: return
        if (g.p.size < 3 || !g.vertexKind) return
        push(g); set(g.copy(t = if (g.t == "poly") "pl" else "poly", k = ""))
    }

    /** Deshacer mientras hay una forma en edición: el último cambio, o la forma entera. */
    fun undo(): Boolean {
        if (holding) return true
        if (geo == null) return false
        if (past.isNotEmpty()) { set(past.removeAt(past.size - 1)); return true }
        discard()
        return true
    }

    /** Si el lápiz toca la forma en edición: mover un nodo, agregar uno o mover toda la forma. */
    fun editHandler(x: Float, y: Float): PenHandler? {
        val g = geo ?: return null
        val dp = m.dp
        var best = -1; var bd = 24 * dp
        for ((i, h) in Shapes.handles(g).withIndex()) {
            val s = toScr(h); val d = hypot(s[0] - x, s[1] - y)
            if (d < bd) { bd = d; best = i }
        }
        // en una forma pequeña las asas la cubren entera: si se toca más cerca del centro que de ellas, se mueve
        if (best >= 0 && (mode == "vtx" || !nearCenter(g, x, y, bd))) return NodeDrag(best)
        if (best >= 0) return MoveAll()
        if (g.vertexKind) {
            val n = g.p.size
            for (j in 0 until (if (g.t == "poly") n else n - 1)) {
                val a = toScr(g.p[j]); val b = toScr(g.p[(j + 1) % n])
                if (hypot(b[0] - a[0], b[1] - a[1]) < 44 * dp) continue
                if (hypot((a[0] + b[0]) / 2 - x, (a[1] + b[1]) / 2 - y) < 18 * dp) return Insert(j)
            }
        }
        if (mode == "vtx") return null
        val pts = Shapes.outline(g)
        var near = false
        for (i in 1 until pts.size) {
            val a = toScr(pts[i - 1]); val b = toScr(pts[i])
            if (Shapes.ps(P2(x.toDouble(), y.toDouble()), P2(a[0].toDouble(), a[1].toDouble()), P2(b[0].toDouble(), b[1].toDouble())) < 22 * dp) { near = true; break }
        }
        if (near || (!g.open && inside(pts, toDoc(x, y)))) return MoveAll()
        return null
    }

    /** Si [g] mide menos de 72 dp en la pantalla y su centro queda a menos de [d] px de ahí. */
    private fun nearCenter(g: Geo, x: Float, y: Float, d: Float): Boolean {
        val pts = Shapes.outline(g).map(::toScr)
        val l = pts.minOf { it[0] }; val r = pts.maxOf { it[0] }; val t = pts.minOf { it[1] }; val b = pts.maxOf { it[1] }
        return maxOf(r - l, b - t) < 72 * m.dp && hypot((l + r) / 2 - x, (t + b) / 2 - y) < d
    }

    private fun inside(poly: List<P2>, q: P2): Boolean {
        var c = false; val n = poly.size
        for (i in 0 until n) {
            val a = poly[i]; val b = poly[(i + 1) % n]
            if ((a.y > q.y) != (b.y > q.y) && q.x < a.x + (q.y - a.y) / (b.y - a.y) * (b.x - a.x)) c = !c
        }
        return c
    }

    /** Arrastrar un nodo. */
    private inner class NodeDrag(private var i: Int, private val inserted: Geo? = null) : PenHandler {
        private val g0 = geo!!
        private var off = P2(0.0, 0.0)
        private var moved = false
        private var x0 = 0f; private var y0 = 0f

        override fun down(x: Float, y: Float, p: Float, t: Long) {
            x0 = x; y0 = y
            val q = toDoc(x, y); val h = Shapes.handles(g0)[i]
            off = if (inserted != null) P2(0.0, 0.0) else P2(h.x - q.x, h.y - q.y)
            sel = i; overlay()
        }

        override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
            val q = pts.last()
            if (!moved && inserted == null && hypot(q.x - x0, q.y - y0) < 3 * m.dp) return
            if (!moved) { moved = true; if (inserted == null) push(g0) }
            val d = toDoc(q.x, q.y)
            set(Shapes.moveHandle(g0, i, P2(d.x + off.x, d.y + off.y)))
        }

        override fun up(x: Float, y: Float, t: Long) {
            val g = geo
            sel = i
            if (!moved && inserted == null && g != null) {
                // doble toque en un vértice: curva ↔ punta
                if (g.vertexKind && i == lastTapI && t - lastTapT in 0..400) {
                    lastTapI = -1
                    if (mode == "vtx" || g.bends(i)) { push(g); set(g.withCurve(i, !g.curveAt(i))) }
                    return
                }
                lastTapI = i; lastTapT = t
                // en Vértices, tocar el primer punto cierra la figura
                if (mode == "vtx" && i == 0 && g.t == "pl" && g.p.size >= 3) {
                    push(g); set(g.copy(t = "poly", k = ""))
                    return
                }
            } else lastTapI = -1
            overlay()
        }

        override fun cancel() {
            sel = -1
            if (moved || inserted != null) { if (past.isNotEmpty()) set(past.removeAt(past.size - 1)) } else overlay()
        }
    }

    /** Tocar el «+» de un lado: un vértice nuevo ahí, que se puede arrastrar. */
    private inner class Insert(private val j: Int) : PenHandler {
        private var drag: NodeDrag? = null
        override fun down(x: Float, y: Float, p: Float, t: Long) {
            val g = geo ?: return
            push(g)
            val n = g.p.size; val j1 = (j + 1) % n
            val a = g.p[j]; val b = g.p[j1]
            val pts = g.p.toMutableList().apply { add(j + 1, P2((a.x + b.x) / 2, (a.y + b.y) / 2)) }
            // curva entre dos curvas, punta entre dos puntas; si no, lo que se usa para los vértices nuevos
            val na = if (g.bends(j)) g.curveAt(j) else null
            val nb = if (g.bends(j1)) g.curveAt(j1) else null
            val nv = when { na != null && nb != null && na == nb -> na; na != null && nb == null -> na; nb != null && na == null -> nb; else -> m.vtxCurve }
            val cv = MutableList(n) { g.curveAt(it) }.apply { add(j + 1, nv) }
            val t2 = if (g.t == "line") "pl" else g.t
            set(g.copy(t = t2, p = pts, k = "", cv = cv))
            drag = NodeDrag(j + 1, g).also { it.down(x, y, p, t) }
        }
        override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) { drag?.move(pts, pred) }
        override fun up(x: Float, y: Float, t: Long) { drag?.up(x, y, t) }
        override fun cancel() { drag?.cancel() }
    }

    /** Mover toda la forma. */
    private inner class MoveAll : PenHandler {
        private val g0 = geo!!
        private var a = P2(0.0, 0.0)
        private var moved = false
        override fun down(x: Float, y: Float, p: Float, t: Long) { a = toDoc(x, y) }
        override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
            val q = pts.last(); val d = toDoc(q.x, q.y)
            if (!moved) { if (hypot(d.x - a.x, d.y - a.y) * scale() < 3 * m.dp) return; moved = true; push(g0) }
            set(Shapes.translate(g0, d.x - a.x, d.y - a.y))
        }
        override fun up(x: Float, y: Float, t: Long) {}
        override fun cancel() { if (moved && past.isNotEmpty()) set(past.removeAt(past.size - 1)) }
    }

    // ---------- herramientas ----------

    /** Lo que hace el lápiz con Vértices o con una herramienta de formas. */
    fun handler(tool: String): PenHandler = if (tool == "vertices") VtxHandler() else CreateHandler(tool)

    /** Vértices: cada toque pone un punto; los puntos se unen con rectas (o curva). Tocar el primero cierra. */
    private inner class VtxHandler : PenHandler {
        private var idx = -1
        private var g0: Geo? = null

        override fun down(x: Float, y: Float, p: Float, t: Long) {
            val cur = geo
            if (mode != "vtx" || cur == null || cur.t == "poly") {
                commit()
                mode = "vtx"
                brushId = m.lastBrush
                seed = System.nanoTime()
            }
            val g = geo
            if (g != null) push(g)
            pressures.add(p)
            pressure = pressures.sorted()[pressures.size / 2].coerceAtLeast(.3f)
            val q = toDoc(x, y)
            val cv = (g?.let { o -> List(o.p.size) { o.curveAt(it) } } ?: emptyList()) + m.vtxCurve
            val n = Geo("pl", (g?.p ?: emptyList()) + q, cv = cv)
            g0 = n; idx = n.p.size - 1
            sel = idx
            set(n)
        }

        override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
            val g = g0 ?: return
            val q = pts.last()
            set(Shapes.moveHandle(g, idx, toDoc(q.x, q.y)))
        }

        // al dibujar no queda ningún vértice elegido: «Curva» o «Punta» cambian todos (tocar uno lo elige)
        override fun up(x: Float, y: Float, t: Long) { sel = -1; lastTapI = -1; overlay() }
        override fun cancel() { sel = -1; if (past.isNotEmpty()) set(past.removeAt(past.size - 1)) else discard() }
    }

    /** Rectángulo, elipse, línea y polígono: arrastrar de un punto a otro. */
    private inner class CreateHandler(private val t: String) : PenHandler {
        private var x0 = 0f
        private var y0 = 0f
        private var started = false

        override fun down(x: Float, y: Float, p: Float, t: Long) {
            commit()
            mode = "tool"
            seed = System.nanoTime()
            x0 = x; y0 = y
        }

        override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
            val q = pts.last()
            if (!started && hypot(q.x - x0, q.y - y0) < 4 * m.dp) return
            started = true
            render(make(t, x0, y0, q.x, q.y))
        }

        override fun up(x: Float, y: Float, t: Long) {
            val g = live
            if (!started || g == null) { mode = ""; return }
            geo = g; past.clear(); canUndo = true
            overlay()
        }

        override fun cancel() { discard() }
    }

    private fun make(t: String, x0: Float, y0: Float, x1: Float, y1: Float): Geo = when (t) {
        "frect" -> Geo("poly", listOf(toDoc(x0, y0), toDoc(x1, y0), toDoc(x1, y1), toDoc(x0, y1)), k = "rect")
        "fell" -> {
            val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
            val c = toDoc(cx, cy); val ax = toDoc(cx + 1, cy); val s = scale()
            Geo("ell", c = c, rx = max(.5, abs(x1 - x0) / 2 / s), ry = max(.5, abs(y1 - y0) / 2 / s), rot = atan2(ax.y - c.y, ax.x - c.x), k = "ell")
        }
        "flinea" -> Geo("line", listOf(toDoc(x0, y0), toDoc(x1, y1)), k = "line")
        else -> {
            val c = toDoc(x0, y0); val v = toDoc(x1, y1); val n = m.shSides.coerceIn(3, 24)
            val r = Shapes.d(c, v); val a0 = atan2(v.y - c.y, v.x - c.x)
            Geo("poly", List(n) { i -> P2(c.x + r * cos(a0 + 2 * PI * i / n), c.y + r * sin(a0 + 2 * PI * i / n)) }, k = "reg")
        }
    }

    // ---------- nodos en pantalla ----------

    private class Ov(val g: Geo, val sel: Int, val vtx: Boolean)
    @Volatile private var ov: Ov? = null

    private fun overlay() {
        val g = geo
        ov = if (g == null || holding) null else Ov(g, sel, mode == "vtx")
        m.rt.post { it.redraw() }
    }

    /** Dibuja guías, nodos y «+» (hilo de dibujo, cada cuadro). */
    fun drawOverlay(e: Engine, o: Overlay) {
        val s = ov ?: return
        val g = s.g
        val dp = m.dp
        fun sx(p: P2) = o.sx(p.x.toFloat(), p.y.toFloat())
        fun sy(p: P2) = o.sy(p.x.toFloat(), p.y.toFloat())
        fun guide(a: P2, b: P2) {
            o.line(sx(a), sy(a), sx(b), sy(b), 2.8f * dp, 0f, 0f, 0f, .3f)
            o.line(sx(a), sy(a), sx(b), sy(b), 1.2f * dp, 1f, 1f, 1f, .9f, 5f * dp)
        }
        when {
            g.t == "ell" -> { val h = Shapes.handles(g); guide(h[0], h[2]); guide(h[1], h[3]) }
            g.t == "arc" -> { guide(g.p[0], g.p[1]); guide(g.p[1], g.p[2]) }
            g.curved -> {
                for (i in 0 until g.p.size - 1) guide(g.p[i], g.p[i + 1])
                if (g.t == "poly") guide(g.p.last(), g.p[0])
            }
        }
        val blue = floatArrayOf(.23f, .52f, 1f)
        if (g.vertexKind) {
            val n = g.p.size
            for (j in 0 until (if (g.t == "poly") n else n - 1)) {
                val a = g.p[j]; val b = g.p[(j + 1) % n]
                val ax = sx(a); val ay = sy(a); val bx = sx(b); val by = sy(b)
                if (hypot(bx - ax, by - ay) < 44 * dp) continue
                val mx = (ax + bx) / 2; val my = (ay + by) / 2
                o.dot(mx, my, 7.5f * dp, 0f, 0f, 0f, .22f)
                o.dot(mx, my, 6.5f * dp, 1f, 1f, 1f, .96f)
                o.line(mx - 3.2f * dp, my, mx + 3.2f * dp, my, 1.7f * dp, blue[0], blue[1], blue[2], 1f)
                o.line(mx, my - 3.2f * dp, mx, my + 3.2f * dp, 1.7f * dp, blue[0], blue[1], blue[2], 1f)
            }
        }
        val rh = (PI / 4).toFloat()
        for ((i, h) in Shapes.handles(g).withIndex()) {
            val x = sx(h); val y = sy(h)
            // un vértice en punta se ve como rombo; uno en curva (y los nodos de elipses y arcos), como círculo
            val sharp = g.vertexKind && !g.curveAt(i) && (g.bends(i) || (s.vtx && g.t == "pl"))
            if (sharp) {
                o.square(x, y, 8.6f * dp, rh, 0f, 0f, 0f, .25f)
                o.square(x, y, 7.2f * dp, rh, 1f, 1f, 1f, 1f)
                if (i == s.sel) o.square(x, y, 5.2f * dp, rh, blue[0], blue[1], blue[2], 1f)
                else {
                    o.square(x, y, 6.2f * dp, rh, blue[0], blue[1], blue[2], 1f)
                    o.square(x, y, 4.2f * dp, rh, 1f, 1f, 1f, 1f)
                }
                continue
            }
            o.dot(x, y, 10.5f * dp, 0f, 0f, 0f, .25f)
            o.dot(x, y, 8.5f * dp, 1f, 1f, 1f, 1f)
            if (i == s.sel) o.dot(x, y, 6f * dp, blue[0], blue[1], blue[2], 1f)
            else o.ring(x, y, 7.3f * dp, 2.4f * dp, blue[0], blue[1], blue[2], 1f)
        }
    }
}
