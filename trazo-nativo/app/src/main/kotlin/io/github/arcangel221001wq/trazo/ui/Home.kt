package io.github.arcangel221001wq.trazo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.DrawingMeta
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Tamaños para empezar. Los de papel van en mm y se hacen a los ppp elegidos. */
class Preset(val name: String, val w: Double, val h: Double, val mm: Boolean = false) {
    val label get() = if (mm) "%.1f × %.1f cm".format(w / 10, h / 10) else "${w.toInt()} × ${h.toInt()} px"
    fun px(dpi: Float): Pair<Int, Int> = if (mm) (w / 25.4 * dpi).roundToInt() to (h / 25.4 * dpi).roundToInt() else w.toInt() to h.toInt()
}

val PRESETS = listOf(
    Preset("Pantalla", 2960.0, 1848.0), Preset("Cuadrado", 2048.0, 2048.0), Preset("4K", 3840.0, 2160.0),
    Preset("Horizontal", 2560.0, 1600.0), Preset("Vertical", 1600.0, 2560.0), Preset("Página A4", 210.0, 297.0, true),
    Preset("Página A5", 148.0, 210.0, true), Preset("Carta", 215.9, 279.4, true), Preset("Postal 4 × 6", 101.6, 152.4, true),
    Preset("Cómic", 168.3, 260.4, true), Preset("Publicación vertical", 1080.0, 1350.0), Preset("Historia de móvil", 1080.0, 1920.0),
    Preset("Video Full HD", 1920.0, 1080.0),
)

/** Un lienzo de [w] × [h] px, achicado sin deformarlo si algún lado pasa de [max]. */
fun fitCanvas(w: Int, h: Int, max: Int): Pair<Int, Int> {
    val k = minOf(1.0, max.toDouble() / maxOf(w, h, 1))
    return (w * k).roundToInt().coerceIn(16, max) to (h * k).roundToInt().coerceIn(16, max)
}

/** Crea un dibujo nuevo con un tamaño de la lista. */
fun newFromPreset(m: AppModel, p: Preset, dpi: Float = if (p.mm) 300f else 132f, paper: Int = 0xFFFFFF, name: String = "Sin título") {
    val (w0, h0) = p.px(dpi)
    val (w, h) = fitCanvas(w0, h0, m.maxSide)
    if (maxOf(w0, h0) > m.maxSide) m.say("El lienzo quedó en $w × $h px (el máximo es ${m.maxSide} px por lado)")
    m.newDrawing(w, h, dpi, paper, name)
}

