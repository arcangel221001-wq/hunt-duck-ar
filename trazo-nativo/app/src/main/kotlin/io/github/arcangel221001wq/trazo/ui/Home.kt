package io.github.arcangel221001wq.trazo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
fun newFromPreset(m: AppModel, p: Preset, dpi: Float = if (p.mm) 300f else 132f, paper: Int = 0xFFFFFF, name: String = "Sin título", animated: Boolean = false) {
    val (w0, h0) = p.px(dpi)
    val (w, h) = fitCanvas(w0, h0, m.maxSide)
    if (maxOf(w0, h0) > m.maxSide) m.say("El lienzo quedó en $w × $h px (el máximo es ${m.maxSide} px por lado)")
    m.newDrawing(w, h, dpi, paper, name, animated)
}

/** El tamaño con que empieza una animación: el de un video. */
private val FILM = PRESETS.last()

/** La galería: tus dibujos en cuadrícula, con la barra de arriba para seleccionar, importar y crear. */
@Composable
fun Home(m: AppModel, act: Actions) {
    LaunchedEffect(Unit) { m.refreshGallery() }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    // los lienzos para empezar salen del botón que se tocó: el «+» de arriba o el de la galería vacía
    var newMenu by remember { mutableStateOf(false) }
    var firstMenu by remember { mutableStateOf(false) }
    var importMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(selecting && !act.fullShown) { selecting = false; selected.clear() }
    Column(Modifier.fillMaxSize().background(Th.bg)) {
        HomeBar({
            Wordmark(26.dp, fontSize = 22.sp)
            Gap(w = 14.dp)
            ModeSwitch(full = false) { act.openFull(false) }
        }, end = {
            if (selecting) Btn("Listo", pri = true) { selecting = false; selected.clear() }
            else Box {
                IconBtn("plus", "Nuevo dibujo", Modifier.testTag("new"), size = 44.dp, iconSize = 26.dp, on = newMenu) { newMenu = !newMenu }
                if (newMenu) NewCanvasMenu(m, act) { newMenu = false }
            }
        }) {
            if (selecting) {
                Txt(if (selected.isEmpty()) "Toca los dibujos" else "${selected.size} seleccionado" + if (selected.size == 1) "" else "s", color = Th.mu, size = 13.5.sp)
                Gap(w = 8.dp)
                TextBtn("Duplicar", enabled = selected.isNotEmpty()) {
                    m.duplicateDrawings(selected.toList()); selected.clear()
                }
                TextBtn("Borrar", icon = "trash", enabled = selected.isNotEmpty(), color = Th.danTx) { confirmDelete = true }
            } else {
                TextBtn("Seleccionar", enabled = m.gallery.isNotEmpty()) { selecting = true }
                Box {
                    TextBtn("Importar") { importMenu = true }
                    if (importMenu) DropMenu(listOf(
                        MenuItem("Pinceles (.abr o .trazopincel)", icon = "brush") { act.importBrush() },
                        MenuItem("Proyecto de Trazo (.trazo)", icon = "folder") { act.openProject() },
                        MenuItem("Imagen como dibujo nuevo", icon = "image") { act.openImage(false) },
                        MenuItem("Video, para animar encima", icon = "video") { act.openVideo(false) },
                    ), { importMenu = false })
                }
                TextBtn("Tomar foto") { act.takePhoto() }
                IconBtn("help", "Ayuda: gestos y atajos", size = 44.dp, tint = Th.mu) { m.dialog = "help" }
            }
        }
        if (!m.galleryRead && m.gallery.isEmpty()) Reading()
        else if (m.gallery.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Wordmark(48.dp, text = false)
                    Txt("Tu galería está vacía", size = 20.sp, weight = FontWeight.Bold)
                    Txt("Elige un lienzo para empezar, o importa una imagen, un video o un proyecto.", color = Th.mu, lines = 4, align = TextAlign.Center)
                    Box(Modifier.padding(top = 8.dp)) {
                        Btn("Nuevo dibujo", icon = "plus", pri = true, height = 46.dp) { firstMenu = true }
                        if (firstMenu) NewCanvasMenu(m, act) { firstMenu = false }
                    }
                }
            }
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = maxOf(2, (maxWidth / 230.dp).toInt())
            LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
        Dlg(if (n == 1) "¿Borrar este dibujo?" else "¿Borrar $n dibujos?", { confirmDelete = false }, actions = {
            Btn("Cancelar") { confirmDelete = false }
            Btn("Borrar", icon = "trash", danger = true) {
                confirmDelete = false
                m.deleteDrawings(selected.toList()); selected.clear(); selecting = false
            }
        }) { Para(if (n == 1) "Se borra de esta tableta y no se puede recuperar." else "Se borran de esta tableta y no se pueden recuperar.") }
    }
}

