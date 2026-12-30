package io.github.arcangel221001wq.trazo

import android.os.SystemClock
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Lo que hace el lápiz (o el dedo que dibuja) con una herramienta, desde que se apoya hasta que se levanta. En px del lienzo. */
interface PenHandler {
    fun down(x: Float, y: Float, p: Float, t: Long)
    /** Las muestras nuevas (al menos una) y, si el sistema las da, las que vendrían después. */
    fun move(pts: List<PenPoint>, pred: List<PenPoint>?)
    fun up(x: Float, y: Float, t: Long)
    /** No era un trazo (la palma, un segundo dedo…): como si no hubiera pasado. */
    fun cancel()
}

/** Qué hace el lápiz ahora, o null si nada. [eraser]: es la goma del otro lado; [button]: con su botón apretado. */
fun AppModel.penHandler(eraser: Boolean, button: Boolean, x: Float, y: Float): PenHandler? {
    // tocar el lienzo detiene la animación: para dibujar hace falta un cuadro quieto
    if (film.playing != null) { film.pause(); return null }
    val key = if (button) PenActions.of(penButton) else null
    if (key != null) {
        if (penOnce(key, x, y)) return null
        if (key.id == "pick") return PickHandler(this, temporary = true)
        if (key.id == "pan") return PanHandler(this)
    }
    if (studio.adjustingDrop()) return null
    val erase = eraser || key?.id == "tmp"
    // al licuar, borrar es devolver lo que se toca a como estaba
    if (tool == "liquify") return LiquifyHandler(this, if (erase) studio.liq.copy(mode = LiquifyMode.RESTORE) else studio.liq)
    if (erase) return BrushHandler(this, eraseId, BrushKind.ERASE)
    if (key?.id == "smudge") return BrushHandler(this, smudgeId, BrushKind.SMUDGE)
    shapes.editHandler(x, y)?.let { return it }
    return when (val t = tool) {
        in Tools.brushes -> BrushHandler(this, brushId(t), Tools.kindOf(t))
        "pick" -> PickHandler(this, temporary = false)
        "select" -> SelectHandler(this)
        "transform" -> TransformHandler(this)
        "adjust" -> AdjustHandler(this)
        "cubeta" -> FillHandler(this)
        "mano" -> PanHandler(this)
        "rotvista" -> RotateHandler(this)
        "zoom" -> ZoomHandler(this)
        else -> if (t == "vertices" || t in Tools.shapes) shapes.handler(t) else null
    }
}

/** Lo que el botón del lápiz hace de una vez, con la punta en ([x], [y]) del lienzo. false si [a] es de las que duran mientras se aprieta. */
private fun AppModel.penOnce(a: PenAction, x: Float, y: Float): Boolean {
    when (a.id) {
        "undo" -> undo()
        "redo" -> redo()
        "color" -> if (wheelAt != null) wheelAt = null else openWheel(x, y)
        "erase" -> { selectTool(if (tool == "erase") "paint" else "erase"); say(if (tool == "erase") "Borrador" else "Pincel") }
        "swap" -> { swapColors(); say("Colores intercambiados") }
        "brushes" -> panel("brushes")
        "side" -> panel("layers")
        "fit" -> engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() }
        else -> return false
    }
    return true
}

/** Abre (o cierra) un panel; si la interfaz estaba oculta, la muestra. */
private fun AppModel.panel(p: String) { if (studio.hideUi) { studio.hideUi = false; studio.pop = p } else studio.toggle(p) }

/**
 * Se apretó y se soltó el botón del lápiz sin tocar la pantalla, con la punta sobre ([x], [y]) del lienzo: las acciones de una vez se hacen
 * ahí mismo. true si se hizo algo.
 */
fun AppModel.penAir(x: Float, y: Float): Boolean {
    val a = PenActions.of(penButton)
    if (screen != Screen.CANVAS || doc == null || dialog != null || busy != null || penDown || (wheelAt != null && a.id != "color")) return false
    return penOnce(a, x, y)
}

// ---------- pintar ----------

