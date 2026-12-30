package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.BrushLib
import io.github.arcangel221001wq.trazo.createBrush
import io.github.arcangel221001wq.trazo.duplicateBrush
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.openEditor
import io.github.arcangel221001wq.trazo.padSample
import io.github.arcangel221001wq.trazo.renameBrush
import io.github.arcangel221001wq.trazo.sample
import io.github.arcangel221001wq.trazo.setBrushKind
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---------- biblioteca ----------

/**
 * La biblioteca de pinceles: «Mis pinceles» (los que crea la persona), los grupos importados (p. ej. de un .abr de
 * Photoshop) y los grupos de fábrica. Tocar un pincel lo elige; tocar el elegido abre el editor; mantenerlo (o «⋯»)
 * muestra Editar, Duplicar, Compartir, Cambiar nombre, Eliminar o Restablecer. Mantener un grupo importado (o su «⋯»):
 * Cambiar nombre o Eliminar grupo.
 */
@Composable
fun BrushLibrary(m: AppModel, act: Actions, docked: Boolean = false, w: Dp = 500.dp) {
    val tool = m.tool.takeIf { it in setOf("paint", "smudge", "erase") } ?: "paint"
    val cur = m.brushId(tool)
    val mine = m.brushLib.list
    // los grupos: clave, nombre y pinceles
    val groups = listOf(LibGroup("m", BrushLib.MINE, mine.filter { it.group.isEmpty() }.map { it.id })) +
        m.brushLib.groups().map { (n, ids) -> LibGroup("i:$n", n, ids) } +
        Brushes.sets.map { (n, ids) -> LibGroup("f:$n", n, ids) }
    val sel = m.libGroup?.takeIf { k -> groups.any { it.key == k } }
        ?: (groups.firstOrNull { cur in it.ids } ?: groups.first { it.key.startsWith("f:") }).key
    val shown = groups.first { it.key == sel }
    var edit by remember { mutableStateOf(false) }
    // fijo y angosto: los grupos en una fila y los pinceles más bajos; ancho, como abierto desde la barra
    val narrow = docked && w < 440.dp
    // en el título, solo íconos: si es angosto o con la letra grande no caben los nombres
    val room = if (docked || m.studio.areaW <= 0f) w else minOf(w, (m.studio.areaW - 16f).dp)
    val icons = narrow || room < 360.dp * LocalDensity.current.fontScale
    val btn = if (room < 330.dp) 36.dp else 40.dp
    val fold = folded(m, "brushes", docked)
    Column(Modifier.width(w).then(panelHeight(docked, fold, 600.dp))) {
        Header(when (tool) { "smudge" -> "Difuminar con"; "erase" -> "Borrar con"; else -> "Pinceles" }, grip = docked) {
            if (icons) {
                if (!edit) {
                    IconBtn("import", "Importar pinceles", Modifier.size(btn, 44.dp), iconSize = 20.dp) { act.importBrush() }
                    IconBtn("plus", "Crear un pincel", Modifier.size(btn, 44.dp), iconSize = 20.dp) { if (!docked) m.studio.pop = null; m.createBrush() }
                }
                IconBtn(if (edit) "back" else "tune", if (edit) "Volver a la biblioteca" else "Ajustes del pincel", Modifier.size(btn, 44.dp), iconSize = 20.dp) { edit = !edit }
            } else {
                if (!edit) {
                    IconBtn("import", "Importar pinceles") { act.importBrush() }
                    Btn("Crear", icon = "plus") { m.studio.pop = null; m.createBrush() }
                    Gap(w = 4.dp)
                }
                Btn(if (edit) "Biblioteca" else "Ajustes", icon = if (edit) "back" else "tune") { edit = !edit }
            }
            PinBtns(m, "brushes", if (icons) btn else 40.dp)
        }
        if (fold) return@Column
        if (edit) { BrushSettingsPanel(m, cur); return@Column }
        if (narrow) {
            // los grupos en una fila que se desliza (hasta el elegido, si no se ve), y debajo sus pinceles
            val chips = rememberLazyListState()
            val selIdx = groups.indexOfFirst { it.key == sel }
            LaunchedEffect(selIdx) {
                if (selIdx < 0) return@LaunchedEffect
                val info = chips.layoutInfo
                val it = info.visibleItemsInfo.firstOrNull { v -> v.index == selIdx }
                if (it == null || it.offset < info.viewportStartOffset || it.offset + it.size > info.viewportEndOffset) chips.scrollToItem(selIdx)
            }
            LazyRow(Modifier.fillMaxWidth().fadeEnds(chips), state = chips, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(groups, key = { it.key }) { g -> GroupChip(m, g, g.key == sel) }
            }
            Column(Modifier.weight(1f).scrolls().padding(horizontal = 8.dp, vertical = 6.dp).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (shown.key == "m" && shown.ids.isEmpty()) EmptyMine(m, act)
                for (id in shown.ids) BrushRow(m, act, tool, id, id == cur, compact = true)
            }
            return@Column
        }
        Row(Modifier.weight(1f, fill = docked)) {
            Column(Modifier.width(158.dp).scrolls().padding(start = 8.dp, bottom = 8.dp)) {
                groups.forEachIndexed { i, g ->
                    GroupRow(m, g, g.key == sel)
                    // una raya después de «Mis pinceles» y después de los importados
                    val next = groups.getOrNull(i + 1)
                    if (i == 0 || (g.key.startsWith("i:") && next?.key?.startsWith("f:") == true))
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln))
                }
            }
            Column(Modifier.weight(1f).scrolls().padding(horizontal = 8.dp, vertical = 2.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (shown.key == "m" && shown.ids.isEmpty()) EmptyMine(m, act)
                for (id in shown.ids) BrushRow(m, act, tool, id, id == cur)
            }
        }
    }
}

