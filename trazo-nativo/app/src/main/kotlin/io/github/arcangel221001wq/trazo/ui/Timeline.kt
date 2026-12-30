package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.engine.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** El alto de la miniatura de un cuadro. */
private const val SHOT_H = 52f
/** Desde este ancho del lienzo (dp) los botones de la línea de tiempo van a la vista; si no, en un menú. */
private const val WIDE = 760f

/**
 * La línea de tiempo de una animación, abajo de todo: reproducir, los cuadros en orden y lo que se hace con ellos. Achicada deja solo una
 * fila para pasar de un cuadro a otro.
 */
@Composable
fun Timeline(m: AppModel, modifier: Modifier = Modifier) {
    val a = m.film.anim ?: return
    val wide = m.studio.areaW !in 1f..<WIDE
    Column(modifier.fillMaxWidth().height(m.film.height.dp).background(Th.bar).pointerInput(Unit) { detectTapGestures { } }.testTag("timeline")) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
        Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (m.film.low) Low(m, a, wide) else {
                Column(Modifier.widthIn(min = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) { PlayBtn(m, 48.dp); Counter(m, a) }
                Strip(m, a, Modifier.weight(1f).fillMaxHeight())
                if (wide) Tools(m) else {
                    IconBtn("plus", ADD, size = 44.dp) { m.film.add() }
                    More(m)
                }
            }
        }
    }
}

private const val ADD = "Agregar un cuadro vacío después de este"

/** Los botones que van a la derecha de la tira. */
@Composable
private fun Tools(m: AppModel) {
    val f = m.film
    BarBtn("plus", "Agregar", name = ADD) { f.add() }
    BarBtn("dup", "Duplicar", name = "Duplicar este cuadro") { f.duplicate() }
    BarBtn("onion", "Cebolla", on = f.onion.on, name = "Papel cebolla: ver los cuadros de al lado") { f.setOnion(f.onion.copy(on = !f.onion.on)) }
    BarBtn("tune", "Ajustes", name = "Ajustes de la animación") { m.dialog = "anim" }
    IconBtn("chev", "Achicar la línea de tiempo", size = 44.dp, tint = Th.mu) { f.low = true }
}

/** Lo mismo, en un menú (en una ventana angosta). */
@Composable
private fun More(m: AppModel) {
    val f = m.film
    var open by remember { mutableStateOf(false) }
    Box {
        IconBtn("dots", "Más de la animación", size = 44.dp, on = open) { open = true }
        if (open) DropMenu(listOf(
            MenuItem("Duplicar este cuadro", icon = "dup") { f.duplicate() },
            MenuItem("Papel cebolla", icon = "onion", on = f.onion.on) { f.setOnion(f.onion.copy(on = !f.onion.on)) },
            MenuItem("Ajustes de la animación", icon = "tune") { m.dialog = "anim" },
            null,
            MenuItem("Achicar la línea de tiempo", icon = "chev") { f.low = true },
        ), { open = false })
    }
}

/** Achicada: los cuadros se recorren de a uno, o deslizando. */
@Composable
private fun RowScope.Low(m: AppModel, a: Anim, wide: Boolean) {
    val f = m.film
    val n = a.frames.size
    PlayBtn(m, 44.dp)
    IconBtn("back", "Cuadro anterior", size = 44.dp, enabled = n > 1) { f.step(-1) }
    Counter(m, a)
    IconBtn("fwd", "Cuadro siguiente", size = 44.dp, enabled = n > 1) { f.step(1) }
    HSlider(if (n > 1) f.at / (n - 1f) else 0f, Modifier.weight(1f), enabled = n > 1, name = "Cuadro", say = "${f.at + 1} de $n") { v, _ -> f.go((v * (n - 1)).roundToInt()) }
    if (wide) IconBtn("plus", ADD, size = 44.dp) { f.add() }
    IconBtn("chevu", "Agrandar la línea de tiempo", size = 44.dp, tint = Th.mu) { f.low = false }
}