/** Pinceles, borrador y dedo. Con «formas rápidas», mantener el lápiz quieto al final convierte el trazo en una forma. */
class BrushHandler(private val m: AppModel, private val id: String, private val kind: BrushKind = Brushes.def(id).kind) : PenHandler {
    private val pts = ArrayList<PenPoint>()
    private var holdX = 0f
    private var holdY = 0f
    private val hold = Runnable { m.shapes.fromStroke(id, pts.toList()) }

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        m.shapes.commit()
        pts.clear(); pts.add(PenPoint(x, y, p, t))
        m.rt.post { it.strokeBegin(x, y, p, t, id, kind) }
        still(x, y)
    }

    /** El lápiz está en (x, y): si no se mueve de ahí por un rato, el trazo se vuelve una forma. */
    private fun still(x: Float, y: Float) {
        holdX = x; holdY = y
        m.main.removeCallbacks(hold)
        if (m.quickShapes && kind != BrushKind.SMUDGE) m.main.postDelayed(hold, 520)
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val last = pts.last()
        // la forma ya está hecha y el lápiz sigue abajo: girar y escalar
        if (m.shapes.ownsStroke) { m.shapes.holdMove(last.x, last.y); return }
        this.pts.addAll(pts)
        if (hypot(last.x - holdX, last.y - holdY) > 4 * m.dp) still(last.x, last.y)
        m.rt.post { e ->
            for (q in pts) e.strokeMove(q.x, q.y, q.p, q.t)
            e.strokePredict(pred)
        }
    }

    override fun up(x: Float, y: Float, t: Long) {
        m.main.removeCallbacks(hold)
        if (m.shapes.ownsStroke) { m.shapes.strokeUp(); return }
        m.rt.post { it.strokeEnd() }
        if (kind == BrushKind.PAINT) m.addRecent(m.color)
    }

    override fun cancel() { m.main.removeCallbacks(hold); m.shapes.cancelStroke(); m.rt.post { it.strokeCancel() } }
}

/** Bote de pintura: rellena al tocar. */
class FillHandler(private val m: AppModel) : PenHandler {
    override fun down(x: Float, y: Float, p: Float, t: Long) {}
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {}
    override fun up(x: Float, y: Float, t: Long) {
        val c = m.color; val tol = m.fillTol; val all = m.fillAll; val cont = m.fillCont
        m.act { e -> Fill.at(e, e.view.toDocX(x, y), e.view.toDocY(x, y), c, tol, all, cont) }
        m.addRecent(c)
    }
    override fun cancel() {}
}

/** Cuentagotas: toma el color del lienzo mientras se arrastra. [temporary]: se usó un momento, sin cambiar de herramienta. */
class PickHandler(private val m: AppModel, private val temporary: Boolean) : PenHandler {
    private var old = 0
    private var got: Int? = null
    private val pick = Latest<PenPoint>(m) { e, q -> take(e, q.x, q.y) {} }

    /** En el hilo de dibujo: mira el color de ese punto y sigue con [then] en el principal. */
    private fun take(e: Engine, x: Float, y: Float, then: () -> Unit) {
        val c = e.pickAt(x, y)
        m.main.post { if (c != null) { got = c; m.setColor(c) }; then() }
    }
    private fun at(x: Float, y: Float) { m.studio.loupe = x to y; pick.set(PenPoint(x, y, 1f, 0L)) }

    override fun down(x: Float, y: Float, p: Float, t: Long) { old = m.color; m.studio.loupeOld = old; at(x, y) }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) { val q = pts.last(); at(q.x, q.y) }
    override fun up(x: Float, y: Float, t: Long) {
        m.rt.post(lost = { m.main.post(::end) }) { e -> take(e, x, y, ::end) }
    }
    private fun end() { got?.let { m.addRecent(it) }; m.studio.loupe = null; if (!temporary) m.endPick() }
    override fun cancel() { m.studio.loupe = null; if (got != null) m.setColor(old) }
}

/** Licuar con el pincel [brush]. Menos al empujar, el efecto sigue mientras el lápiz está apoyado, aunque no se mueva. */
class LiquifyHandler(private val m: AppModel, private val brush: LiquifyBrush) : PenHandler {
    private val hold = Latest<Long>(m) { e, t -> e.liquifyHold(t) }
    private val tick = object : Runnable {
        override fun run() { hold.set(SystemClock.uptimeMillis()); m.main.postDelayed(this, 16) }
    }

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        m.rt.post { it.liquifyDown(x, y, p, t, brush) }
        if (brush.mode != LiquifyMode.PUSH) m.main.postDelayed(tick, 16)
    }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) { m.rt.post { e -> for (q in pts) e.liquifyMove(q.x, q.y, q.p, q.t) } }
    override fun up(x: Float, y: Float, t: Long) { m.main.removeCallbacks(tick); m.rt.post { it.liquifyUp() } }
    override fun cancel() { m.main.removeCallbacks(tick); m.rt.post { it.liquifyCancel() } }
}