/** Un grupo de la biblioteca: [key] es «m», «i:<nombre>» (importado) o «f:<nombre>» (de fábrica). */
private class LibGroup(val key: String, val name: String, val ids: List<String>) {
    val imported get() = key.startsWith("i:")
    /** Se muestra cuántos tiene (los de fábrica no). */
    val counted get() = !key.startsWith("f:") && ids.isNotEmpty()
}

/** Cambiar nombre o eliminar un grupo importado. */
@Composable
private fun GroupMenu(m: AppModel, g: LibGroup, onClose: () -> Unit) = DropMenu(listOf(
    MenuItem("Cambiar nombre", icon = "text") { m.groupTarget = g.name; m.dialog = "renameGroup" },
    MenuItem("Eliminar grupo", icon = "trash", danger = true) { m.groupTarget = g.name; m.dialog = "deleteGroup" },
), onClose)

/** Tocar un grupo lo muestra; mantenerlo, si es importado, abre su menú. */
private fun Modifier.group(m: AppModel, g: LibGroup, on: Boolean, onMenu: () -> Unit) =
    chosen(on).tapHold("Cambiar el nombre o eliminar el grupo", if (g.imported) onMenu else null) { m.libGroup = g.key }

@Composable
private fun GroupRow(m: AppModel, g: LibGroup, on: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent)
        .group(m, g, on) { menu = true }.padding(start = 12.dp, end = if (g.imported && on) 0.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(g.name, Modifier.weight(1f), color = if (on) Th.acTx else Th.ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            lines = if (g.imported) 2 else 1, fit = !g.imported)
        if (g.counted) Txt("${g.ids.size}", Modifier.padding(start = 4.dp), size = 12.sp, color = Th.mu)
        Box {
            if (g.imported && on) IconBtn("dots", "Opciones del grupo", Modifier.size(34.dp, 44.dp), iconSize = 18.dp, tint = Th.mu) { menu = true }
            if (menu) GroupMenu(m, g) { menu = false }
        }
    }
}

@Composable
private fun GroupChip(m: AppModel, g: LibGroup, on: Boolean) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(Modifier.height(40.dp).clip(shape).background(if (on) Th.hi else Th.bg).border(1.dp, if (on) Color.Transparent else Th.ln, shape)
        .group(m, g, on) { menu = true }.padding(horizontal = 13.dp), contentAlignment = Alignment.Center) {
        Txt(if (g.counted) "${g.name} · ${g.ids.size}" else g.name, size = 13.sp, color = if (on) Th.acTx else Th.ink,
            weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
        if (menu) GroupMenu(m, g) { menu = false }
    }
}

