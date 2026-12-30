package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.PanelPlace
import io.github.arcangel221001wq.trazo.Screen
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------- paneles fijos: Pinceles, Color y Capas a la vista mientras se dibuja ----------
//
// Mientras no se mueven, van uno debajo del otro en una columna al costado contrario a la barra lateral y se reparten
// el alto. Arrastrar el título mueve el panel (se pega a los costados, a la barra lateral y a los otros paneles); la
// franja de abajo cambia el tamaño: las esquinas el ancho y el alto, el medio solo el alto. Todo en dp, desde la
// esquina de arriba a la izquierda del lienzo.

/** El ancho de los paneles en la columna del costado. */
val DOCK_W = 350.dp
internal const val PANEL_TOP = 56f      // debajo de la barra de arriba
internal const val PANEL_BOTTOM = 60f   // lo que la columna deja libre abajo (las barras de abajo y el zoom)
internal const val PANEL_HEAD = 56f     // el título: de ahí se arrastra, y plegado solo se ve eso
internal const val PANEL_FOOT = 24f     // la franja de abajo, para cambiar el tamaño
internal const val PANEL_MIN_W = 280f
internal const val PANEL_MAX_W = 720f
internal const val SIDE_W = 58f         // la barra lateral
internal const val SNAP = 16f           // a esta distancia un borde se pega
private const val BARS_MIN_W = 220f     // entre los paneles, las barras necesitan al menos esto

/** Un panel fijo en la pantalla. */
data class PanelBox(val x: Float, val y: Float, val w: Float, val h: Float) {
    val r: Float get() = x + w
    val b: Float get() = y + h
}

/** El alto que le gusta a cada panel, con su título y la franja de abajo. */
fun prefPanelH(p: String, layers: Int): Float = when (p) {
    "colors" -> 480f
    "layers" -> (PANEL_HEAD + 62f * layers + 70f + PANEL_FOOT).coerceIn(280f, 620f)
    else -> 460f
}

/** El color necesita más alto (por el disco); las listas se deslizan. */
fun minPanelH(p: String): Float = if (p == "colors") 300f else 200f

private fun cl(v: Float, lo: Float, hi: Float) = max(lo, min(v, hi))

/**
 * El alto de cada panel de la columna en [avail]: el que le gusta, si entran todos; si no, cada uno su mínimo y lo
 * que sobra repartido según lo que le falta. Los plegados ([folded]) solo ocupan su título.
 */
fun dockHeights(pinned: List<String>, folded: Set<String>, avail: Float, layers: Int): Map<String, Float> {
    val open = pinned.filter { it !in folded }
    val room = avail - 8f * (pinned.size - 1).coerceAtLeast(0) - PANEL_HEAD * (pinned.size - open.size)
    val out = HashMap<String, Float>()
    for (p in pinned) if (p in folded) out[p] = PANEL_HEAD
    if (open.isEmpty()) return out
    fun pref(p: String) = prefPanelH(p, layers)
    fun mn(p: String) = min(minPanelH(p), pref(p))
    val prefSum = open.fold(0f) { a, p -> a + pref(p) }
    val minSum = open.fold(0f) { a, p -> a + mn(p) }
    when {
        prefSum <= room -> open.forEach { out[it] = pref(it) }
        minSum >= room -> open.forEach { out[it] = max(120f, room * mn(it) / minSum) }
        else -> {
            val extra = room - minSum; val want = prefSum - minSum
            open.forEach { out[it] = mn(it) + extra * (pref(it) - mn(it)) / want }
        }
    }
    return out
}

/**
 * Dónde va cada panel fijo en un lienzo de [w] × [h]: los que se movieron ([places]), donde se dejaron (dentro de la
 * pantalla); los demás, en la columna del costado ([dockLeft]: el izquierdo, con la barra lateral a la derecha).
 */
fun layoutPanels(pinned: List<String>, folded: Set<String>, places: Map<String, PanelPlace>, w: Float, h: Float, dockLeft: Boolean, layers: Int): Map<String, PanelBox> {
    val out = LinkedHashMap<String, PanelBox>()
    if (w <= 0f || h <= 0f) return out
    val auto = pinned.filter { it !in places }
    if (auto.isNotEmpty()) {
        val hs = dockHeights(auto, folded, h - PANEL_TOP - PANEL_BOTTOM, layers)
        // en una ventana angosta, sin tapar la barra lateral mientras se pueda
        val pw = min(DOCK_W.value, min(max(PANEL_MIN_W, w - 16f - SIDE_W), w - 16f))
        val x = if (dockLeft) 8f else w - 8f - pw
        var y = PANEL_TOP
        for (p in auto) { val ph = hs[p] ?: PANEL_HEAD; out[p] = PanelBox(x, y, pw, ph); y += ph + 8f }
    }
    for (p in pinned) {
        val pl = places[p] ?: continue
        out[p] = fitBox(PanelBox(pl.x(w), pl.y, pl.w, pl.h), p in folded, w, h, minPanelH(p))
    }
    return out
}