// ---------- mover la vista ----------

/** Mano: mueve la vista. */
class PanHandler(private val m: AppModel) : PenHandler {
    private var lx = 0f
    private var ly = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) { lx = x; ly = y }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last(); val dx = q.x - lx; val dy = q.y - ly
        lx = q.x; ly = q.y
        m.rt.post { it.view.pan(dx, dy); it.viewChanged() }
    }
    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() {}
}

/** Girar la vista: arrastrar alrededor del centro (se ajusta cada 15°). Sus datos los usa solo el hilo de dibujo. */
class RotateHandler(private val m: AppModel) : PenHandler {
    private var a0 = 0f
    private var r0 = 0f
    private var cx = 0f
    private var cy = 0f
    private var docX = 0f
    private var docY = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) {
        m.rt.post { e ->
            cx = e.view.sw / 2f; cy = e.view.sh / 2f
            docX = e.view.toDocX(cx, cy); docY = e.view.toDocY(cx, cy)
            a0 = atan2(y - cy, x - cx); r0 = e.view.r
        }
    }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last()
        m.rt.post { e ->
            e.view.r = snap(r0 + atan2(q.y - cy, q.x - cx) - a0, .05f)
            e.view.anchor(docX, docY, cx, cy); e.viewChanged()
        }
    }
    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() {}
}

/** Un ángulo (radianes), ajustado al múltiplo de 15° que tenga a menos de [near]. */
private fun snap(a: Float, near: Float): Float {
    val step = (PI / 12).toFloat()
    val s = (a / step).roundToInt() * step
    return if (abs(a - s) < near) s else a
}

/** Zoom: tocar acerca; arrastrar a la derecha o a la izquierda acerca o aleja. */
class ZoomHandler(private val m: AppModel) : PenHandler {
    private var x0 = 0f
    private var y0 = 0f
    private var moved = false
    // estos, solo en el hilo de dibujo
    private var s0 = 1f
    private var docX = 0f
    private var docY = 0f
    override fun down(x: Float, y: Float, p: Float, t: Long) {
        x0 = x; y0 = y; moved = false
        m.rt.post { e -> s0 = e.view.s; docX = e.view.toDocX(x, y); docY = e.view.toDocY(x, y) }
    }
    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val dx = pts.last().x - x0
        if (abs(dx) > 6 * m.dp) moved = true
        if (!moved) return
        m.rt.post { e -> e.view.s = (s0 * exp(dx / (150f * m.dp))).coerceIn(.02f, 40f); e.view.anchor(docX, docY, x0, y0); e.viewChanged() }
    }
    override fun up(x: Float, y: Float, t: Long) { if (!moved) m.rt.post { e -> e.view.zoomAt(x, y, 1.5f); e.viewChanged() } }
    override fun cancel() {}
}

// ---------- seleccionar, transformar y ajustar ----------

/**
 * Seleccionar: automática (tocar y deslizar a los lados cambia el umbral), a mano alzada (arrastrar dibuja el lazo; tocar agrega
 * vértices y tocar el primero cierra), rectángulo y elipse.
 */
class SelectHandler(private val m: AppModel) : PenHandler {
    private val s = m.studio
    private val kind = s.selKind
    private var x0 = 0f
    private var y0 = 0f
    private var moved = false
    private val threshold0 = s.selThreshold
    /** Los vértices que ya estaban antes de este toque. */
    private val before = s.selPts.size

