package io.github.arcangel221001wq.trazo.ui

import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import io.github.arcangel221001wq.trazo.PenButton
import io.github.arcangel221001wq.trazo.PenWindow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/** Los colores de la versión web. */
object Th {
    /** Interfaz clara (Preferencias): los colores se leen del estado, así todo se vuelve a pintar al cambiarla. */
    var light by mutableStateOf(false)
    val bg get() = if (light) Color(0xFFECECEF) else Color(0xFF232428)
    val pn get() = if (light) Color(0xFFF8F8FA) else Color(0xFF2D2E33)
    val ln get() = if (light) Color(0xFFD5D6DB) else Color(0xFF3D3E45)
    val hi get() = if (light) Color(0xFFE3E4E8) else Color(0xFF393A41)
    val ink get() = if (light) Color(0xFF1F2024) else Color(0xFFEEEEF1)
    val mu get() = if (light) Color(0xFF5F6067) else Color(0xFFA6A7AE)
    val ac = Color(0xFFFF5A36)
    /** Lo que va encima del naranja (en blanco no se lee bien). */
    val onAc = Color(0xFF17181B)
    /** Texto o ícono naranja sobre un panel. */
    val acTx get() = if (light) Color(0xFFB93312) else Color(0xFFFF8B6E)
    /** Lo que borra: el fondo de su botón (con letra blanca), y su texto o su ícono sobre un panel. */
    val dan = Color(0xFFC93327)
    val danTx get() = if (light) Color(0xFFB81D42) else Color(0xFFFF8292)
    /** Un interruptor apagado. */
    val off = Color(0xFF7E7F88)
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
    lines: Int = 1, fit: Boolean = false, align: TextAlign = TextAlign.Unspecified, font: FontFamily? = null,
) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = font, lineHeight = size * 1.3f, textAlign = align),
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

// ---------- tocar ----------

/** Un botón. Mientras se aprieta se ve un velo (no hay Material). */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = Veil, enabled = enabled, role = Role.Button, onClick = onClick)

/** Lo mismo, y [touch] dice cuándo está apretado. */
fun Modifier.tap(touch: MutableInteractionSource, enabled: Boolean, onClick: () -> Unit): Modifier =
    clickable(interactionSource = touch, indication = Veil, enabled = enabled, role = Role.Button, onClick = onClick)

/** Un botón que además hace algo al mantenerlo apretado; [holdName] dice qué (para el lector de pantalla). */
fun Modifier.tapHold(holdName: String, onHold: (() -> Unit)?, onClick: () -> Unit): Modifier = combinedClickable(interactionSource = null,
    indication = Veil, role = Role.Button, onLongClickLabel = holdName, onLongClick = onHold, onClick = onClick)

/** Una de varias opciones (una pestaña, un modo, un tamaño): [on], la elegida. */
fun Modifier.pick(on: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit): Modifier =
    selectable(selected = on, interactionSource = null, indication = Veil, role = role, onClick = onClick)

/** Algo que se prende y se apaga. */
fun Modifier.flip(on: Boolean, role: Role = Role.Switch, onChange: (Boolean) -> Unit): Modifier =
    toggleable(value = on, interactionSource = null, indication = Veil, role = role, onValueChange = onChange)

/** Un botón que está prendido: el lector de pantalla lo dice. */
fun Modifier.chosen(on: Boolean): Modifier = if (on) semantics { selected = true } else this

/** Lo que se ve al usar un botón: un velo mientras se aprieta, uno más suave con el lápiz encima, y un borde si se llega con el teclado. */
private object Veil : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = VeilNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class VeilNode(private val from: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private val veil = Animatable(0f)
    private var focused by mutableStateOf(false)

    override fun onAttach() {
        coroutineScope.launch {
            var down = 0; var over = false
            var fade: Job? = null
            from.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> down++
                    is PressInteraction.Release, is PressInteraction.Cancel -> down--
                    is HoverInteraction.Enter -> over = true
                    is HoverInteraction.Exit -> over = false
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                }
                val to = if (down > 0) .17f else if (over) .07f else 0f
                fade?.cancel()
                // sale al momento y se va de a poco: se ve hasta en el toque más corto
                fade = launch { if (to > veil.value) veil.snapTo(to) else veil.animateTo(to, tween(220)) }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = veil.value
        if (a > 0f) drawRect(Th.ink, alpha = a)
        if (focused) {
            // hacia adentro: el borde que tienen algunos botones se pinta encima, y lo taparía
            val w = 2.dp.toPx(); val g = w * 1.5f
            drawRoundRect(Th.ink, Offset(g, g), Size(size.width - 2 * g, size.height - 2 * g), CornerRadius(minOf(7.dp.toPx(), size.minDimension / 2 - g)), Stroke(w))
        }
    }
}