/** Que el panel entre en la pantalla (al girar la tableta, por ejemplo). Plegado solo ocupa su título. */
fun fitBox(b: PanelBox, fold: Boolean, w: Float, h: Float, minH: Float): PanelBox {
    val maxW = max(120f, w - 16f)
    val pw = cl(b.w, min(PANEL_MIN_W, maxW), min(PANEL_MAX_W, maxW))
    val maxH = max(PANEL_HEAD, h - PANEL_TOP - 4f)
    val ph = if (fold) PANEL_HEAD else cl(b.h, min(minH, maxH), maxH)
    return PanelBox(cl(b.x, 0f, w - pw), cl(b.y, PANEL_TOP - 4f, h - 4f - ph), pw, ph)
}

/** Con el teclado abierto ([keys]: cuánto tapa de abajo), el panel donde se escribe sube y, si aun así no entra, se achica. */
fun aboveKeys(b: PanelBox, h: Float, keys: Float): PanelBox {
    val end = h - keys - 4f
    if (keys <= 0f || b.b <= end) return b
    val ph = min(b.h, max(PANEL_HEAD, end - PANEL_TOP + 4f))
    return PanelBox(b.x, max(PANEL_TOP - 4f, end - ph), b.w, ph)
}

/** Los bordes a los que se pega un panel: los costados, la barra lateral y los bordes de los otros paneles. */
private class Guides(others: Collection<PanelBox>, w: Float, h: Float, sideLeft: Boolean) {
    val left = arrayListOf(8f).apply { if (sideLeft) add(SIDE_W + 8f); others.forEach { add(it.x); add(it.r + 8f) } }
    val right = arrayListOf(w - 8f).apply { if (!sideLeft) add(w - SIDE_W - 8f); others.forEach { add(it.r); add(it.x - 8f) } }
    val top = arrayListOf(PANEL_TOP).apply { others.forEach { add(it.y); add(it.b + 8f) } }
    // abajo se pega a donde termina la columna (más abajo quedan el zoom y las barras de abajo)
    val bottom = arrayListOf(h - PANEL_BOTTOM).apply { others.forEach { add(it.b); add(it.y - 8f) } }
}

private fun near(v: Float, ts: List<Float>): Float? = ts.minByOrNull { abs(it - v) }?.takeIf { abs(it - v) <= SNAP }

private fun closer(a: Float?, b: Float?): Float = when {
    a != null && (b == null || abs(a) <= abs(b)) -> a
    b != null -> b
    else -> 0f
}

/** Mover el panel [start] ([dx], [dy]): se pega a los costados y a los otros paneles, y no sale de la pantalla. */
fun moveBox(start: PanelBox, dx: Float, dy: Float, others: Collection<PanelBox>, w: Float, h: Float, sideLeft: Boolean): PanelBox {
    val g = Guides(others, w, h, sideLeft)
    var x = start.x + dx; var y = start.y + dy
    x += closer(near(x, g.left)?.minus(x), near(x + start.w, g.right)?.minus(x + start.w))
    y += closer(near(y, g.top)?.minus(y), near(y + start.h, g.bottom)?.minus(y + start.h))
    return PanelBox(cl(x, 0f, w - start.w), cl(y, PANEL_TOP - 4f, h - 4f - start.h), start.w, start.h)
}

/**
 * Cambiar el tamaño de [start] desde la esquina de abajo a la izquierda ([handle] -1), el borde de abajo (0) o la
 * esquina de abajo a la derecha (1). Los bordes que se mueven se pegan como al mover.
 */
fun resizeBox(start: PanelBox, dx: Float, dy: Float, handle: Int, others: Collection<PanelBox>, w: Float, h: Float, sideLeft: Boolean, minH: Float): PanelBox {
    val g = Guides(others, w, h, sideLeft)
    val maxW = max(120f, min(PANEL_MAX_W, w - 16f))
    val minW = min(PANEL_MIN_W, maxW)
    var x = start.x; var r = start.r
    if (handle < 0) x = cl((start.x + dx).let { near(it, g.left) ?: it }, max(0f, start.r - maxW), start.r - minW)
    if (handle > 0) r = cl((start.r + dx).let { near(it, g.right) ?: it }, start.x + minW, min(w, start.x + maxW))
    val maxB = h - 4f
    val b = cl((start.b + dy).let { near(it, g.bottom) ?: it }, min(start.y + minH, maxB), maxB)
    return PanelBox(x, start.y, r - x, b - start.y)
}

