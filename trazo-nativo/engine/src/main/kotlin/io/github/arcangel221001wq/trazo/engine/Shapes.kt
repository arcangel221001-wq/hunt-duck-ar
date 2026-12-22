package io.github.arcangel221001wq.trazo.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/** Punto en px del documento. */
data class P2(val x: Double, val y: Double)

/**
 * Una forma editable, como en la versión web: t = "line", "arc" (3 puntos), "pl" (polilínea), "poly" (polígono
 * cerrado) o "ell" (elipse: centro, radios y giro). k es el tipo detallado (line, arc, pl, ell, circ, tri, eq, quad,
 * rect, sq, poly, reg). [cv]: por cada vértice, si la línea pasa por él en curva (true) o hace una punta (false; los que
 * faltan son punta).
 */
data class Geo(
    val t: String, val p: List<P2> = emptyList(), val c: P2 = P2(0.0, 0.0), val rx: Double = 0.0, val ry: Double = 0.0,
    val rot: Double = 0.0, val k: String = "", val cv: List<Boolean> = emptyList(),
) {
    val open get() = t == "line" || t == "pl" || t == "arc"
    val vertexKind get() = t == "line" || t == "pl" || t == "poly"
    /** El vértice i es curvo. */
    fun curveAt(i: Int) = cv.getOrElse(i) { false }
    /** El vértice i cambia la forma según sea curva o punta (los extremos de una línea abierta, no). */
    fun bends(i: Int) = (t == "pl" || t == "poly") && p.size > 2 && i in p.indices && (t == "poly" || (i > 0 && i < p.size - 1))
    /** Algún vértice es curvo. */
    val curved: Boolean get() = p.indices.any { bends(it) && curveAt(it) }
    /** Todos los vértices que cuentan son curvos (null si hay de los dos). */
    val allCurve: Boolean? get() {
        val ks = p.indices.filter { bends(it) }.map { curveAt(it) }.distinct()
        return if (ks.size == 1) ks[0] else null
    }
    /** El vértice i en curva o en punta. */
    fun withCurve(i: Int, on: Boolean) = copy(cv = List(p.size) { if (it == i) on else curveAt(it) })
    /** Todos los vértices en curva o en punta. */
    fun withAllCurves(on: Boolean) = copy(cv = List(p.size) { on })
    val name: String get() = when {
        curved && allCurve == true -> if (t == "pl") "Curva" else "Curva cerrada"
        curved -> if (t == "pl") "Trazado" else "Trazado cerrado"
        else -> Shapes.NAME[kind] ?: "Forma"
    }
    val kind: String get() = Shapes.kindOf(this)
}

/** Reconocer, convertir y dibujar formas (el mismo algoritmo de la versión web). */
object Shapes {
    const val DEG = PI / 180
    const val Q15 = PI / 12
    val NAME = mapOf("line" to "Línea", "arc" to "Arco", "pl" to "Polilínea", "ell" to "Elipse", "circ" to "Círculo",
        "tri" to "Triángulo", "eq" to "Triángulo equilátero", "quad" to "Cuadrilátero", "rect" to "Rectángulo", "sq" to "Cuadrado",
        "poly" to "Polígono", "reg" to "Polígono regular")
    val SHORT = mapOf("eq" to "Equilátero", "reg" to "Regular")

    fun d(a: P2, b: P2) = hypot(b.x - a.x, b.y - a.y)

    fun angle(a: P2, b: P2, c: P2): Double {
        val ux = a.x - b.x; val uy = a.y - b.y; val wx = c.x - b.x; val wy = c.y - b.y
        val l = hypot(ux, uy) * hypot(wx, wy)
        return if (l > 0) acos(((ux * wx + uy * wy) / l).coerceIn(-1.0, 1.0)) else 0.0
    }

    /** Distancia de p al segmento ab. */
    fun ps(p: P2, a: P2, b: P2): Double {
        val dx = b.x - a.x; val dy = b.y - a.y; val l = dx * dx + dy * dy
        var t = if (l > 0) ((p.x - a.x) * dx + (p.y - a.y) * dy) / l else 0.0
        t = t.coerceIn(0.0, 1.0)
        return hypot(p.x - a.x - t * dx, p.y - a.y - t * dy)
    }

    private fun dev(q: List<P2>, a: Int, b: Int): Double { var m = 0.0; for (i in a + 1 until b) m = max(m, ps(q[i], q[a], q[b])); return m }

    private fun rdp(p: List<P2>, i0: Int, i1: Int, eps: Double, out: MutableList<Int>) {
        var m = -1; var md = eps
        for (i in i0 + 1 until i1) { val dd = ps(p[i], p[i0], p[i1]); if (dd > md) { md = dd; m = i } }
        if (m < 0) return
        rdp(p, i0, m, eps, out); out.add(m); rdp(p, m, i1, eps, out)
    }

    /** Quita los vértices que sobran mientras el lado que queda siga recto. */
    private fun simplify(q: List<P2>, vi: MutableList<Int>, closed: Boolean, n: Int, tol: Double): MutableList<Int> {
        while (true) {
            val k = vi.size
            if (k <= (if (closed) 3 else 2)) break
            var bj = -1; var bc = tol
            for (j in (if (closed) 0 else 1) until (if (closed) k else k - 1)) {
                var a = vi[(j - 1 + k) % k]; var b = vi[(j + 1) % k]; val c = vi[j]
                if (closed) { if (a > c) a -= n; if (b < c) b += n; if (a < 0) { a += n; b += n } }
                val len = d(q[a], q[b])
                if (!(len > 0)) continue
                val r = dev(q, a, b) / len
                if (r < bc) { bc = r; bj = j }
            }
            if (bj < 0) break
            vi.removeAt(bj)
        }
        return vi
    }