// ---------- el nombre de los botones que solo tienen un dibujo ----------

/** El globo con el nombre de un botón. Hay uno por ventana (ver [HintBox]). */
class Hint {
    internal var text by mutableStateOf<String?>(null)
    internal var at by mutableStateOf(Rect.Zero)
    /** Ya se soltó: queda un momento más, para poder leerlo. */
    internal var leaving by mutableStateOf(false)
    internal var area: LayoutCoordinates? = null

    internal fun show(name: String, of: LayoutCoordinates?) {
        val a = area ?: return
        // un menú es otra ventana: ahí no se puede dibujar
        if (of == null || !of.isAttached || !a.isAttached || of.findRootCoordinates() != a.findRootCoordinates()) return
        at = a.localBoundingBoxOf(of, clipBounds = false); leaving = false; text = name
    }
}

private val LocalHint = staticCompositionLocalOf<Hint?> { null }

/** Una ventana (la app o un diálogo): [content] y, encima, el globo con el nombre del botón que se mantiene apretado. */
@Composable
fun HintBox(content: @Composable () -> Unit) {
    val h = remember { Hint() }
    if (h.leaving) LaunchedEffect(h.text) { delay(1100); h.text = null; h.leaving = false }
    CompositionLocalProvider(LocalHint provides h) {
        Layout({
            Box(propagateMinConstraints = true) { content() }
            h.text?.let { t ->
                Box(Modifier.shadow(12.dp, Th.r10).clip(Th.r10).background(Color(0xFF0E0E10)).border(1.dp, Color.White.copy(alpha = .14f), Th.r10)
                    .padding(horizontal = 12.dp, vertical = 8.dp)) { Txt(t, color = Color.White, lines = 4) }
            }
        }, Modifier.onPlaced { h.area = it }) { ms, c ->
            val all = ms[0].measure(c)
            val edge = 8.dp.roundToPx()
            val tip = ms.getOrNull(1)?.measure(Constraints(maxWidth = (all.width - 2 * edge).coerceIn(0, 300.dp.roundToPx())))
            layout(all.width, all.height) {
                all.place(0, 0)
                if (tip != null) {
                    // arriba del botón (abajo lo tapa el dedo), o debajo si no cabe
                    val r = h.at
                    val up = r.top.roundToInt() - tip.height - edge
                    tip.place((r.center.x - tip.width / 2f).roundToInt().coerceIn(edge, maxOf(edge, all.width - tip.width - edge)),
                        if (up >= edge) up else minOf(r.bottom.roundToInt() + edge, all.height - tip.height - edge), 1f)
                }
            }
        }
    }
}

/**
 * Cómo se llama lo que solo tiene un dibujo: lo dice el lector de pantalla, y sale en un globo al acercarle el S Pen o, con [hold], al
 * mantenerlo apretado (sin usarlo).
 */
@Composable
fun Modifier.hint(name: String, hold: Boolean = true): Modifier {
    val h = LocalHint.current
    val buzz = LocalHapticFeedback.current
    val me = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val named = semantics { contentDescription = name }
    return if (h == null) named else named.onPlaced { me[0] = it }.pointerInput(h, name, hold) {
        awaitPointerEventScope {
            try {
                while (true) {
                    var e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Enter && e.changes.none { it.pressed }) {
                        // el lápiz (o el ratón) encima un momento
                        val left = withTimeoutOrNull(600) { do e = awaitPointerEvent(PointerEventPass.Initial) while (e.hovers) }
                        if (left == null) {
                            h.show(name, me[0])
                            do e = awaitPointerEvent(PointerEventPass.Initial) while (e.hovers)
                            h.text = null
                        }
                    }
                    val d = e.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                    if (d == null || !hold) continue
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        do {
                            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id }
                        } while (c != null && c.pressed && (c.position - d.position).getDistance() <= viewConfiguration.touchSlop)
                    }
                    if (up != null) continue
                    buzz.performHapticFeedback(HapticFeedbackType.LongPress)
                    h.show(name, me[0])
                    // lo que queda del toque ya no aprieta el botón
                    do { e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                    h.leaving = true
                }
            } finally {
                if (h.text == name && !h.leaving) h.text = null
            }
        }
    }
}

