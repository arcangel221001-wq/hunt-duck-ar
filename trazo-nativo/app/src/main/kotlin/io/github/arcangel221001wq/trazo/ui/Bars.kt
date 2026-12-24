package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Curves
import io.github.arcangel221001wq.trazo.Gradients
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Una barra flotante (pastilla) para las opciones de la herramienta, y al final [end] (ver [Options]). */
@Composable
fun FloatBar(modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Options(modifier.padding(8.dp).shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.bar)
        .border(1.dp, Th.ln, RoundedCornerShape(16.dp)), 6.dp, end, content)
}

/** Opciones en una fila, con [v] de margen arriba y abajo: si no caben, se deslizan; [end] (descartar, «Listo») queda siempre a la vista. */
@Composable
fun Options(modifier: Modifier, v: Dp, end: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Row(modifier.padding(vertical = v), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f, fill = false).slides().padding(start = 8.dp, end = if (end == null) 8.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        if (end != null) Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) { end() }
    }
}

/** Anota con [put] qué parte del lienzo tapa. */
private fun Modifier.covering(put: (Rect) -> Unit) = onGloballyPositioned { put(it.boundsInRoot().translate(-StageBox.x, -StageBox.y)) }

/** Botón de las barras de opciones: ícono arriba y texto abajo. */
@Composable
fun BarBtn(icon: String, label: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent)
        .tap(enabled, onClick).padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, size = 21.dp, color = if (!enabled) Th.mu.copy(alpha = .4f) else if (on) Th.ac else Th.ink)
        Txt(label, size = 11.5.sp, color = if (on) Th.ac else Th.mu)
    }
}

/** Debajo de la barra de arriba: el modo de la herramienta (selección, transformar, licuar) o el nombre del ajuste. */
@Composable
fun ContextTop(m: AppModel, modifier: Modifier = Modifier) {
    val s = m.studio
    when (m.tool) {
        "select" -> FloatBar(modifier) {
            for ((k, ic, label) in listOf(Triple("auto", "selauto", "Automática"), Triple("free", "free", "Mano alzada"),
                Triple("rect", "mrect", "Rectángulo"), Triple("ellipse", "mell", "Elipse"))) {
                BarBtn(ic, label, on = s.selKind == k) { s.setSelKind(k) }
            }
            if (s.selKind == "auto") { Sep(); Txt("Umbral ${s.selThreshold.roundToInt()} %", Modifier.padding(horizontal = 8.dp), size = 13.sp, color = Th.mu) }
        }
        "transform" -> if (s.xfQuad != null) FloatBar(modifier.covering { s.modeBar = it }) {
            for ((k, label) in listOf("free" to "Libre", "uniform" to "Uniforme", "distort" to "Distorsionar")) {
                Box(Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(if (s.xfMode == k) Th.hi else Color.Transparent)
                    .tap { s.setXfMode(k) }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Txt(label, color = if (s.xfMode == k) Th.ac else Th.ink, weight = FontWeight.SemiBold)
                }
            }
        }
        "liquify" -> if (s.liqReady) FloatBar(modifier) {
            val b = s.liq
            for (k in LiquifyMode.entries) BarBtn(if (k == LiquifyMode.RESTORE) "hist" else k.key, k.label, on = b.mode == k) { s.setLiquify(s.liq.copy(mode = k)) }
            if (b.mode == LiquifyMode.TWIRL) { Sep(); BarBtn("flip", "Al revés", on = b.reverse) { s.setLiquify(s.liq.copy(reverse = !s.liq.reverse)) } }
        }
        "adjust" -> {
            val k = s.adjKind ?: return
            val txt = if (k in s.sliderKinds) "${k.label} · ${(s.adjAmount * 100).roundToInt()} %" else k.label
            Pill(txt, modifier.padding(top = 8.dp))
        }
    }
}