@Composable
private fun EmptyMine(m: AppModel, act: Actions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("Todavía no tienes pinceles propios", weight = FontWeight.SemiBold, lines = 2)
        Para("Crea uno desde cero, duplica uno de la biblioteca (mantenlo apretado) o importa pinceles: un archivo .trazopincel " +
            "o pinceles de Photoshop (.abr), que quedan en su propio grupo.", size = 13.sp)
        Btn("Crear pincel", icon = "plus", pri = true) { m.studio.pop = null; m.createBrush() }
        Btn("Importar pinceles…", icon = "import") { act.importBrush() }
    }
}

@Composable
private fun BrushRow(m: AppModel, act: Actions, tool: String, id: String, on: Boolean, compact: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    val name = Brushes.def(id).name
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Th.ac.copy(alpha = .16f) else Th.bg)
        .border(1.5.dp, if (on) Th.ac else Color.Transparent, RoundedCornerShape(10.dp)).chosen(on)
        .tapHold("Más opciones", { menu = true }) { if (on) m.openEditor(id) else m.pickBrush(tool, id) }.padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (compact) {
            // fijo al costado: el nombre y la muestra en una sola fila, para que quepan más
            Txt(name, Modifier.width(104.dp), size = 13.sp, weight = FontWeight.SemiBold, fit = true)
            BrushSample(m, id, Modifier.padding(vertical = 6.dp).weight(1f).height(34.dp))
        } else Column(Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp)) {
            Txt(name, size = 13.sp, weight = FontWeight.SemiBold)
            BrushSample(m, id, Modifier.fillMaxWidth().height(40.dp))
        }
        Box {
            IconBtn("dots", "Opciones de «$name»", Modifier.size(38.dp, 46.dp), iconSize = 18.dp, tint = Th.mu) { menu = true }
            if (menu) DropMenu(listOf(
                MenuItem("Editar", icon = "tune") { m.openEditor(id) },
                MenuItem("Duplicar", icon = "dup") { m.duplicateBrush(id) },
                MenuItem("Compartir", icon = "share") { act.shareBrush(id) },
            ) + if (m.brushLib.isMine(id)) listOf(
                MenuItem("Cambiar nombre", icon = "text") { m.editBrush = id; m.dialog = "renameBrush" },
                null,
                MenuItem("Eliminar", icon = "trash", danger = true) { m.editBrush = id; m.brushDelBack = false; m.dialog = "deleteBrush" },
            ) else listOf(null, MenuItem("Restablecer", icon = "reset") { m.resetBrush(id) }), onClose = { menu = false })
        }
    }
}

/** La muestra del pincel hecha por el motor (con sus ajustes de ahora); mientras llega, un dibujo aproximado. */
@Composable
fun BrushSample(m: AppModel, id: String, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.roundToPx() }; val h = with(d) { maxHeight.roundToPx() }
        val rgb = Th.ink.toArgb() and 0xFFFFFF
        val pre = "$id|$w|$h|$rgb"
        val s = m.samples[pre]
        val b = m.brush[id]
        val kind = Brushes.def(id).kind
        LaunchedEffect(pre, b, kind) { m.sample(id, w, h, rgb) }
        if (s != null) Image(s.img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        else BrushPreview(m, id, Modifier.fillMaxSize())
    }
}

// ---------- editor ----------

private val TABS = listOf("forma" to "Forma", "trazo" to "Trazo", "afilado" to "Afilado", "grano" to "Grano", "presion" to "Presión", "general" to "General")