    private class Ln(val p: P2, val d: P2)

    private fun lineFit(q: List<P2>, a: Int, b: Int): Ln {
        val m = b - a; val s = a + floor(m * .15).toInt(); val e = b - floor(m * .15).toInt()
        val dir = P2(q[b].x - q[a].x, q[b].y - q[a].y)
        var n = 0; var mx = 0.0; var my = 0.0
        for (i in s..e) { mx += q[i].x; my += q[i].y; n++ }
        if (n < 3) { val l = hypot(dir.x, dir.y).let { if (it == 0.0) 1.0 else it }; return Ln(P2((q[a].x + q[b].x) / 2, (q[a].y + q[b].y) / 2), P2(dir.x / l, dir.y / l)) }
        mx /= n; my /= n
        var xx = 0.0; var yy = 0.0; var xy = 0.0
        for (i in s..e) { val x = q[i].x - mx; val y = q[i].y - my; xx += x * x; yy += y * y; xy += x * y }
        val th = .5 * atan2(2 * xy, xx - yy)
        var dd = P2(cos(th), sin(th))
        if (dd.x * dir.x + dd.y * dir.y < 0) dd = P2(-dd.x, -dd.y)
        return Ln(P2(mx, my), dd)
    }

    private fun cross(l1: Ln, l2: Ln): P2? {
        val c = l1.d.x * l2.d.y - l1.d.y * l2.d.x
        if (abs(c) < .17) return null
        val dx = l2.p.x - l1.p.x; val dy = l2.p.y - l1.p.y; val t = (dx * l2.d.y - dy * l2.d.x) / c
        return P2(l1.p.x + l1.d.x * t, l1.p.y + l1.d.y * t)
    }

    private fun proj(p: P2, l: Ln): P2 { val t = (p.x - l.p.x) * l.d.x + (p.y - l.p.y) * l.d.y; return P2(l.p.x + l.d.x * t, l.p.y + l.d.y * t) }

    /** Cada lado se ajusta a una recta y los vértices salen de sus cruces: esquinas firmes aunque el trazo las redondee. */
    private fun polyFit(q: List<P2>, vi: MutableList<Int>, n: Int, closed: Boolean, dg: Double): List<P2> {
        val k0 = vi.size
        val L = ArrayList<Ln>()
        for (j in 0 until (if (closed) k0 else k0 - 1)) { val a = vi[j]; var b = vi[(j + 1) % k0]; if (closed && b <= a) b += n; L.add(lineFit(q, a, b)) }
        fun near(p: P2?, j: Int): P2 { val o = q[vi[j]]; return if (p != null && d(p, o) < .25 * dg) p else o }
        fun build(): MutableList<P2?> {
            val m = L.size; val pts = ArrayList<P2?>()
            if (closed) for (j in 0 until m) pts.add(cross(L[(j - 1 + m) % m], L[j]))
            else {
                pts.add(proj(q[vi[0]], L[0]))
                for (j in 1 until m) pts.add(cross(L[j - 1], L[j]))
                pts.add(proj(q[vi[vi.size - 1]], L[m - 1]))
            }
            return pts
        }
        var pts = build()
        if (closed) {
            var guard = 0
            while (guard < 6 && L.size > 3) {
                guard++
                val m = L.size; val len = DoubleArray(m); var per = 0.0
                for (j in 0 until m) { val a = pts[j]; val b = pts[(j + 1) % m]; val l = if (a != null && b != null) d(a, b) else Double.POSITIVE_INFINITY; len[j] = l; if (l.isFinite()) per += l }
                var j = -1; var lm = Double.POSITIVE_INFINITY
                for (i in 0 until m) if (len[i] < lm) { lm = len[i]; j = i }
                val nb = (len[(j - 1 + m) % m] + len[(j + 1) % m]) / 2
                if (!(lm < .12 * per && lm < .4 * nb) || cross(L[(j - 1 + m) % m], L[(j + 1) % m]) == null) break
                L.removeAt(j); vi.removeAt(if (j == m - 1) m - 1 else j + 1); pts = build()
            }
        }
        return pts.mapIndexed { j, p -> near(p, min(j, vi.size - 1)) }
    }

    private fun polyErr(p: List<P2>, pts: List<P2>, closed: Boolean): Pair<Double, Double> {
        val k = pts.size; var s = 0.0; var m = 0.0
        for (q in p) {
            var dd = Double.POSITIVE_INFINITY
            for (j in 0 until (if (closed) k else k - 1)) dd = min(dd, ps(q, pts[j], pts[(j + 1) % k]))
            s += dd; m = max(m, dd)
        }
        return s / p.size to m
    }

    private class Circ(val c: P2, val r: Double, val rel: Double, val a0: Double, val sweep: Double)