/** Reproducir y detener. Mientras se preparan los cuadros, un anillo dice cuánto falta. */
@Composable
internal fun PlayBtn(m: AppModel, size: Dp, modifier: Modifier = Modifier) {
    val p = m.film.playing
    val name = when { p == null -> "Reproducir la animación"; p.ready < 1f -> "Preparando la animación. Toca para detenerla"; else -> "Detener la animación" }
    Box(modifier.size(size).testTag("play").clip(CircleShape).background(Th.hi).hint(name).chosen(p != null).tap { m.film.toggle() }, contentAlignment = Alignment.Center) {
        Icon(if (p == null) "play" else "pause", size = 24.dp, color = if (p == null) Th.ink else Th.acTx)
        if (p != null && p.ready < 1f) Canvas(Modifier.fillMaxSize()) {
            val w = 3.dp.toPx()
            drawArc(Th.ac, -90f, 360f * p.ready.coerceAtLeast(.03f), false, Offset(w / 2, w / 2), Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round))
        }
    }
}

/** En qué cuadro se está. */
@Composable
private fun Counter(m: AppModel, a: Anim) =
    Txt("${m.film.at + 1} / ${a.frames.size}", Modifier.widthIn(min = 50.dp), size = 12.sp, color = Th.mu, align = TextAlign.Center)

// ---------- la tira ----------

/** Un cuadro que se está llevando a otro lugar: cuál es, de dónde salió, por dónde va el dedo (px de la tira) y dónde quedaría. */
private class Moving(val id: Int, val from: Int, x: Float) {
    var x by mutableFloatStateOf(x)
    var to by mutableIntStateOf(from)
}

/** Los cuadros en orden: tocar uno lo muestra, tocar otra vez el que se ve abre sus opciones, y mantenerlo apretado lo lleva a otro lugar. */
@Composable
private fun Strip(m: AppModel, a: Anim, modifier: Modifier) {
    val f = m.film
    val d = m.doc ?: return
    val w = (SHOT_H * d.w / d.h).coerceIn(44f, if (m.studio.areaW in 1f..<WIDE) 72f else 96f).dp
    val strip = rememberLazyListState(max(0, a.at - 1))
    val now by rememberUpdatedState(a)
    // las miniaturas de los que se ven (el motor las vuelve a mandar cuando cambian)
    LaunchedEffect(strip, f.epoch) {
        snapshotFlow { strip.layoutInfo.visibleItemsInfo.mapNotNull { now.frames.getOrNull(it.index)?.id } }.distinctUntilChanged().collect { f.watch(it) }
    }
    // el cuadro que se ve está siempre a la vista: reproduciendo se pasa de a una pantalla
    LaunchedEffect(strip) {
        snapshotFlow { f.at to now.frames.size }.collectLatest { (i, n) ->
            // si se acaba de agregar uno, la tira todavía no lo tiene
            snapshotFlow { strip.layoutInfo.totalItemsCount }.first { it == n }
            strip.reveal(i, smooth = f.playing == null)
        }
    }
    var menu by remember { mutableIntStateOf(-1) }
    var moving by remember { mutableStateOf<Moving?>(null) }
    val buzz = LocalHapticFeedback.current
    Box(modifier.pointerInput(strip) {
        awaitEachGesture {
            // se mira antes que nadie: con el cuadro levantado, la tira no se desliza ni el toque lo elige
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val gone = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                do {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                } while (c != null && c.pressed && (c.position - down.position).getDistance() <= viewConfiguration.touchSlop)
            }
            val i = strip.under(down.position.x)
            val x = i?.let { now.frames.getOrNull(it) }
            if (gone != null || x == null) return@awaitEachGesture
            buzz.performHapticFeedback(HapticFeedbackType.LongPress)
            val mv = Moving(x.id, i, down.position.x)
            moving = mv
            try {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    // si el sistema se queda con el toque (un gesto suyo, la palma), el final llega ya usado: todo queda como estaba
                    val canceled = c.isConsumed
                    e.changes.forEach { it.consume() }
                    if (!c.pressed) { if (!canceled && mv.to != mv.from) f.move(mv.id, mv.to); break }
                    mv.x = c.position.x
                    strip.under(mv.x)?.let { mv.to = it }
                }
            } finally { moving = null }
        }
    }) {
        LazyRow(Modifier.fillMaxSize().fadeEnds(strip).selectableGroup().testTag("frames"), strip, PaddingValues(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            itemsIndexed(a.frames, key = { _, x -> x.id }) { i, x ->
                val on by remember(i) { derivedStateOf { f.at == i } }
                Box {
                    Shot(m, d, x, i, a.frames.size, w, on, Modifier.alpha(if (moving?.id == x.id) .3f else 1f)) { if (on && f.playing == null) menu = x.id else f.go(i) }
                    if (menu == x.id) FrameMenu(m, a, x, i) { menu = -1 }
                }
            }
        }
        moving?.let { Lifted(m, d, a, it, strip, w) }
    }
}

