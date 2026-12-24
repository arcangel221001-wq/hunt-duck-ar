package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/** Los colores de la versión web. */
object Th {
    /** Interfaz clara (Preferencias): los colores se leen del estado, así todo se vuelve a pintar al cambiarla. */
    var light by androidx.compose.runtime.mutableStateOf(false)
    val bg get() = if (light) Color(0xFFECECEF) else Color(0xFF232428)
    val pn get() = if (light) Color(0xFFF8F8FA) else Color(0xFF2D2E33)
    val ln get() = if (light) Color(0xFFD5D6DB) else Color(0xFF3D3E45)
    val hi get() = if (light) Color(0xFFE3E4E8) else Color(0xFF393A41)
    val ink get() = if (light) Color(0xFF1F2024) else Color(0xFFEEEEF1)
    val mu get() = if (light) Color(0xFF6B6C73) else Color(0xFFA6A7AE)
    val ac = Color(0xFFFF5A36)
    val st get() = if (light) Color(0xFFD9DADF) else Color(0xFF17181B)
    /** Barras sobre el lienzo (un poco transparentes). */
    val bar get() = if (light) Color(0xF0F4F4F6) else Color(0xEE1C1D21)
    val blue = Color(0xFF3B85FF)
    val r10 = RoundedCornerShape(10.dp)
    val r8 = RoundedCornerShape(8.dp)
}

fun rgbColor(c: Int) = Color(0xFF000000 or (c.toLong() and 0xFFFFFF))

/**
 * Un texto de [lines] renglones; si no cabe, se corta con «…». Con [fit] (los nombres de botones y ajustes, para la letra grande) antes
 * usa dos renglones, si son varias palabras, y se achica un poco.
 */
@Composable
fun Txt(
    text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = Th.ink, weight: FontWeight = FontWeight.Normal,
    lines: Int = 1, fit: Boolean = false, align: TextAlign = TextAlign.Unspecified,
) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontWeight = weight, lineHeight = size * 1.3f, textAlign = align),
        maxLines = if (fit && ' ' in text) maxOf(2, lines) else lines, overflow = TextOverflow.Ellipsis, autoSize = if (fit) Shrink(size) else null)
}

/** El tamaño [top], o si no cabe el que quepa, hasta el 60 %. */
private data class Shrink(val top: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        for (k in 20 downTo 13) {
            val r = performLayout(constraints, text, top * (k / 20f))
            if (!r.isLineEllipsized(r.lineCount - 1)) return top * (k / 20f)
        }
        return top * .6f
    }
}

/** Un párrafo: ocupa los renglones que le hagan falta (un [Txt] se corta con «…»). */
@Composable
fun Para(text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = Th.mu) =
    Txt(text, modifier, size, color, lines = Int.MAX_VALUE)

/** Tocar sin el efecto de onda (no hay Material). */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(enabled = enabled, interactionSource = null, indication = null, onClick = onClick)

/**
 * Si no cabe a lo ancho (media pantalla, la letra grande), se desliza a los lados y se desvanece en el borde por donde sigue; si cabe, no
 * se mete con los toques.
 */
@Composable
fun Modifier.slides(): Modifier {
    val at = rememberScrollState()
    val long = at.maxValue in 1 until Int.MAX_VALUE
    return layout { row, c ->
        // dentro de otra fila que ya se desliza hay lugar de sobra
        val p = row.measure(if (c.hasBoundedWidth) c else c.copy(maxWidth = row.maxIntrinsicWidth(c.maxHeight).coerceAtLeast(c.minWidth)))
        layout(p.width, p.height) { p.place(0, 0) }
    }.then(if (long) Modifier.fadeEnds(at) else Modifier).horizontalScroll(at, enabled = long)
}

private fun Modifier.fadeEnds(at: ScrollState) = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val w = 28.dp.toPx(); val r = size.width
    fun fade(x: Float, from: Float, to: Float) =
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), from, to), Offset(x, 0f), Size(w, size.height), blendMode = BlendMode.DstIn)
    if (at.value > 0) fade(0f, 0f, w)
    if (at.value < at.maxValue) fade(r - w, r, r - w)
}