    private fun circ(p: List<P2>): Circ? {
        val n = p.size; var mx = 0.0; var my = 0.0
        for (q in p) { mx += q.x; my += q.y }; mx /= n; my /= n
        var xx = 0.0; var yy = 0.0; var xy = 0.0; var xz = 0.0; var yz = 0.0; var zz = 0.0
        for (q in p) { val x = q.x - mx; val y = q.y - my; val z = x * x + y * y; xx += x * x; yy += y * y; xy += x * y; xz += x * z; yz += y * z; zz += z }
        val det = xx * yy - xy * xy
        if (!(abs(det) > 1e-9)) return null
        val ka = (-xz * yy + yz * xy) / det; val kb = (-yz * xx + xz * xy) / det; val kc = -zz / n
        val ox = -ka / 2; val oy = -kb / 2; val r2 = ox * ox + oy * oy - kc
        if (!(r2 > 0)) return null
        val r = sqrt(r2); val c = P2(ox + mx, oy + my)
        var e = 0.0; for (q in p) e += abs(d(q, c) - r)
        val a0 = atan2(p[0].y - c.y, p[0].x - c.x)
        var prev = a0; var sw = 0.0
        for (i in 1 until n) {
            val a = atan2(p[i].y - c.y, p[i].x - c.x); var dd = a - prev
            if (dd > PI) dd -= 2 * PI else if (dd < -PI) dd += 2 * PI
            sw += dd; prev = a
        }
        return Circ(c, r, e / n / r, a0, sw)
    }

    class Ell(val c: P2, val rx: Double, val ry: Double, val rot: Double, val err: Double, val max: Double)

    fun ellFit(p: List<P2>): Ell? {
        val n = p.size; var mx = 0.0; var my = 0.0
        for (q in p) { mx += q.x; my += q.y }; mx /= n; my /= n
        var xx = 0.0; var yy = 0.0; var xy = 0.0
        for (q in p) { val x = q.x - mx; val y = q.y - my; xx += x * x; yy += y * y; xy += x * y }
        val th = .5 * atan2(2 * xy, xx - yy); val co = cos(th); val si = sin(th)
        var a11 = 0.0; var a12 = 0.0; var a22 = 0.0; var b1 = 0.0; var b2 = 0.0
        for (q in p) {
            val x = q.x - mx; val y = q.y - my; val u = x * co + y * si; val v = -x * si + y * co; val u2 = u * u; val v2 = v * v
            a11 += u2 * u2; a12 += u2 * v2; a22 += v2 * v2; b1 += u2; b2 += v2
        }
        val det = a11 * a22 - a12 * a12
        if (!(abs(det) > 1e-12)) return null
        val A = (b1 * a22 - b2 * a12) / det; val B = (a11 * b2 - a12 * b1) / det
        if (!(A > 0 && B > 0)) return null
        val rx = 1 / sqrt(A); val ry = 1 / sqrt(B)
        var e = 0.0; var em = 0.0
        for (q in p) {
            val x = q.x - mx; val y = q.y - my; val u = x * co + y * si; val v = -x * si + y * co
            val r = hypot(u / rx, v / ry); val rr = hypot(u, v)
            val dd = if (r > 1e-9) abs(rr - rr / r) else min(rx, ry)
            e += dd; em = max(em, dd)
        }
        return Ell(P2(mx, my), rx, ry, th, e / n, em)
    }

    class Arc(val c: P2, val r: Double, val a0: Double, val sw: Double)