/** Cuánto entran los paneles desde cada costado: los que tocan ese costado (o la barra lateral). Los del medio no cuentan. */
fun panelReach(boxes: Collection<PanelBox>, w: Float, sideLeft: Boolean): Pair<Float, Float> {
    var l = 0f; var r = 0f
    val lb = 8f + (if (sideLeft) SIDE_W else 0f) + 24f
    val rb = 8f + (if (!sideLeft) SIDE_W else 0f) + 24f
    for (b in boxes) {
        if (b.x <= lb) l = max(l, b.r + 8f)
        else if (w - b.r <= rb) r = max(r, w - b.x + 8f)
    }
    return l to r
}

/** Dónde va cada panel fijo ahora (nada si no hay, o la interfaz está oculta). */
fun panelBoxes(m: AppModel): Map<String, PanelBox> {
    val s = m.studio
    val d = m.doc
    if (s.pinned.isEmpty() || s.hideUi || d == null || m.screen != Screen.CANVAS) return emptyMap()
    return layoutPanels(s.pinned.toList(), s.folded.toSet(), s.places.toMap(), s.areaW, s.roomH, s.rightHand, d.layers.size)
}

/**
 * Lo que los paneles abiertos tapan de cada costado: el lienzo se ajusta y las barras se centran en lo que queda. Si no queda lugar (media
 * pantalla, o un panel a cada lado), nada: el lienzo y las barras usan todo el ancho, y las barras van encima de los paneles.
 */
fun panelReach(m: AppModel): Pair<Float, Float>? {
    val s = m.studio
    return panelReach(panelBoxes(m).filterKeys { it !in s.folded }.values, s.areaW, !s.rightHand).takeIf { (l, r) -> l + r == 0f || s.areaW - l - r >= BARS_MIN_W }
}

/** Fijar el panel [p] (queda siempre a la vista) y, si está fijo, plegarlo o desplegarlo. */
@Composable
internal fun PinBtns(m: AppModel, p: String, width: Dp = 40.dp) {
    val s = m.studio
    val pinned = p in s.pinned
    if (pinned) {
        val fold = p in s.folded
        IconBtn(if (fold) "chev" else "chevu", if (fold) "Desplegar el panel" else "Plegar el panel", Modifier.size(width, 44.dp), iconSize = 20.dp, tint = Th.mu) { s.fold(p, !fold) }
    }
    IconBtn("pin", if (pinned) "Soltar el panel" else "Dejar el panel fijo", Modifier.size(width, 44.dp), iconSize = 20.dp, on = pinned, tint = Th.mu) { s.pin(p, !pinned) }
}

/** Fijo y plegado: solo se ve el título. */
internal fun folded(m: AppModel, p: String, docked: Boolean) = docked && p in m.studio.folded

/** Los paneles fijos, cada uno en su lugar. */
@Composable
fun PinnedPanels(m: AppModel, act: Actions) {
    val boxes by remember(m) { derivedStateOf { panelBoxes(m) } }
    if (boxes.isEmpty()) return
    Box(Modifier.fillMaxSize()) {
        for ((p, b) in boxes) key(p) { FloatingPanel(m, act, p, b, boxes) }
    }
}

