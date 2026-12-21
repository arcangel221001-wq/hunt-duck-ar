package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.DrawingMeta
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Tamaños para empezar (los de la versión web). Los de papel van en mm y se hacen a los ppp elegidos. */
class Preset(val name: String, val w: Double, val h: Double, val mm: Boolean = false) {
    val label get() = if (mm) "%.1f × %.1f cm".format(w / 10, h / 10) else "${w.toInt()} × ${h.toInt()}"
    fun px(dpi: Float): Pair<Int, Int> = if (mm) (w / 25.4 * dpi).roundToInt() to (h / 25.4 * dpi).roundToInt() else w.toInt() to h.toInt()
}

val PRESETS = listOf(
    Preset("Horizontal", 2560.0, 1600.0), Preset("Vertical", 1600.0, 2560.0), Preset("Pantalla de tableta", 2960.0, 1848.0),
    Preset("Cuadrado", 2048.0, 2048.0), Preset("Página A4", 210.0, 297.0, true), Preset("Página A5", 148.0, 210.0, true),
    Preset("Carta", 215.9, 279.4, true), Preset("Publicación vertical", 1080.0, 1350.0), Preset("Historia de móvil", 1080.0, 1920.0),
    Preset("Video Full HD", 1920.0, 1080.0),
)

/** Crea un dibujo nuevo con un tamaño de la lista (hasta 4096 px por lado, como la versión web). */
fun newFromPreset(m: AppModel, p: Preset, dpi: Float = if (p.mm) 300f else 72f, paper: Int = 0xFFFFFF, name: String = "Sin título") {
    var (w, h) = p.px(dpi)
    val k = minOf(1.0, 4096.0 / maxOf(w, h))
    if (k < 1.0) { w = (w * k).roundToInt(); h = (h * k).roundToInt(); m.say("El lienzo quedó en $w × $h px (el máximo es 4096 px por lado)") }
    m.newDrawing(w.coerceIn(16, 4096), h.coerceIn(16, 4096), dpi, paper, name)
}

@Composable
fun Home(m: AppModel, act: Actions) {
    LaunchedEffect(Unit) { m.refreshGallery() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Th.bg)) {
        val wide = maxWidth >= 760.dp
        if (wide) Row(Modifier.fillMaxSize()) {
            HomeNav(m, act, Modifier.width(250.dp).fillMaxHeight())
            Box(Modifier.width(1.dp).fillMaxHeight().background(Th.ln))
            HomeMain(m, act, Modifier.weight(1f), wide)
        } else Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Wordmark(26.dp, fontSize = 22.sp)
                Spacer(Modifier.weight(1f))
                Btn("Nuevo", icon = "plus", pri = true) { m.dialog = "new" }
                IconBtn("image") { act.openImage(false) }
                IconBtn("folder") { act.openProject() }
                IconBtn("help") { m.dialog = "help" }
            }
            HomeMain(m, act, Modifier.weight(1f), wide)
        }
    }
}

@Composable
fun HomeNav(m: AppModel, act: Actions, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Wordmark(30.dp, fontSize = 26.sp)
        Gap(h = 12.dp)
        Btn("Nuevo dibujo", icon = "plus", pri = true, modifier = Modifier.fillMaxWidth(), height = 46.dp) { m.dialog = "new" }
        Btn("Abrir imagen", icon = "image", modifier = Modifier.fillMaxWidth(), height = 44.dp) { act.openImage(false) }
        Btn("Abrir proyecto (.trazo)", icon = "folder", modifier = Modifier.fillMaxWidth(), height = 44.dp) { act.openProject() }
        Gap(h = 24.dp)
        for ((t, i, d) in listOf(Triple("Ajustes del S Pen", "nib", "pen"), Triple("Ajustes de gestos", "radial", "gest"),
            Triple("Gestos y atajos", "help", "help"), Triple("Acerca de Trazo", "info", "about"))) {
            Row(Modifier.fillMaxWidth().height(40.dp).clip(Th.r10).tap { m.dialog = d }.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(i, size = 18.dp, color = Th.mu); Txt(t, size = 13.5.sp, color = Th.mu)
            }
        }
    }
}