private val PointerEvent.hovers get() = type == PointerEventType.Move && changes.none { it.pressed }

// ---------- filas ----------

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

/** Una lista que puede no caber a lo alto: se desliza, y se desvanece en el borde por donde sigue. */
@Composable
fun Modifier.scrolls(): Modifier {
    val at = rememberScrollState()
    return then(if (at.maxValue in 1 until Int.MAX_VALUE) Modifier.fadeEnds(at, tall = true) else Modifier).verticalScroll(at)
}

private fun Modifier.fadeEnds(at: ScrollState, tall: Boolean = false) = fadeEnds(tall, { at.value.toFloat() }, { (at.maxValue - at.value).toFloat() })

/** Lo mismo en una fila que arma solo lo que se ve. */
fun Modifier.fadeEnds(at: LazyListState) = fadeEnds(false, { if (at.firstVisibleItemIndex > 0) Float.MAX_VALUE else at.firstVisibleItemScrollOffset.toFloat() }, {
    val l = at.layoutInfo; val last = l.visibleItemsInfo.lastOrNull()
    if (last == null) 0f else if (last.index < l.totalItemsCount - 1) Float.MAX_VALUE else (last.offset + last.size + l.afterContentPadding - l.viewportEndOffset).toFloat()
})

/** [before] y [after]: cuánto hay (px) más allá de cada borde. */
private fun Modifier.fadeEnds(tall: Boolean, before: () -> Float, after: () -> Float) = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    // en una lista baja, menos; y nunca del todo: lo que asoma del renglón siguiente dice que hay más
    val r = if (tall) size.height else size.width; val w = minOf(28.dp.toPx(), r / 4)
    val veil = listOf(Color.Black.copy(alpha = .12f), Color.Black)
    fun fade(x: Float, from: Float, to: Float) =
        if (tall) drawRect(Brush.verticalGradient(veil, from, to), Offset(0f, x), Size(size.width, w), blendMode = BlendMode.DstIn)
        else drawRect(Brush.horizontalGradient(veil, from, to), Offset(x, 0f), Size(w, size.height), blendMode = BlendMode.DstIn)
    // de a poco: al llegar al final, el último renglón se ve entero
    val a = minOf(w, before()); val b = minOf(w, after())
    if (a > 0f) fade(0f, a - w, a)
    if (b > 0f) fade(r - w, r + w - b, r - b)
}

/**
 * Lo que se trae a la vista (el campo donde se escribe, o lo que se recorre con un teclado) queda fuera de lo que se desvanece. Lo que ya
 * se ve entero no se mueve: si no, la lista no seguiría a un campo del final cuando el teclado la achica.
 */
@OptIn(ExperimentalFoundationApi::class)
class ClearOfFade(private val fade: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (offset >= 0f && offset + size <= containerSize) return 0f
        val gap = minOf(fade, (containerSize - size) / 2).coerceAtLeast(0f)
        val before = offset - gap; val after = offset + size + gap - containerSize
        return when {
            before >= 0f && after <= 0f || before < 0f && after > 0f -> 0f
            abs(before) < abs(after) -> before
            else -> after
        }
    }
}

/** Controles en una fila, centrados a lo alto; los que no caben pasan a la de abajo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Line(
    modifier: Modifier = Modifier, gap: Dp = 8.dp, align: Alignment.Horizontal = Alignment.Start,
    vertical: Alignment.Vertical = Alignment.CenterVertically, content: @Composable () -> Unit,
) = FlowRow(modifier, Arrangement.spacedBy(gap, align), Arrangement.spacedBy(gap), itemVerticalAlignment = vertical) { content() }

/** Los botones del final: [reset], el que deja todo como al empezar, a la izquierda (arriba, si no caben juntos), y los que terminan, a la derecha. */
@Composable
fun EndButtons(reset: @Composable () -> Unit, end: @Composable () -> Unit) {
    Layout({ Box { reset() }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { end() } }, Modifier.fillMaxWidth()) { (first, last), c ->
        val free = c.copy(minWidth = 0, minHeight = 0)
        val a = first.measure(free); val b = last.measure(free); val gap = 8.dp.roundToPx()
        val h = if (a.width == 0 || a.width + gap + b.width <= c.maxWidth) maxOf(a.height, b.height) else a.height + gap + b.height
        layout(c.maxWidth, h) { a.place(0, 0); b.place(c.maxWidth - b.width, h - b.height) }
    }
}