@Composable
private fun FloatingPanel(m: AppModel, act: Actions, p: String, home: PanelBox, all: Map<String, PanelBox>) {
    val s = m.studio
    val fold = p in s.folded
    // mientras se escribe en él, por encima del teclado; al cerrarlo vuelve a su lugar
    var typing by remember { mutableStateOf(false) }
    val keys = WindowInsets.ime.exclude(WindowInsets.systemBars.union(WindowInsets.displayCutout))
    val box = if (typing) aboveKeys(home, s.areaH, keys.getBottom(LocalDensity.current) / m.dp) else home
    // mientras se arrastra: el lugar (solo lo lee el desplazamiento, sin recomponer) y el tamaño
    var moveTo by remember { mutableStateOf<PanelBox?>(null) }
    var sizeTo by remember { mutableStateOf<PanelBox?>(null) }
    val resizeFrom = remember { arrayOfNulls<PanelBox>(1) }
    val cur by rememberUpdatedState(box)
    val tall by rememberUpdatedState(home.h)
    val others by rememberUpdatedState(all.filterKeys { it != p }.values.toList())
    val sz = sizeTo ?: box
    fun commit(n: PanelBox) {
        // plegado se guarda con el alto que tenía abierto
        val h = if (p in s.folded) s.places[p]?.h ?: prefPanelH(p, m.doc?.layers?.size ?: 3) else n.h
        s.place(p, n.x, n.y, n.w, h)
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.zIndex(1f + s.zOrder.indexOf(p))
            .offset { val q = moveTo ?: sizeTo ?: box; IntOffset((q.x * density).roundToInt(), (q.y * density).roundToInt()) }
            .width(sz.w.dp).then(if (fold) Modifier else Modifier.height(sz.h.dp))
            .shadow(14.dp, shape).clip(shape).background(Th.pn).border(1.dp, Th.ln, shape)
            .onFocusChanged { typing = it.hasFocus }
            .pointerInput(Unit) { detectTapGestures { } }
            .pointerInput(p) {
                // arrastrar el título mueve el panel
                val head = PANEL_HEAD.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    s.raise(p)
                    if (down.position.y > head) return@awaitEachGesture
                    val start = cur
                    val first = awaitTouchSlopOrCancellation(down.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                    var acc = (first.position - down.position) / density
                    moveTo = moveBox(start, acc.x, acc.y, others, s.areaW, s.roomH, !s.rightHand)
                    drag(first.id) { ch ->
                        acc += ch.positionChange() / density; ch.consume()
                        moveTo = moveBox(start, acc.x, acc.y, others, s.areaW, s.roomH, !s.rightHand)
                    }
                    moveTo?.let { commit(it.copy(h = tall)) }
                    moveTo = null
                }
            }
            .testTag("panel-$p"),
    ) {
        Box(if (fold) Modifier else Modifier.weight(1f)) {
            val pw = sz.w.dp
            when (p) {
                "brushes" -> BrushLibrary(m, act, docked = true, w = pw)
                "layers" -> LayersPanel(m, docked = true, w = pw)
                "colors" -> ColorsPanel(m, docked = true, w = pw, h = (sz.h - PANEL_FOOT).dp)
            }
        }
        if (!fold) ResizeBar(p) { handle, dx, dy, end ->
            val st = resizeFrom[0] ?: cur.also { resizeFrom[0] = it; s.raise(p) }
            val n = resizeBox(st, dx, dy, handle, others, s.areaW, s.roomH, !s.rightHand, minPanelH(p))
            if (end) { commit(n); sizeTo = null; resizeFrom[0] = null } else sizeTo = n
        }
    }
}

/** La franja de abajo: las esquinas cambian el ancho y el alto; el medio, solo el alto. */
@Composable
private fun ResizeBar(p: String, onResize: (handle: Int, dx: Float, dy: Float, end: Boolean) -> Unit) {
    val cb by rememberUpdatedState(onResize)
    Row(Modifier.fillMaxWidth().height(PANEL_FOOT.dp), verticalAlignment = Alignment.CenterVertically) {
        for (handle in listOf(-1, 0, 1)) {
            Box(
                (if (handle == 0) Modifier.weight(1f) else Modifier.width(48.dp)).fillMaxHeight().testTag("resize-$p$handle")
                    .pointerInput(handle) {
                        var acc = Offset.Zero
                        detectDragGestures(
                            onDragStart = { acc = Offset.Zero },
                            onDragEnd = { cb(handle, acc.x, acc.y, true) },
                            onDragCancel = { cb(handle, acc.x, acc.y, true) },
                        ) { ch, d -> ch.consume(); acc += d / density; cb(handle, acc.x, acc.y, false) }
                    },
                contentAlignment = Alignment.Center,
            ) { GripMark(handle) }
        }
    }
}

@Composable
private fun GripMark(handle: Int) {
    val c = Th.mu
    Canvas(Modifier.size(if (handle == 0) 36.dp else 16.dp, 16.dp)) {
        val k = size.height / 16f
        val sw = 1.6f * k
        when (handle) {
            0 -> drawRoundRect(c.copy(alpha = .7f), Offset(0f, 6f * k), Size(size.width, 4f * k), CornerRadius(2f * k))
            1 -> {
                drawLine(c, Offset(15f * k, 5f * k), Offset(5f * k, 15f * k), sw, StrokeCap.Round)
                drawLine(c, Offset(15f * k, 10f * k), Offset(10f * k, 15f * k), sw, StrokeCap.Round)
            }
            else -> {
                drawLine(c, Offset(1f * k, 5f * k), Offset(11f * k, 15f * k), sw, StrokeCap.Round)
                drawLine(c, Offset(1f * k, 10f * k), Offset(6f * k, 15f * k), sw, StrokeCap.Round)
            }
        }
    }
}