/** La galería: tus obras en cuadrícula, con la barra de arriba para seleccionar, importar y crear. */
@Composable
fun Home(m: AppModel, act: Actions) {
    LaunchedEffect(Unit) { m.refreshGallery() }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var newMenu by remember { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(selecting && !act.fullShown) { selecting = false; selected.clear() }
    Column(Modifier.fillMaxSize().background(Th.bg)) {
        HomeBar({
            Wordmark(26.dp, fontSize = 22.sp)
            Gap(w = 14.dp)
            ModeSwitch(full = false) { act.openFull(false) }
        }) {
            if (selecting) {
                Txt(if (selected.isEmpty()) "Toca las obras" else "${selected.size} seleccionada" + if (selected.size == 1) "" else "s", color = Th.mu, size = 13.5.sp)
                Gap(w = 8.dp)
                TextBtn("Duplicar", enabled = selected.isNotEmpty()) {
                    m.duplicateDrawings(selected.toList()); selected.clear()
                }
                TextBtn("Borrar", enabled = selected.isNotEmpty(), color = Color(0xFFE5534B)) { confirmDelete = true }
                TextBtn("Listo", bold = true) { selecting = false; selected.clear() }
            } else {
                TextBtn("Seleccionar", enabled = m.gallery.isNotEmpty()) { selecting = true }
                Box {
                    TextBtn("Importar") { importMenu = true }
                    if (importMenu) DropMenu(listOf(
                        MenuItem("Pinceles (.abr o .trazopincel)", icon = "brush") { act.importBrush() },
                        MenuItem("Proyecto de Trazo (.trazo)", icon = "folder") { act.openProject() },
                        MenuItem("Imagen como dibujo nuevo", icon = "image") { act.openImage(false) },
                    ), { importMenu = false })
                }
                TextBtn("Foto") { act.takePhoto() }
                IconBtn("help", size = 40.dp, tint = Th.mu) { m.dialog = "help" }
                Box {
                    IconBtn("plus", Modifier.testTag("new"), size = 44.dp, iconSize = 26.dp, on = newMenu) { newMenu = !newMenu }
                    if (newMenu) NewCanvasMenu(m) { newMenu = false }
                }
            }
        }
        if (!m.galleryRead && m.gallery.isEmpty()) Reading()
        else if (m.gallery.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Wordmark(48.dp, text = false)
                    Txt("Tu galería está vacía", size = 20.sp, weight = FontWeight.Bold)
                    Txt("Toca + para empezar un lienzo, o importa una imagen o un proyecto.", color = Th.mu, lines = 4, align = TextAlign.Center)
                    Btn("Lienzo nuevo", icon = "plus", pri = true) { newMenu = true }
                }
            }
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = maxOf(2, (maxWidth / 230.dp).toInt())
            LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 6.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                items(m.gallery, key = { it.id }) { d ->
                    ArtworkCard(m, d, selecting, d.id in selected) {
                        if (selecting) { if (d.id in selected) selected.remove(d.id) else selected.add(d.id) } else m.openDrawing(d.id)
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        val n = selected.size
        Dlg(if (n == 1) "¿Borrar esta obra?" else "¿Borrar $n obras?", { confirmDelete = false }, actions = {
            Btn("Cancelar") { confirmDelete = false }
            Btn("Borrar", icon = "trash", pri = true) {
                confirmDelete = false
                m.deleteDrawings(selected.toList()); selected.clear(); selecting = false
            }
        }) { Txt("Se borran de este dispositivo y no se pueden recuperar.", color = Th.mu, lines = 3) }
    }
}

/** La barra de la galería: [left] a la izquierda y [right] a la derecha; si no caben las dos (media pantalla), [right] baja a otra fila. */
@Composable
private fun HomeBar(left: @Composable () -> Unit, right: @Composable () -> Unit) {
    val group: @Composable (Modifier, @Composable () -> Unit) -> Unit = { mod, content ->
        Row(mod.height(58.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
    Layout({ group(Modifier, left); group(Modifier.slides(), right) }, Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { (l, r), c ->
        val free = c.copy(minWidth = 0, minHeight = 0)
        val a = l.measure(free); val b = r.measure(free)
        val down = if (a.width + b.width + 8.dp.roundToPx() <= c.maxWidth) 0 else a.height - 12.dp.roundToPx()
        layout(c.maxWidth, down + b.height) { a.place(0, 0); b.place(c.maxWidth - b.width, down) }
    }
}

/** La galería todavía se está leyendo del disco. Casi siempre es un momento; si tarda, dice qué pasa. */
@Composable
private fun Reading() {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(500); late = true }
    if (late) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Spinner(); Txt("Cargando tus dibujos…", color = Th.mu)
    }
}

/**
 * Las dos versiones de Trazo en la misma app: la versión tablet (esta, la nativa) y la versión completa (con fotos, 3D,
 * texto y filtros). Tocar la otra pasa a ella.
 */
@Composable
fun ModeSwitch(full: Boolean, toOther: () -> Unit) {
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(11.dp)).background(Th.pn).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((label, on) in listOf("Tablet" to !full, "Completa" to full)) {
            Box(Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (on) Th.ac else Color.Transparent)
                .tap(!on, toOther).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Txt(label, color = if (on) Color.White else Th.mu, weight = FontWeight.SemiBold, size = 14.sp)
            }
        }
    }
}

@Composable
private fun TextBtn(text: String, enabled: Boolean = true, bold: Boolean = false, color: Color = Th.ink, onClick: () -> Unit) {
    Box(Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).tap(enabled, onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Txt(text, color = if (enabled) color else Th.mu.copy(alpha = .5f), weight = if (bold) FontWeight.Bold else FontWeight.SemiBold, size = 15.sp)
    }
}

/** El menú de «+»: los tamaños de la lista y uno personalizado. */
@Composable
private fun NewCanvasMenu(m: AppModel, close: () -> Unit) {
    val dy = with(LocalDensity.current) { 48.dp.roundToPx() }
    val dx = with(LocalDensity.current) { (-300).dp.roundToPx() }
    Popup(offset = IntOffset(dx, dy), onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        Column(Modifier.width(340.dp).shadow(18.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(Th.pn)
            .border(1.dp, Th.ln, RoundedCornerShape(16.dp))) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("Lienzo nuevo", Modifier.weight(1f), size = 17.sp, weight = FontWeight.Bold)
                IconBtn("tune", size = 38.dp, tint = Th.ac) { close(); m.dialog = "new" }
            }
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
                for (p in PRESETS) Row(Modifier.fillMaxWidth().height(48.dp).tap { close(); newFromPreset(m, p) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val r = (p.w / p.h).toFloat()
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(if (r >= 1) 24.dp else 24.dp * r).height(if (r >= 1) 24.dp / r else 24.dp).border(1.5.dp, Th.mu, RoundedCornerShape(3.dp)))
                    }
                    Txt(p.name, Modifier.weight(1f), weight = FontWeight.SemiBold, fit = true)
                    Txt(p.label, size = 12.5.sp, color = Th.mu)
                }
                Row(Modifier.fillMaxWidth().height(48.dp).tap { close(); m.dialog = "new" }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon("plus", size = 22.dp, color = Th.ac); Txt("Tamaño personalizado…", color = Th.ac, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Una obra: la miniatura con sombra, el nombre y el tamaño. Mantener abre su menú. */
@Composable
fun ArtworkCard(m: AppModel, d: DrawingMeta, selecting: Boolean, selected: Boolean, onClick: () -> Unit) {
    LaunchedEffect(d.id, d.updated) { m.loadGalleryThumb(d) }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.pointerInput(d.id, selecting) { detectTapGestures(onTap = { onClick() }, onLongPress = { if (!selecting) menu = true }) },
        horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentAlignment = Alignment.BottomCenter) {
            val t = m.galleryThumbs[d.id + ":" + d.updated]
            val r = if (d.w > 0 && d.h > 0) d.w.toFloat() / d.h else 4f / 3f
            val bw = if (r >= 4f / 3f) maxWidth else maxHeight * r
            val bh = if (r >= 4f / 3f) maxWidth / r else maxHeight
            Box(Modifier.size(bw, bh).shadow(10.dp, RoundedCornerShape(4.dp)).clip(RoundedCornerShape(4.dp)).background(Color.White)
                .then(if (selected) Modifier.border(3.dp, Th.ac, RoundedCornerShape(4.dp)) else Modifier)) {
                if (t != null) Image(t, d.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (selecting) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(24.dp).clip(CircleShape)
                    .background(if (selected) Th.ac else Color.Black.copy(alpha = .25f)).border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected) Icon("check", size = 16.dp, color = Color.White, stroke = 2.6f)
                }
            }
            if (menu) DropMenu(listOf(
                MenuItem("Abrir", icon = "image") { m.openDrawing(d.id) },
                MenuItem("Cambiar nombre…", icon = "text") { m.galleryTarget = d; m.dialog = "renameDrawing" },
                MenuItem("Duplicar", icon = "dup") { m.duplicateDrawings(listOf(d.id)) },
                null,
                MenuItem("Borrar…", icon = "trash") { m.galleryTarget = d; m.dialog = "deleteDrawing" },
            ), { menu = false })
        }
        Gap(h = 8.dp)
        Txt(d.name, weight = FontWeight.SemiBold, size = 14.sp)
        Txt("${d.w} × ${d.h} px · " + DateFormat.getDateInstance(DateFormat.SHORT).format(Date(d.updated)), size = 12.sp, color = Th.mu)
    }
}