/** Botón con texto y, si hace falta, un ícono: [pri], el principal (naranja); [danger], el que borra (rojo). */
@Composable
fun Btn(
    text: String, icon: String? = null, modifier: Modifier = Modifier, pri: Boolean = false, danger: Boolean = false,
    enabled: Boolean = true, height: Dp = 40.dp, onClick: () -> Unit,
) {
    val fg = when { pri -> Th.onAc; danger -> Color.White; else -> Th.ink }
    Row(
        modifier.alpha(if (enabled) 1f else .38f).heightIn(min = height).clip(Th.r10)
            .background(when { pri -> Th.ac; danger -> Th.dan; else -> Th.hi }).tap(enabled, onClick).padding(horizontal = 14.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, size = 19.dp, color = fg)
        Txt(text, color = fg, weight = FontWeight.SemiBold, fit = true)
    }
}

/** Botón de solo ícono (barras y paneles); [name], cómo se llama (ver [hint]). Prendido, el ícono va en naranja sobre un fondo más claro. */
@Composable
fun IconBtn(
    icon: String, name: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, size: Dp = 40.dp, iconSize: Dp = 22.dp,
    tint: Color = Th.ink, onClick: () -> Unit,
) {
    Box(
        modifier.size(size).alpha(if (enabled) 1f else .38f).clip(Th.r10).background(if (on) Th.hi else Color.Transparent)
            .hint(name).chosen(on).tap(enabled, onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, size = iconSize, color = if (on) Th.acTx else tint) }
}

/** Una casilla: se toca en [size], y el cuadro es más chico. [name] dice de qué es. Con [inverted], sobre un fondo naranja. */
@Composable
fun CheckBox(on: Boolean, name: String, modifier: Modifier = Modifier, size: Dp = 44.dp, inverted: Boolean = false, hold: Boolean = true, onChange: (Boolean) -> Unit) {
    val c = if (inverted) Th.onAc else Th.ac
    Box(modifier.size(size).clip(Th.r10).hint(name, hold).flip(on, Role.Checkbox, onChange), contentAlignment = Alignment.Center) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(if (on) c else Color.Transparent)
            .border(1.5.dp, if (on) c else if (inverted) Th.onAc else Th.mu, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            if (on) Icon("check", size = 18.dp, color = if (inverted) Th.ac else Th.onAc, stroke = 2.6f)
        }
    }
}

/** Una muestra de color para elegir: se toca en [size], y el color se ve en [show] ([round]: en un círculo). */
@Composable
fun Swatch(
    rgb: Int, name: String, modifier: Modifier = Modifier, on: Boolean = false, size: Dp = 44.dp, show: Dp = 32.dp, round: Boolean = false,
    onHold: Pair<String, () -> Unit>? = null, onClick: () -> Unit,
) {
    val shape = if (round) CircleShape else Th.r8
    Box(modifier.size(size).clip(shape).semantics { contentDescription = name }.chosen(on)
        .then(if (onHold == null) Modifier.tap(onClick = onClick) else Modifier.tapHold(onHold.first, onHold.second, onClick)), contentAlignment = Alignment.Center) {
        // el elegido: un borde naranja con un hueco, que se ve sobre cualquier color
        if (on) Box(Modifier.size(minOf(size, show + 8.dp)).border(2.5.dp, Th.ac, shape))
        Box(Modifier.size(if (on && size < show + 8.dp) show - 6.dp else show).colorBox(rgb, shape))
    }
}

/** El color [rgb], con un borde que se marca más si se confunde con el panel (negro en la interfaz oscura, blanco en la clara). */
fun Modifier.colorBox(rgb: Int, shape: Shape): Modifier {
    val a = rgbColor(rgb).luminance() + .05f; val b = Th.pn.luminance() + .05f
    return clip(shape).background(rgbColor(rgb)).border(1.dp, Th.mu.copy(alpha = if (maxOf(a, b) < 1.7f * minOf(a, b)) .85f else .5f), shape)
}

@Composable
fun Sep(vertical: Boolean = true) {
    if (vertical) Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(26.dp).background(Th.ln))
    else Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
}