/** Controles en una fila, centrados a lo alto; los que no caben pasan a la de abajo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Line(
    modifier: Modifier = Modifier, gap: Dp = 8.dp, align: Alignment.Horizontal = Alignment.Start,
    vertical: Alignment.Vertical = Alignment.CenterVertically, content: @Composable () -> Unit,
) = FlowRow(modifier, Arrangement.spacedBy(gap, align), Arrangement.spacedBy(gap), itemVerticalAlignment = vertical) { content() }

/** Botón con texto y/o ícono, como .ob de la web. */
@Composable
fun Btn(
    text: String? = null, icon: String? = null, modifier: Modifier = Modifier, on: Boolean = false, pri: Boolean = false,
    enabled: Boolean = true, height: Dp = 38.dp, onClick: () -> Unit,
) {
    val bg = when { pri -> Th.ac; on -> Th.ink; else -> Th.hi }
    val fg = when { pri -> Color.White; on -> Th.st; else -> Th.ink }
    Row(
        modifier.alpha(if (enabled) 1f else .38f).heightIn(min = height).clip(Th.r10).background(bg).tap(enabled, onClick)
            .padding(horizontal = if (text == null) 8.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, size = 19.dp, color = fg)
        if (text != null) Txt(text, color = fg, weight = FontWeight.SemiBold)
    }
}

/** Botón de solo ícono (barras y paneles). */
@Composable
fun IconBtn(
    icon: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, size: Dp = 40.dp, iconSize: Dp = 22.dp,
    tint: Color = Th.ink, onClick: () -> Unit,
) {
    Box(
        modifier.size(size).alpha(if (enabled) 1f else .32f).clip(Th.r10).background(if (on) Th.hi else Color.Transparent)
            .then(if (on) Modifier.border(1.5.dp, Th.ac, Th.r10) else Modifier).tap(enabled, onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, size = iconSize, color = tint) }
}

@Composable
fun Sep(vertical: Boolean = true) {
    if (vertical) Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(26.dp).background(Th.ln))
    else Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
}

/**
 * Deslizador horizontal (0..1). [onChange] recibe el valor y si es el final del gesto. Tocar salta al punto;
 * arrastrar mueve sin saltos.
 */
@Composable
fun HSlider(
    value: Float, modifier: Modifier = Modifier, enabled: Boolean = true, center: Boolean = false, track: List<Color>? = null,
    onChange: (Float, Boolean) -> Unit,
) {
    val cb by rememberUpdatedState(onChange)
    Canvas(
        modifier.height(30.dp).alpha(if (enabled) 1f else .35f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val d = awaitFirstDown()
                val pad = 11.dp.toPx()
                fun v(x: Float) = ((x - pad) / maxOf(1f, size.width - 2 * pad)).coerceIn(0f, 1f)
                cb(v(d.position.x), false)
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    if (!c.pressed) { cb(v(c.position.x), true); break }
                    if (c.positionChange() != Offset.Zero) { c.consume(); cb(v(c.position.x), false) }
                }
            }
        },
    ) {
        val pad = 11.dp.toPx(); val cy = size.height / 2; val tw = size.width - 2 * pad
        val th = 4.dp.toPx()
        val v = value.coerceIn(0f, 1f)
        if (track != null) {
            // pista de color (tono, saturación, balance): se ve hacia dónde va el valor
            val t2 = 6.dp.toPx()
            drawRoundRect(androidx.compose.ui.graphics.Brush.horizontalGradient(track, pad, pad + tw), Offset(pad, cy - t2 / 2), Size(tw, t2), CornerRadius(t2 / 2))
        } else {
            drawRoundRect(Th.ln, Offset(pad, cy - th / 2), Size(tw, th), CornerRadius(th / 2))
            // con centro (valores de −100 a 100) se llena desde la mitad
            val a = if (center) minOf(.5f, v) else 0f
            val b = if (center) maxOf(.5f, v) else v
            drawRoundRect(Th.ac, Offset(pad + tw * a, cy - th / 2), Size(tw * (b - a), th), CornerRadius(th / 2))
            if (center) drawRect(Th.mu, Offset(pad + tw / 2 - 1.dp.toPx() / 2, cy - th * 1.6f), Size(1.dp.toPx(), th * 3.2f))
        }
        val x = pad + tw * v
        drawCircle(Color.Black.copy(alpha = .3f), 9.5.dp.toPx(), Offset(x, cy + 1))
        drawCircle(Th.ink, 8.5.dp.toPx(), Offset(x, cy))
    }
}

