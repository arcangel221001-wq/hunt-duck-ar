package io.github.arcangel221001wq.trazo.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.FilmWay
import io.github.arcangel221001wq.trazo.CanvasView
import io.github.arcangel221001wq.trazo.Refresh
import io.github.arcangel221001wq.trazo.Screen
import io.github.arcangel221001wq.trazo.TransformGeom
import io.github.arcangel221001wq.trazo.engine.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/** Lo que necesita la actividad (elegir archivos, compartir, pantalla completa). */
interface Actions {
    fun openImage(asLayer: Boolean)
    /** Elegir un video para dibujar encima: en el dibujo abierto ([into]) o en uno nuevo. */
    fun openVideo(into: Boolean) {}
    /** Guardar la animación en un archivo o, con [share], pasarla a otra app. */
    fun exportFilm(way: FilmWay, share: Boolean) {}
    fun openProject()
    fun saveProject()
    fun shareImage()
    fun exportImage(jpg: Boolean)
    fun applyFullscreen(on: Boolean)
    /** Aceleración por hardware: la frecuencia más alta de la pantalla (o la que elija el sistema). */
    fun applyHwAccel(on: Boolean) {}
    fun exportPsd()
    fun takePhoto()
    /** Elegir una imagen como punta del pincel [brushId] ([invert]: la última imagen, al revés). */
    fun importTip(brushId: String, invert: Boolean = false)
    /** Agregar un pincel desde un archivo .trazopincel. */
    fun importBrush()
    fun shareBrush(id: String)
    /** Pasa a la versión completa (la de la web, dentro de la misma app); con [carry], sigue allá con el dibujo abierto. */
    fun openFull(carry: Boolean) {}
    /** La versión completa está a la vista, encima de esta. */
    val fullShown: Boolean get() = false
}

/** Dónde está el lienzo en la ventana (para abrir la rueda donde se tocó). */
object StageBox { var x = 0f; var y = 0f; var w = 0f; var h = 0f }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App(m: AppModel, act: Actions) {
    // dónde no tapan las barras (para encajar el lienzo en la pantalla)
    val s = m.studio
    // los paneles fijos que tocan un costado también lo tapan
    val reach by remember(m) { derivedStateOf { panelReach(m) } }
    val d = LocalDensity.current.density
    val font = LocalDensity.current.fontScale
    SideEffect { m.film.font = font }
    val low = m.film.height
    LaunchedEffect(s.hideUi, s.rightHand, reach, d, low) {
        val side = if (s.hideUi) 0f else SIDE_W * d
        val (left, right) = reach ?: (0f to 0f)
        m.setInsets(maxOf(if (s.rightHand) 0f else side, left * d), if (s.hideUi) 0f else 50 * d,
            maxOf(if (s.rightHand) side else 0f, right * d), low * d)
    }
    // la interfaz está en español: aunque el sistema se lea de derecha a izquierda, cada barra queda en su lado
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalFullscreen provides m.fullscreen, LocalPenButton provides m.penKey,
        LocalTextSelectionColors provides TextSelectionColors(Th.ac, Th.ac.copy(alpha = .4f)),
        LocalBringIntoViewSpec provides remember(d) { ClearOfFade(28 * d) }) { HintBox { Box(Modifier.fillMaxSize().background(Th.bg)) {
        // la app dibuja detrás de las barras del sistema: el contenido se aparta de ellas (y del recorte de la cámara)
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            if (m.screen == Screen.CANVAS) CanvasScreen(m, act) else Home(m, act)
        }
        m.wheelAt?.let { at -> if (m.screen == Screen.CANVAS) ColorWheel(m, Offset(StageBox.x + at.first, StageBox.y + at.second)) }
        Dialogs(m, act)
        ToastHost(m)
        m.busy?.let { b ->
            Scrim(.35f) {
                val stop = m.busyStop
                Column(Modifier.padding(16.dp).clip(Th.r10).background(Th.pn).padding(horizontal = 18.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Spinner(); Txt(b, lines = 3) }
                    if (stop != null) Btn("Cancelar", onClick = stop)
                }
            }
        }
        m.glError?.let { e ->
            Scrim(.7f) {
                Column(Modifier.widthIn(max = 420.dp).clip(Th.r10).background(Th.pn).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("No se pudo iniciar el dibujo", size = 18.sp, weight = FontWeight.Bold)
                    Para(e)
                }
            }
        }
    } } }
}

@Composable
fun Spinner(size: Dp = 22.dp) {
    val t = rememberTicker()
    Canvas(Modifier.size(size)) {
        val a = (t % 1000L) / 1000f * 360f
        drawArc(Th.ac, a, 270f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Un reloj que cambia cada cuadro (para animaciones simples). */
@Composable
fun rememberTicker(): Long {
    var t by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { t = it } }
    return t
}

@Composable
fun ToastHost(m: AppModel) {
    // arriba, bajo la barra (abajo van las barras de selección, transformar y los ajustes); si arriba hay una barra de la
    // herramienta, un poco más abajo
    val s = m.studio
    val canvas = m.screen == Screen.CANVAS
    val toolBar = canvas && (m.tool == "select" || m.tool == "adjust" || s.xfQuad != null || s.liqReady)
    val top = when { !canvas -> 64.dp; s.hideUi -> 14.dp; m.shapes.geo != null -> 180.dp; toolBar -> 124.dp; else -> 62.dp }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)).padding(top = top),
        contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(m.toast != null, enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 }) {
            var last by remember { mutableStateOf("") }
            m.toast?.let { last = it }
            Box(Modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).shadow(10.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))
                .background(Th.pn.copy(alpha = .97f)).border(1.dp, Th.ln, RoundedCornerShape(22.dp)).semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 18.dp, vertical = 11.dp)) { Txt(last, lines = 6, align = TextAlign.Center) }
        }
    }
}