/** Lo que el lector de pantalla dice de un deslizador, y cómo lo mueve. */
internal fun Modifier.slider(name: String, say: String, value: Float, enabled: Boolean, set: (Float) -> Unit) = semantics {
    if (name.isNotEmpty()) contentDescription = name
    if (say.isNotEmpty()) stateDescription = say
    progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
    if (enabled) setProgress { v -> set(v.coerceIn(0f, 1f)); true } else disabled()
}

/** Sigue el toque [d] (en [at], dónde va) hasta saber si va hacia los lados. No, si va hacia arriba o abajo, o si se levantó antes ([tapped]). */
internal suspend fun AwaitPointerEventScope.sideways(d: PointerInputChange, at: FloatArray, tapped: () -> Unit): Boolean {
    val slop = viewConfiguration.touchSlop
    while (true) {
        val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: return false
        at[0] = c.position.x; at[1] = c.position.y
        if (!c.pressed) { if (!c.isConsumed) tapped(); return false }
        val q = c.position - d.position
        if (c.isConsumed || abs(q.y) > slop && abs(q.y) > abs(q.x)) return false
        if (abs(q.x) > slop) { c.consume(); return true }
    }
}

/** Un deslizador con su nombre y su valor al lado: el lector de pantalla los dice juntos. */
fun Modifier.sliderRow(): Modifier = semantics(mergeDescendants = true) {}

/**
 * Deslizador horizontal (0..1). [onChange] recibe el valor y si es el final del gesto. Tocar salta al punto; arrastrar mueve sin saltos; si
 * el dedo va hacia arriba o hacia abajo es la lista la que se desliza, y el valor no cambia. [name] y [say] (el valor, como se lee) son para
 * el lector de pantalla, si no están escritos al lado (ver [sliderRow]).
 */
@Composable
fun HSlider(
    value: Float, modifier: Modifier = Modifier, enabled: Boolean = true, center: Boolean = false, track: List<Color>? = null,
    name: String = "", say: String = "", height: Dp = 40.dp, onChange: (Float, Boolean) -> Unit,
) {
    val cb by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf(false) }
    Canvas(
        modifier.height(height).alpha(if (enabled) 1f else .38f).slider(name, say, value, enabled) { cb(it, false); cb(it, true) }.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val d = awaitFirstDown()
                val pad = 12.dp.toPx()
                fun v(x: Float) = ((x - pad) / maxOf(1f, size.width - 2 * pad)).coerceIn(0f, 1f)
                // el toque es para el control si va hacia los lados o si el dedo se queda quieto un momento
                val at = floatArrayOf(d.position.x, d.position.y)
                val tapped = { cb(v(at[0]), false); cb(v(at[0]), true) }
                val mine = withTimeoutOrNull(110) { sideways(d, at, tapped) } ?: (abs(at[1] - d.position.y) < 3.dp.toPx() || sideways(d, at, tapped))
                if (!mine) return@awaitEachGesture
                held = true
                try {
                    cb(v(at[0]), false)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                        if (!c.pressed) { cb(v(c.position.x), true); break }
                        if (c.positionChange() != Offset.Zero) { c.consume(); cb(v(c.position.x), false) }
                    }
                } finally { held = false }
            }
        },
    ) {
        val pad = 12.dp.toPx(); val cy = size.height / 2; val tw = size.width - 2 * pad
        val th = 4.dp.toPx()
        val v = value.coerceIn(0f, 1f)
        if (track != null) {
            // pista de color (tono, saturación, balance): se ve hacia dónde va el valor
            val t2 = 8.dp.toPx()
            drawRoundRect(Brush.horizontalGradient(track, pad, pad + tw), Offset(pad, cy - t2 / 2), Size(tw, t2), CornerRadius(t2 / 2))
        } else {
            drawRoundRect(Th.mu.copy(alpha = .4f), Offset(pad, cy - th / 2), Size(tw, th), CornerRadius(th / 2))
            // con centro (valores de −100 a 100) se llena desde la mitad
            val a = if (center) minOf(.5f, v) else 0f
            val b = if (center) maxOf(.5f, v) else v
            drawRoundRect(Th.ac, Offset(pad + tw * a, cy - th / 2), Size(tw * (b - a), th), CornerRadius(th / 2))
            if (center) drawRect(Th.mu, Offset(pad + tw / 2 - 1.dp.toPx() / 2, cy - th * 1.6f), Size(1.dp.toPx(), th * 3.2f))
        }
        val x = pad + tw * v
        if (held) drawCircle(Th.ink.copy(alpha = .2f), 16.dp.toPx(), Offset(x, cy))
        drawCircle(Color.Black.copy(alpha = .3f), 11.dp.toPx(), Offset(x, cy + 1))
        drawCircle(Th.ink, 10.dp.toPx(), Offset(x, cy))
    }
}