/** Deslizador vertical de la barra de herramientas (tamaño y opacidad), lleno desde abajo. */
@Composable
fun VSlider(value: Float, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (Float, Boolean) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    val v0 = rememberUpdatedState(value)
    Canvas(
        modifier.width(30.dp).alpha(if (enabled) 1f else .3f).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val d = awaitFirstDown()
                val h = maxOf(1f, size.height.toFloat())
                var v = v0.value
                var last = d.position.y
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull { it.id == d.id } ?: break
                    if (!c.pressed) { cb(v, true); break }
                    val dy = c.position.y - last
                    last = c.position.y
                    if (dy != 0f) { c.consume(); v = (v - dy / h).coerceIn(0f, 1f); cb(v, false) }
                }
            }
        },
    ) {
        val r = CornerRadius(size.width / 2)
        drawRoundRect(Th.pn, cornerRadius = r)
        val h = size.height * value.coerceIn(0f, 1f)
        drawRoundRect(Th.ink.copy(alpha = .88f), Offset(0f, size.height - h), Size(size.width, h), r)
        drawRoundRect(Th.ln, cornerRadius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
}

/** Interruptor con texto. */
@Composable
fun Toggle(label: String, on: Boolean, modifier: Modifier = Modifier, icon: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = 36.dp).clip(Th.r10).background(if (on) Th.hi else Color.Transparent).border(1.dp, if (on) Th.ac else Th.ln, Th.r10)
            .tap { onChange(!on) }.padding(horizontal = 11.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (icon != null) Icon(icon, size = 18.dp, color = if (on) Th.ac else Th.mu)
        Box(Modifier.size(width = 26.dp, height = 15.dp).clip(RoundedCornerShape(8.dp)).background(if (on) Th.ac else Th.ln)) {
            Box(Modifier.padding(start = if (on) 13.dp else 2.dp, top = 2.dp).size(11.dp).clip(RoundedCornerShape(6.dp)).background(Color.White))
        }
        Txt(label, size = 13.5.sp, lines = 2)
    }
}