@Composable
fun Wordmark(size: Dp = 24.dp, text: Boolean = true, fontSize: TextUnit = 20.sp) {
    val p = remember { PathParser().parsePathString("M3.5 16.5c2.6-5.2 5.4-7.6 8.3-4.6 2.6 2.7 5.2.6 8.7-5").toPath() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        Canvas(Modifier.size(size)) {
            val k = this.size.minDimension / 24f
            scale(k, k, pivot = Offset.Zero) {
                drawPath(p, Th.ac, style = Stroke(2.6f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        if (text) Txt("Trazo", size = fontSize, weight = FontWeight.ExtraBold)
    }
}

// ---------- pantalla del lienzo ----------

/**
 * El lienzo ocupa toda la pantalla y las barras flotan encima: arriba, la galería y las herramientas de edición a la
 * izquierda, y los pinceles, las capas y el color a la derecha; a un costado, la barra de tamaño y opacidad; y en una animación,
 * abajo de todo, la línea de tiempo.
 */
@Composable
fun CanvasScreen(m: AppModel, act: Actions) {
    val s = m.studio
    val stage = Th.st
    LaunchedEffect(stage) { m.paintStage(stage.toArgb() and 0xFFFFFF) }
    Box(Modifier.fillMaxSize().background(stage).onGloballyPositioned {
        val p = it.positionInRoot(); StageBox.x = p.x; StageBox.y = p.y; StageBox.w = it.size.width.toFloat(); StageBox.h = it.size.height.toFloat()
        s.areaW = it.size.width / m.dp; s.areaH = it.size.height / m.dp
    }) {
        // recortado: en Android 10 el hueco de la superficie borra también lo de afuera (la franja del reloj quedaba negra)
        AndroidView(factory = { ctx -> CanvasView(ctx, m) }, modifier = Modifier.fillMaxSize().clipToBounds())
        CanvasOverlays(m)
        // con paneles fijos a un costado, las barras del centro se centran en lo que queda libre (si no queda lugar, van encima de ellos)
        val reach by remember(m) { derivedStateOf { panelReach(m) } }
        val (left, right) = reach ?: (0f to 0f)
        val free = Modifier.padding(start = left.dp, end = right.dp)
        // hasta dónde llegan la barra de la forma y la de la herramienta (px): los botones del vértice van debajo de aquella, y la barra
        // lateral, debajo de la que sea tan ancha que la taparía
        var bar by remember { mutableStateOf(Rect.Zero) }
        var head by remember(m.tool) { mutableStateOf(Rect.Zero) }
        fun Modifier.bounds(put: (Rect) -> Unit) = onGloballyPositioned { put(it.boundsInRoot().translate(-StageBox.x, -StageBox.y)) }
        val under = listOfNotNull(bar.takeIf { m.shapes.geo != null }, head).filter { it.width > 0f && if (s.rightHand) it.right >= (s.areaW - SIDE_W) * m.dp else it.left <= SIDE_W * m.dp }
            .maxOfOrNull { it.bottom / m.dp } ?: 0f
        // todo lo que flota, encima de la línea de tiempo
        Box(Modifier.fillMaxSize().padding(bottom = m.film.height.dp)) {
            if (!s.hideUi) {
                Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                    TopBar(m, act)
                    if (reach != null) ContextTop(m, Modifier.align(Alignment.CenterHorizontally).then(free).bounds { head = it })
                }
                SideBar(m, Modifier.align(if (s.rightHand) Alignment.CenterEnd else Alignment.CenterStart), under)
                PinnedPanels(m, act)
                if (reach == null) ContextTop(m, Modifier.align(Alignment.TopCenter).padding(top = 50.dp).bounds { head = it })
                BottomBars(m, left.dp, right.dp, Modifier.align(Alignment.BottomStart))
            } else {
                // con la interfaz oculta queda un botón pequeño para volver (y en una animación, el de reproducir)
                Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(46.dp).clip(CircleShape).background(Th.bar).border(1.dp, Th.ln, CircleShape)
                    .hint("Mostrar la interfaz").tap { s.hideUi = false }, contentAlignment = Alignment.Center) { Icon("full", size = 20.dp) }
                LonePlay(m, Modifier.align(Alignment.TopStart).padding(start = 62.dp, top = 8.dp))
                if (m.showPerf) PerfChip(m, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp))
            }
            ShapeBar(m, Modifier.align(Alignment.TopCenter).padding(top = 52.dp).then(free).bounds { bar = it }.testTag("shape-bar"))
            VertexChip(m, bar.bottom)
        }
        if (!s.hideUi) Timeline(m, Modifier.align(Alignment.BottomCenter))
        Popovers(m, act)
        DragColor(m)
    }
}

/**
 * Abajo: la barra de la herramienta, en el centro de lo que dejan libre los paneles fijos ([left] y [right]), y en la esquina el zoom y
 * el rendimiento. Si la barra llega hasta esa esquina (la tableta en vertical, la letra grande), estos quedan encima de ella. Los
 * controles de un ajuste, que son altos, no tapan la barra lateral.
 */
@Composable
private fun BottomBars(m: AppModel, left: Dp, right: Dp, modifier: Modifier = Modifier) {
    val atStart = m.studio.rightHand
    Layout(listOf({ ContextBottom(m) }, {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (m.showPerf && !atStart) PerfChip(m)
            ZoomChip(m)
            if (m.showPerf && atStart) PerfChip(m)
        }
    }), modifier.fillMaxWidth()) { (bars, corner), c ->
        var x0 = left.roundToPx(); var x1 = c.maxWidth - right.roundToPx()
        if (m.tool == "adjust" && (x1 - x0 - (ADJUST_W + 16.dp).roundToPx()) / 2 < 44.dp.roundToPx()) {
            val side = (SIDE_W - 8f).dp.roundToPx()
            if (atStart) x1 = minOf(x1, c.maxWidth - side) else x0 = maxOf(x0, side)
        }
        val free = (x1 - x0).coerceAtLeast(0)
        val bar = bars.firstOrNull()?.measure(Constraints(maxWidth = free, maxHeight = c.maxHeight))
        val chips = corner.first().measure(Constraints(maxWidth = c.maxWidth, maxHeight = c.maxHeight))
        val barW = bar?.width ?: 0; val barH = bar?.height ?: 0
        val barX = x0 + Alignment.CenterHorizontally.align(barW, free, layoutDirection)
        val chipsX = if (atStart) 0 else c.maxWidth - chips.width
        // los dos tienen un margen alrededor: que se junten los márgenes no molesta
        val margin = 8.dp.roundToPx()
        val meet = barX + margin < chipsX + chips.width && chipsX + margin < barX + barW
        // en una ventana muy baja no llegan a la barra de arriba: no se ven
        val fits = !meet || barH + chips.height <= c.maxHeight - 50.dp.roundToPx()
        val h = if (!meet) maxOf(barH, chips.height) else if (fits) barH + chips.height else barH
        layout(c.maxWidth, h) {
            bar?.place(barX, h - barH)
            if (fits) chips.place(chipsX, if (meet) 0 else h - chips.height)
        }
    }
}