/** Abajo: acciones de la selección, de transformar y de licuar, o los controles del ajuste. */
@Composable
fun ContextBottom(m: AppModel, modifier: Modifier = Modifier) {
    val s = m.studio
    when (m.tool) {
        "select" -> Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            if (s.featherOpen && s.hasSel) FloatBar {
                Txt("Desvanecer", Modifier.padding(horizontal = 6.dp), weight = FontWeight.SemiBold)
                HSlider(s.feather / 100f, Modifier.width(240.dp)) { v, end -> s.featherTo(v * 100f, end); if (end) s.featherOpen = false }
                Txt("${s.feather.roundToInt()} px", Modifier.widthIn(min = 52.dp), size = 13.sp)
            }
            FloatBar {
                BarBtn("plus", "Añadir", on = s.selOp == SelMode.ADD) { s.selOp = if (s.selOp == SelMode.ADD) SelMode.REPLACE else SelMode.ADD }
                BarBtn("minus", "Quitar", on = s.selOp == SelMode.SUBTRACT) { s.selOp = if (s.selOp == SelMode.SUBTRACT) SelMode.REPLACE else SelMode.SUBTRACT }
                BarBtn("invert", "Invertir") { s.invertSel() }
                BarBtn("grid4", "Todo") { s.selAll() }
                Sep()
                BarBtn("copy", "Copiar y pegar", enabled = s.hasSel) { s.copyPaste() }
                BarBtn("feather", "Desvanecer", on = s.featherOpen, enabled = s.hasSel) { s.feather = 0f; s.featherOpen = !s.featherOpen }
                BarBtn("bucket", "Rellenar", enabled = s.hasSel) { s.fillSel() }
                BarBtn("close", "Deseleccionar", enabled = s.hasSel || s.selPts.isNotEmpty()) { s.deselect() }
            }
        }
        "transform" -> if (s.xfQuad != null) FloatBar(modifier.covering { s.actionBar = it }, end = {
            Sep()
            IconBtn("close", size = 42.dp) { s.transformFinish(false); m.selectTool("paint") }
            Btn("Listo", icon = "check", pri = true) { m.selectTool("paint") }
        }) {
            BarBtn("flip", "Reflejar H") { s.flipX() }
            BarBtn("flipv", "Reflejar V") { s.flipY() }
            BarBtn("rot45", "Girar 45°") { s.rotate(45f) }
            BarBtn("fit", "Ajustar") { s.fitXf() }
            BarBtn("blur", if (s.xfSmooth) "Bilineal" else "Vecino", on = s.xfSmooth) { s.setXfSmooth(!s.xfSmooth) }
            BarBtn("reset", "Restablecer") { s.resetXf() }
        }
        "liquify" -> if (s.liqReady) FloatBar(modifier, end = {
            Sep()
            IconBtn("close", size = 42.dp) { s.liquifyFinish(false); m.selectTool("paint") }
            Btn("Listo", icon = "check", pri = true) { m.selectTool("paint") }
        }) {
            LabeledSlider("Tamaño", liqToV(s.liq.size), fmtSize(s.liq.size), Modifier.padding(start = 6.dp).testTag("liq-size"), width = 150.dp) { v, end ->
                s.sizeLiquify(vToLiq(v), end)
            }
            LabeledSlider("Fuerza", s.liq.strength, "${(s.liq.strength * 100).roundToInt()} %", Modifier.padding(start = 10.dp).testTag("liq-force"), width = 120.dp) { v, _ ->
                s.setLiquify(s.liq.copy(strength = v.coerceIn(.01f, 1f)))
            }
            BarBtn("reset", "Restablecer") { s.liquifyReset() }
        }
        "adjust" -> {
            val k = s.adjKind ?: return
            AdjustPanel(m, k, modifier)
        }
    }
}

/** El ancho de los controles de un ajuste. */
internal val ADJUST_W = 640.dp