/**
 * Deslizador vertical de la barra lateral (tamaño y opacidad), lleno desde abajo: se arrastra desde cualquier punto, y se toca un poco más
 * ancho de lo que se ve. [onHold] avisa cuándo se apoya el dedo y cuándo se levanta.
 */
@Composable
fun VSlider(value: Float, name: String, say: String, modifier: Modifier = Modifier, onHold: (Boolean) -> Unit = {}, onChange: (Float, Boolean) -> Unit) {
    val cb by rememberUpdatedState(onChange)
    val hold by rememberUpdatedState(onHold)
    val v0 = rememberUpdatedState(value)
    Canvas(
        modifier.width(46.dp).hint(name, hold = false).slider("", say, value, true) { cb(it, false); cb(it, true) }.pointerInput(Unit) {
            awaitEachGesture {
                val d = awaitFirstDown()
                val h = maxOf(1f, size.height.toFloat())
                var v = v0.value
                var last = d.position.y
                hold(true)
                try {
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                        if (!c.pressed) { cb(v, true); break }
                        val dy = c.position.y - last
                        last = c.position.y
                        if (dy != 0f) { c.consume(); v = (v - dy / h).coerceIn(0f, 1f); cb(v, false) }
                    }
                } finally { hold(false) }
            }
        },
    ) {
        val w = 30.dp.toPx(); val x = (size.width - w) / 2
        val r = CornerRadius(w / 2)
        drawRoundRect(Th.pn, Offset(x, 0f), Size(w, size.height), r)
        val h = size.height * value.coerceIn(0f, 1f)
        drawRoundRect(Th.ink.copy(alpha = .88f), Offset(x, size.height - h), Size(w, h), r)
        drawRoundRect(Th.mu.copy(alpha = .5f), Offset(x, 0f), Size(w, size.height), r, Stroke(1.dp.toPx()))
    }
}

/** Interruptor con texto. */
@Composable
fun Toggle(label: String, on: Boolean, modifier: Modifier = Modifier, icon: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        modifier.heightIn(min = 40.dp).clip(Th.r10).background(if (on) Th.hi else Color.Transparent).border(1.dp, if (on) Th.ac else Th.ln, Th.r10)
            .flip(on, onChange = onChange).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) Icon(icon, size = 18.dp, color = if (on) Th.acTx else Th.mu)
        Switch(on, 32.dp)
        Txt(label, size = 13.5.sp, lines = 2)
    }
}

/** El dibujo de un interruptor de [width] de ancho (el toque lo maneja la fila). */
@Composable
fun Switch(on: Boolean, width: Dp = 40.dp) {
    val h = width * .6f; val knob = h - 4.dp
    Box(Modifier.size(width, h).clip(CircleShape).background(if (on) Th.ac else Th.off)) {
        Box(Modifier.padding(start = if (on) width - knob - 2.dp else 2.dp, top = 2.dp).size(knob).clip(CircleShape).background(if (on) Th.onAc else Color.White))
    }
}

/** Control segmentado: una opción de varias, la elegida en naranja. Con [font], cada una con su letra. */
@Composable
fun Seg(options: List<Pair<String, String>>, selected: String, modifier: Modifier = Modifier, font: ((String) -> FontFamily)? = null, onSelect: (String) -> Unit) {
    Line(modifier.clip(Th.r10).background(Th.pn).border(1.dp, Th.ln, Th.r10).padding(3.dp).selectableGroup(), gap = 2.dp) {
        for ((k, label) in options) {
            val on = k == selected
            Box(Modifier.widthIn(min = 38.dp).heightIn(min = 36.dp).clip(Th.r8).background(if (on) Th.ac else Color.Transparent).pick(on) { onSelect(k) }.padding(horizontal = 11.dp),
                contentAlignment = Alignment.Center) { Txt(label, size = 13.5.sp, color = if (on) Th.onAc else Th.ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, font = font?.invoke(k)) }
        }
    }
}