@Composable
fun TopBar(m: AppModel, act: Actions) {
    val s = m.studio
    val t = m.tool
    // lo que queda para los diez íconos, sin «Galería» ni los márgenes: en un tercio de la pantalla se juntan un poco, para que se vean todos
    val font = LocalDensity.current.fontScale
    val room = if (s.areaW > 0f) s.areaW - 54f - 46f * font else 1000f
    val icons = (room / 10f).coerceIn(28f, 42f)
    val size = icons.dp
    // en el centro, si hay lugar: cómo se llama la otra versión y el nombre del dibujo
    val named = room - 420f > 160f + 62f * font
    val free = room - icons * 10f - if (named) 22f + 62f * font else 0f
    @Composable fun TopIcon(icon: String, name: String, on: Boolean, onClick: () -> Unit) =
        Box(Modifier.size(size, 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent).hint(name).chosen(on).tap(onClick = onClick),
            contentAlignment = Alignment.Center) { Icon(icon, size = 23.dp, color = if (on) Th.acTx else Th.ink) }
    Row(Modifier.fillMaxWidth().height(50.dp).background(Th.bar).slides().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).tap { s.pop = null; m.goHome() }.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center) { Txt("Galería", weight = FontWeight.SemiBold) }
        TopIcon("wrench", "Acciones", s.pop == "actions") { s.toggle("actions") }
        val adjusting = t == "adjust" || t == "liquify"
        TopIcon("wand", "Ajustes y licuar", adjusting || s.pop == "adjust") { if (adjusting) m.selectTool("paint") else s.toggle("adjust") }
        TopIcon("lasso", "Seleccionar", t == "select") { s.pop = null; m.selectTool(if (t == "select") "paint" else "select") }
        TopIcon("cursor", "Transformar", t == "transform") { s.pop = null; m.selectTool(if (t == "transform") "paint" else "transform") }
        JumpButton(if (named) null else size) { s.pop = null; act.openFull(true) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val d = m.doc
            // tocar el nombre lo cambia
            if (d != null && free > 72f) Row(Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).hint("«${d.name}». Toca para cambiarle el nombre")
                .tap { s.pop = null; m.dialog = "renameDoc" }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Txt(d.name, Modifier.weight(1f, fill = false), size = 13.sp, color = Th.mu)
                // un punto mientras hay cambios sin guardar (se guarda solo)
                if (!m.saved) Box(Modifier.size(5.dp).clip(CircleShape).background(Th.mu.copy(alpha = .8f)))
            }
        }
        for ((tool, icon, name) in listOf(Triple("paint", "brush", "Pincel"), Triple("smudge", "smudge", "Difuminar"), Triple("erase", "eraser", "Borrador"))) {
            TopIcon(icon, if (t == tool) "$name: toca otra vez para elegir otro pincel" else name, t == tool) {
                if (t == tool) s.toggle("brushes") else { s.pop = null; m.selectTool(tool) }
            }
        }
        TopIcon("layers", "Capas", s.pop == "layers") { s.toggle("layers") }
        ColorDot(m, Modifier.size(size, 44.dp))
    }
}