@Composable
private fun AdjustPanel(m: AppModel, k: AdjKind, modifier: Modifier) {
    val s = m.studio
    @Suppress("UNUSED_VARIABLE") val tick = s.adjTick
    Column(modifier.padding(8.dp).widthIn(max = ADJUST_W).shadow(10.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.bar)
        .border(1.dp, Th.ln, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (k) {
            AdjKind.HSB -> {
                Slider2("Tono", (s.hsb[0] + 180f) / 360f, "${s.hsb[0].roundToInt()}°", track = HUE_TRACK) { s.hsb[0] = it * 360f - 180f; s.adjustUpdate() }
                Slider2("Saturación", (s.hsb[1] + 1f) / 2f, "${(s.hsb[1] * 100).roundToInt()} %", track = listOf(Color(0xFF8A8A8A), Color(0xFFFF3B30))) { s.hsb[1] = it * 2f - 1f; s.adjustUpdate() }
                Slider2("Brillo", (s.hsb[2] + 1f) / 2f, "${(s.hsb[2] * 100).roundToInt()} %", track = listOf(Color.Black, Color.White)) { s.hsb[2] = it * 2f - 1f; s.adjustUpdate() }
            }
            AdjKind.BALANCE -> {
                Seg(listOf("0" to "Sombras", "1" to "Medios tonos", "2" to "Luces"), "${s.balanceRange}") { s.balanceRange = it.toInt() }
                val b = s.balance[s.balanceRange]
                Slider2("Cian · Rojo", (b[0] + 1f) / 2f, "${(b[0] * 100).roundToInt()}", track = listOf(Color(0xFF19C6D6), Color(0xFFE8463A))) { b[0] = it * 2f - 1f; s.adjustUpdate() }
                Slider2("Magenta · Verde", (b[1] + 1f) / 2f, "${(b[1] * 100).roundToInt()}", track = listOf(Color(0xFFD63AB8), Color(0xFF3CC45A))) { b[1] = it * 2f - 1f; s.adjustUpdate() }
                Slider2("Amarillo · Azul", (b[2] + 1f) / 2f, "${(b[2] * 100).roundToInt()}", track = listOf(Color(0xFFF2CF2E), Color(0xFF3A6FE8))) { b[2] = it * 2f - 1f; s.adjustUpdate() }
            }
            AdjKind.CURVES -> {
                Seg(listOf("3" to "General", "0" to "Rojo", "1" to "Verde", "2" to "Azul"), "${s.curveCh}") { s.curveCh = it.toInt() }
                CurveEditor(m)
            }
            AdjKind.GRADIENT -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Gradients.all.forEachIndexed { i, (name, cs) ->
                        Column(Modifier.tap { s.gradient = i; s.adjustUpdate() }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(64.dp, 26.dp).clip(RoundedCornerShape(6.dp)).background(Brush.horizontalGradient(cs.map { rgbColor(it) }))
                                .border(2.dp, if (s.gradient == i) Th.ac else Th.ln, RoundedCornerShape(6.dp)))
                            Txt(name, size = 11.sp, color = Th.mu)
                        }
                    }
                }
                Slider2("Intensidad", s.adjAmount, "${(s.adjAmount * 100).roundToInt()} %") { s.adjAmount = it; s.adjustUpdate() }
            }
            else -> {
                if (k != AdjKind.INVERT) Slider2(if (k == AdjKind.OPACITY) "Opacidad" else "Intensidad", s.adjAmount, "${(s.adjAmount * 100).roundToInt()} %") { s.adjAmount = it; s.adjustUpdate() }
                if (k == AdjKind.MOTION) Slider2("Ángulo", (s.motionAngle + 180f) / 360f, "${s.motionAngle.roundToInt()}°") { s.motionAngle = it * 360f - 180f; s.adjustUpdate() }
                if (k == AdjKind.NOISE) Slider2("Tamaño", (s.noiseScale - 1f) / 7f, "${s.noiseScale.roundToInt()} px") { s.noiseScale = 1f + it * 7f; s.adjustUpdate() }
                if (k in s.sliderKinds) Para("También puedes deslizar el dedo o el lápiz a los lados sobre el lienzo.", size = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f))
            Btn("Cancelar") { s.adjustFinish(false); m.selectTool("paint") }
            Btn("Aplicar", icon = "check", pri = true) { m.selectTool("paint") }
        }
    }
}

