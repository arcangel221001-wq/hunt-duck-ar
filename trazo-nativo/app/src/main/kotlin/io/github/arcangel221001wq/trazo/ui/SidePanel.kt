package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Store
import io.github.arcangel221001wq.trazo.engine.Blend
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.LayerInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/** La paleta básica de la versión web. */
val PAL = listOf(0x000000, 0x4a4a52, 0x8a8a92, 0xffffff, 0xe53935, 0xfb8c00, 0xfdd835, 0x43a047, 0x00acc1, 0x1e88e5, 0x5e35b1, 0xd81b60,
    0xf6d5bd, 0xe0a87e, 0xa0623a, 0x5d3a1a)

fun toHsv(c: Int): FloatArray {
    val r = ((c shr 16) and 255) / 255f; val g = ((c shr 8) and 255) / 255f; val b = (c and 255) / 255f
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
    var h = 0f
    if (d > 0f) {
        h = when (mx) { r -> 60f * (((g - b) / d) % 6f); g -> 60f * ((b - r) / d + 2f); else -> 60f * ((r - g) / d + 4f) }
        if (h < 0f) h += 360f
    }
    return floatArrayOf(h, if (mx > 0f) d / mx else 0f, mx)
}

fun fromHsv(h: Float, s: Float, v: Float): Int {
    val c = v * s; val hp = ((h % 360f) + 360f) % 360f / 60f; val x = c * (1 - abs(hp % 2f - 1f)); val m = v - c
    val (r, g, b) = when (hp.toInt()) { 0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x); 3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
    fun q(t: Float) = ((t + m) * 255f).roundToInt().coerceIn(0, 255)
    return (q(r) shl 16) or (q(g) shl 8) or q(b)
}

@Composable
fun SidePanel(m: AppModel, act: Actions) {
    Column(Modifier.width(310.dp).fillMaxHeight().background(Th.bg)) {
        ColorSection(m)
        Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Seg(listOf("layers" to "Capas", "brushes" to "Pinceles"), m.sideTab, Modifier.fillMaxWidth()) { m.sideTab = it }
        }
        if (m.sideTab == "layers") LayersSection(m, Modifier.weight(1f)) else BrushesSection(m, Modifier.weight(1f))
    }
}

// ---------- color ----------

@Composable
fun ColorSection(m: AppModel) {
    val c = m.color
    val hsv = toHsv(c)
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    // si el color cambia desde afuera (rueda, cuentagotas), se toma su tono; en grises se conserva el anterior
    LaunchedEffect(c) { val h = toHsv(c); if (h[1] > .02f && h[2] > .02f) hue = h[0] }
    val sat = hsv[1]; val vv = hsv[2]
    val cb by rememberUpdatedState { s: Float, v: Float, fin: Boolean -> m.setColor(fromHsv(hue, s, v), recentToo = fin) }
    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // color actual, hexadecimal, rueda y plegar
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(34.dp).clip(Th.r8).background(rgbColor(c)).border(2.dp, Color(0xFFF4F4F6), Th.r8).tap { m.colorOpen = !m.colorOpen; m.setPref("colOpen", m.colorOpen) })
            var hx by remember(c) { mutableStateOf(Store.hex(c)) }
            Field(hx, { hx = it.take(7) }, Modifier.weight(1f), onDone = {
                val t = if (hx.startsWith("#")) hx else "#$hx"
                val v = Store.parseHex(t, -1)
                if (v >= 0) m.setColor(v, recentToo = true) else hx = Store.hex(c)
            })
            Btn(icon = "target") { m.openWheel(StageBox.w / 2, StageBox.h / 2) }
            IconBtn(if (m.colorOpen) "up" else "dn", size = 36.dp, iconSize = 18.dp, tint = Th.mu) { m.colorOpen = !m.colorOpen; m.setPref("colOpen", m.colorOpen) }
        }
        if (!m.colorOpen) {
            // plegado: solo las muestras recientes (o la paleta)
            Swatches((if (m.recent.isNotEmpty()) m.recent.toList() else PAL).take(8), c) { m.setColor(it, recentToo = true) }
            return@Column
        }
        // saturación y brillo
        Canvas(Modifier.fillMaxWidth().aspectRatio(2.2f).clip(Th.r10).pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown()
                fun go(p: Offset, fin: Boolean) = cb((p.x / size.width).coerceIn(0f, 1f), 1f - (p.y / size.height).coerceIn(0f, 1f), fin)
                go(d.position, false)
                while (true) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == d.id } ?: break
                    if (!ch.pressed) { go(ch.position, true); break }
                    ch.consume(); go(ch.position, false)
                }
            }
        }) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, rgbColor(fromHsv(hue, 1f, 1f)))))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val p = Offset(sat * size.width, (1f - vv) * size.height)
            drawCircle(Color.Black.copy(alpha = .5f), 9.dp.toPx(), p, style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 8.dp.toPx(), p, style = Stroke(2.dp.toPx()))
        }
        // tono
        val hueCb by rememberUpdatedState { h: Float, fin: Boolean ->
            hue = h; m.setColor(fromHsv(h, if (sat < .02f && vv > .02f) 1f else sat, if (vv < .02f) 1f else vv), recentToo = fin)
        }
        Canvas(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(12.dp)).pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown()
                fun go(x: Float, fin: Boolean) = hueCb((x / size.width).coerceIn(0f, 1f) * 360f, fin)
                go(d.position.x, false)
                while (true) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == d.id } ?: break
                    if (!ch.pressed) { go(ch.position.x, true); break }
                    ch.consume(); go(ch.position.x, false)
                }
            }
        }) {
            drawRect(Brush.horizontalGradient((0..6).map { rgbColor(fromHsv(it * 60f, 1f, 1f)) }))
            val x = hue / 360f * size.width
            drawCircle(Color.Black.copy(alpha = .4f), 10.dp.toPx(), Offset(x, size.height / 2), style = Stroke(3.dp.toPx()))
            drawCircle(Color.White, 9.dp.toPx(), Offset(x, size.height / 2), style = Stroke(2.5.dp.toPx()))
        }
        // muestras: paleta y recientes
        Swatches(PAL, c) { m.setColor(it, recentToo = true) }
        if (m.recent.isNotEmpty()) Swatches(m.recent.take(8), c) { m.setColor(it, recentToo = true) }
    }
}