/** El cuadro que va con el dedo, y una marca donde quedaría. Cerca de un borde, la tira se desliza sola. */
@Composable
private fun Lifted(m: AppModel, d: DocInfo, a: Anim, mv: Moving, strip: LazyListState, w: Dp) {
    LaunchedEffect(mv) {
        /** Hacia dónde y qué tan rápido (−1..1), según lo cerca que está del borde. */
        fun pull(): Float {
            val l = strip.layoutInfo.viewportSize.width; val edge = minOf(48 * m.dp, l / 4f)
            return (if (mv.x < edge) mv.x / edge - 1f else if (mv.x > l - edge) 1f - (l - mv.x) / edge else 0f).coerceIn(-1f, 1f)
        }
        // lejos de los bordes, o si ya no hay más, no hay nada que mover
        snapshotFlow { pull().compareTo(0f) }.collectLatest { side ->
            if (side != 0) do { withFrameNanos { }; val moved = strip.scrollBy(pull() * 14 * m.dp); strip.under(mv.x)?.let { mv.to = it } } while (moved != 0f)
        }
    }
    val f = a.frames.firstOrNull { it.id == mv.id } ?: return
    if (mv.to != mv.from) strip.layoutInfo.visibleItemsInfo.firstOrNull { it.index == mv.to }?.let { v ->
        val x = strip.x(v.offset) + if (mv.to > mv.from) v.size + 3 * m.dp else -3 * m.dp
        Box(Modifier.offset { IntOffset((x - 1.5f * m.dp).roundToInt(), 0) }.fillMaxHeight().padding(vertical = 6.dp).width(3.dp).clip(CircleShape).background(Th.ac))
    }
    Box(Modifier.offset { IntOffset((mv.x - w.toPx() / 2).roundToInt(), 2.dp.roundToPx()) }.shadow(12.dp, SHOT)) { Picture(m, d, f, Modifier.size(w, SHOT_H.dp).border(2.5.dp, Th.ac, SHOT)) }
}

/** Dónde está en la pantalla lo que en la lista está en [offset] (px). */
private fun LazyListState.x(offset: Int) = (offset - layoutInfo.viewportStartOffset).toFloat()

/** El lugar del cuadro que está en [x] (px de la tira), o del más cercano. */
private fun LazyListState.under(x: Float): Int? = layoutInfo.visibleItemsInfo.minByOrNull { abs(x(it.offset) + it.size / 2f - x) }?.index

/** Desliza la tira hasta que el cuadro del lugar [i] se vea entero; si ya se ve, no se mueve. */
private suspend fun LazyListState.reveal(i: Int, smooth: Boolean) {
    val l = layoutInfo
    val v = l.visibleItemsInfo.firstOrNull { it.index == i }
    if (v != null && v.offset >= 0 && v.offset + v.size <= l.viewportEndOffset - l.afterContentPadding || i >= l.totalItemsCount) return
    val size = l.visibleItemsInfo.firstOrNull()?.size ?: 0
    if (smooth) animateScrollToItem(i, -(l.viewportSize.width - size).coerceAtLeast(0) / 2) else scrollToItem(i)
}

private val SHOT = RoundedCornerShape(6.dp)
/** Lo que va escrito encima de una miniatura. */
internal val NOTE = Color(0xFF17181B)

