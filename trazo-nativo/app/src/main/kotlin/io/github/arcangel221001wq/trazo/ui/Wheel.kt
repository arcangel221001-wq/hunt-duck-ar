package io.github.arcangel221001wq.trazo.ui

import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Store
import io.github.arcangel221001wq.trazo.Tools
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Rueda de color (la misma de la versión web, parecida a la de Concepts): al centro, el color actual y el anterior;
 * alrededor, un anillo con la paleta y los recientes, un anillo de grises y las muestras en columnas, como un abanico.
 * Se gira con el dedo (con inercia) y se pellizca para cambiar su tamaño. Pestañas: MUESTRAS, HSL, RGB y cuentagotas.
 * Entre el centro y los colores, un anillo fijo con herramientas. Medidas en dp, como los px de CSS de la web.
 */

private const val TAU = (PI * 2).toFloat()
private fun cl(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v
private fun eo(t: Float) = 1f - (1f - t).pow(3)
private fun ei(t: Float) = t * t * t
private fun norm(a: Float) = ((a % TAU) + TAU) % TAU
private fun deg(a: Float) = a * 180f / PI.toFloat()

// ---------- colores ----------

/** OKLCH → sRGB lineal. */
private fun ok(L: Double, C: Double, h: Double): DoubleArray {
    val a = C * cos(h * PI / 180); val b = C * sin(h * PI / 180)
    val l = (L + .3963377774 * a + .2158037573 * b).pow(3); val m = (L - .1055613458 * a - .0638541728 * b).pow(3)
    val s = (L - .0894841775 * a - 1.291485548 * b).pow(3)
    return doubleArrayOf(4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s,
        -.0041960863 * l - .7034186147 * m + 1.707614701 * s)
}

/** Si el color no cabe en sRGB, se le baja el croma. */
private fun okHex(L: Double, C: Double, h: Double): Int {
    fun inside(c: DoubleArray) = c.all { it >= -1e-4 && it <= 1 + 1e-4 }
    var c = C
    if (!inside(ok(L, c, h))) { var lo = 0.0; var hi = C; repeat(20) { val mm = (lo + hi) / 2; if (inside(ok(L, mm, h))) lo = mm else hi = mm }; c = lo }
    fun g(v0: Double): Int { val v = v0.coerceIn(0.0, 1.0); return Math.round(255 * (if (v <= .0031308) 12.92 * v else 1.055 * v.pow(1 / 2.4) - .055)).toInt() }
    val r = ok(L, c, h)
    return (g(r[0]) shl 16) or (g(r[1]) shl 8) or g(r[2])
}

private fun rgbOf(c: Int) = intArrayOf((c shr 16) and 255, (c shr 8) and 255, c and 255)
private fun rgbInt(r: Int, g: Int, b: Int) = (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

/** Tono, saturación y luminosidad (en grises se conservan el tono y la saturación de antes). */
private fun hslOf(c: Int, p: FloatArray?): FloatArray {
    val (r, g, b) = rgbOf(c).map { it / 255f }
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val l = (mx + mn) / 2; val d = mx - mn
    var h = p?.get(0) ?: 0f; var s = p?.get(1) ?: 0f
    if (d > 0f) {
        s = d / (1 - abs(2 * l - 1))
        h = 60f * (if (mx == r) (((g - b) / d + 6) % 6) else if (mx == g) (b - r) / d + 2 else (r - g) / d + 4)
    } else if (l > 0f && l < 1f) s = 0f
    return floatArrayOf(h, s, l)
}

private fun hslHex(h0: Float, s: Float, l: Float): Int {
    val h = ((h0 % 360f) + 360f) % 360f
    val c = (1 - abs(2 * l - 1)) * s; val x = c * (1 - abs((h / 60f) % 2f - 1)); val m = l - c / 2
    val (r, g, b) = when ((h / 60f).toInt()) { 0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x); 3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
    return rgbInt(((r + m) * 255).roundToInt(), ((g + m) * 255).roundToInt(), ((b + m) * 255).roundToInt())
}

// ---------- las muestras (se calculan una vez) ----------

private class WSw(val c: Int, val t: String, val dk: Boolean) { @JvmField var dO = 0f; @JvmField var DO = 0f; @JvmField var dC = 0f; @JvmField var DC = 0f }
private class WCol(val sw: List<WSw>) { var a = 0f }
private class WGr(val a0: Float, val a1: Float, val c: Int, val t: String, val dk: Boolean)

private object WheelData {
    val cols = ArrayList<WCol>()
    val gr = ArrayList<WGr>()
    var slot = 0f
    var mO = 0f
    var mC = 0f
    /** Cuántas muestras tiene la columna más larga. */
    var longest = 0

    init {
        var z = 20261218
        fun R(): Float { z = z * 1664525 + 1013904223; return ((z.toLong() and 0xFFFFFFFFL) / 4294967296.0).toFloat() }
        val CH = doubleArrayOf(.32, .17, .11, .07, .045, .025)
        val it = ArrayList<WCol?>()
        val F = listOf(Triple("Tu", 192.0, .97 to .42), Triple("Az", 250.0, .97 to .36), Triple("Ín", 277.0, .96 to .34), Triple("Mo", 306.0, .96 to .36),
            Triple("Fu", 346.0, .96 to .42), Triple("Ro", 24.0, .96 to .4), Triple("Na", 50.0, .97 to .5), Triple("Ti", 0.0, .95 to .34),
            Triple("Am", 96.0, .98 to .72), Triple("Li", 122.0, .97 to .55), Triple("Ve", 148.0, .97 to .42))
        val tiH = doubleArrayOf(28.0, 40.0, 52.0, 62.0, 72.0, 82.0, 92.0); val tiC = doubleArrayOf(.1, .085, .07, .06, .05, .04, .03)
        val lenB = doubleArrayOf(9.3, 8.0, 6.6, 5.4, 4.4, 3.6, 4.5); val k0B = doubleArrayOf(0.0, 1.6, 2.6, 2.8, 3.2, 3.6, 3.0)
        for ((k, h, lr) in F) {
            val (l0, l1) = lr
            val n = if (k == "Ti") 7 else 6
            val LV = DoubleArray(10) { l0 + (l1 - l0) * it / 9 }
            for (gi in 0 until n) {
                val hh = if (k == "Ti") tiH[gi] else h; val ch = if (k == "Ti") tiC[gi] else CH[gi]
                val len = max(3, min(10, Math.round(lenB[gi] + (R() - .5) * 3).toInt()))
                val k0 = min(10 - len, floor(R() * (k0B[gi] + 1)).toInt())
                val sw = ArrayList<WSw>()
                for (j in k0 + len - 1 downTo k0) { val L = LV[j]; sw.add(WSw(okHex(L, ch, hh), "$k$gi$j", L < .62)) }
                val col = WCol(sw); cols.add(col); it.add(col)
            }
            it.add(null)
        }
        slot = TAU / (cols.size + .5f * F.size)
        var a = -PI.toFloat() / 2
        for (c in it) { if (c == null) { a += slot * .5f; continue }; c.a = a + slot / 2; a += slot }
        for (c in cols) c.sw.forEachIndexed { k, w ->
            w.dO = 25 + R() * 120 + k * 5; w.DO = 120 + R() * 55; w.dC = R() * 90 + k * 10; w.DC = 120 + R() * 50
            mO = max(mO, w.dO + w.DO); mC = max(mC, w.dC + w.DC)
        }
        longest = cols.maxOf { it.sw.size }
        listOf(Triple("N", 0.0, 0.0), Triple("T", .012, 105.0), Triple("C", .016, 70.0), Triple("F", .02, 245.0)).forEachIndexed { fi, (k, ch, hh) ->
            val mid = -PI.toFloat() / 2 + fi * PI.toFloat() / 2; val span = PI.toFloat() / 2 - .06f; val sg = span / 11
            for (i in 0 until 11) { val L = .97 - i * .069; val a0 = mid - span / 2 + i * sg; gr.add(WGr(a0, a0 + sg, okHex(L, ch, hh), "$k$i", L < .64)) }
        }
    }
}

/** Calcula las muestras en segundo plano para que la primera apertura no se trabe. */
fun warmWheel() { Thread { WheelData.slot }.apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start() }

// ---------- medidas ----------

private class WG(
    @JvmField val W: Float, @JvmField val H: Float, val s: Float, val fs: Float, val k: Float, val nT: Int, val t0: Float, val t1: Float, val ic: Float, val hub: Float,
    val tab: Float, val i1: Float, val o1: Float, val i2: Float, val o2: Float, val rc: Float, @JvmField val w: Float, @JvmField val h: Float, val disc: Float,
    val all: Float, val cx: Float, val cy: Float,
)

private fun wheelGeo(W: Float, H: Float, size: Int, nT: Int, x: Float, y: Float): WG {
    val s = max(.3f, max(.45f, min(1.2f, min(W, H) / 1080f)) * size / 100f)
    val fs = max(10f, 11.5f * s); val k = fs / (11.5f * s)
    val tw = if (nT > 0) max(42f, 30f / s) else 0f
    val b = max(150f, 58f + 92f * k)
    val i = b + (if (nT > 0) tw + 8f else 0f)
    val cw = WheelData.slot * (i + 84f) - 1.6f
    fun u(v: Float) = v * s
    val h = u(min(30f, max(23f, cw * 1.12f)))
    val all = u(i + 84f) + WheelData.longest * h + 6f
    // donde se tocó, pero entera: junto a un borde, las muestras de ese lado quedarían fuera de la pantalla
    val cx = if (W < 2 * all) W / 2 else x.coerceIn(all, W - all)
    val cy = if (H < 2 * all) H / 2 else y.coerceIn(all, H - all)
    return WG(W, H, s, fs, k, nT, u(b), u(b + tw), max(18f, 22f * s), u(58f), u(58f + 46f * k), u(i), u(i + 30f), u(i + 38f), u(i + 75f), u(i + 84f),
        u(cw), h, u(i + 81f), all, cx, cy)
}

/** Las herramientas del anillo. */
private fun AppModel.ring() = wheelTools.filter { id -> Tools.all.any { it.id == id } }.distinct().take(12)

/**
 * El tamaño (%) de la rueda en una ventana de [W] × [H] dp: el elegido o, mientras no se elija uno, el más grande que se ve entero. Si ni al
 * 80 % cabe, el normal: más chica, costaría tocar sus muestras.
 */
fun AppModel.wheelPercent(W: Float, H: Float): Int {
    if (wheelSize != 0) return wheelSize.coerceIn(60, 150)
    val n = ring().size
    return (100 downTo 80).firstOrNull { 2 * wheelGeo(W, H, it, n, 0f, 0f).all <= min(W, H) } ?: 100
}

private val TABS = listOf(Triple("sw", "MUESTRAS", 166f), Triple("hsl", "HSL", 132f), Triple("rgb", "RGB", 100f), Triple("pick", "", 66f))

private class Lay(var d: Int, var t0: Long)
private class Press(val id: Long, val x0: Float, val y0: Float, val h: Hit, val t0: Long) {
    var rot = false; var a = 0f; var done = false; var sl = false
    val sm = ArrayList<Pair<Long, Float>>()
}
private class Hit(val k: String, val r: Float, val c: Int = -1, val m: String = "", val t: String = "", val j: Int = -1, val i: Int = -1)
private class Ring(val r0: Float, val r1: Float, val v: Float, val f: (Float) -> Int, val t: String)

/** Estado de la rueda mientras está abierta (en el hilo principal). */
private class WheelState(val m: AppModel, val ax: Float, val ay: Float) {
    var now = 0L
    var rot = 0f
    var vr = 0f
    var lt = 0L
    var mode = m.wheelMode.let { if (it in listOf("sw", "hsl", "rgb")) it else "sw" }
    val old = m.color
    var hsl = hslOf(m.color, null)
    val ui = Lay(1, -1)
    val sw = Lay(if (mode == "sw") 1 else -1, if (mode == "sw") -1 else -1_000_000_000)
    val sl = Lay(if (mode == "sw") -1 else 1, if (mode == "sw") -1_000_000_000 else -1)
    var slMode = mode
    var closing = false
    var finished = false
    var tp = -1
    var th = -1
    var pz: FloatArray? = null
    var p: Press? = null
    val ptrs = LinkedHashMap<Long, Offset>()
    var fillFrom = -1
    var fillT0 = 0L
    var pkT0 = -1L
    var W = 0f
    var H = 0f
    lateinit var g: WG

    val tools get() = m.ring()
    val size get() = m.wheelPercent(W, H)
    fun regeo() { g = wheelGeo(W, H, size, tools.size, ax, ay) }
    /** La ventana mide [w] × [h] dp: se sabe antes del primer dibujo y del primer toque. */
    fun fit(w: Float, h: Float) { W = w; H = h; regeo() }

    fun tick(t: Long) {
        now = t
        if (ui.t0 < 0) { ui.t0 = t; if (sw.t0 == -1L) sw.t0 = t; if (sl.t0 == -1L) sl.t0 = t }
        val dt = min(50L, t - (if (lt == 0L) t else lt)).toFloat(); lt = t
        if (vr != 0f && p == null) { rot += vr * dt; vr *= exp(-dt / 330f); if (abs(vr) < 4e-5f) vr = 0f }
        val pr = p
        // mantener presionado un color: queda como color secundario
        if (pr != null && !pr.rot && !pr.done && pr.h.c >= 0 && t - pr.t0 >= 480) {
            pr.done = true; m.setBg(pr.h.c); m.say("Color secundario"); pkT0 = t
        }
        if (closing && !busy()) finished = true
    }

    private fun busy(): Boolean {
        fun b(l: Lay, o: Float, c: Float): Boolean { val lim = if (l.d > 0) o else c; return now - l.t0 < lim + 30 }
        return b(ui, 330f, 240f) || b(sw, WheelData.mO, WheelData.mC) || b(sl, 330f, 270f) || fillFrom >= 0 || (pkT0 >= 0 && now - pkT0 < 340)
    }

    fun close() {
        if (closing) return
        closing = true; p = null; vr = 0f
        for (l in listOf(ui, sw, sl)) if (l.d > 0) { l.d = -1; l.t0 = now }
    }

    fun switchMode(md: String) {
        if (md == mode) return
        val was = mode; mode = md; m.wheelMode = md; vr = 0f; hsl = hslOf(m.color, hsl)
        if (md == "sw") { sl.d = -1; sl.t0 = now; sw.d = 1; sw.t0 = now + 130 }
        else { if (was == "sw") { sw.d = -1; sw.t0 = now }; sl.d = 1; slMode = md; sl.t0 = now + (if (was == "sw") 130 else 0) }
    }

    fun pick(c: Int) {
        val prev = m.color
        if (prev != c) { m.setColor(c); m.addRecent(c); fillFrom = prev; fillT0 = now; hsl = hslOf(c, hsl) }
        pkT0 = now
    }

    fun inner(): List<Triple<Float, Float, Int>> {
        val dg = (PI / 180).toFloat()
        val pc = PAL.take(24)
        val rc = (listOf(0xFFFFFF, 0x000000) + m.recent.filter { it != 0xFFFFFF && it != 0x000000 }).take(10)
        val sg = min(9.6f * dg, 240f * dg / max(1, pc.size))
        val out = ArrayList<Triple<Float, Float, Int>>()
        var a = -135f * dg
        for (c in pc) { out.add(Triple(a, a + sg, c)); a += sg }
        a = -150f * dg
        for (c in rc) { out.add(Triple(a - 9.6f * dg, a, c)); a -= 9.6f * dg }
        return out
    }

    private fun inA(a: Float, a0: Float, a1: Float) = norm(a - a0) <= norm(a1 - a0)

    fun rings(md: String): List<Ring> {
        val s = g.s
        val r = listOf(g.rc + 6 * s to g.rc + 50 * s, g.i2 to g.o2, g.i1 to g.o1)
        return if (md == "hsl") {
            val (h, sa, l) = Triple(hsl[0], hsl[1], hsl[2])
            listOf(Ring(r[0].first, r[0].second, h / 360f, { v -> hslHex(v * 360f, 1f, .5f) }, "H ${h.roundToInt()}°"),
                Ring(r[1].first, r[1].second, sa, { v -> hslHex(h, v, l) }, "S ${(sa * 100).roundToInt()} %"),
                Ring(r[2].first, r[2].second, l, { v -> hslHex(h, sa, v) }, "L ${(l * 100).roundToInt()} %"))
        } else {
            val c = rgbOf(m.color)
            listOf("R", "G", "B").mapIndexed { i, k ->
                Ring(r[i].first, r[i].second, c[i] / 255f, { v -> val q = c.copyOf(); q[i] = (v * 255).roundToInt(); rgbInt(q[0], q[1], q[2]) }, "$k ${c[i]}")
            }
        }
    }

    fun slSet(i: Int, v: Float) {
        if (mode == "hsl") { if (i == 0) hsl[0] = v * 360f else hsl[i] = v; m.setColor(hslHex(hsl[0], hsl[1], hsl[2])) }
        else { val c = rgbOf(m.color); c[i] = (v * 255).roundToInt(); m.setColor(rgbInt(c[0], c[1], c[2])) }
    }

    fun hit(px: Float, py: Float): Hit {
        val s = g.s; val dx = px - g.cx; val dy = py - g.cy; val r = hypot(dx, dy)
        if (hypot(dx - 36 * s, dy + 36 * s) <= max(14f, 17 * s)) return Hit("old", r)
        if (r <= g.hub) return Hit("hub", r)
        val tl = tools
        if (g.nT > 0 && r >= g.t0 - 2 * s && r <= g.t1 + 3 * s) {
            val n = tl.size; val sg = TAU / n
            val j = (floor(norm(atan2(dy, dx) + PI.toFloat() / 2 + sg / 2) / sg).toInt()) % n
            return Hit("tool", r, t = tl[j], j = j)
        }
        if (r < g.i1 - 6 * s) {
            for ((md, _, dgr) in TABS) {
                val an = dgr * PI.toFloat() / 180
                if (hypot(dx - cos(an) * g.tab, dy - sin(an) * g.tab) <= max(22f, 26 * g.k * s)) return Hit("tab", r, m = md)
            }
            return Hit("in", r)
        }
        if (sw.d > 0) {
            val a = norm(atan2(dy, dx) - rot)
            if (r >= g.i1 && r <= g.o1) { for (q in inner()) if (inA(a, q.first, q.second)) return Hit("sw", r, c = q.third); return Hit("ring", r) }
            if (r >= g.i2 && r <= g.o2) { for (q in WheelData.gr) if (inA(a, q.a0, q.a1)) return Hit("sw", r, c = q.c); return Hit("ring", r) }
            if (r >= g.rc) for (col in WheelData.cols) {
                val d = a - col.a; val al = r * cos(d); val pe = r * sin(d)
                if (al >= g.rc && abs(pe) <= g.w / 2 + 1) { val k = floor((al - g.rc) / g.h).toInt(); if (k < col.sw.size) return Hit("sw", r, c = col.sw[k].c) }
            }
        } else if (sl.d > 0) {
            val R = rings(mode)
            for (i in 0 until 3) if (r >= R[i].r0 - 8 * s && r <= R[i].r1 + 8 * s) return Hit("sl", r, i = i)
        }
        return Hit(if (r < g.disc) "ring" else "out", r)
    }

    private fun tap(h: Hit) {
        when (h.k) {
            "hub", "out" -> close()
            "old" -> pick(old)
            "tab" -> if (h.m == "pick") { close(); m.selectTool("gotero"); m.say("Cuentagotas") } else switchMode(h.m)
            "tool" -> { close(); m.selectTool(h.t); m.say(Tools.def(h.t).name) }
            "sw" -> pick(h.c)
        }
    }

    private fun ang(x: Float, y: Float) = atan2(y - g.cy, x - g.cx)
    private fun slDrag(x: Float, y: Float) {
        val pr = p ?: return
        var rel = ((deg(ang(x, y)) - 120f) % 360f + 360f) % 360f
        if (rel > 300f) rel = if (rel > 330f) 0f else 300f
        slSet(pr.h.i, rel / 300f)
    }

    fun down(id: Long, x: Float, y: Float) {
        if (closing) return
        ptrs[id] = Offset(x, y)
        if (ptrs.size == 2) {
            if (p?.sl == true) m.addRecent(m.color)
            p = null; tp = -1; vr = 0f
            val (a, b) = ptrs.values.take(2)
            pz = floatArrayOf(max(30f, hypot(a.x - b.x, a.y - b.y)), size.toFloat())
            return
        }
        if (ptrs.size > 2 || p != null || pz != null) return
        val h = hit(x, y); vr = 0f
        val pr = Press(id, x, y, h, now); pr.a = ang(x, y); pr.sm.add(now to rot)
        p = pr
        if (h.k == "sl") { pr.sl = true; slDrag(x, y); return }
        if (h.k == "tool") { tp = h.j; return }
    }

    fun move(id: Long, x: Float, y: Float) {
        if (ptrs.containsKey(id)) ptrs[id] = Offset(x, y)
        val z = pz
        if (z != null) {
            if (ptrs.size >= 2) {
                val (a, b) = ptrs.values.take(2)
                val by = hypot(a.x - b.x, a.y - b.y) / z[0]
                val v = ((z[1] * by / 5f).roundToInt() * 5).coerceIn(60, 150)
                // apoyar dos dedos sin separarlos no es elegir un tamaño
                if (v != size && (m.wheelSize != 0 || abs(by - 1f) > .04f)) { m.wheelSize = v; regeo() }
            }
            return
        }
        val pr = p ?: return
        if (pr.id != id) return
        if (pr.sl) { slDrag(x, y); return }
        if (!pr.rot && mode == "sw" && pr.h.k != "tool" && pr.h.r >= g.i1 - 14 * g.s && hypot(x - pr.x0, y - pr.y0) > 9) { pr.rot = true; pr.a = ang(x, y) }
        if (!pr.rot) return
        val a = ang(x, y)
        var d = a - pr.a
        if (d > PI) d -= TAU else if (d < -PI) d += TAU
        pr.a = a; rot += d
        pr.sm.add(now to rot)
        while (pr.sm.size > 2 && now - pr.sm[0].first > 80) pr.sm.removeAt(0)
    }

    fun hover(x: Float, y: Float) {
        if (closing || p != null) return
        val h = hit(x, y)
        th = if (h.k == "tool") h.j else -1
    }

    fun up(id: Long, x: Float, y: Float, canceled: Boolean) {
        ptrs.remove(id)
        if (pz != null) { if (ptrs.size < 2) pz = null; return }
        val pr = p ?: return
        if (pr.id != id) return
        p = null; tp = -1
        if (canceled) return
        if (pr.sl) { m.addRecent(m.color); return }
        if (pr.h.k == "tool") { val h2 = hit(x, y); if (h2.k == "tool" && h2.j == pr.h.j && !pr.done) tap(pr.h); return }
        if (pr.rot) {
            val a = pr.sm.first(); val b = pr.sm.last()
            if (b.first > a.first && now - b.first < 70) { vr = (b.second - a.second) / (b.first - a.first); lt = 0L }
            return
        }
        if (!pr.done) tap(pr.h)
    }

    // ---------- dibujo ----------

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.MONOSPACE }
    private val path = android.graphics.Path()
    private val oval = RectF()
    private val icons = HashMap<String, android.graphics.Path>()

    private fun col(c: Int, a: Float) = (((a.coerceIn(0f, 1f) * 255).roundToInt()) shl 24) or (c and 0xFFFFFF)
    private fun fillC(c: Int, a: Float) { fill.shader = null; fill.color = col(c, a) }

    private fun arc(r0: Float, r1: Float, a0: Float, a1: Float) {
        path.reset()
        oval.set(-r1, -r1, r1, r1); path.arcTo(oval, deg(a0), deg(a1 - a0), true)
        val r = max(0f, r0); oval.set(-r, -r, r, r); path.arcTo(oval, deg(a1), deg(a0 - a1), false)
        path.close()
    }

    private fun txt(c: android.graphics.Canvas, t: String, x: Float, y: Float, p: Paint) = c.drawText(t, x, y - (p.ascent() + p.descent()) / 2, p)

    fun draw(c: android.graphics.Canvas) {
        val g = g
        val tu = (now - ui.t0).toFloat()
        val bp: Float; val ba: Float
        if (ui.d > 0) { bp = eo(cl(tu / 130f)); ba = if (tu < 0) 0f else 1f } else { bp = 1 - ei(cl((tu - 40) / 150f)); ba = 1 - cl((tu - 150) / 50f) }
        c.save(); c.translate(g.cx, g.cy)
        if (ba > 0f) {
            val r = g.hub + (g.disc - g.hub) * bp; val e = r + 22 * g.s
            fill.shader = RadialGradient(0f, 0f, e, intArrayOf(col(0, .4f * ba), col(0, .4f * ba), 0), floatArrayOf(0f, r / e, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(0f, 0f, e, fill)
            fillC(0x18191D, .95f * ba); c.drawCircle(0f, 0f, r, fill)
        }
        c.restore()
        drawSw(c, g); drawSl(c, g); drawUi(c, g)
    }

    private fun drawSw(c: android.graphics.Canvas, g: WG) {
        val t = (now - sw.t0).toFloat(); val op = sw.d > 0
        if (!op && t > WheelData.mC + 20 || op && t < 0) return
        val rp: Float; val ra: Float
        if (op) { rp = eo(cl(t / 120f)); ra = cl(t / 60f) } else { rp = 1 - ei(cl((t - 40) / 150f)); ra = 1 - cl((t - 130) / 60f) }
        val s = g.s
        fun rr(r: Float) = g.hub + (r - g.hub) * rp
        val fs = min(8.6f * s, g.w / 2.5f); val lab = fs >= 5f; val sel = m.color
        val still = if (op) t > WheelData.mO else t <= 0
        val pk = if (pkT0 >= 0 && now - pkT0 < 320) sin(PI.toFloat() * (now - pkT0) / 320f) else 0f
        // el elegido: primero una muestra de columna, luego los anillos
        var hl: (() -> Unit)? = null; var hp = 9
        fun H(pr: Int, f: () -> Unit) { if (still && pr < hp) { hl = f; hp = pr } }
        c.save(); c.translate(g.cx, g.cy); c.rotate(deg(rot))
        text.textSize = fs
        if (ra > 0f) {
            for ((a0, a1, cc) in inner()) {
                fillC(cc, ra); arc(rr(g.i1), rr(g.o1), a0, a1 + .003f); c.drawPath(path, fill)
                if (cc == sel) H(if (PAL.contains(cc)) 2 else 3) { ringHl(c, g, g.i1, g.o1, a0, a1, cc, pk) }
            }
            for (q in WheelData.gr) {
                fillC(q.c, ra); arc(rr(g.i2), rr(g.o2), q.a0, q.a1 + .003f); c.drawPath(path, fill)
                if (q.c == sel) H(1) { ringHl(c, g, g.i2, g.o2, q.a0, q.a1, q.c, pk) }
            }
            if (lab && rp >= 1f && ra >= 1f) for (q in WheelData.gr) {
                c.save(); c.rotate(deg((q.a0 + q.a1) / 2 - PI.toFloat() / 2))
                text.color = if (q.dk) col(0xFFFFFF, .72f) else col(0, .55f)
                txt(c, q.t, 0f, (g.i2 + g.o2) / 2, text); c.restore()
            }
        }
        val w2 = g.w / 2; val r0 = g.hub + 4 * s
        for (cl0 in WheelData.cols) {
            c.save(); c.rotate(deg(cl0.a - PI.toFloat() / 2))
            for (pass in 0..1) for (k in cl0.sw.indices) {
                val w = cl0.sw[k]
                val q = if (op) cl((t - w.dO) / w.DO) else cl((t - w.dC) / w.DC)
                val e: Float; val al: Float; val sc: Float
                if (op) { e = eo(q); al = cl(q * 2.5f); sc = .55f + .45f * e } else { e = ei(q); al = 1 - cl((q - .55f) / .45f); sc = 1 - .45f * e }
                if (al <= 0f) continue
                val rf = g.rc + k * g.h; val y = if (op) r0 + (rf - r0) * e else rf + (r0 - rf) * e; val hw = w2 * sc; val hh = g.h * sc
                if (pass == 0) { fillC(0, .3f * al); c.drawRect(-hw - 1, y - 1, hw + 1, y + hh + 1, fill); continue }
                fillC(w.c, al); c.drawRect(-hw, y, hw, y + hh + .6f, fill)
                if (lab && q == (if (op) 1f else 0f)) { text.color = if (w.dk) col(0xFFFFFF, .75f * al) else col(0, .52f * al); txt(c, w.t, 0f, y + hh / 2, text) }
                if (w.c == sel) { val a = cl0.a; H(0) { colHl(c, a, rf, w, hw, hh, pk, lab) } }
            }
            c.restore()
        }
        hl?.invoke()
        c.restore()
    }

    private fun colHl(c: android.graphics.Canvas, a: Float, y: Float, w: WSw, hw: Float, hh: Float, pk: Float, lab: Boolean) {
        val z = 1 + .3f * pk
        c.save(); c.rotate(deg(a - PI.toFloat() / 2)); c.translate(0f, y + hh / 2); c.scale(z, z)
        fillC(0, .45f); c.drawRect(-hw - 3.5f, -hh / 2 - 3.5f, hw + 3.5f, hh / 2 + 3.5f, fill)
        fillC(0xFFFFFF, 1f); c.drawRect(-hw - 2.5f, -hh / 2 - 2.5f, hw + 2.5f, hh / 2 + 2.5f, fill)
        fillC(w.c, 1f); c.drawRect(-hw, -hh / 2, hw, hh / 2, fill)
        if (lab) { text.color = if (w.dk) col(0xFFFFFF, .8f) else col(0, .6f); txt(c, w.t, 0f, 0f, text) }
        c.restore()
    }

    private fun ringHl(c: android.graphics.Canvas, g: WG, r0: Float, r1: Float, a0: Float, a1: Float, cc: Int, pk: Float) {
        val e = 4 * g.s * pk
        stroke.strokeWidth = 2.5f; stroke.color = col(0, .45f); arc(r0 - e - 2, r1 + e + 2, a0 - .004f, a1 + .004f); c.drawPath(path, stroke)
        fillC(cc, 1f); arc(r0 - e, r1 + e, a0, a1); c.drawPath(path, fill)
        stroke.strokeWidth = 2f; stroke.color = col(0xFFFFFF, 1f); c.drawPath(path, stroke)
    }

    private fun drawSl(c: android.graphics.Canvas, g: WG) {
        val t = (now - sl.t0).toFloat(); val op = sl.d > 0
        if (!op && t > 260 || op && t < 0) return
        val rp: Float; val ra: Float; val sp: Float
        if (op) { rp = eo(cl(t / 200f)); ra = cl(t / 90f); sp = eo(cl((t - 30) / 260f)) } else { rp = 1 - ei(cl(t / 170f)); ra = 1 - cl((t - 110) / 60f); sp = 1f }
        val s = g.s
        fun rr(r: Float) = g.hub + (r - g.hub) * rp
        val A0 = 120f * PI.toFloat() / 180; val SW = 300f * PI.toFloat() / 180; val N = 100
        c.save(); c.translate(g.cx, g.cy)
        text.textSize = max(10f, 12 * s)
        for (R in rings(slMode)) {
            val a = rr(R.r0); val b = rr(R.r1); val mid = (a + b) / 2; val cap = (b - a) / 2; val n = max(1, (N * sp).roundToInt())
            for (i in 0 until n) { fillC(R.f((i + .5f) / N), ra); arc(a, b, A0 + SW * i / N, A0 + SW * (i + 1) / N + .004f); c.drawPath(path, fill) }
            fillC(R.f(0f), ra); c.drawCircle(cos(A0) * mid, sin(A0) * mid, cap, fill)
            if (sp >= 1f) { fillC(R.f(1f), ra); c.drawCircle(cos(A0 + SW) * mid, sin(A0 + SW) * mid, cap, fill) }
            if (rp >= 1f) {
                val tw = text.measureText(R.t) + 14 * s; val th = max(16f, 19 * s)
                fillC(0x18191D, .9f * ra); c.drawRoundRect(-tw / 2, mid - th / 2, tw / 2, mid + th / 2, th / 2, th / 2, fill)
                text.color = col(0xFFFFFF, .9f * ra); txt(c, R.t, 0f, mid, text)
            }
            val ka = A0 + SW * R.v * sp; val kx = cos(ka) * mid; val ky = sin(ka) * mid; val kr = cap + 4 * s
            fillC(0, .4f * ra); c.drawCircle(kx, ky + 1.5f, kr + 2.5f, fill)
            fillC(0xFFFFFF, ra); c.drawCircle(kx, ky, kr + 1.5f, fill)
            fillC(R.f(R.v), ra); c.drawCircle(kx, ky, kr - 1.5f, fill)
        }
        c.restore()
    }

    private fun icon(name: String): android.graphics.Path? = icons[name] ?: Ic.path(name)?.asAndroidPath()?.also { icons[name] = it }

    private fun drawUi(c: android.graphics.Canvas, g: WG) {
        val t = (now - ui.t0).toFloat(); val s = g.s
        val p: Float; val a: Float
        if (ui.d > 0) { p = eo(cl(t / 170f)); a = cl((t - 70) / 170f) } else { p = 1 - ei(cl(t / 170f)); a = 1 - cl(t / 70f) }
        c.save(); c.translate(g.cx, g.cy)
        val tl = tools
        if (g.nT > 0 && tl.isNotEmpty()) {
            val n = tl.size; val sg = TAU / n; val a0 = -PI.toFloat() / 2 - sg / 2
            fun rr(r: Float) = g.hub + (r - g.hub) * p
            val r0 = rr(g.t0); val r1 = rr(g.t1); val gp = min(.04f, 1.6f / max(1f, r1)); val mid = (r0 + r1) / 2; val z = g.ic / 24f
            for (j in 0 until n) {
                val tool = tl[j]; val on = m.isActive(tool); val hot = tp == j || th == j
                val q = if (ui.d > 0) eo(cl((t - 60 - j * 14) / 170f)) else a
                val an = a0 + j * sg
                if (q <= 0f) continue
                fillC(if (on) 0x45464E else if (hot) 0x393A41 else 0x2B2C31, q); arc(r0, r1, an + gp, an + sg - gp); c.drawPath(path, fill)
                if (on) {
                    val lw = max(2f, 2.5f * s); stroke.strokeWidth = lw; stroke.color = col(0xFF5A36, q)
                    oval.set(-(r1 - lw / 2), -(r1 - lw / 2), r1 - lw / 2, r1 - lw / 2); c.drawArc(oval, deg(an + gp), deg(sg - 2 * gp), false, stroke)
                }
                val ca = an + sg / 2; val sc = z * (.7f + .3f * q)
                val ip = icon(Tools.def(tool).icon)
                if (ip != null) {
                    c.save(); c.translate(cos(ca) * mid, sin(ca) * mid); c.scale(sc, sc); c.translate(-12f, -12f)
                    stroke.strokeWidth = 1.8f; stroke.color = if (on || hot) col(0xFFFFFF, q) else col(0xFFFFFF, .7f * q)
                    c.drawPath(ip, stroke); c.restore()
                }
            }
        }
        // centro: el color actual (se llena con el nuevo) y el anterior
        c.save(); val zc = .55f + .45f * p; c.scale(zc, zc)
        val al = cl(p * 1.6f)
        fillC(0, .35f * al); c.drawCircle(0f, 2f, g.hub + 3, fill)
        fillC(0x2B2C31, al); c.drawCircle(0f, 0f, g.hub, fill)
        stroke.strokeWidth = 1f; stroke.color = col(0xFFFFFF, .12f * al); c.drawCircle(0f, 0f, g.hub, stroke)
        val cr = 34 * s
        var base = m.color
        var fq = 1f
        if (fillFrom >= 0) { fq = cl((now - fillT0) / 280f); if (fq < 1f) base = fillFrom else fillFrom = -1 }
        fillC(base, al); c.drawCircle(0f, 0f, cr, fill)
        if (fillFrom >= 0) { fillC(m.color, al); c.drawCircle(0f, 0f, cr * eo(fq), fill) }
        stroke.strokeWidth = 2.5f * s; stroke.color = col(0xFFFFFF, al); c.drawCircle(0f, 0f, cr + 1.25f * s, stroke)
        fillC(0x2B2C31, al); c.drawCircle(36 * s, -36 * s, 14 * s, fill)
        fillC(old, al); c.drawCircle(36 * s, -36 * s, 10 * s, fill)
        stroke.strokeWidth = 2 * s; stroke.color = col(0xFFFFFF, al); c.drawCircle(36 * s, -36 * s, 10 * s, stroke)
        c.restore()
        // texto: herramienta bajo el dedo o el lápiz, tamaño al pellizcar, o el color
        val K = g.k * s
        val tj = if (tp >= 0) tp else th
        val tn = if (tj >= 0) tl.getOrNull(tj) else null
        if (tn != null && pz == null) { text.textSize = g.fs + .5f; text.color = col(0xFFFFFF, .82f * a); txt(c, Tools.def(tn).name, 0f, g.hub + 18 * K, text) }
        else { mono.textSize = g.fs + .5f; mono.color = col(0xFFFFFF, .82f * a); txt(c, if (pz != null) "Tamaño $size %" else Store.hex(m.color).uppercase(), 0f, g.hub + 18 * K, mono) }
        text.textSize = g.fs
        for ((md, lb, dgr) in TABS) {
            val an = dgr * PI.toFloat() / 180; val x = cos(an) * g.tab; val y = sin(an) * g.tab
            if (md == "pick") {
                val ip = icon("picker") ?: continue
                val k = 20 * K / 24
                c.save(); c.translate(x - 10 * K, y - 10 * K); c.scale(k, k)
                stroke.strokeWidth = 1.9f; stroke.color = col(0xFFFFFF, .8f * a); c.drawPath(ip, stroke); c.restore()
                continue
            }
            val on = mode == md; val tw = text.measureText(lb)
            if (on) { fillC(0xFFFFFF, .16f * a); c.drawRoundRect(x - tw / 2 - 7 * K, y - 12 * K, x + tw / 2 + 7 * K, y + 12 * K, 7 * K, 7 * K, fill) }
            text.color = if (on) col(0xFFFFFF, a) else col(0xFFFFFF, .6f * a)
            txt(c, lb, x, y, text)
        }
        if (sw.d > 0) {
            val q = cl((now - sw.t0 - 150) / 170f)
            if (q > 0f) { text.textSize = g.fs; text.color = col(0xFFFFFF, .75f * a * q); txt(c, "Paleta básica", 0f, -(g.hub + 26 * K), text) }
        }
        c.restore()
    }
}

/** La rueda de color, a pantalla completa, centrada (si cabe) donde se tocó con cuatro dedos. [at]: px de la ventana. */
@Composable
fun ColorWheel(m: AppModel, at: Offset) {
    val dens = LocalDensity.current.density
    val st = remember { WheelState(m, at.x / dens, at.y / dens) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { t -> st.tick(t); frame = t }
            if (st.finished) { m.wheelAt = null; break }
        }
    }
    Canvas(Modifier.fillMaxSize().onSizeChanged { st.fit(it.width / dens, it.height / dens) }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val ev = awaitPointerEvent()
                for (ch in ev.changes) {
                    val x = ch.position.x / dens; val y = ch.position.y / dens; val id = ch.id.value
                    when {
                        ch.changedToDown() -> { st.down(id, x, y); ch.consume() }
                        ch.changedToUp() -> { st.up(id, x, y, false); ch.consume() }
                        ch.pressed && ch.positionChanged() -> { st.move(id, x, y); ch.consume() }
                        !ch.pressed && ev.type == PointerEventType.Move && ch.type != PointerType.Touch -> st.hover(x, y)
                    }
                }
            }
        }
    }) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            nc.save(); nc.scale(dens, dens)
            st.draw(nc)
            nc.restore()
        }
    }
}
