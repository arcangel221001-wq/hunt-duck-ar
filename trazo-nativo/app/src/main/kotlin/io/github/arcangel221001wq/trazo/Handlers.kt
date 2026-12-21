package io.github.arcangel221001wq.trazo

import io.github.arcangel221001wq.trazo.engine.AdjKind
import io.github.arcangel221001wq.trazo.engine.Affine
import io.github.arcangel221001wq.trazo.engine.PenPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Seleccionar con el lápiz o el dedo: automática (tocar y deslizar a los lados cambia el umbral), a mano alzada
 * (arrastrar dibuja el lazo; tocar agrega vértices y tocar el primero cierra), rectángulo y elipse.
 */
class SelectHandler(private val m: AppModel) : PenHandler {
    private val s = m.studio
    private var x0 = 0f
    private var y0 = 0f
    private var moved = false
    private var continuing = false
    private var t0 = 0f

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        x0 = x; y0 = y; moved = false
        when (s.selKind) {
            "auto" -> { t0 = s.selThreshold; s.selectAutoAt(x, y, t0, false) }
            "free" -> { continuing = s.selPts.isNotEmpty(); s.selPts.add(x to y) }
            else -> s.selRect = floatArrayOf(x, y, x, y)
        }
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        val q = pts.last()
        if (!moved && hypot(q.x - x0, q.y - y0) > 6 * m.dp) moved = true
        when (s.selKind) {
            "auto" -> if (moved) {
                s.selThreshold = (t0 + (q.x - x0) / (3f * m.dp)).coerceIn(0f, 100f)
                s.selectAutoAt(x0, y0, s.selThreshold, false)
            }
            "free" -> for (pt in pts) {
                val (lx, ly) = s.selPts.last()
                if (hypot(pt.x - lx, pt.y - ly) > 2.5f * m.dp) s.selPts.add(pt.x to pt.y)
            }
            else -> s.selRect = floatArrayOf(x0, y0, q.x, q.y)
        }
    }

    override fun up(x: Float, y: Float, t: Long) {
        when (s.selKind) {
            "auto" -> s.selectAutoAt(x0, y0, s.selThreshold, true)
            "free" -> {
                val first = s.selPts.first()
                val nearFirst = s.selPts.size > 3 && hypot(x - first.first, y - first.second) < 22 * m.dp
                if (!moved) {
                    // toque: un vértice; tocar el primero cierra
                    if (nearFirst) { s.selPts.removeAt(s.selPts.size - 1); s.closePolygon() }
                } else if (!continuing || nearFirst) s.closePolygon()
            }
            else -> { if (moved) s.selectBox(x0, y0, x, y, s.selKind == "ellipse"); s.selRect = null }
        }
    }

    override fun cancel() { if (s.selKind != "free") s.selRect = null else s.selPts.clear() }
}

/**
 * Transformar: arrastrar dentro mueve; las esquinas escalan (en «uniforme» sin deformar, en «distorsionar» cada esquina
 * va por su lado); los bordes estiran; el asa de arriba gira.
 */
class TransformHandler(private val m: AppModel) : PenHandler {
    private val s = m.studio
    private var mode = 0 // 0 mover, 1 esquina, 2 borde, 3 girar
    private var k = 0
    private var q0 = FloatArray(8)
    private var ax = 0f
    private var ay = 0f

    private fun mtx(): Affine = m.eng?.screenM ?: Affine.I
    private fun scr(q: FloatArray, i: Int): FloatArray { val a = mtx(); return floatArrayOf(a.mapX(q[i * 2], q[i * 2 + 1]), a.mapY(q[i * 2], q[i * 2 + 1])) }

    override fun down(x: Float, y: Float, p: Float, t: Long) {
        val q = s.xfQuad ?: return
        q0 = q.copyOf()
        val inv = mtx().inverse()
        ax = inv.mapX(x, y); ay = inv.mapY(x, y)
        val r = 24 * m.dp
        mode = 0
        val h = TransformGeom.handles(q, mtx(), m.dp)
        // asa de giro, esquinas, bordes (en ese orden de prioridad)
        if (hypot(x - h[16], y - h[17]) < r) { mode = 3; return }
        for (i in 0 until 4) if (hypot(x - h[i * 2], y - h[i * 2 + 1]) < r) { mode = 1; k = i; return }
        for (i in 0 until 4) if (hypot(x - h[8 + i * 2], y - h[9 + i * 2]) < r) { mode = 2; k = i; return }
    }