/**
 * Editor de pinceles: arriba el nombre (en los propios) y una zona de prueba donde se dibuja con el pincel de verdad;
 * abajo, los ajustes por pestañas. Los cambios se ven al momento y se guardan solos.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrushEditorDialog(m: AppModel, act: Actions, close: () -> Unit) {
    val id = m.editBrush
    val b = id?.let { m.brush[it] }
    if (id == null || b == null || !Brushes.isBrush(id)) { SideEffect(close); return }
    val mine = m.brushLib.get(id)
    var tab by remember { mutableStateOf("forma") }
    Dlg("Editor de pinceles", close, width = 920.dp, actions = {
        Btn("Duplicar", icon = "dup") { m.duplicateBrush(id) }
        Btn("Compartir", icon = "share") { act.shareBrush(id) }
        if (mine != null) Btn("Eliminar", icon = "trash") { m.brushDelBack = true; m.dialog = "deleteBrush" }
        else Btn("Restablecer", icon = "reset") { m.resetBrush(id) }
        Gap(w = 12.dp)
        Btn("Listo", icon = "check", pri = true, onClick = close)
    }) {
        // nombre y tipo (en una ventana angosta, el nombre en su propia fila)
        FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            if (mine != null) {
                BrushName(m, id, mine.name, Modifier.weight(1f).widthIn(min = 200.dp))
                Seg(listOf("paint" to "Pinta", "erase" to "Borra", "smudge" to "Difumina"), when (mine.kind) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }) {
                    m.setBrushKind(id, when (it) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT })
                }
            } else {
                Column(Modifier.weight(1f)) {
                    Txt(Brushes.def(id).name, weight = FontWeight.Bold, size = 16.sp)
                    Para("Pincel de fábrica: los cambios se guardan, y «Restablecer» lo deja como venía. «Duplicar» crea uno tuyo.", size = 12.5.sp)
                }
            }
        }
        TestPad(m, id, Modifier.fillMaxWidth().height(170.dp))
        val pane: @Composable (Modifier) -> Unit = { mod ->
            Column(mod.scrolls().padding(start = 6.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when (tab) {
                    "forma" -> ShapeTab(m, act, id)
                    "trazo" -> StrokeTab(m, id)
                    "afilado" -> TaperTab(m, id)
                    "grano" -> GrainTab(m, id)
                    "presion" -> PressureTab(m, id)
                    else -> GeneralTab(m, id)
                }
            }
        }
        BoxWithConstraints {
            // en una ventana angosta, las pestañas van arriba y los nombres dejan más lugar a los deslizadores
            val tight = maxWidth < 440.dp
            CompositionLocalProvider(LabelWidth provides if (tight) 104.dp else if (maxWidth < 620.dp) 112.dp else 150.dp) {
                if (tight) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Seg(TABS, tab) { tab = it }
                    pane(Modifier.fillMaxWidth().height(300.dp))
                } else Row(Modifier.fillMaxWidth().height(360.dp)) {
                    Column(Modifier.width(150.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for ((k, label) in TABS) {
                            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (k == tab) Th.hi else Color.Transparent)
                                .pick(k == tab, Role.Tab) { tab = k }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                Txt(label, color = if (k == tab) Th.acTx else Th.ink, weight = if (k == tab) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                    Box(Modifier.padding(horizontal = 8.dp).width(1.dp).fillMaxSize().background(Th.ln))
                    pane(Modifier.weight(1f))
                }
            }
        }
    }
}

/** El nombre de un pincel propio: se guarda solo un momento después de escribir, y siempre al cerrar el editor. */
@Composable
private fun BrushName(m: AppModel, id: String, now: String, modifier: Modifier) {
    val name = remember(id) { mutableStateOf(now) }
    fun save() { if (name.value.isNotBlank() && name.value.trim() != m.brushLib.get(id)?.name) m.renameBrush(id, name.value) }
    Field(name.value, { name.value = it.take(60) }, "Nombre del pincel", modifier) { save() }
    LaunchedEffect(id, name.value) { delay(600); save() }
    DisposableEffect(id) { onDispose { save() } }
}

private fun pct(v: Float) = "${(v * 100).roundToInt()} %"

/** El ancho de los nombres de los ajustes del editor. */
private val LabelWidth = compositionLocalOf { 150.dp }