/** Pasa a la versión completa con este mismo dibujo. Con [width], solo el ícono; si no, también el nombre. */
@Composable
private fun JumpButton(width: Dp?, onClick: () -> Unit) =
    Box(Modifier.testTag("jump").then(if (width != null) Modifier.width(width) else Modifier.padding(start = 8.dp)).height(40.dp)
        .clip(RoundedCornerShape(10.dp)).background(Th.hi.copy(alpha = .7f)).hint("Seguir este dibujo en la versión completa").tap(onClick = onClick),
        contentAlignment = Alignment.Center) {
        if (width != null) Icon("swap", size = 21.dp)
        else Row(Modifier.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon("swap", size = 19.dp)
            Txt("Completa", size = 13.5.sp, weight = FontWeight.SemiBold)
        }
    }

/** El círculo del color: tocar abre los colores; arrastrarlo al lienzo rellena (sostener y deslizar cambia el umbral). */
@Composable
private fun ColorDot(m: AppModel, modifier: Modifier) {
    val s = m.studio
    var origin by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    Box(modifier.testTag("color").onGloballyPositioned { origin = it.positionInRoot() }.clip(RoundedCornerShape(10.dp))
        .background(if (s.pop == "colors") Th.hi else Color.Transparent)
        .hint("Color: arrástralo al lienzo para rellenar", hold = false).tap { s.toggle("colors") }
        .pointerInput(Unit) {
            // sostenerlo quieto sobre el lienzo ([rest]: dónde; un temblor no cuenta como movimiento)
            var hold: Job? = null
            var rest = Offset.Zero
            var x0 = 0f
            var threshold0 = 0f
            /** El color está sobre el lienzo (y no sobre la barra de arriba ni la línea de tiempo). */
            fun onStage(at: Pair<Float, Float>) = (at.second - StageBox.y).let { it > 60 * m.dp && it < StageBox.h - m.film.height * m.dp }
            fun drop(at: Pair<Float, Float>, final: Boolean) = s.dropAt(at.first - StageBox.x, at.second - StageBox.y, final)
            fun still(p: Offset) {
                rest = p
                hold?.cancel()
                hold = scope.launch {
                    delay(550)
                    val at = s.dragColorAt ?: return@launch
                    if (onStage(at)) { x0 = at.first; threshold0 = s.dropThreshold; s.dropAdjusting = true; drop(at, false) }
                }
            }
            detectDragGestures(
                onDragStart = { p -> val at = origin + p; s.pop = null; s.dragColorAt = at.x to at.y; still(at) },
                onDrag = { ch, _ ->
                    val at = origin + ch.position
                    if (s.dropAdjusting) s.dropThresholdTo(threshold0 + (at.x - x0) / (3f * m.dp))
                    else { s.dragColorAt = at.x to at.y; if ((at - rest).getDistance() > 6 * m.dp) still(at) }
                },
                onDragEnd = {
                    hold?.cancel()
                    s.dragColorAt?.let { if (s.dropAdjusting || onStage(it)) drop(it, true) }
                    s.dragColorAt = null
                },
                onDragCancel = { hold?.cancel(); s.dropCancel() },
            )
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(rgbColor(m.color)).border(2.dp, if (s.pop == "colors") Th.ac else Th.ink.copy(alpha = .8f), CircleShape))
    }
}

/** El círculo de color que se arrastra y el aviso del umbral. */
@Composable
fun DragColor(m: AppModel) {
    val s = m.studio
    val at = s.dragColorAt ?: return
    val dpx = m.dp
    Canvas(Modifier.fillMaxSize()) {
        val x = at.first - StageBox.x; val y = at.second - StageBox.y
        drawCircle(Color.Black.copy(alpha = .35f), 21 * dpx, Offset(x, y + 2))
        drawCircle(rgbColor(m.color), 18 * dpx, Offset(x, y))
        drawCircle(Color.White, 18 * dpx, Offset(x, y), style = Stroke(2.5f * dpx))
    }
    if (s.dropAdjusting) Box(Modifier.fillMaxWidth().padding(top = 62.dp), contentAlignment = Alignment.TopCenter) {
        Pill("Umbral ${s.dropThreshold.roundToInt()} % · desliza a los lados")
    }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier) {
    Box(modifier.shadow(8.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp)).background(Th.bar).border(1.dp, Th.ln, RoundedCornerShape(18.dp))
        .padding(horizontal = 16.dp, vertical = 8.dp)) { Txt(text, size = 13.5.sp, weight = FontWeight.SemiBold) }
}