private val HUE_TRACK = List(7) { i -> rgbColor(rgbOf(((i * 60f) + 180f) % 360f, 1f, 1f)) }

@Composable
private fun Slider2(label: String, v: Float, text: String, track: List<Color>? = null, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(label, Modifier.width(130.dp), size = 13.5.sp, color = Th.mu, fit = true)
        HSlider(v, Modifier.weight(1f), track = track) { x, _ -> onChange(x) }
        Txt(text, Modifier.widthIn(min = 52.dp), size = 13.5.sp)
    }
}

/** Curvas: tocar agrega un punto, arrastrar lo mueve, mantener lo quita (los extremos quedan). */
@Composable
private fun CurveEditor(m: AppModel) {
    val s = m.studio
    var drag by remember { mutableIntStateOf(-1) }
    val ch = s.curveCh
    val pts = s.curves[ch]
    val col = when (ch) { 0 -> Color(0xFFFF5A5A); 1 -> Color(0xFF4CD07A); 2 -> Color(0xFF4F8BFF); else -> Th.ink }
    Canvas(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp)).background(Th.st)
        .pointerInput(ch) {
            detectTapGestures(
                onTap = { p ->
                    val x = (p.x / size.width).coerceIn(0f, 1f); val y = 1f - (p.y / size.height).coerceIn(0f, 1f)
                    if (pts.none { kotlin.math.abs(it.first - x) < .04f }) { pts.add(x to y); pts.sortBy { it.first }; s.adjustUpdate() }
                },
                onLongPress = { p ->
                    val i = nearest(pts, p.x / size.width, 1f - p.y / size.height)
                    if (i > 0 && i < pts.size - 1) { pts.removeAt(i); s.adjustUpdate() }
                },
            )
        }
        .pointerInput(ch) {
            detectDragGestures(
                onDragStart = { p -> drag = nearest(pts, p.x / size.width, 1f - p.y / size.height) },
                onDrag = { c, _ ->
                    val i = drag
                    if (i in pts.indices) {
                        // los extremos no se mueven de lado, y los demás quedan entre sus vecinos (si hay lugar)
                        val lo = if (i == 0) 1f else pts[i - 1].first + .01f
                        val hi = if (i == pts.size - 1) 0f else pts[i + 1].first - .01f
                        val x = if (lo > hi) pts[i].first else (c.position.x / size.width).coerceIn(lo, hi)
                        pts[i] = x to (1f - c.position.y / size.height).coerceIn(0f, 1f)
                        s.adjustUpdate()
                    }
                },
                onDragEnd = { drag = -1 },
                onDragCancel = { drag = -1 },
            )
        }) {
        @Suppress("UNUSED_EXPRESSION") s.adjTick
        for (i in 1..3) {
            drawLine(Th.ln, Offset(size.width * i / 4, 0f), Offset(size.width * i / 4, size.height), 1f)
            drawLine(Th.ln, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4), 1f)
        }
        val p = Path()
        val sorted = pts.sortedBy { it.first }
        for (k in 0..100) {
            val x = k / 100f
            val y = Curves.eval(sorted, x).coerceIn(0f, 1f)
            if (k == 0) p.moveTo(0f, size.height * (1 - y)) else p.lineTo(size.width * x, size.height * (1 - y))
        }
        drawPath(p, col, style = Stroke(2.5f * density))
        for (q in sorted) {
            drawCircle(Color.White, 6f * density, Offset(size.width * q.first, size.height * (1 - q.second)))
            drawCircle(col, 6f * density, Offset(size.width * q.first, size.height * (1 - q.second)), style = Stroke(2f * density))
        }
    }
}

private fun nearest(pts: List<Pair<Float, Float>>, x: Float, y: Float): Int {
    var best = -1; var bd = .12f
    pts.forEachIndexed { i, q -> val d = hypot(q.first - x, q.second - y); if (d < bd) { bd = d; best = i } }
    return best
}