    /** A cuántos px de la pantalla está el punto [p] de (x, y). */
    private fun far(p: P2, x: Float, y: Float): Float { val (px, py) = s.toScreen(p); return hypot(px - x, py - y) }

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        x0 = x; y0 = y
        when (kind) {
            "auto" -> s.selectAutoAt(x, y, threshold0, false)
            "free" -> s.selPts.add(s.toDoc(x, y))
            else -> s.selRect = floatArrayOf(x, y, x, y)
        }
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last()
        if (!moved && hypot(q.x - x0, q.y - y0) > 6 * m.dp) moved = true
        when (kind) {
            "auto" -> if (moved) {
                s.selThreshold = (threshold0 + (q.x - x0) / (3f * m.dp)).coerceIn(0f, 100f)
                s.selectAutoAt(x0, y0, s.selThreshold, false)
            }
            "free" -> for (pt in pts) {
                val last = s.selPts.lastOrNull() ?: return
                if (far(last, pt.x, pt.y) > 2.5f * m.dp) s.selPts.add(s.toDoc(pt.x, pt.y))
            }
            else -> s.selRect = floatArrayOf(x0, y0, q.x, q.y)
        }
    }

    override fun up(x: Float, y: Float, t: Long) {
        when (kind) {
            "auto" -> s.selectAutoAt(x0, y0, s.selThreshold, true)
            "free" -> {
                val first = s.selPts.firstOrNull() ?: return
                val closing = s.selPts.size > 3 && far(first, x, y) < 22 * m.dp
                if (moved) { if (before == 0 || closing) s.closePolygon() }
                // toque: un vértice; tocar el primero cierra
                else if (closing) { s.selPts.removeAt(s.selPts.size - 1); s.closePolygon() }
            }
            else -> { if (moved) s.selectBox(x0, y0, x, y, kind == "ellipse"); s.selRect = null }
        }
    }

    override fun cancel() {
        when (kind) {
            "auto" -> { s.selThreshold = threshold0; m.engine { it.selectCancel() } }
            "free" -> while (s.selPts.size > before) s.selPts.removeAt(s.selPts.size - 1)
            else -> s.selRect = null
        }
    }
}

/**
 * Transformar: arrastrar dentro mueve; las esquinas escalan (en «uniforme» sin deformar, en «distorsionar» cada esquina va por su
 * lado); los bordes estiran; el asa que sale del cuadro gira.
 */
class TransformHandler(private val m: AppModel) : PenHandler {
    private enum class Drag { MOVE, CORNER, EDGE, TURN }
    private val s = m.studio
    private var drag = Drag.MOVE
    private var k = 0
    /** El cuadro al empezar (null: todavía no había nada que mover). */
    private var from: FloatArray? = null
    private var a = P2(0.0, 0.0)

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        val q = s.xfQuad ?: return
        from = q.copyOf()
        a = s.toDoc(x, y)
        val side = s.turnSide(q)
        val h = TransformGeom.handles(q, m.eng?.screenM ?: Affine.I, m.dp, side)
        // el asa más cercana (0 a 3 las esquinas, 4 a 7 los bordes, 8 la de girar); si el centro queda más cerca que ella, se mueve
        fun far(i: Int) = hypot(x - h[i * 2], y - h[i * 2 + 1])
        val i = (0..8).minBy(::far)
        if (far(i) >= 24 * m.dp || far(i) >= hypot(x - (h[0] + h[4]) / 2, y - (h[1] + h[5]) / 2)) return
        when {
            i == 8 -> { drag = Drag.TURN; s.turning = side }
            i >= 4 -> { drag = Drag.EDGE; k = i - 4 }
            else -> { drag = Drag.CORNER; k = i }
        }
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q0 = from ?: return
        if (s.xfQuad == null) return
        val e = pts.last()
        val b = s.toDoc(e.x, e.y)
        val dx = (b.x - a.x).toFloat(); val dy = (b.y - a.y).toFloat()
        var q = q0.copyOf()
        fun shift(vararg corners: Int) { for (i in corners) { q[i * 2] += dx; q[i * 2 + 1] += dy } }
        // la esquina o el borde se corre lo mismo que el lápiz: tomar el asa un poco al lado no la hace saltar
        val j = (k + 1) % 4
        when (drag) {
            Drag.MOVE -> shift(0, 1, 2, 3)
            Drag.CORNER -> if (s.xfMode == "distort") shift(k)
                else TransformGeom.scaleCorner(q0, q, k, q0[k * 2] + dx, q0[k * 2 + 1] + dy, uniform = s.xfMode == "uniform")
            Drag.EDGE -> if (s.xfMode == "distort") shift(k, j)
                else TransformGeom.stretchEdge(q0, q, k, (q0[k * 2] + q0[j * 2]) / 2 + dx, (q0[k * 2 + 1] + q0[j * 2 + 1]) / 2 + dy)
            Drag.TURN -> {
                val cx = (q0[0] + q0[2] + q0[4] + q0[6]) / 4; val cy = (q0[1] + q0[3] + q0[5] + q0[7]) / 4
                q = TransformGeom.rotated(q0, snap((atan2(b.y - cy, b.x - cx) - atan2(a.y - cy, a.x - cx)).toFloat(), .035f))
            }
        }
        s.setQuad(q)
    }

    override fun up(x: Float, y: Float, t: Long) { s.turning = -1 }
    override fun cancel() { s.turning = -1; val q = from ?: return; if (s.xfQuad != null) s.setQuad(q) }
}