/**
 * Barra lateral: tamaño y opacidad del pincel (o tamaño y fuerza del de licuar), con el cuentagotas en medio, deshacer y rehacer.
 * Va en el medio de la altura, o debajo de [under] (dp) si hasta ahí llega otra barra que la taparía.
 */
@Composable
fun SideBar(m: AppModel, modifier: Modifier = Modifier, under: Float = 0f) {
    val s = m.studio
    val id = m.brushId()
    val b = m.brush[id] ?: return
    val d = m.doc
    val liquify = m.tool == "liquify"
    // el largo elegido en Preferencias, sin llegar a la barra de arriba si la ventana es baja
    val room = if (under > 0f) s.roomH - under - 12f else s.roomH - 2 * 54f
    val long = if (s.areaH > 0f) minOf(s.sideSize.toFloat(), (room - SIDE_REST) / 2).coerceAtLeast(60f).dp else s.sideSize.dp
    val down = if (under > 0f) (under + 6f - (s.roomH - 2 * long.value - SIDE_REST) / 2).coerceAtLeast(0f).dp else 0.dp
    // el control que se está tocando: al apoyar el dedo ya dice qué es y cuánto vale
    var tip by remember { mutableStateOf<String?>(null) }
    val amount = if (liquify) s.liq.strength else b.opacity
    val size = fmtSize(if (liquify) s.liq.size else b.size); val pct = "${(amount * 100).roundToInt()} %"
    val force = if (liquify) "Fuerza" else "Opacidad"
    val show: @Composable () -> Unit = {
        when (tip) {
            // el tamaño de licuar se ve sobre el lienzo
            "size" -> SideTip("Tamaño", size, if (liquify) null else b.size * m.viewZoom / m.dp)
            "op" -> SideTip(force, pct)
        }
    }
    Row(modifier.offset(y = down).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.rightHand) show()
        Column(Modifier.width(48.dp).shadow(8.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Th.bar)
            .border(1.dp, Th.ln, RoundedCornerShape(24.dp)).padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VSlider(if (liquify) liqToV(s.liq.size) else sizeToV(b.size), "Tamaño", size, Modifier.height(long).testTag("side-size"),
                onHold = { tip = if (it) "size" else null }) { v, end ->
                if (liquify) s.sizeLiquify(vToLiq(v), end) else m.setBrush(id) { it.size = vToSize(v) }
            }
            IconBtn("picker", "Cuentagotas", size = 42.dp, iconSize = 20.dp, on = m.tool == "pick") { if (m.tool == "pick") m.endPick() else m.selectTool("pick") }
            VSlider(amount, force, pct, Modifier.height(long).testTag("side-opacity"), onHold = { tip = if (it) "op" else null }) { v, _ ->
                val x = v.coerceIn(.01f, 1f)
                if (liquify) s.setLiquify(s.liq.copy(strength = x)) else m.setBrush(id) { it.opacity = x }
            }
            IconBtn("undo", "Deshacer", size = 42.dp, enabled = d?.canUndo == true || m.shapes.canUndo) { m.undo() }
            IconBtn("redo", "Rehacer", size = 42.dp, enabled = d?.canRedo == true) { m.redo() }
        }
        if (!s.rightHand) show()
    }
}

/** Lo que mide de alto la barra lateral sin sus dos controles: el cuentagotas, deshacer, rehacer y los espacios. */
private const val SIDE_REST = 170f