@Composable
private fun ERow(label: String, v: Float, text: String, enabled: Boolean = true, onChange: (Float) -> Unit) {
    Row(Modifier.heightIn(min = 42.dp).sliderRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(label, Modifier.width(LabelWidth.current), size = 13.5.sp, color = if (enabled) Th.mu else Th.mu.copy(alpha = .5f), fit = true)
        HSlider(v, Modifier.weight(1f), enabled = enabled) { x, _ -> onChange(x) }
        Txt(text, Modifier.widthIn(min = 58.dp), size = 13.sp)
    }
}

@Composable
private fun Note(text: String) = Para(text, Modifier.padding(vertical = 4.dp), size = 12.5.sp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShapeTab(m: AppModel, act: Actions, id: String) {
    val b = m.brush[id] ?: return
    Txt("Punta", Modifier.padding(top = 4.dp, bottom = 6.dp).semantics { heading() }, weight = FontWeight.SemiBold)
    val keys = Tips.builtin.map { it.first } + (if (b.tip.startsWith("img:")) listOf(b.tip) else emptyList())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in keys) TipTile(m, k, b.tip == k, b.hardness) { m.setBrush(id) { it.tip = k } }
        Column(Modifier.size(TILE_W, TILE_H).clip(RoundedCornerShape(10.dp)).border(1.dp, Th.mu.copy(alpha = .5f), RoundedCornerShape(10.dp))
            .tap { act.importTip(id) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon("image", size = 26.dp, color = Th.mu)
            Gap(h = 4.dp)
            Txt("Importar imagen", size = 12.sp, color = Th.mu, fit = true, align = TextAlign.Center)
        }
    }
    if (b.tip.startsWith("img:")) Line(Modifier.padding(top = 6.dp)) {
        if (m.tipUri != null && m.tipKey == b.tip) Btn("Invertir", icon = "invert") { act.importTip(id, invert = true) }
        Note("Lo oscuro (o lo opaco) de la imagen es la tinta.")
    }
    Gap(h = 8.dp)
    val round = b.tip.isEmpty()
    ERow("Dureza", b.hardness, if (round) pct(b.hardness) else "—", enabled = round) { v -> m.setBrush(id) { it.hardness = v } }
    ERow("Redondez", b.roundness, pct(b.roundness)) { v -> m.setBrush(id) { it.roundness = v.coerceAtLeast(.05f) } }
    ERow("Ángulo", (b.angle + 180f) / 360f, "${b.angle.roundToInt()}°") { v -> m.setBrush(id) { it.angle = (v * 360f - 180f).roundToInt().toFloat() } }
    ERow("Giro al azar", b.rotJitter, pct(b.rotJitter)) { v -> m.setBrush(id) { it.rotJitter = v } }
    Line(Modifier.padding(vertical = 6.dp)) {
        Toggle("Seguir el trazo", b.follow, icon = "rot45") { v -> m.setBrush(id) { it.follow = v } }
        Note("La punta gira con la dirección de la línea.")
    }
}

/** Las puntas: las de fábrica y «Importar imagen» caben en una fila del editor. */
private val TILE_W = 72.dp
private val TILE_H = 88.dp

/** Una punta para elegir: su imagen (o la redonda con su dureza) y su nombre. */
@Composable
private fun TipTile(m: AppModel, key: String, on: Boolean, hardness: Float, onClick: () -> Unit) {
    Column(Modifier.size(TILE_W, TILE_H).clip(RoundedCornerShape(10.dp)).background(if (on) Th.ac.copy(alpha = .16f) else Th.pn)
        .border(1.5.dp, if (on) Th.ac else Th.ln, RoundedCornerShape(10.dp)).pick(on, onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Th.st), contentAlignment = Alignment.Center) {
            if (key.isEmpty()) Canvas(Modifier.size(44.dp)) {
                val r = size.minDimension / 2
                val h = hardness.coerceIn(0f, .97f)
                drawCircle(Brush.radialGradient(h to Color.White, (h + (1 - h) * .3f) to Color.White.copy(alpha = .72f),
                    (h + (1 - h) * .6f) to Color.White.copy(alpha = .3f), 1f to Color.Transparent, center = center, radius = r), r)
            } else {
                val img = remember(key, m.brushLib.tipVersion) { m.brushLib.tipBitmap(key)?.asImageBitmap() }
                if (img != null) Image(img, null, Modifier.size(50.dp), contentScale = ContentScale.Fit)
            }
        }
        Gap(h = 3.dp)
        Txt(Tips.name(key), size = 12.sp, color = if (on) Th.ink else Th.mu, fit = true)
    }
}