/**
 * Campo de texto de una línea; [name] dice qué se escribe (para el lector de pantalla) y [keys], con qué teclado (Ascii: un código). La tecla ✓
 * llama a [onDone] y cierra el teclado. Al entrar en un número, en un código o en un campo [ready] (el que se abre con el teclado a la vista)
 * queda todo elegido: lo que se escribe reemplaza lo que había.
 */
@Composable
fun Field(
    value: String, onChange: (String) -> Unit, name: String, modifier: Modifier = Modifier, keys: KeyboardType = KeyboardType.Text,
    ready: Boolean = false, onDone: (() -> Unit)? = null,
) {
    val touch = remember { MutableInteractionSource() }
    val focused by touch.collectIsFocusedAsState()
    // el texto lo manda [value] (quien usa el campo puede filtrar lo que se escribe); de aquí salen el cursor y lo elegido
    var edit by remember { mutableStateOf(TextFieldValue(value)) }
    var last by remember(value) { mutableStateOf(value) }
    if (ready || keys != KeyboardType.Text) LaunchedEffect(focused) { if (focused) edit = TextFieldValue(value, TextRange(0, value.length)) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    BasicTextField(
        edit.copy(text = value), { edit = it; if (it.text != last) { last = it.text; onChange(it.text) } },
        modifier.semantics { contentDescription = name }.heightIn(min = 40.dp).fieldBox(focused).readyToType(ready),
        singleLine = true, textStyle = TextStyle(color = Th.ink, fontSize = 14.sp), cursorBrush = SolidColor(Th.ac), interactionSource = touch,
        keyboardOptions = KeyboardOptions(
            when (keys) { KeyboardType.Text -> KeyboardCapitalization.Sentences; KeyboardType.Ascii -> KeyboardCapitalization.Characters; else -> KeyboardCapitalization.Unspecified },
            autoCorrectEnabled = if (keys == KeyboardType.Ascii) false else null, keyboardType = keys, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke(); focus.clearFocus(); keyboard?.hide() }),
        // el margen va por dentro: todo el recuadro abre el teclado, no solo el renglón
        decorationBox = { text -> Box(Modifier.padding(horizontal = 11.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) { text() } },
    )
}

/** El campo se abre listo para escribir, con el cursor puesto y el teclado a la vista (sale cuando la ventana del cuadro ya está adelante). */
@Composable
fun Modifier.readyToType(on: Boolean = true): Modifier {
    if (!on) return this
    val me = remember { FocusRequester() }
    val window = LocalWindowInfo.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        withTimeoutOrNull(700) { snapshotFlow { window.isWindowFocused }.first { it } }
        me.requestFocus(); keyboard?.show()
    }
    return focusRequester(me)
}

/** El recuadro de lo que se escribe. */
fun Modifier.fieldBox(focused: Boolean) = clip(Th.r8).background(Th.pn)
    .border(if (focused) 1.5.dp else 1.dp, if (focused) Th.ac else Th.mu.copy(alpha = .55f), Th.r8)

/**
 * Un deslizador de [width] con etiqueta y valor, para las barras de opciones y los diálogos: si no caben, el que se achica es él. [label0]:
 * lo que ocupa la etiqueta por lo menos, para que varios seguidos queden alineados.
 */
@Composable
fun LabeledSlider(
    label: String, value: Float, text: String, modifier: Modifier = Modifier, width: Dp = 130.dp, label0: Dp = 0.dp, onChange: (Float, Boolean) -> Unit,
) {
    Layout({
        Txt(label, Modifier.widthIn(min = label0), size = 13.5.sp, color = Th.mu)
        HSlider(value, onChange = onChange)
        Txt(text, Modifier.widthIn(min = 44.dp), size = 13.5.sp)
    }, modifier.sliderRow()) { (first, slider, last), c ->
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

/** Una opción de un menú; [danger], la que borra (en rojo); [on], la que está elegida. */
class MenuItem(val label: String, val icon: String? = null, val danger: Boolean = false, val on: Boolean = false, val action: () -> Unit)

/** El menú del botón que lo contiene: sale debajo de él. Un null separa grupos. */
@Composable
fun DropMenu(items: List<MenuItem?>, onClose: () -> Unit) = Menu(onClose, Modifier.widthIn(min = 230.dp, max = 340.dp).scrolls().padding(vertical = 5.dp)) {
    for (it in items) {
        if (it == null) { Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln)); continue }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp).chosen(it.on).tap { onClose(); it.action() }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val c = if (it.danger) Th.danTx else if (it.on) Th.acTx else Th.ink
            if (it.icon != null) Icon(it.icon, size = 19.dp, color = if (it.danger || it.on) c else Th.mu)
            Txt(it.label, Modifier.weight(1f), color = c, lines = 2)
            if (it.on) Icon("check", size = 18.dp, color = c)
        }
    }
}