/** Lo que se está eligiendo en la barra lateral, cuánto vale, y un punto de ese tamaño (dp) si es el de un pincel. */
@Composable
private fun SideTip(name: String, text: String, dot: Float? = null) {
    Column(Modifier.padding(horizontal = 8.dp).shadow(8.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Th.bar)
        .border(1.dp, Th.ln, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (dot != null) {
            val px = dot.coerceIn(2f, 120f)
            Canvas(Modifier.padding(bottom = 6.dp).size(maxOf(px, 24f).dp)) { drawCircle(Th.ink, px * density / 2) }
        }
        Txt(name, size = 12.sp, color = Th.mu)
        Txt(text, size = 15.sp, weight = FontWeight.SemiBold)
    }
}

/**
 * Lo que se dibuja sobre el lienzo: la selección que se está haciendo, las asas de transformar, la lupa del cuentagotas y el tamaño
 * del pincel de licuar mientras se elige.
 */
@Composable
fun CanvasOverlays(m: AppModel) {
    val s = m.studio
    val q = s.xfQuad
    val lasso = s.selPts.toList()
    val rect = s.selRect
    val loupe = s.loupe
    val ring = if (s.liqSizing) s.liq.size * m.viewZoom / 2 else 0f
    if (q == null && lasso.isEmpty() && rect == null && loupe == null && ring == 0f) return
    // la vista solo se sigue cuando hay algo encima del lienzo (si no, mover la vista no vuelve a armar esto)
    val tick = m.stateTick
    // solo el borde de la selección en curso se mueve: las asas y la lupa no piden cuadros (así no se gasta batería)
    val ants = if (lasso.isNotEmpty() || rect != null) rememberTicker() else 0L
    Canvas(Modifier.fillMaxSize()) {
        val dpx = m.dp
        val phase = (ants % 1000L) / 1000f * 12f * dpx
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f * dpx, 6f * dpx), phase)
        if (lasso.isNotEmpty()) {
            // los puntos son del dibujo: siguen a la vista
            @Suppress("UNUSED_EXPRESSION") tick
            val pts = lasso.map { val (x, y) = s.toScreen(it); Offset(x, y) }
            val p = Path()
            p.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) p.lineTo(pts[i].x, pts[i].y)
            drawPath(p, Color.Black, style = Stroke(2.2f * dpx))
            drawPath(p, Color.White, style = Stroke(2.2f * dpx, pathEffect = dash))
            // la línea que cerraría el lazo y el punto de partida (tocarlo cierra)
            drawLine(Color.White.copy(alpha = .55f), pts.last(), pts[0], 1.2f * dpx,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * dpx, 5f * dpx)))
            drawCircle(Color.White, 7f * dpx, pts[0])
            drawCircle(Th.ac, 7f * dpx, pts[0], style = Stroke(2.5f * dpx))
        }
        if (rect != null) {
            val x0 = minOf(rect[0], rect[2]); val y0 = minOf(rect[1], rect[3]); val w = abs(rect[2] - rect[0]); val h = abs(rect[3] - rect[1])
            if (s.selKind == "ellipse") {
                drawOval(Color.Black, Offset(x0, y0), Size(w, h), style = Stroke(2.2f * dpx))
                drawOval(Color.White, Offset(x0, y0), Size(w, h), style = Stroke(2.2f * dpx, pathEffect = dash))
            } else {
                drawRect(Color.Black, Offset(x0, y0), Size(w, h), style = Stroke(2.2f * dpx))
                drawRect(Color.White, Offset(x0, y0), Size(w, h), style = Stroke(2.2f * dpx, pathEffect = dash))
            }
        }
        if (q != null) {
            @Suppress("UNUSED_EXPRESSION") tick
            val a = m.eng?.screenM ?: return@Canvas
            val side = s.turnSide(q)
            val h = TransformGeom.handles(q, a, dpx, side)
            val outline = Path().apply { moveTo(h[0], h[1]); lineTo(h[2], h[3]); lineTo(h[4], h[5]); lineTo(h[6], h[7]); close() }
            // lo pequeño lleva las asas separadas: su borde de verdad va adentro, más fino
            if ((0 until 4).any { hypot(h[it * 2] - a.mapX(q[it * 2], q[it * 2 + 1]), h[it * 2 + 1] - a.mapY(q[it * 2], q[it * 2 + 1])) > 1f }) {
                val real = Path().apply { for (i in 0 until 4) { val x = a.mapX(q[i * 2], q[i * 2 + 1]); val y = a.mapY(q[i * 2], q[i * 2 + 1]); if (i == 0) moveTo(x, y) else lineTo(x, y) }; close() }
                drawPath(real, Color.White.copy(alpha = .6f), style = Stroke(1.6f * dpx))
                drawPath(real, Th.blue.copy(alpha = .8f), style = Stroke(.8f * dpx))
            }
            drawPath(outline, Color.Black.copy(alpha = .5f), style = Stroke(3f * dpx))
            drawPath(outline, Th.blue, style = Stroke(1.6f * dpx))
            drawLine(Th.blue, Offset(h[8 + side * 2], h[9 + side * 2]), Offset(h[16], h[17]), 1.6f * dpx)
            fun knob(x: Float, y: Float, r: Float, fill: Color) {
                drawCircle(Color.Black.copy(alpha = .35f), r + 1.5f * dpx, Offset(x, y + 1f * dpx))
                drawCircle(fill, r, Offset(x, y)); drawCircle(Th.blue, r, Offset(x, y), style = Stroke(1.8f * dpx))
            }
            for (i in 0 until 4) knob(h[i * 2], h[i * 2 + 1], 8f * dpx, Color.White)
            if (s.xfMode != "distort") for (i in 0 until 4) knob(h[8 + i * 2], h[9 + i * 2], 5.5f * dpx, Color.White)
            knob(h[16], h[17], 8f * dpx, Th.ac)
        }
        if (loupe != null) {
            val c = Offset(loupe.first, loupe.second - 70f * dpx)
            val r = 38f * dpx
            drawCircle(Color.Black.copy(alpha = .35f), r + 3f * dpx, c.copy(y = c.y + 2f * dpx))
            drawArc(rgbColor(m.color), 180f, 180f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
            drawArc(rgbColor(s.loupeOld), 0f, 180f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
            drawCircle(Color.White, r, c, style = Stroke(3f * dpx))
            drawCircle(Color.White, r * .42f, c, style = Stroke(1.5f * dpx))
        }
        if (ring > 0f) {
            drawCircle(Color.Black.copy(alpha = .55f), ring, style = Stroke(3.5f * dpx))
            drawCircle(Color.White, ring, style = Stroke(1.6f * dpx))
        }
    }
}