    override fun move(pts: List<PenPoint>, pred: List<PenPoint>?) {
        if (s.xfQuad == null) return
        val e = pts.last()
        val inv = mtx().inverse()
        val bx = inv.mapX(e.x, e.y); val by = inv.mapY(e.x, e.y)
        val dx = bx - ax; val dy = by - ay
        val q = q0.copyOf()
        when (mode) {
            0 -> for (i in 0 until 4) { q[i * 2] += dx; q[i * 2 + 1] += dy }
            1 -> when (s.xfMode) {
                "distort" -> { q[k * 2] += dx; q[k * 2 + 1] += dy }
                else -> TransformGeom.scaleCorner(q0, q, k, bx, by, uniform = s.xfMode == "uniform")
            }
            2 -> if (s.xfMode == "distort") {
                val a = k; val b = (k + 1) % 4
                q[a * 2] += dx; q[a * 2 + 1] += dy; q[b * 2] += dx; q[b * 2 + 1] += dy
            } else TransformGeom.stretchEdge(q0, q, k, bx, by)
            3 -> {
                val cx = (q0[0] + q0[2] + q0[4] + q0[6]) / 4; val cy = (q0[1] + q0[3] + q0[5] + q0[7]) / 4
                var a = atan2(by - cy, bx - cx) - atan2(ay - cy, ax - cx)
                val step = (Math.PI / 12).toFloat()
                val snap = Math.round(a / step) * step
                if (kotlin.math.abs(a - snap) < .035f) a = snap
                val cs = cos(a); val sn = sin(a)
                for (i in 0 until 4) {
                    val px = q0[i * 2] - cx; val py = q0[i * 2 + 1] - cy
                    q[i * 2] = cx + px * cs - py * sn; q[i * 2 + 1] = cy + px * sn + py * cs
                }
            }
        }
        s.setQuad(q)
    }

    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() { s.setQuad(q0) }
}

/** Geometría de las asas de transformar. */
object TransformGeom {
    /** Asas en pantalla: 4 esquinas, 4 medios de borde y el asa de giro (18 números). */
    fun handles(q: FloatArray, a: Affine, dp: Float): FloatArray {
        val out = FloatArray(18)
        for (i in 0 until 4) { out[i * 2] = a.mapX(q[i * 2], q[i * 2 + 1]); out[i * 2 + 1] = a.mapY(q[i * 2], q[i * 2 + 1]) }
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            out[8 + i * 2] = (out[i * 2] + out[j * 2]) / 2; out[9 + i * 2] = (out[i * 2 + 1] + out[j * 2 + 1]) / 2
        }
        // el giro: por encima del borde de arriba, hacia afuera
        val mx = out[8]; val my = out[9]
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
        var su = (dx * ux + dy * uy) / (if (kotlin.math.abs(ku) < 1e-3f) 1e-3f else ku)
        var sv = (dx * vx + dy * vy) / (if (kotlin.math.abs(kv) < 1e-3f) 1e-3f else kv)
        if (uniform) { val s = (su + sv) / 2; su = s; sv = s }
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
 * Ajustes: deslizar el dedo o el lápiz por el lienzo a la derecha sube el valor y a la izquierda lo baja.
 * En el desenfoque de movimiento, la dirección del arrastre da el ángulo.
 */
class AdjustHandler(private val m: AppModel) : PenHandler {
    private val s = m.studio
    private var x0 = 0f
    private var y0 = 0f
    private var a0 = 0f

    override fun down(x: Float, y: Float, p: Float, t: Long) { x0 = x; y0 = y; a0 = s.adjAmount }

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
        } else s.adjAmount = (a0 + (q.x - x0) / (w * .6f)).coerceIn(0f, 1f)
        s.adjustUpdate()
    }

    override fun up(x: Float, y: Float, t: Long) {}
    override fun cancel() {}
}