@Composable
fun Swatches(colors: List<Int>, cur: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (row in colors.chunked(8)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (col in row) {
                val on = col == cur
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(rgbColor(col))
                    .border(if (on) 2.5.dp else 1.dp, if (on) Color.White else Color.White.copy(alpha = .12f), RoundedCornerShape(7.dp)).tap { onPick(col) })
            }
        }
    }
}

// ---------- capas ----------

@Composable
fun LayersSection(m: AppModel, modifier: Modifier = Modifier) {
    val d = m.doc ?: return
    val cur = d.layers.getOrNull(d.cur)
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            IconBtn("plus", size = 38.dp) { m.act { it.addLayer() } }
            IconBtn("dup", size = 38.dp) { m.act { it.duplicateLayer() } }
            IconBtn("merge", size = 38.dp, enabled = d.cur > 0) { m.act { it.mergeDown() } }
            IconBtn("up", size = 38.dp, enabled = d.cur < d.layers.size - 1) { val i = d.cur; m.act { it.moveLayer(i, i + 1) } }
            IconBtn("dn", size = 38.dp, enabled = d.cur > 0) { val i = d.cur; m.act { it.moveLayer(i, i - 1) } }
            IconBtn("clear", size = 38.dp) { m.act { it.clearLayer() } }
            IconBtn("trash", size = 38.dp, enabled = d.layers.size > 1) { m.act { it.deleteLayer() } }
        }
        Gap(h = 6.dp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(d.layers.reversed(), key = { it.id }) { l -> LayerRow(m, l, l.id == cur?.id) }
        }
        if (cur != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
            LayerProps(m, cur)
        }
    }
}