// el lugar de un tamaño (px) en su control: los chicos ocupan más, para elegirlos con precisión
private fun toV(s: Float, lo: Float, hi: Float) = ((s - lo) / (hi - lo)).coerceIn(0f, 1f).pow(1f / 2.2f)
private fun fromV(v: Float, lo: Float, hi: Float) =
    (lo + (hi - lo) * v.coerceIn(0f, 1f).pow(2.2f)).let { if (it < 10f) (it * 10f).roundToInt() / 10f else it.roundToInt().toFloat() }
/** Los pinceles van de 1 a 500 px. */
fun sizeToV(s: Float) = toV(s, 1f, 500f)
fun vToSize(v: Float) = fromV(v, 1f, 500f)
/** El de licuar, de 10 a 1000. */
fun liqToV(s: Float) = toV(s, Liquifier.MIN_SIZE, Liquifier.MAX_SIZE)
fun vToLiq(v: Float) = fromV(v, Liquifier.MIN_SIZE, Liquifier.MAX_SIZE)
fun fmtSize(s: Float) = if (s < 10f) "%.1f px".format(s) else "${s.roundToInt()} px"

// ---------- sobre el lienzo ----------

/**
 * Junto al vértice elegido (tocar un vértice lo elige): si la línea hace ahí una punta o pasa en curva (en un extremo de
 * una línea abierta: si termina redonda o en punta), y quitarlo. No tapa la barra de la forma, que llega hasta [top] (px).
 */
@Composable
fun VertexChip(m: AppModel, top: Float) {
    val sh = m.shapes
    val g = sh.geo ?: return
    val i = sh.sel
    if (!g.vertexKind || i !in g.p.indices || m.doc == null) return
    // la vista del último cuadro (stateTick sube cada vez que se mueve): el vértice en la pantalla
    @Suppress("UNUSED_VARIABLE") val tick = m.stateTick
    val (x, y) = m.studio.toScreen(g.p[i])
    val bends = g.bends(i)
    if (!bends && !g.open && !sh.canRemove) return
    Layout(content = {
        Row(Modifier.shadow(10.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Th.bar)
            .border(1.dp, Th.ln, RoundedCornerShape(24.dp)).pointerInput(Unit) { detectTapGestures { } }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (bends) {
                val c = g.curveAt(i)
                ChipBtn("vsharp", "Vértice en punta", !c, "vtx-sharp") { sh.setCurve(false) }
                ChipBtn("vsmooth", "Vértice en curva", c, "vtx-smooth") { sh.setCurve(true) }
            } else if (g.open) {
                ChipBtn("eround", "Extremos redondos", !m.shPointed, "vtx-round") { sh.setPointed(false) }
                ChipBtn("epoint", "Extremos en punta", m.shPointed, "vtx-point") { sh.setPointed(true) }
            }
            if (sh.canRemove) {
                if (bends || g.open) Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(24.dp).background(Th.ln))
                ChipBtn("trash", "Quitar el vértice", false, "vtx-del") { sh.removeVertex() }
            }
        }
    }, modifier = Modifier.fillMaxSize()) { ms, c ->
        // debajo del vértice (o arriba, si no cabe), sin taparlo
        val p = ms.first().measure(c.copy(minWidth = 0, minHeight = 0))
        val gap = 26.dp.roundToPx(); val edge = 8.dp.roundToPx()
        val first = maxOf(edge, top.roundToInt() + edge)
        var py = (y + gap).roundToInt()
        if (py + p.height > c.maxHeight - edge) py = (y - gap - p.height).roundToInt()
        val px = (x - p.width / 2f).roundToInt().coerceIn(edge, maxOf(edge, c.maxWidth - p.width - edge))
        layout(c.maxWidth, c.maxHeight) { p.place(px, py.coerceIn(first, maxOf(first, c.maxHeight - p.height - edge))) }
    }
}

@Composable
private fun ChipBtn(icon: String, name: String, on: Boolean, tag: String, onClick: () -> Unit) {
    Box(Modifier.testTag(tag).size(46.dp).clip(CircleShape).background(if (on) Th.hi else Color.Transparent).hint(name).chosen(on).tap(onClick = onClick),
        contentAlignment = Alignment.Center) { Icon(icon, size = 23.dp, color = if (on) Th.acTx else Th.ink) }
}

/**
 * Indicador de rendimiento: la frecuencia de la pantalla, los cuadros por segundo mientras algo se mueve, lo que tarda
 * cada cuadro en el hilo de dibujo y cuántas muestras manda el lápiz. Sin movimiento, el lienzo no dibuja (en reposo).
 */