/** Control segmentado. */
@Composable
fun Seg(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Line(modifier.clip(Th.r10).background(Th.pn).border(1.dp, Th.ln, Th.r10).padding(3.dp), gap = 2.dp) {
        for ((k, label) in options) {
            val on = k == selected
            Box(Modifier.heightIn(min = 32.dp).clip(Th.r8).background(if (on) Th.hi else Color.Transparent).tap { onSelect(k) }.padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center) { Txt(label, size = 13.5.sp, color = if (on) Th.ink else Th.mu, weight = if (on) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

/** Campo de texto de una línea. */
@Composable
fun Field(
    value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, number: Boolean = false, size: TextUnit = 14.sp,
    onDone: (() -> Unit)? = null,
) {
    BasicTextField(
        value, onChange, modifier.heightIn(min = 36.dp).clip(Th.r8).background(Th.pn).border(1.dp, Th.ln, Th.r8).padding(horizontal = 10.dp, vertical = 9.dp),
        singleLine = true, textStyle = TextStyle(color = Th.ink, fontSize = size), cursorBrush = SolidColor(Th.ac),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }),
    )
}

/** Un deslizador de [width] con etiqueta y valor, para las barras de opciones y los diálogos: si no caben, el que se achica es él. */
@Composable
fun LabeledSlider(
    label: String, value: Float, text: String, modifier: Modifier = Modifier, width: Dp = 130.dp, onChange: (Float, Boolean) -> Unit,
) {
    Layout({
        Txt(label, size = 13.5.sp, color = Th.mu)
        HSlider(value, onChange = onChange)
        Txt(text, Modifier.widthIn(min = 44.dp), size = 13.5.sp)
    }, modifier) { (first, slider, last), c ->
        val gap = 6.dp.roundToPx()
        val free = c.copy(minWidth = 0, minHeight = 0)
        val a = first.measure(free); val b = last.measure(free)
        var w = width.roundToPx()
        if (c.hasBoundedWidth) w = w.coerceAtMost(maxOf(48.dp.roundToPx(), c.maxWidth - a.width - b.width - 2 * gap))
        val s = slider.measure(free.copy(minWidth = w, maxWidth = w))
        val h = maxOf(a.height, s.height, b.height)
        layout(a.width + s.width + b.width + 2 * gap, h) {
            var x = 0
            for (p in listOf(a, s, b)) { p.place(x, Alignment.CenterVertically.align(p.height, h)); x += p.width + gap }
        }
    }
}

/** Un menú desplegable bajo su botón. */
class MenuItem(val label: String, val keys: String = "", val enabled: Boolean = true, val icon: String? = null, val action: () -> Unit)

@Composable
fun DropMenu(items: List<MenuItem?>, onClose: () -> Unit, offset: androidx.compose.ui.unit.IntOffset = androidx.compose.ui.unit.IntOffset(0, 0)) {
    val at = remember(offset) { MenuPosition(offset) }
    Popup(popupPositionProvider = at, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier.widthIn(min = 230.dp, max = 340.dp).clip(Th.r10).background(Th.pn).border(1.dp, Th.ln, Th.r10)
                .verticalScroll(rememberScrollState()).padding(vertical = 5.dp),
        ) {
            for (it in items) {
                if (it == null) { Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln)); continue }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).alpha(if (it.enabled) 1f else .38f)
                        .tap(it.enabled) { onClose(); it.action() }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (it.icon != null) Icon(it.icon, size = 18.dp, color = Th.mu)
                    Txt(it.label, Modifier.weight(1f), lines = 2)
                    if (it.keys.isNotEmpty()) Txt(it.keys, size = 12.sp, color = Th.mu)
                }
            }
        }
    }
}

/** Un menú en [offset] desde su botón, pero sin salirse de la ventana (un botón cerca del borde lo abre hacia adentro). */
private class MenuPosition(private val offset: androidx.compose.ui.unit.IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
    ) = androidx.compose.ui.unit.IntOffset(
        (anchorBounds.left + offset.x).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width)),
        (anchorBounds.top + offset.y).coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)),
    )
}

/** Diálogo con título, contenido y botones. */
@Composable
fun Dlg(title: String, onClose: () -> Unit, width: Dp = 440.dp, actions: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(20.dp).widthIn(max = width).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Th.bg).border(1.dp, Th.ln, RoundedCornerShape(16.dp))
                .padding(PaddingValues(20.dp, 18.dp, 20.dp, 16.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Txt(title, size = 19.sp, weight = FontWeight.Bold)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            Line(Modifier.fillMaxWidth(), align = Alignment.End, vertical = Alignment.Top) { actions() }
        }
    }
}

/** Fondo de cuadros para lo transparente. */
@Composable
fun Checker(modifier: Modifier = Modifier, cell: Dp = 5.dp) {
    Canvas(modifier) {
        val c = cell.toPx()
        drawRect(Color(0xFF7A7B81))
        var y = 0f; var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else c
            while (x < size.width) { drawRect(Color(0xFF5D5E64), Offset(x, y), Size(c, c)); x += 2 * c }
            y += c; row++
        }
    }
}

@Composable
fun Gap(w: Dp = 0.dp, h: Dp = 0.dp) = Spacer(Modifier.size(w, h))

/** Fondo que tapa todo y cierra al tocar fuera. */
@Composable
fun Scrim(onClose: () -> Unit, alpha: Float = .45f, content: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = alpha)).tap(onClick = onClose), contentAlignment = Alignment.Center) { content() }
}