/**
 * La barra de la galería: [left] a la izquierda, y a la derecha [right] y [end]; si no caben (media pantalla), estos bajan a otra fila. Si
 * tampoco así caben, [right] se desliza y [end] queda a la vista.
 */
@Composable
private fun HomeBar(left: @Composable () -> Unit, end: @Composable () -> Unit, right: @Composable () -> Unit) {
    @Composable fun group(mod: Modifier, content: @Composable RowScope.() -> Unit) =
        Row(mod.height(58.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
    Layout({ group(Modifier) { left() }; group(Modifier) { group(Modifier.weight(1f, fill = false).slides()) { right() }; end() } }, Modifier.fillMaxWidth().padding(horizontal = 14.dp)) { (l, r), c ->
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
    Row(Modifier.height(42.dp).clip(RoundedCornerShape(11.dp)).background(Th.pn).padding(3.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for ((label, on) in listOf("Tablet" to !full, "Completa" to full)) {
            Box(Modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (on) Th.ac else Color.Transparent)
                .pick(on, Role.Tab) { if (!on) toOther() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Txt(label, color = if (on) Th.onAc else Th.ink, weight = FontWeight.SemiBold, size = 14.sp)
            }
        }
    }
}

@Composable
private fun TextBtn(text: String, icon: String? = null, enabled: Boolean = true, color: Color = Th.ink, onClick: () -> Unit) {
    Row(Modifier.height(44.dp).alpha(if (enabled) 1f else .38f).clip(RoundedCornerShape(10.dp)).tap(enabled, onClick).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, size = 18.dp, color = color)
        Txt(text, color = color, weight = FontWeight.SemiBold, size = 15.sp)
    }
}

/** Los lienzos para empezar un dibujo: uno a medida y los de la lista. */
@Composable
private fun NewCanvasMenu(m: AppModel, act: Actions, close: () -> Unit) = Menu(close, Modifier.width(340.dp)) {
    @Composable fun row(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().height(48.dp).tap(onClick = onClick)
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    Txt("Nuevo dibujo", Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp).semantics { heading() }, size = 17.sp, weight = FontWeight.Bold)
    // arriba de todo: al final de la lista habría que deslizarla para encontrarlo
    row({ close(); m.dialog = "new" }) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { Icon("plus", size = 22.dp, color = Th.acTx) }
        Txt("Tamaño personalizado…", color = Th.acTx, weight = FontWeight.SemiBold)
    }
    row({ close(); newFromPreset(m, FILM, animated = true) }) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { Icon("film", size = 22.dp, color = Th.acTx) }
        Txt("Animación", Modifier.weight(1f), color = Th.acTx, weight = FontWeight.SemiBold)
        Txt(FILM.label, size = 12.5.sp, color = Th.mu)
    }
    row({ close(); act.openVideo(false) }) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { Icon("video", size = 22.dp, color = Th.acTx) }
        Txt("Animar sobre un video…", color = Th.acTx, weight = FontWeight.SemiBold)
    }
    Sep(vertical = false)
    Column(Modifier.heightIn(max = 500.dp).scrolls().padding(bottom = 6.dp)) {
        for (p in PRESETS) row({ close(); newFromPreset(m, p) }) {
            val r = (p.w / p.h).toFloat()
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(if (r >= 1) 24.dp else 24.dp * r).height(if (r >= 1) 24.dp / r else 24.dp).border(1.5.dp, Th.mu, RoundedCornerShape(3.dp)))
            }
            Txt(p.name, Modifier.weight(1f), weight = FontWeight.SemiBold, fit = true)
            Txt(p.label, size = 12.5.sp, color = Th.mu)
        }
    }
}