@Composable
fun LayerRow(m: AppModel, l: LayerInfo, on: Boolean) {
    Row(Modifier.fillMaxWidth().height(56.dp).clip(Th.r10).background(if (on) Th.hi else Color.Transparent)
        .border(2.dp, if (on) Th.ac else Color.Transparent, Th.r10)
        .pointerInput(l.id) {
            detectTapGestures(
                onTap = { val i = m.doc?.layers?.indexOfFirst { it.id == l.id } ?: -1; if (i >= 0) m.act { it.selectLayer(i) } },
                onLongPress = { m.renameLayerId = l.id; m.dialog = "renameLayer" })
        }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        IconBtn(if (l.visible) "eye" else "eyeoff", size = 34.dp, iconSize = 18.dp, tint = if (l.visible) Th.ink else Th.mu) {
            m.act { it.setProps(l.id) { x -> x.visible = !x.visible } }
        }
        Box(Modifier.size(52.dp, 40.dp).clip(RoundedCornerShape(5.dp))) {
            Checker(Modifier.fillMaxSize())
            m.thumbs[l.id]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Column(Modifier.weight(1f)) {
            Txt(l.name, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = if (l.visible) Th.ink else Th.mu)
            val sub = (if (l.blend != Blend.NORMAL) l.blend.label + " · " else "") + "${(l.opacity * 100).roundToInt()} %"
            Txt(sub, size = 12.sp, color = Th.mu)
        }
        if (l.clip) Icon("clip", size = 16.dp, color = Th.mu)
        if (l.lockAlpha) Icon("lock", size = 16.dp, color = Th.mu)
        if (l.hasMask) Icon("mask", size = 16.dp, color = if (l.maskOn) Th.mu else Th.ln)
    }
}

@Composable
fun LayerProps(m: AppModel, l: LayerInfo) {
    var dragOp by remember(l.id) { mutableStateOf<Float?>(null) }
    val op = dragOp ?: l.opacity
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("Opacidad", size = 13.5.sp, color = Th.mu)
            HSlider(op, Modifier.weight(1f)) { v, fin ->
                dragOp = if (fin) null else v
                m.act { it.setProps(l.id, fin) { x -> x.opacity = v } }
            }
            Txt("${(op * 100).roundToInt()} %", Modifier.width(44.dp), size = 13.5.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            var open by remember { mutableStateOf(false) }
            val dy = with(LocalDensity.current) { 40.dp.roundToPx() }
            Box(Modifier.weight(1f)) {
                Btn(l.blend.label, icon = "chev", modifier = Modifier.fillMaxWidth()) { open = true }
                if (open) DropMenu(Blend.entries.map { b -> MenuItem((if (b == l.blend) "✓ " else "") + b.label) { m.act { it.setProps(l.id) { x -> x.blend = b } } } },
                    { open = false }, IntOffset(0, dy))
            }
            IconBtn("lock", on = l.lockAlpha, size = 38.dp) { m.act { it.setProps(l.id) { x -> x.lockAlpha = !x.lockAlpha } } }
            IconBtn("clip", on = l.clip, size = 38.dp, enabled = (m.doc?.layers?.indexOfFirst { it.id == l.id } ?: 0) > 0) {
                m.act { it.setProps(l.id) { x -> x.clip = !x.clip } }
            }
        }
    }
}

// ---------- pinceles ----------

@Composable
fun BrushesSection(m: AppModel, modifier: Modifier = Modifier) {
    val id = if (Brushes.isBrush(m.tool)) m.tool else m.lastBrush
    val b = m.brush[id]
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in Brushes.all.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (bd in row) {
                val on = bd.id == id
                Row(Modifier.weight(1f).height(42.dp).clip(Th.r10).background(if (on) Th.hi else Th.pn).border(1.5.dp, if (on) Th.ac else Th.ln, Th.r10)
                    .tap { m.selectTool(bd.id) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(io.github.arcangel221001wq.trazo.Tools.def(bd.id).icon, size = 18.dp)
                    Txt(bd.name, size = 13.5.sp)
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
        if (b == null) return@Column
        Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
        Txt(Brushes.def(id).name, weight = FontWeight.Bold)
        @Composable
        fun S(label: String, v: Float, txt: String, set: (Float) -> Unit) {
            Column {
                Row { Txt(label, Modifier.weight(1f), size = 13.5.sp, color = Th.mu); Txt(txt, size = 13.5.sp) }
                HSlider(v, Modifier.fillMaxWidth()) { x, _ -> set(x) }
            }
        }
        S("Tamaño", sizeToV(b.size), fmtSize(b.size)) { v -> m.setBrush(id) { it.size = vToSize(v) } }
        S("Opacidad", b.opacity, "${(b.opacity * 100).roundToInt()} %") { v -> m.setBrush(id) { it.opacity = v } }
        S("Dureza", b.hardness, "${(b.hardness * 100).roundToInt()} %") { v -> m.setBrush(id) { it.hardness = v } }
        S("Flujo", b.flow, "${(b.flow * 100).roundToInt()} %") { v -> m.setBrush(id) { it.flow = v } }
        S("Estabilización", b.smoothing / 100f, "${b.smoothing.roundToInt()}") { v -> m.setBrush(id) { it.smoothing = v * 100f } }
        S("Separación", (b.spacing / .5f).coerceIn(0f, 1f), "${(b.spacing * 100).roundToInt()} %") { v -> m.setBrush(id) { it.spacing = (v * .5f).coerceAtLeast(.01f) } }
        S("Tamaño mínimo", b.minSize, "${(b.minSize * 100).roundToInt()} %") { v -> m.setBrush(id) { it.minSize = v } }
        S("Variación", b.jitter, "${(b.jitter * 100).roundToInt()} %") { v -> m.setBrush(id) { it.jitter = v } }
        Toggle("La presión cambia el tamaño", b.pressureSize) { on -> m.setBrush(id) { it.pressureSize = on } }
        Toggle("La presión cambia la opacidad", b.pressureOpacity) { on -> m.setBrush(id) { it.pressureOpacity = on } }
        Btn("Restablecer este pincel", icon = "undo") { m.resetBrush(id) }
        Gap(h = 10.dp)
    }
}

@Suppress("unused")
private val keepTap: (Modifier) -> Modifier = { it.tap { } }