@Composable
fun PerfChip(m: AppModel, modifier: Modifier = Modifier) {
    val now by produceState(SystemClock.uptimeMillis()) { while (true) { delay(500); value = SystemClock.uptimeMillis() } }
    val hz = LocalView.current.display?.refreshRate?.takeIf { it > 1f } ?: m.refreshHz
    val p = m.perf
    val live = p != null && p.fps > 0f && now - m.perfAt < 1200
    val pen = m.penRate.takeIf { it > 0 && now - m.penRateAt < 1500 }
    val txt = buildString {
        append(Refresh.label(hz))
        if (p != null && live) {
            append(" · ${p.fps.roundToInt()} fps · ")
            append(String.format(Locale.getDefault(), "%.1f", p.avgMs)); append(" ms")
        } else append(" · en reposo")
        if (pen != null) append(" · lápiz $pen/s")
    }
    // si se pierden cuadros, el texto se pone naranja
    val slow = p != null && live && p.fps < hz * .85f
    Box(modifier.padding(vertical = 10.dp).testTag("perf").clip(RoundedCornerShape(14.dp)).background(Th.bar)
        .padding(horizontal = 10.dp, vertical = 5.dp)) { Txt(txt, size = 12.5.sp, color = if (slow) Th.acTx else Th.mu) }
}

@Composable
fun ZoomChip(m: AppModel, modifier: Modifier = Modifier) {
    if (m.doc == null) return
    val deg = Math.toDegrees(m.viewRot.toDouble()).roundToInt()
    val txt = m.zoomText + (if (deg != 0) " · ${(((deg % 360) + 540) % 360) - 180}°" else "") + (if (m.viewFlip) " · volteado" else "")
    // se toca un poco más allá de lo que se ve
    Box(modifier.padding(horizontal = 4.dp).testTag("zoom").clip(RoundedCornerShape(14.dp)).hint("Vista al $txt. Toca para ver el lienzo entero").tap {
        m.engine { it.view.fit(it.doc.w, it.doc.h); it.viewChanged() }
    }.heightIn(min = 46.dp).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(Th.bar).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon("fit", size = 14.dp, color = Th.mu, stroke = 2.2f)
            Txt(txt, size = 12.5.sp, color = Th.mu)
        }
    }
}

/**
 * Barra de la forma en edición: tipo, versión perfecta, deshacer, descartar y aplicar; debajo, cada vértice en punta o
 * en curva, quitar un vértice, los extremos (redondos o en punta) y cerrar o abrir la figura.
 */
@Composable
fun ShapeBar(m: AppModel, modifier: Modifier = Modifier) {
    val sh = m.shapes
    val g = sh.geo
    AnimatedVisibility(g != null, modifier, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it }) {
        val geo = sh.geo ?: return@AnimatedVisibility
        val vtx = sh.mode == "vtx"
        val kind = geo.kind
        val panel = Modifier.shadow(12.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.pn)
            .border(1.dp, Th.ln, RoundedCornerShape(16.dp))
        Column(Modifier.padding(top = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Options(panel, 6.dp, end = {
                Sep()
                IconBtn("undo", "Deshacer el último cambio de la forma", enabled = sh.canUndo) { sh.undo() }
                IconBtn("close", "Descartar la forma") { sh.discard() }
                Btn("Listo", icon = "check", pri = true) { sh.commit() }
            }) {
                Icon(if (vtx) "vtx" else "k_$kind", size = 20.dp, color = Th.acTx)
                Txt(if (vtx) "Vértices" else geo.name, Modifier.padding(horizontal = 4.dp), weight = FontWeight.Bold)
                if (!vtx) {
                    Sep()
                    for (k in Shapes.family(kind)) IconBtn("k_$k", "Convertir en: ${Shapes.NAME.getValue(k).lowercase()}", on = k == kind) { sh.convert(k) }
                    Btn("Perfecta") { sh.perfect() }
                }
            }
            val si = sh.sel
            val showVtx = geo.vertexKind && (vtx || geo.p.indices.any { geo.bends(it) })
            val showClose = geo.vertexKind && geo.p.size >= 3
            if (showVtx || geo.open || showClose) {
                Options(panel, 5.dp) {
                    var first = true
                    if (showVtx) {
                        first = false
                        // el vértice elegido (el último que se tocó) o, si no hay uno, todos
                        val one = si in geo.p.indices && (vtx || geo.bends(si))
                        Txt(if (one) "Vértice" else "Todos", Modifier.padding(horizontal = 4.dp), size = 13.sp, color = Th.mu)
                        val cur = when {
                            one -> geo.curveAt(si)
                            geo.p.indices.any { geo.bends(it) } -> geo.allCurve
                            vtx -> m.vtxCurve
                            else -> null
                        }
                        Seg(listOf("p" to "Punta", "c" to "Curva"), when (cur) { true -> "c"; false -> "p"; null -> "" }) { sh.setCurve(it == "c") }
                        if (one && geo.p.size >= 3) Btn("A todos") { sh.curveAll() }
                        if (sh.canRemove) Btn("Quitar vértice", icon = "trash") { sh.removeVertex() }
                    }
                    if (geo.open) {
                        if (!first) Sep()
                        first = false
                        Txt("Extremos", Modifier.padding(horizontal = 4.dp), size = 13.sp, color = Th.mu)
                        Seg(listOf("r" to "Redondos", "p" to "En punta"), if (m.shPointed) "p" else "r") { sh.setPointed(it == "p") }
                    }
                    if (showClose) {
                        if (!first) Sep()
                        Btn(if (geo.t == "poly") "Abrir forma" else "Cerrar forma", icon = if (geo.t == "poly") "vopen" else "vclose") { sh.toggleClosed() }
                    }
                }
            }
        }
    }
}