/** Separación: 1 % a 200 % del tamaño, con más detalle en los valores chicos. */
private fun spToV(s: Float) = sqrt(((s - .01f) / 1.99f).coerceIn(0f, 1f))
private fun vToSp(v: Float) = (.01f + 1.99f * v.coerceIn(0f, 1f).pow(2)).let { (it * 100).roundToInt() / 100f }

@Composable
private fun StrokeTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    ERow("Espaciado", spToV(b.spacing), pct(b.spacing)) { v -> m.setBrush(id) { it.spacing = vToSp(v) } }
    ERow("Dispersión", b.scatter, pct(b.scatter)) { v -> m.setBrush(id) { it.scatter = v } }
    ERow("Cantidad", (b.count - 1) / 7f, "${b.count}") { v -> m.setBrush(id) { it.count = 1 + (v * 7f).roundToInt() } }
    ERow("Variación de tamaño", b.sizeJitter, pct(b.sizeJitter)) { v -> m.setBrush(id) { it.sizeJitter = v } }
    ERow("Variación de tinta", b.jitter, pct(b.jitter)) { v -> m.setBrush(id) { it.jitter = v } }
    ERow("Estabilización", b.smoothing / 100f, "${b.smoothing.roundToInt()}") { v -> m.setBrush(id) { it.smoothing = (v * 100f).roundToInt().toFloat() } }
    Note("Con dispersión y cantidad, cada paso deja varias estampas alrededor de la línea (follaje, salpicaduras, estrellas).")
}

@Composable
private fun TaperTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    ERow("Al empezar", b.taperIn, pct(b.taperIn)) { v -> m.setBrush(id) { it.taperIn = v } }
    ERow("Al terminar", b.taperOut, pct(b.taperOut)) { v -> m.setBrush(id) { it.taperOut = v } }
    Note("El trazo empieza y termina en punta. El final se afila al levantar el lápiz. En las formas, el afilado se usa con «Extremos: En punta».")
}

/** Escala del grano: de ×0,05 a ×10, con el mismo detalle a cada lado de ×1. */
private fun gsToV(s: Float) = (ln(s.coerceIn(.05f, 10f) / .05f) / ln(200f)).coerceIn(0f, 1f)
private fun vToGs(v: Float) = (.05f * 200f.pow(v.coerceIn(0f, 1f))).let { (it * 100).roundToInt() / 100f }.coerceIn(.05f, 10f)

@Composable
private fun GrainTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    val own = b.grainImg.takeIf { it.isNotEmpty() }
    if (own != null) {
        // la textura que vino con el pincel (p. ej. de Photoshop)
        val img = remember(own) { m.brushLib.grainBitmap(own)?.asImageBitmap() }
        Row(Modifier.padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Th.st).border(1.dp, Th.ln, RoundedCornerShape(8.dp))) {
                if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Txt("Textura del pincel", weight = FontWeight.SemiBold)
                Para(if (img != null) "Vino con el pincel. Lo claro deja pasar la tinta y lo oscuro la frena." else "No se encuentra su imagen: se usa el papel.",
                    size = 12.5.sp)
            }
            Btn("Usar el papel", icon = "reset") { m.setBrush(id) { it.grainImg = "" } }
        }
    }
    ERow("Grano", b.grain, pct(b.grain)) { v -> m.setBrush(id) { it.grain = v } }
    ERow("Escala del grano", gsToV(b.grainScale), if (b.grainScale < 1f) "×%.2f".format(b.grainScale) else "×%.1f".format(b.grainScale)) { v ->
        m.setBrush(id) { it.grainScale = vToGs(v) }
    }
    Note(if (own != null) "La textura queda fija en el lienzo y se repite; la escala la agranda o la achica."
    else "El grano es la textura del papel: queda fija en el lienzo, como la tiza sobre una hoja rugosa.")
}