/** Geometría de las asas de transformar. */
object TransformGeom {
    /** El cuadro [q] girado [a] radianes alrededor de su centro. */
    fun rotated(q: FloatArray, a: Float): FloatArray {
        val cx = (q[0] + q[2] + q[4] + q[6]) / 4; val cy = (q[1] + q[3] + q[5] + q[7]) / 4
        val cs = cos(a); val sn = sin(a)
        val out = FloatArray(8)
        for (i in 0 until 4) {
            val x = q[i * 2] - cx; val y = q[i * 2 + 1] - cy
            out[i * 2] = cx + x * cs - y * sn; out[i * 2 + 1] = cy + x * sn + y * cs
        }
        return out
    }

    /**
     * Asas en pantalla: 4 esquinas, 4 medios de borde y el asa de giro, que sale por el borde [side] (18 números). Las de algo
     * pequeño no se enciman: se separan de él hasta que el marco mide 80 dp, y en medio queda lugar para moverlo.
     */
    fun handles(q: FloatArray, a: Affine, dp: Float, side: Int = 0): FloatArray {
        val out = FloatArray(18)
        for (i in 0 until 4) { out[i * 2] = a.mapX(q[i * 2], q[i * 2 + 1]); out[i * 2 + 1] = a.mapY(q[i * 2], q[i * 2 + 1]) }
        // los lados del cuadro: u, de la esquina 0 a la 1; v, de la 0 a la 3 (el que no mide nada, a escuadra con el otro)
        var ux = (out[2] - out[0] + out[4] - out[6]) / 2; var uy = (out[3] - out[1] + out[5] - out[7]) / 2
        var vx = (out[6] - out[0] + out[4] - out[2]) / 2; var vy = (out[7] - out[1] + out[5] - out[3]) / 2
        val lu = hypot(ux, uy); val lv = hypot(vx, vy)
        if (lu < .01f && lv < .01f) { ux = 1f; uy = 0f; vx = 0f; vy = 1f }
        else if (lu < .01f) { ux = vy / lv; uy = -vx / lv; vx /= lv; vy /= lv }
        else if (lv < .01f) { ux /= lu; uy /= lu; vx = -uy; vy = ux }
        else { ux /= lu; uy /= lu; vx /= lv; vy /= lv }
        val pu = ((80 * dp - lu) / 2).coerceAtLeast(0f); val pv = ((80 * dp - lv) / 2).coerceAtLeast(0f)
        for (i in 0 until 4) {
            val su = if (i == 1 || i == 2) pu else -pu; val sv = if (i >= 2) pv else -pv
            out[i * 2] += ux * su + vx * sv; out[i * 2 + 1] += uy * su + vy * sv
        }
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            out[8 + i * 2] = (out[i * 2] + out[j * 2]) / 2; out[9 + i * 2] = (out[i * 2 + 1] + out[j * 2 + 1]) / 2
        }
        // el giro: a un paso del borde, hacia afuera
        val mx = out[8 + side * 2]; val my = out[9 + side * 2]
        val cx = (out[0] + out[2] + out[4] + out[6]) / 4; val cy = (out[1] + out[3] + out[5] + out[7]) / 4
        val l = hypot(mx - cx, my - cy).coerceAtLeast(1f)
        out[16] = mx + (mx - cx) / l * 34 * dp; out[17] = my + (my - cy) / l * 34 * dp
        return out
    }

    /** Escalar desde la esquina [k] con la opuesta fija (ejes del propio cuadro; [uniform]: sin deformar). */
    fun scaleCorner(q0: FloatArray, q: FloatArray, k: Int, px: Float, py: Float, uniform: Boolean) {
        val o = (k + 2) % 4
        val ox = q0[o * 2]; val oy = q0[o * 2 + 1]
        // ejes locales: u = de la esquina 0 a la 1, v = de la 0 a la 3
        var ux = q0[2] - q0[0]; var uy = q0[3] - q0[1]; var vx = q0[6] - q0[0]; var vy = q0[7] - q0[1]
        val lu = hypot(ux, uy).coerceAtLeast(1e-3f); val lv = hypot(vx, vy).coerceAtLeast(1e-3f)
        ux /= lu; uy /= lu; vx /= lv; vy /= lv
        val kx = q0[k * 2] - ox; val ky = q0[k * 2 + 1] - oy
        val ku = kx * ux + ky * uy; val kv = kx * vx + ky * vy
        val dx = px - ox; val dy = py - oy
        var su = (dx * ux + dy * uy) / (if (abs(ku) < 1e-3f) 1e-3f else ku)
        var sv = (dx * vx + dy * vy) / (if (abs(kv) < 1e-3f) 1e-3f else kv)
        // sin deformar: lo que avanza sobre la diagonal (en algo delgado, el lado corto no lo hace crecer de golpe)
        if (uniform) { val s = (dx * kx + dy * ky) / (kx * kx + ky * ky).coerceAtLeast(1e-6f); su = s; sv = s }
        su = su.coerceAtLeast(.01f); sv = sv.coerceAtLeast(.01f)
        for (i in 0 until 4) {
            val cx = q0[i * 2] - ox; val cy = q0[i * 2 + 1] - oy
            val cu = cx * ux + cy * uy; val cv = cx * vx + cy * vy
            q[i * 2] = ox + ux * cu * su + vx * cv * sv
            q[i * 2 + 1] = oy + uy * cu * su + vy * cv * sv
        }
    }

    /** Estirar desde el medio del borde [k] (entre las esquinas k y k+1), con el borde opuesto fijo. */
    fun stretchEdge(q0: FloatArray, q: FloatArray, k: Int, px: Float, py: Float) {
        val a = k; val b = (k + 1) % 4; val c = (k + 2) % 4; val d = (k + 3) % 4
        val mx = (q0[a * 2] + q0[b * 2]) / 2; val my = (q0[a * 2 + 1] + q0[b * 2 + 1]) / 2
        val ox = (q0[c * 2] + q0[d * 2]) / 2; val oy = (q0[c * 2 + 1] + q0[d * 2 + 1]) / 2
        var nx = mx - ox; var ny = my - oy
        val l = hypot(nx, ny).coerceAtLeast(1e-3f); nx /= l; ny /= l
        val s = (((px - ox) * nx + (py - oy) * ny) / l).coerceAtLeast(.01f)
        for (i in intArrayOf(a, b)) {
            val cx = q0[i * 2]; val cy = q0[i * 2 + 1]
            // cada esquina del borde se aleja del borde opuesto a lo largo de la normal
            val base = if (i == a) d else c
            val bx = q0[base * 2]; val by = q0[base * 2 + 1]
            q[i * 2] = bx + (cx - bx) * s; q[i * 2 + 1] = by + (cy - by) * s
        }
    }
}