@Composable
fun HomeMain(m: AppModel, act: Actions, modifier: Modifier, wide: Boolean) {
    val pad = if (wide) 28.dp else 14.dp
    LazyVerticalGrid(GridCells.Adaptive(if (wide) 210.dp else 150.dp), modifier.fillMaxHeight(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(pad), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Hello() }
        item(span = { GridItemSpan(maxLineSpan) }) { Txt("Empieza con un tamaño", Modifier.padding(top = 8.dp), size = 17.sp, weight = FontWeight.Bold) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in PRESETS.chunked(if (wide) 5 else 2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in row) PresetCard(p, Modifier.weight(1f)) { newFromPreset(m, p) }
                    repeat((if (wide) 5 else 2) - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Txt(if (m.gallery.isEmpty()) "Todavía no hay dibujos: empieza uno nuevo" else "Recientes", Modifier.padding(top = 10.dp), size = 17.sp,
                weight = FontWeight.Bold, color = if (m.gallery.isEmpty()) Th.mu else Th.ink)
        }
        items(m.gallery, key = { it.id }) { d -> DrawingCard(m, d) }
    }
}

@Composable
fun Hello() {
    val wave = remember { PathParser().parsePathString("M14 112C70 40 126 24 170 62s86 52 128 14 70-60 108-48").toPath() }
    Box(Modifier.fillMaxWidth().height(130.dp)) {
        Canvas(Modifier.align(Alignment.CenterEnd).width(300.dp).height(100.dp)) {
            val k = size.width / 420f
            scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(wave, Th.ac.copy(alpha = .35f), style = Stroke(10f, cap = StrokeCap.Round))
            }
        }
        Column(Modifier.align(Alignment.CenterStart), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            Txt(if (h < 12) "Buenos días" else if (h < 19) "Buenas tardes" else "Buenas noches", size = 32.sp, weight = FontWeight.ExtraBold)
            Txt("¿Qué vas a dibujar hoy? Empieza un lienzo nuevo, abre una imagen o sigue con lo que dejaste.", color = Th.mu, lines = 2)
        }
    }
}

@Composable
fun PresetCard(p: Preset, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.height(64.dp).clip(Th.r10).background(Th.pn).border(1.dp, Th.ln, Th.r10).tap(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val r = (p.w / p.h).toFloat()
        Box(Modifier.width(28.dp).height(28.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.width(if (r >= 1) 26.dp else 26.dp * r).height(if (r >= 1) 26.dp / r else 26.dp).border(1.5.dp, Th.mu, RoundedCornerShape(3.dp)))
        }
        Column { Txt(p.name, size = 13.5.sp, weight = FontWeight.SemiBold); Txt(p.label, size = 12.sp, color = Th.mu) }
    }
}

@Composable
fun DrawingCard(m: AppModel, d: DrawingMeta) {
    LaunchedEffect(d.id, d.updated) { m.loadGalleryThumb(d) }
    var menu by remember { mutableStateOf(false) }
    val dy = with(LocalDensity.current) { 60.dp.roundToPx() }
    Column(Modifier.clip(Th.r10).background(Th.pn).border(1.dp, Th.ln, Th.r10)
        .pointerInput(d.id) { detectTapGestures(onTap = { m.openDrawing(d.id) }, onLongPress = { menu = true }) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(Th.st), contentAlignment = Alignment.Center) {
            val t = m.galleryThumbs[d.id + ":" + d.updated]
            if (t != null) Image(t, d.name, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        }
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(d.name, weight = FontWeight.SemiBold)
                Txt("${d.w} × ${d.h} · " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date(d.updated)), size = 12.sp, color = Th.mu)
            }
            Box {
                IconBtn("menu", size = 34.dp, iconSize = 18.dp, tint = Th.mu) { menu = true }
                if (menu) DropMenu(listOf(
                    MenuItem("Abrir", icon = "image") { m.openDrawing(d.id) },
                    MenuItem("Cambiar nombre…", icon = "text") { m.galleryTarget = d; m.dialog = "renameDrawing" },
                    MenuItem("Duplicar", icon = "dup") { m.store.io.execute { m.store.duplicate(d.id); m.refreshGallery() } },
                    null,
                    MenuItem("Borrar…", icon = "trash") { m.galleryTarget = d; m.dialog = "deleteDrawing" },
                ), { menu = false }, IntOffset(0, -dy * 3))
            }
        }
    }
}

@Suppress("unused")
private val keepColor = Color.Unspecified