@Composable
private fun PressureTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    Line(Modifier.padding(vertical = 6.dp)) {
        Toggle("Presión → tamaño", b.pressureSize) { v -> m.setBrush(id) { it.pressureSize = v } }
        Toggle("Presión → opacidad", b.pressureOpacity) { v -> m.setBrush(id) { it.pressureOpacity = v } }
    }
    ERow("Tamaño mínimo", b.minSize, pct(b.minSize), enabled = b.pressureSize) { v -> m.setBrush(id) { it.minSize = v } }
    Note("Qué tan fuerte hay que apretar el lápiz se elige en Acciones → Preferencias → «Ajustes del S Pen…».")
}

@Composable
private fun GeneralTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    ERow("Tamaño", sizeToV(b.size), fmtSize(b.size)) { v -> m.setBrush(id) { it.size = vToSize(v) } }
    ERow("Opacidad", b.opacity, pct(b.opacity)) { v -> m.setBrush(id) { it.opacity = v } }
    ERow("Flujo", b.flow, pct(b.flow)) { v -> m.setBrush(id) { it.flow = v } }
    Note(if (b.tip.isEmpty()) "Flujo: cuánta tinta deja el pincel en cada pasada (la opacidad es el máximo)."
    else "Flujo: cuánta tinta deja cada estampa de la punta (la opacidad es el máximo).")
}

// ---------- zona de prueba ----------

/** Lo que se dibujó en la zona de prueba y la imagen que hizo el motor. */
private class Pad {
    val strokes = mutableStateListOf<List<PenPoint>>()
    var current by mutableStateOf<List<PenPoint>?>(null)
    var img by mutableStateOf<ImageBitmap?>(null)
    var busy = false
    var again = false
}

/** Una zona donde se prueba el pincel con el lápiz o el dedo: la pinta el motor, con el color y el papel de ahora. */
@Composable
private fun TestPad(m: AppModel, id: String, modifier: Modifier) {
    val pad = remember(id) { Pad() }
    val paper = m.doc?.paper ?: 0xFFFFFF
    BoxWithConstraints(modifier.clip(RoundedCornerShape(12.dp)).background(rgbColor(paper)).border(1.dp, Th.ln, RoundedCornerShape(12.dp))) {
        val d = LocalDensity.current
        val w = with(d) { maxWidth.roundToPx() }; val h = with(d) { maxHeight.roundToPx() }
        val b = m.brush[id]
        val kind = Brushes.def(id).kind
        fun render() {
            if (pad.busy) { pad.again = true; return }
            pad.busy = true
            val all = pad.strokes.toList() + listOfNotNull(pad.current)
            m.padSample(id, w, h, m.color, all) { ib ->
                if (ib != null) pad.img = ib
                pad.busy = false
                val again = pad.again && ib != null
                pad.again = false
                if (again) render()
            }
        }
        LaunchedEffect(b, kind, pad.strokes.size, pad.current, w, h, m.color) { render() }
        pad.img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().semantics { contentDescription = "Zona de prueba: aquí se dibuja con el pincel" }.pointerInput(id) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val pts = arrayListOf(PenPoint(down.position.x, down.position.y, down.pressure.coerceIn(.05f, 1f), down.uptimeMillis))
                pad.current = pts.toList()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    for (hc in c.historical) pts.add(PenPoint(hc.position.x, hc.position.y, c.pressure.coerceIn(.05f, 1f), hc.uptimeMillis))
                    if (c.pressed) pts.add(PenPoint(c.position.x, c.position.y, c.pressure.coerceIn(.05f, 1f), c.uptimeMillis))
                    c.consume()
                    pad.current = pts.toList()
                    if (!c.pressed) break
                }
                pad.strokes.add(pts.toList())
                pad.current = null
            }
        })
        if (pad.strokes.isEmpty() && pad.current == null) Txt("Prueba el pincel aquí", Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp),
            size = 13.sp, color = if (rgbColor(paper).luminance() > .3f) Color(0xFF505158) else Color(0xFFD0D1D7))
        else Btn("Limpiar", icon = "clear", modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) { pad.strokes.clear(); pad.current = null }
    }
}