/** Un cuadro de la tira: su miniatura, su número y cuánto dura si es más de un tiempo. */
@Composable
private fun Shot(m: AppModel, d: DocInfo, f: Frame, i: Int, n: Int, w: Dp, on: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val say = "Cuadro ${i + 1} de $n" + (if (f.hold > 1) ", dura ${f.hold} tiempos" else "") + if (on) ". Toca para ver sus opciones" else ""
    Column(modifier.width(w).clip(Th.r8).semantics { contentDescription = say }.pick(on, Role.Tab, onTap).padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(w, SHOT_H.dp)) {
            Picture(m, d, f, Modifier.fillMaxSize().border(if (on) 2.5.dp else 1.dp, if (on) Th.ac else Th.ln, SHOT))
            if (f.hold > 1) Box(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(5.dp)).background(NOTE).padding(horizontal = 5.dp, vertical = 1.dp)) {
                Txt("×${f.hold}", size = 11.sp, color = Color.White, weight = FontWeight.SemiBold)
            }
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp, 14.dp).clip(CircleShape).background(NOTE), contentAlignment = Alignment.Center) {
                Icon("dots", size = 16.dp, color = Color.White)
            }
        }
        Txt("${i + 1}", size = 12.sp, color = if (on) Th.acTx else Th.mu, weight = if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

/** La miniatura de un cuadro (mientras no llega, el papel). Un dibujo muy alto o muy ancho va entero, con un borde a los lados. */
@Composable
private fun Picture(m: AppModel, d: DocInfo, f: Frame, modifier: Modifier) = Box(modifier.clip(SHOT).background(Th.st), contentAlignment = Alignment.Center) {
    Box(Modifier.aspectRatio(d.w.toFloat() / d.h, matchHeightConstraintsFirst = d.h > d.w).then(if (d.paperOn) Modifier.background(rgbColor(d.paper)) else Modifier)) {
        if (!d.paperOn) Checker(Modifier.fillMaxSize(), 4.dp)
        m.film.shots[f.id]?.let { Image(it.img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

/** Las opciones del cuadro [f], que está en el lugar [i]. */
@Composable
private fun FrameMenu(m: AppModel, a: Anim, f: Frame, i: Int, close: () -> Unit) = Menu(close, Modifier.width(270.dp).scrolls().padding(vertical = 6.dp)) {
    val film = m.film
    @Composable fun row(label: String, icon: String, enabled: Boolean = true, danger: Boolean = false, action: () -> Unit) =
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).alpha(if (enabled) 1f else .38f).tap(enabled) { close(); action() }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, size = 19.dp, color = if (danger) Th.danTx else Th.mu); Txt(label, Modifier.weight(1f), color = if (danger) Th.danTx else Th.ink, lines = 2)
        }
    Txt("Cuadro ${i + 1} de ${a.frames.size}", Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp).semantics { heading() }, weight = FontWeight.Bold)
    // cuánto se queda a la vista: en tiempos, que es como se cuenta al animar, y en segundos
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Txt("Dura ${f.hold} ${if (f.hold == 1) "tiempo" else "tiempos"}", lines = 2)
            Txt(seconds(f.hold, a.fps), size = 12.5.sp, color = Th.mu)
        }
        IconBtn("minus", "Un tiempo menos", size = 44.dp, enabled = f.hold > 1) { film.hold(f.id, f.hold - 1) }
        IconBtn("plus", "Un tiempo más", size = 44.dp, enabled = f.hold < Anim.MAX_HOLD) { film.hold(f.id, f.hold + 1) }
    }
    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln))
    row("Duplicar", "dup") { film.duplicate() }
    row("Llevarlo antes", "back", enabled = i > 0) { film.move(f.id, i - 1) }
    row("Llevarlo después", "fwd", enabled = i < a.frames.size - 1) { film.move(f.id, i + 1) }
    Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln))
    row("Eliminar", "trash", enabled = a.frames.size > 1, danger = true) { film.delete(f.id) }
}

/** Cuánto son [ticks] tiempos, escrito. */
internal fun seconds(ticks: Int, fps: Int): String {
    val s = ticks.toFloat() / fps
    return if (s < 1f) "%.2f s".format(s) else if (s < 60f) "%.1f s".format(s) else "%d min %02d s".format(s.toInt() / 60, s.toInt() % 60)
}

/** Con la interfaz oculta, la animación igual se puede reproducir. */
@Composable
internal fun LonePlay(m: AppModel, modifier: Modifier) {
    if (m.film.anim == null) return
    PlayBtn(m, 46.dp, modifier.border(1.dp, Th.ln, CircleShape))
}