    fun arc(p: List<P2>): Arc? {
        val a = p[0]; val b = p[1]; val c = p[2]
        val dd = 2 * (a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y))
        if (abs(dd) < 1e-6) return null
        val a2 = a.x * a.x + a.y * a.y; val b2 = b.x * b.x + b.y * b.y; val c2 = c.x * c.x + c.y * c.y
        val ux = (a2 * (b.y - c.y) + b2 * (c.y - a.y) + c2 * (a.y - b.y)) / dd
        val uy = (a2 * (c.x - b.x) + b2 * (a.x - c.x) + c2 * (b.x - a.x)) / dd
        val r = hypot(a.x - ux, a.y - uy)
        if (r > 40 * d(a, c) + 1e4) return null
        fun nm(t: Double) = ((t % (2 * PI)) + 2 * PI) % (2 * PI)
        val ta = atan2(a.y - uy, a.x - ux); val tm = atan2(b.y - uy, b.x - ux); val tc = atan2(c.y - uy, c.x - ux)
        var sw = nm(tc - ta)
        if (nm(tm - ta) > sw) sw -= 2 * PI
        return Arc(P2(ux, uy), r, ta, sw)
    }

    fun len(p: List<P2>): Double { var l = 0.0; for (i in 1 until p.size) l += d(p[i - 1], p[i]); return l }

    fun resample(p: List<P2>, n: Int): List<P2> {
        val L = len(p); val r = arrayListOf(p[0])
        if (!(L > 0)) return r
        val st = L / (n - 1); var acc = 0.0
        for (i in 1 until p.size) {
            var a = p[i - 1]; val b = p[i]; var dd = d(a, b)
            while (dd > 0 && acc + dd >= st) {
                val t = (st - acc) / dd; val q = P2(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
                r.add(q); a = q; dd = d(a, b); acc = 0.0
            }
            acc += dd
        }
        if (r.size < n) r.add(p.last())
        return r
    }

    // ---------- reconocer ----------

    private fun line(a: P2, b: P2): Geo {
        val dx = b.x - a.x; val dy = b.y - a.y; val l = hypot(dx, dy); val t = atan2(dy, dx)
        val sn = round(t / (PI / 2)) * (PI / 2)
        val e = if (abs(t - sn) < 3 * DEG) P2(a.x + cos(sn) * l, a.y + sin(sn) * l) else b
        return Geo("line", listOf(a, e), k = "line")
    }

    private fun ell(e: Ell): Geo {
        var rx = e.rx; var ry = e.ry; var rot = e.rot
        if (rx < ry) { val t = rx; rx = ry; ry = t; rot += PI / 2 }
        rot = atan2(sin(rot), cos(rot))
        if (rot > PI / 2) rot -= PI else if (rot <= -PI / 2) rot += PI
        if (ry / rx > .95) rot = 0.0 else for (s in doubleArrayOf(0.0, PI / 2, -PI / 2)) if (abs(rot - s) < 6 * DEG) rot = s
        return Geo("ell", c = e.c, rx = rx, ry = ry, rot = rot, k = "ell")
    }

    private fun rect(p: List<P2>, pts: List<P2>): Geo {
        var s = 0.0; var c = 0.0
        for (j in 0 until 4) { val a = pts[j]; val b = pts[(j + 1) % 4]; val t = atan2(b.y - a.y, b.x - a.x); s += sin(4 * t); c += cos(4 * t) }
        var th = atan2(s, c) / 4
        if (abs(th) < 4 * DEG) th = 0.0
        val co = cos(th); val si = sin(th)
        fun rot(q: P2) = P2(q.x * co + q.y * si, -q.x * si + q.y * co)
        fun back(q: P2) = P2(q.x * co - q.y * si, q.x * si + q.y * co)
        val R = pts.map { rot(it) }
        var u0 = R.minOf { it.x }; var u1 = R.maxOf { it.x }; var v0 = R.minOf { it.y }; var v1 = R.maxOf { it.y }
        val W = u1 - u0; val H = v1 - v0
        val sd = List(4) { ArrayList<Double>() }
        for (q0 in p) {
            val q = rot(q0)
            val dd = doubleArrayOf(abs(q.x - u0), abs(q.x - u1), abs(q.y - v0), abs(q.y - v1))
            val m = dd.min(); val j = dd.indexOfFirst { it == m }
            val midV = q.y > v0 + H * .15 && q.y < v1 - H * .15; val midU = q.x > u0 + W * .15 && q.x < u1 - W * .15
            if (if (j < 2) midV else midU) sd[j].add(if (j < 2) q.x else q.y)
        }
        fun med(a: ArrayList<Double>, dflt: Double): Double { if (a.size < 3) return dflt; a.sort(); return a[a.size shr 1] }
        u0 = med(sd[0], u0); u1 = med(sd[1], u1); v0 = med(sd[2], v0); v1 = med(sd[3], v1)
        return Geo("poly", listOf(back(P2(u0, v0)), back(P2(u1, v0)), back(P2(u1, v1)), back(P2(u0, v1))), k = "rect")
    }

    private fun polyShape(p: List<P2>, pts: List<P2>): Geo {
        val k = pts.size
        if (k == 4 && (0 until 4).all { j -> abs(angle(pts[(j + 3) % 4], pts[j], pts[(j + 1) % 4]) - PI / 2) < 16 * DEG }) return rect(p, pts)
        return Geo("poly", pts, k = if (k == 3) "tri" else if (k == 4) "quad" else "poly")
    }

    private fun openShape(p: List<P2>, dg: Double): Geo? {
        val n = p.size
        val c = circ(p)
        if (c != null) {
            val sw = abs(c.sweep)
            if (c.rel < .035 && sw > 25 * DEG && sw < 330 * DEG && c.r < 3 * dg) {
                fun pt(t: Double) = P2(c.c.x + c.r * cos(t), c.c.y + c.r * sin(t))
                return Geo("arc", listOf(pt(c.a0), pt(c.a0 + c.sweep / 2), pt(c.a0 + c.sweep)), k = "arc")
            }
        }
        val out = ArrayList<Int>(); rdp(p, 0, n - 1, .02 * dg, out)
        val vi = simplify(p, (listOf(0) + out + listOf(n - 1)).toMutableList(), false, n, .055)
        if (vi.size > 9) return null
        val pts = polyFit(p, vi, n, false, dg)
        val (pe, pm) = polyErr(p, pts, false)
        if (pe / dg > .025 || pm / dg > .09) return null
        for (j in 1 until pts.size - 1) if (PI - angle(pts[j - 1], pts[j], pts[j + 1]) < 20 * DEG) return null
        return if (pts.size == 2) line(pts[0], pts[1]) else Geo("pl", pts, k = "pl")
    }

    private fun closedShape(p: List<P2>, dg: Double): Geo? {
        val n = p.size
        val e = ellFit(p)
        var eRel = 1.0; var eMax = 1.0
        if (e != null) { val r = (e.rx + e.ry) / 2; eRel = e.err / r; eMax = e.max / r }
        var f = 0; var fd = 0.0
        for (i in 1 until n) { val dd = d(p[0], p[i]); if (dd > fd) { fd = dd; f = i } }
        if (!(fd > 1e-6)) return null
        val q = p + p
        val out = ArrayList<Int>(); rdp(q, 0, f, .02 * dg, out); out.add(f); rdp(q, f, n, .02 * dg, out)
        val vi = simplify(q, (listOf(0) + out).filter { it < n }.toMutableList(), true, n, .055)
        var poly: Triple<List<P2>, Double, Double>? = null
        if (vi.size <= 12) { val pts = polyFit(q, vi, n, true, dg); val (pe, pm) = polyErr(p, pts, true); poly = Triple(pts, pe / dg, pm / dg) }
        val pOk = poly != null && poly.second < .025 && poly.third < .09
        val k = poly?.first?.size ?: 99
        val eOk = e != null && eRel < .085 && eMax < .3 && min(e.rx, e.ry) > .06 * dg
        var turn = PI
        if (pOk) { val pts = poly!!.first; for (j in 0 until k) turn = min(turn, PI - angle(pts[(j - 1 + k) % k], pts[j], pts[(j + 1) % k])) }
        if (pOk && (k <= 4 || (k <= 10 && turn >= 30 * DEG && (!eOk || poly!!.second * dg < .5 * e!!.err)))) return polyShape(p, poly!!.first)
        if (eOk) return ell(e!!)
        return if (pOk && k <= 10) polyShape(p, poly!!.first) else null
    }

    /** Reconoce la forma de un trazo (px del documento). [k]: escala de la vista (los umbrales en pantalla). */
    fun recognize(raw: List<P2>, k0: Double = 1.0): Geo? {
        if (raw.size < 4) return null
        val k = if (k0 > 0) k0 else 1.0
        if (len(raw) * k < 40) return null
        var p = resample(raw, 120)
        val n0 = p.size
        var x0 = Double.POSITIVE_INFINITY; var y0 = Double.POSITIVE_INFINITY; var x1 = Double.NEGATIVE_INFINITY; var y1 = Double.NEGATIVE_INFINITY
        for (q in p) { x0 = min(x0, q.x); x1 = max(x1, q.x); y0 = min(y0, q.y); y1 = max(y1, q.y) }
        val dg = hypot(x1 - x0, y1 - y0).let { if (it == 0.0) 1.0 else it }
        val a = p[0]; val b = p[n0 - 1]; val ch = d(a, b)
        var md = 0.0; for (q in p) md = max(md, ps(q, a, b))
        if (ch * k >= 30 && md <= max(.06 * ch, 2.5 / k)) return line(a, b)
        var cut = n0 - 1; var best = ch
        for (i in floor(n0 * .6).toInt() until n0) { val dd = d(p[i], a); if (dd < best) { best = dd; cut = i } }
        if (best < .2 * dg) { p = p.subList(0, cut + 1); return if (p.size >= 12) closedShape(p, dg) else null }
        return openShape(p, dg)
    }

    // ---------- tipos y conversiones ----------

    fun kindOf(g: Geo): String {
        if (g.k.isNotEmpty() && g.k in NAME) return g.k
        if (g.t == "ell") return if (abs(g.rx - g.ry) < 1e-6) "circ" else "ell"
        if (g.t == "poly") { val m = g.p.size; return if (m == 3) "tri" else if (m == 4) "quad" else "poly" }
        return if (g.t == "arc" || g.t == "pl") g.t else "line"
    }

    /** Los tipos a los que puede pasar una forma al editarla. */
    fun family(k: String) = when (k) {
        "ell", "circ" -> listOf("ell", "circ")
        "quad", "rect", "sq" -> listOf("quad", "rect", "sq", "ell")
        "tri", "eq" -> listOf("tri", "eq", "ell")
        "poly", "reg" -> listOf("poly", "reg", "ell")
        else -> listOf("line", "arc", "pl")
    }

    fun kindFor(t: String, m: Int) = if (t == "poly") (if (m == 3) "tri" else if (m == 4) "quad" else "poly") else if (m == 2) "line" else "pl"

    fun center(g: Geo): P2 {
        if (g.t == "ell") return g.c
        var x = 0.0; var y = 0.0; for (q in g.p) { x += q.x; y += q.y }
        return P2(x / g.p.size, y / g.p.size)
    }

    class Box(val c: P2, val w: Double, val h: Double, val a: Double)

    /** La caja girada más ajustada (centro, ancho, alto y giro entre −45° y 45°). */
    fun box(g: Geo): Box {
        if (g.t == "ell") return Box(g.c, 2 * g.rx, 2 * g.ry, g.rot)
        val P = if (g.t == "arc") outline(g) else g.p
        val angs = ArrayList<Double>()
        if (g.t == "poly") { for (i in P.indices) { val a = P[i]; val b = P[(i + 1) % P.size]; if (d(a, b) > 1e-6) angs.add(atan2(b.y - a.y, b.x - a.x)) } }
        else { val a = P[0]; val b = P.last(); angs.add(if (d(a, b) > 1e-6) atan2(b.y - a.y, b.x - a.x) else 0.0) }
        if (angs.isEmpty()) angs.add(0.0)
        var best: DoubleArray? = null
        for (t in angs) {
            val co = cos(t); val si = sin(t)
            var u0 = Double.POSITIVE_INFINITY; var u1 = Double.NEGATIVE_INFINITY; var v0 = Double.POSITIVE_INFINITY; var v1 = Double.NEGATIVE_INFINITY
            for (q in P) { val u = q.x * co + q.y * si; val v = -q.x * si + q.y * co; u0 = min(u0, u); u1 = max(u1, u); v0 = min(v0, v); v1 = max(v1, v) }
            val A = (u1 - u0) * (v1 - v0)
            if (best == null || A < best[0] - 1e-6) best = doubleArrayOf(A, t, u0, u1, v0, v1)
        }
        val bb = best!!
        val t = bb[1]; val u0 = bb[2]; val u1 = bb[3]; val v0 = bb[4]; val v1 = bb[5]
        val co = cos(t); val si = sin(t); val cu = (u0 + u1) / 2; val cv = (v0 + v1) / 2
        var a = t; var w = u1 - u0; var h = v1 - v0
        while (a > PI / 4 + 1e-9) { a -= PI / 2; val z = w; w = h; h = z }
        while (a <= -PI / 4 - 1e-9) { a += PI / 2; val z = w; w = h; h = z }
        return Box(P2(cu * co - cv * si, cu * si + cv * co), w, h, a)
    }

    /** n puntos sobre la elipse de g (o la que cabe en su caja), empezando arriba. */
    fun inscribed(g: Geo, b: Box, n: Int): List<P2> {
        val ec = if (g.t == "ell") g.c else b.c
        val erx = if (g.t == "ell") g.rx else b.w / 2; val ery = if (g.t == "ell") g.ry else b.h / 2; val erot = if (g.t == "ell") g.rot else b.a
        val co = cos(erot); val si = sin(erot)
        return List(n) { i -> val t = -PI / 2 + i * 2 * PI / n; val u = erx * cos(t); val v = ery * sin(t); P2(ec.x + u * co - v * si, ec.y + u * si + v * co) }
    }

    /** El polígono regular más parecido a P: mismo centro, radio medio y giro. */
    fun regFit(p: List<P2>): List<P2> {
        val n = p.size; var cx = 0.0; var cy = 0.0
        for (q in p) { cx += q.x; cy += q.y }; cx /= n; cy /= n
        var R = 0.0; var ar = 0.0
        for (i in 0 until n) { val a = p[i]; val b = p[(i + 1) % n]; R += hypot(a.x - cx, a.y - cy); ar += a.x * b.y - b.x * a.y }
        R /= n
        val st = (if (ar < 0) -1 else 1) * 2 * PI / n
        var sx = 0.0; var sy = 0.0
        for (i in 0 until n) { val t = atan2(p[i].y - cy, p[i].x - cx) - i * st; sx += cos(t); sy += sin(t) }
        val ph = atan2(sy, sx)
        return List(n) { i -> P2(cx + R * cos(ph + i * st), cy + R * sin(ph + i * st)) }
    }

    /** Pasa la forma al tipo k (nv: lados del polígono que sale de una elipse). null si ya es de ese tipo. */
    fun convert(g: Geo, k: String, nv: Int = 6): Geo? {
        val k0 = kindOf(g)
        if (k0 == k || k !in NAME) return null
        val b = box(g); val co = cos(b.a); val si = sin(b.a)
        fun pt(u: Double, v: Double) = P2(b.c.x + u * co - v * si, b.c.y + u * si + v * co)
        fun bx(w: Double, h: Double) = listOf(pt(-w / 2, -h / 2), pt(w / 2, -h / 2), pt(w / 2, h / 2), pt(-w / 2, h / 2))
        val isP = g.t == "poly"
        val r: Geo = when (k) {
            "ell" -> if (g.t == "ell") g.copy(k = "ell") else Geo("ell", c = b.c, rx = max(.5, b.w / 2), ry = max(.5, b.h / 2), rot = b.a)
            "circ" -> { val R = max(.5, if (g.t == "ell") (g.rx + g.ry) / 2 else (b.w + b.h) / 4); Geo("ell", c = if (g.t == "ell") g.c else b.c, rx = R, ry = R, rot = 0.0) }
            "rect", "quad" -> Geo("poly", if (isP && g.p.size == 4 && (k == "quad" || k0 == "sq")) g.p else bx(b.w, b.h))
            "sq" -> { val m = (b.w + b.h) / 2; Geo("poly", bx(m, m)) }
            "tri", "poly" -> { val n = if (k == "tri") 3 else max(5, nv); Geo("poly", if (isP && g.p.size == n) g.p else inscribed(g, b, n)) }
            "eq", "reg" -> {
                val n = if (k == "eq") 3 else if (isP && g.p.size > 4) g.p.size else max(5, nv)
                Geo("poly", regFit(if (isP && g.p.size == n) g.p else inscribed(g, b, n)))
            }
            else -> {
                val P = outline(g); val a = P[0]; val e = P.last()
                when (k) {
                    "line" -> Geo("line", listOf(a, e))
                    "arc" -> {
                        var m: P2? = if (g.t == "pl") resample(g.p, 3)[1] else null
                        if (m == null || arc(listOf(a, m, e)) == null) {
                            val L = d(a, e).let { if (it == 0.0) 1.0 else it }; val nx = -(e.y - a.y) / L; val ny = (e.x - a.x) / L
                            m = P2((a.x + e.x) / 2 + nx * L * .25, (a.y + e.y) / 2 + ny * L * .25)
                        }
                        Geo("arc", listOf(a, m, e))
                    }
                    else -> Geo("pl", if (g.t == "line") listOf(a, P2((a.x + e.x) / 2, (a.y + e.y) / 2), e) else resample(P, 5))
                }
            }
        }
        return r.copy(k = k, cv = emptyList())
    }

    /** La versión perfecta: círculo, cuadrado, equilátero, polígono regular; cada tramo de una polilínea en pasos de 15°. */
    fun perfect(g: Geo): Geo {
        when (kindOf(g)) {
            "ell" -> return convert(g, "circ") ?: g
            "rect", "quad" -> return convert(g, "sq") ?: g
            "tri" -> return convert(g, "eq") ?: g
            "poly" -> return convert(g, "reg") ?: g
            "pl" -> {
                val out = ArrayList<P2>(); out.add(g.p[0])
                for (i in 1 until g.p.size) {
                    val a = out[i - 1]; val o = g.p[i - 1]; val b = g.p[i]; val L = d(o, b)
                    val an = round(atan2(b.y - o.y, b.x - o.x) / Q15) * Q15
                    out.add(P2(a.x + cos(an) * L, a.y + sin(an) * L))
                }
                return g.copy(p = out)
            }
        }
        return g
    }

    /** El ángulo que se lleva a pasos de 15° (null en un círculo). */
    fun baseAngle(g: Geo): Double? {
        val k = kindOf(g)
        if (k == "circ") return null
        if (k == "ell") return g.rot
        val P = g.p
        if (k == "eq" || k == "reg") { val c = center(g); return atan2(P[0].y - c.y, P[0].x - c.x) }
        val b = if (g.t == "line" || g.t == "arc") P.last() else P[1]
        return atan2(b.y - P[0].y, b.x - P[0].x)
    }

    fun snapAngle(b: Double?) = if (b == null) 0.0 else round(b / Q15) * Q15 - b

    /** Escala s y giro a alrededor de piv. */
    fun sim(g: Geo, piv: P2, s: Double, a: Double): Geo {
        val co = cos(a) * s; val si = sin(a) * s
        fun f(q: P2): P2 { val x = q.x - piv.x; val y = q.y - piv.y; return P2(piv.x + x * co - y * si, piv.y + x * si + y * co) }
        return if (g.t == "ell") g.copy(c = f(g.c), rx = g.rx * s, ry = g.ry * s, rot = g.rot + a) else g.copy(p = g.p.map { f(it) })
    }

    fun translate(g: Geo, dx: Double, dy: Double): Geo =
        if (g.t == "ell") g.copy(c = P2(g.c.x + dx, g.c.y + dy)) else g.copy(p = g.p.map { P2(it.x + dx, it.y + dy) })

    // ---------- contorno ----------

    /**
     * Tramos Bézier por los vértices: en un vértice curvo la línea pasa suave (Catmull-Rom); en uno en punta llega
     * derecha y hace esquina. [cv]: el tipo de cada vértice (null = todos curvos).
     */
    fun curve(p: List<P2>, closed: Boolean, cv: List<Boolean>? = null): List<Array<P2>> {
        val n = p.size; val c = ArrayList<Array<P2>>()
        if (n < 2) return c
        fun curvy(i: Int) = cv?.getOrElse(i) { false } ?: true
        for (i in 0 until (if (closed) n else n - 1)) {
            val j = (i + 1) % n
            val p1 = p[i]; val p2 = p[j]
            val p0 = if (closed) p[(i - 1 + n) % n] else p.getOrElse(i - 1) { p1 }
            val p3 = if (closed) p[(i + 2) % n] else p.getOrElse(i + 2) { p2 }
            val c1 = if (curvy(i)) P2(p1.x + (p2.x - p0.x) / 6, p1.y + (p2.y - p0.y) / 6) else P2(p1.x + (p2.x - p1.x) / 3, p1.y + (p2.y - p1.y) / 3)
            val c2 = if (curvy(j)) P2(p2.x - (p3.x - p1.x) / 6, p2.y - (p3.y - p1.y) / 6) else P2(p2.x - (p2.x - p1.x) / 3, p2.y - (p2.y - p1.y) / 3)
            c.add(arrayOf(p1, c1, c2, p2))
        }
        return c
    }

    fun bez(s: Array<P2>, t: Double): P2 {
        val u = 1 - t; val a = u * u * u; val b = 3 * u * u * t; val c = 3 * u * t * t; val d = t * t * t
        return P2(a * s[0].x + b * s[1].x + c * s[2].x + d * s[3].x, a * s[0].y + b * s[1].y + c * s[2].y + d * s[3].y)
    }

    /** Puntos del contorno, para pintarlo con el pincel. */
    fun outline(g: Geo): List<P2> {
        if (g.curved) {
            val C = curve(g.p, g.t == "poly", List(g.p.size) { g.curveAt(it) }); val P = arrayListOf(C[0][0])
            for (s in C) {
                val L = d(s[0], s[1]) + d(s[1], s[2]) + d(s[2], s[3]); val m = ceil(L / 3).toInt().coerceIn(4, 400)
                for (i in 1..m) P.add(bez(s, i.toDouble() / m))
            }
            return P
        }
        if (g.t == "line" || g.t == "pl") return g.p
        if (g.t == "poly") return g.p + g.p[0]
        if (g.t == "ell") {
            val h = 3 * (g.rx + g.ry) - sqrt((3 * g.rx + g.ry) * (g.rx + 3 * g.ry))
            val m = ceil(PI * h / 3).toInt().coerceIn(24, 1440); val co = cos(g.rot); val si = sin(g.rot)
            return List(m + 1) { i -> val t = i.toDouble() / m * 2 * PI; val u = g.rx * cos(t); val v = g.ry * sin(t); P2(g.c.x + u * co - v * si, g.c.y + u * si + v * co) }
        }
        val a = arc(g.p) ?: return listOf(g.p[0], g.p[2])
        val m = ceil(abs(a.sw) * a.r / 3).toInt().coerceIn(8, 1440)
        return List(m + 1) { i -> val t = a.a0 + a.sw * i / m; P2(a.c.x + a.r * cos(t), a.c.y + a.r * sin(t)) }
    }

    /** Nodos que se pueden arrastrar al editar. */
    fun handles(g: Geo): List<P2> {
        if (g.t == "ell") {
            val co = cos(g.rot); val si = sin(g.rot)
            return listOf(P2(g.c.x + g.rx * co, g.c.y + g.rx * si), P2(g.c.x - g.ry * si, g.c.y + g.ry * co),
                P2(g.c.x - g.rx * co, g.c.y - g.rx * si), P2(g.c.x + g.ry * si, g.c.y - g.ry * co))
        }
        return g.p
    }

    /** Mueve el nodo i a q (en una elipse: cambia el radio de ese eje; en un rectángulo: los lados siguen derechos). */
    fun moveHandle(g: Geo, i: Int, q: P2): Geo {
        val k = kindOf(g)
        if (g.t == "ell") {
            val co = cos(g.rot); val si = sin(g.rot)
            val dx = q.x - g.c.x; val dy = q.y - g.c.y
            val u = dx * co + dy * si; val v = -dx * si + dy * co
            return if (k == "circ") { val r = max(.5, hypot(dx, dy)); g.copy(rx = r, ry = r) }
            else if (i % 2 == 0) g.copy(rx = max(.5, abs(u))) else g.copy(ry = max(.5, abs(v)))
        }
        if ((k == "rect" || k == "sq") && g.p.size == 4) {
            // la esquina opuesta queda quieta y los lados siguen con el mismo giro
            val o = g.p[(i + 2) % 4]; val pi0 = g.p[i]
            val ex = g.p[(i + 1) % 4].x - pi0.x; val ey = g.p[(i + 1) % 4].y - pi0.y
            val fx = g.p[(i + 3) % 4].x - pi0.x; val fy = g.p[(i + 3) % 4].y - pi0.y
            val el = hypot(ex, ey); val fl = hypot(fx, fy)
            if (el > 1e-9 && fl > 1e-9) {
                val ux = ex / el; val uy = ey / el; val vx = fx / fl; val vy = fy / fl
                var a = (o.x - q.x) * ux + (o.y - q.y) * uy
                var b = (o.x - q.x) * vx + (o.y - q.y) * vy
                if (k == "sq") { val m = max(abs(a), abs(b)); a = if (a < 0) -m else m; b = if (b < 0) -m else m }
                val n0 = P2(o.x - a * ux - b * vx, o.y - a * uy - b * vy)
                val pts = MutableList(4) { g.p[it] }
                pts[i] = n0; pts[(i + 1) % 4] = P2(n0.x + a * ux, n0.y + a * uy); pts[(i + 3) % 4] = P2(n0.x + b * vx, n0.y + b * vy)
                return g.copy(p = pts)
            }
        }
        if (k == "eq" || k == "reg") {
            val c = center(g); val a0 = atan2(g.p[i].y - c.y, g.p[i].x - c.x); val a1 = atan2(q.y - c.y, q.x - c.x)
            val s = hypot(q.x - c.x, q.y - c.y) / max(1e-9, d(c, g.p[i]))
            return sim(g, c, s, a1 - a0)
        }
        return g.copy(p = g.p.mapIndexed { j, p -> if (j == i) q else p }, k = if (g.t == "poly") kindFor("poly", g.p.size) else g.k)
    }

    /**
     * Cobertura de un polígono cerrado (regla par-impar) con antialias: 4 sub-líneas por píxel en vertical y cobertura
     * exacta en horizontal. Devuelve el rectángulo y un byte por píxel.
     */
    fun coverage(poly: List<P2>, w: Int, h: Int): Pair<IRect, ByteBuffer>? {
        if (poly.size < 3) return null
        val r = IRect(floor(poly.minOf { it.x }).toInt() - 1, floor(poly.minOf { it.y }).toInt() - 1,
            ceil(poly.maxOf { it.x }).toInt() + 1, ceil(poly.maxOf { it.y }).toInt() + 1).clip(w, h)
        if (r.empty) return null
        val acc = FloatArray(r.w * r.h)
        val SUB = 4
        val xs = DoubleArray(poly.size + 2)
        val n = poly.size
        for (yy in r.y0 until r.y1) for (s in 0 until SUB) {
            val sy = yy + (s + .5) / SUB
            var m = 0
            for (i in 0 until n) {
                val a = poly[i]; val b = poly[(i + 1) % n]
                if ((a.y <= sy && b.y > sy) || (b.y <= sy && a.y > sy)) xs[m++] = a.x + (sy - a.y) / (b.y - a.y) * (b.x - a.x)
            }
            java.util.Arrays.sort(xs, 0, m)
            var j = 0
            while (j + 1 < m) {
                val xa = max(r.x0.toDouble(), xs[j]); val xb = min(r.x1.toDouble(), xs[j + 1])
                if (xb > xa) {
                    val row = (yy - r.y0) * r.w
                    val ia = floor(xa).toInt(); val ib = floor(xb).toInt()
                    if (ia == ib) acc[row + ia - r.x0] += ((xb - xa) / SUB).toFloat()
                    else {
                        acc[row + ia - r.x0] += ((ia + 1 - xa) / SUB).toFloat()
                        for (x in ia + 1 until min(ib, r.x1)) acc[row + x - r.x0] += 1f / SUB
                        if (ib < r.x1) acc[row + ib - r.x0] += ((xb - ib) / SUB).toFloat()
                    }
                }
                j += 2
            }
        }
        val out = ByteBuffer.allocateDirect(r.w * r.h).order(ByteOrder.nativeOrder())
        for (v in acc) out.put((min(1f, v) * 255f + .5f).toInt().toByte())
        out.flip()
        return r to out
    }
}