/** Lo que distingue a una animación en la galería: cuántos cuadros tiene. */
@Composable
private fun FilmBadge(n: Int, modifier: Modifier) = Row(modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xE617181B)).padding(horizontal = 7.dp, vertical = 3.dp)
    .clearAndSetSemantics { contentDescription = if (n == 1) "Animación de 1 cuadro" else "Animación de $n cuadros" },
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Icon("film", size = 15.dp, color = Color.White); Txt("$n", size = 12.sp, color = Color.White, weight = FontWeight.SemiBold)
}

/** Un dibujo de la galería: la miniatura con sombra, el nombre, el tamaño y la fecha. Mantenerlo apretado, o «⋯», abre su menú. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtworkCard(m: AppModel, d: DrawingMeta, selecting: Boolean, selected: Boolean, onClick: () -> Unit) {
    LaunchedEffect(d.id, d.updated) { m.loadGalleryThumb(d) }
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column((if (selecting) Modifier.clip(shape).flip(selected, Role.Checkbox) { onClick() }
        else Modifier.clip(shape).tapHold("Más opciones", { menu = true }, onClick)).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(4f / 3f), contentAlignment = Alignment.BottomCenter) {
            val t = m.galleryThumbs[d.id + ":" + d.updated]
            val r = if (d.w > 0 && d.h > 0) d.w.toFloat() / d.h else 4f / 3f
            val bw = if (r >= 4f / 3f) maxWidth else maxHeight * r
            val bh = if (r >= 4f / 3f) maxWidth / r else maxHeight
            Box(Modifier.size(bw, bh).shadow(10.dp, RoundedCornerShape(4.dp)).clip(RoundedCornerShape(4.dp)).background(Color.White)
                .then(if (selected) Modifier.border(3.dp, Th.ac, RoundedCornerShape(4.dp)) else Modifier)) {
                if (t != null) Image(t, d.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (d.frames > 0) FilmBadge(d.frames, Modifier.align(Alignment.BottomStart).padding(8.dp))
                if (selecting) Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(26.dp).clip(CircleShape)
                    .background(if (selected) Th.ac else Color.Black.copy(alpha = .45f)).border(2.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected) Icon("check", size = 16.dp, color = Th.onAc, stroke = 2.6f)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(d.name, weight = FontWeight.SemiBold, size = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt("${d.w} × ${d.h} px", size = 12.sp, color = Th.mu)
                    Txt(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(d.updated)), size = 12.sp, color = Th.mu)
                }
            }
            if (!selecting) Box {
                IconBtn("dots", "Opciones de «${d.name}»", size = 44.dp, iconSize = 20.dp, tint = Th.mu) { menu = true }
                if (menu) DropMenu(listOf(
                    MenuItem("Abrir", icon = "image") { m.openDrawing(d.id) },
                    MenuItem("Cambiar nombre…", icon = "text") { m.galleryTarget = d; m.dialog = "renameDrawing" },
                    MenuItem("Duplicar", icon = "dup") { m.duplicateDrawings(listOf(d.id)) },
                    null,
                    MenuItem("Borrar…", icon = "trash", danger = true) { m.galleryTarget = d; m.dialog = "deleteDrawing" },
                ), { menu = false })
            }
        }
    }
}