/**
 * Ajustes: deslizar el dedo o el lápiz por el lienzo a la derecha sube el valor y a la izquierda lo baja. En el desenfoque de
 * movimiento, la dirección del arrastre da el ángulo.
 */
class AdjustHandler(private val m: AppModel) : PenHandler {
    private val s = m.studio
    private var x0 = 0f
    private var y0 = 0f
    private val amount0 = s.adjAmount
    private val angle0 = s.motionAngle
    private var changed = false

    override fun down(x: Float, y: Float, p: Float, t: Long) { x0 = x; y0 = y }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val k = s.adjKind ?: return
        if (k !in s.sliderKinds) return
        val q = pts.last()
        val w = (m.eng?.view?.sw ?: 1000).toFloat()
        if (k == AdjKind.MOTION) {
            val dx = q.x - x0; val dy = q.y - y0
            val len = hypot(dx, dy)
            if (len > 8 * m.dp) s.motionAngle = s.angleOf(dx, dy)
            s.adjAmount = (len / (w * .5f)).coerceIn(0f, 1f)
        } else s.adjAmount = (amount0 + (q.x - x0) / (w * .6f)).coerceIn(0f, 1f)
        changed = true
        s.adjustUpdate()
    }

    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() { if (changed && s.adjKind != null) { s.adjAmount = amount0; s.motionAngle = angle0; s.adjustUpdate() } }
}