/** Una ventanita pegada al botón que la contiene. Tocar afuera la cierra. */
@Composable
fun Menu(onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val d = LocalDensity.current
    val at = remember(d) { with(d) { MenuPosition(5.dp.roundToPx(), 8.dp.roundToPx()) } }
    Popup(popupPositionProvider = at, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        KeepFullscreen()
        val shape = RoundedCornerShape(14.dp)
        Column(Modifier.shadow(16.dp, shape).clip(shape).background(Th.pn).border(1.dp, Th.ln, shape).then(modifier), content = content)
    }
}

/**
 * Debajo del botón, o arriba si no cabe, alineado con él del lado por el que hay más lugar (centrado, si el botón está en el centro), y sin
 * pegarse a los bordes de la ventana.
 */
internal class MenuPosition(private val gap: Int, private val edge: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val a = anchorBounds; val w = popupContentSize.width; val h = popupContentSize.height
        val side = a.center.x - windowSize.width / 2
        val x = if (abs(side) < windowSize.width / 12) a.center.x - w / 2 else if (side > 0) a.right - w else a.left
        val below = a.bottom + gap; val above = a.top - gap - h
        val y = if (below + h + edge <= windowSize.height || above < edge) below else above
        return IntOffset(x.coerceIn(edge, maxOf(edge, windowSize.width - w - edge)), y.coerceIn(edge, maxOf(edge, windowSize.height - h - edge)))
    }
}

/** Pantalla completa: las barras del sistema están escondidas. */
val LocalFullscreen = staticCompositionLocalOf { false }

/** Por donde pasa lo que hace el lápiz, para que su botón no confunda a nadie: la ventana de cada cuadro también lo usa. */
val LocalPenButton = staticCompositionLocalOf<PenButton?> { null }

/** La ventana de un cuadro o de un menú también esconde las barras del sistema: si no, vuelven mientras está abierta y todo lo de atrás salta. */
@Composable
private fun KeepFullscreen() {
    val view = LocalView.current
    if (LocalFullscreen.current) DisposableEffect(view) {
        val root = view.rootView
        if (Build.VERSION.SDK_INT >= 30) root.windowInsetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        } else @Suppress("DEPRECATION") {
            root.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        onDispose { }
    }
}

/**
 * Diálogo con título, contenido y botones (a la derecha, el principal). Sin [outside], tocar afuera no lo cierra: para no perder por un roce
 * lo que se escribió.
 */
@Composable
fun Dlg(
    title: String, onClose: () -> Unit, width: Dp = 440.dp, outside: Boolean = true, actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = outside)) {
        // con el teclado abierto, la ventana se achica y el contenido se desliza: los botones quedan siempre a la vista (los cuadros de Android,
        // si no, se corren hacia arriba y el teclado los tapa)
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val pen = LocalPenButton.current
        DisposableEffect(window) {
            @Suppress("DEPRECATION") window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            val to = window?.callback
            if (pen != null && to != null) window.callback = PenWindow(to, pen)
            onDispose { }
        }
        KeepFullscreen()
        HintBox {
            Column(
                Modifier.padding(20.dp).widthIn(max = width).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Th.bg).border(1.dp, Th.ln, RoundedCornerShape(16.dp))
                    .semantics { paneTitle = title }.padding(PaddingValues(20.dp, 18.dp, 20.dp, 16.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Txt(title, Modifier.semantics { heading() }, size = 19.sp, weight = FontWeight.Bold, lines = 3)
                Column(Modifier.weight(1f, fill = false).scrolls(), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                Line(Modifier.fillMaxWidth(), align = Alignment.End, vertical = Alignment.Top) { actions() }
            }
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

/** Fondo que tapa todo, sin dejar pasar los toques. */
@Composable
fun Scrim(alpha: Float, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = alpha)).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }, contentAlignment = Alignment.Center) { content() }
}
