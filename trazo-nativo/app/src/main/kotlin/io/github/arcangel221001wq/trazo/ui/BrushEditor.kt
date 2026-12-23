package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.engine.BrushKind
import io.github.arcangel221001wq.trazo.engine.Brushes
import io.github.arcangel221001wq.trazo.engine.PenPoint
import io.github.arcangel221001wq.trazo.engine.Tips
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---------- biblioteca ----------

/**
 * La biblioteca de pinceles: «Mis pinceles» (los que crea o importa la persona) y los grupos de fábrica. Tocar un pincel
 * lo elige; tocar el elegido abre el editor; mantenerlo (o «⋯») muestra Editar, Duplicar, Compartir, Cambiar nombre,
 * Eliminar o Restablecer.
 */
@Composable
fun BrushLibrary(m: AppModel, act: Actions, docked: Boolean = false, w: Dp = 500.dp) {
    val tool = m.tool.takeIf { it in setOf("paint", "smudge", "erase") } ?: "paint"
    val cur = m.brushId(tool)
    val mine = m.brushLib.list
    val groups = listOf("Mis pinceles" to mine.map { it.id }) + Brushes.sets
    var set by remember { mutableIntStateOf(groups.indexOfFirst { cur in it.second }.let { if (it < 0) 1 else it }) }
    var edit by remember { mutableStateOf(false) }
    // fijo y angosto: los grupos en una fila y los pinceles más bajos; ancho, como abierto desde la barra
    val narrow = docked && w < 440.dp
    val fold = folded(m, "brushes", docked)
    Column(Modifier.width(w).then(panelHeight(docked, fold, 600.dp))) {
        Header(when (tool) { "smudge" -> "Difuminar con"; "erase" -> "Borrar con"; else -> "Pinceles" }, grip = docked) {
            if (narrow) {
                // angosto: solo íconos
                if (!edit) IconBtn("plus", size = 36.dp, iconSize = 20.dp) { m.createBrush() }
                IconBtn(if (edit) "back" else "tune", size = 36.dp, iconSize = 20.dp, on = edit) { edit = !edit }
            } else {
                if (!edit) {
                    IconBtn("import", size = 40.dp) { act.importBrush() }
                    Btn("Crear", icon = "plus") { m.studio.pop = null; m.createBrush() }
                    Gap(w = 4.dp)
                }
                Btn(if (edit) "Biblioteca" else "Ajustes", icon = if (edit) "back" else "tune") { edit = !edit }
            }
            PinBtns(m, "brushes")
        }
        if (fold) return@Column
        if (edit) { BrushSettingsPanel(m, cur); return@Column }
        if (narrow) {
            // los grupos en una fila que se desliza, y debajo sus pinceles
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEachIndexed { i, (name, ids) ->
                    val on = i == set
                    Box(Modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(if (on) Th.ac.copy(alpha = .2f) else Th.bg)
                        .border(1.dp, if (on) Th.ac else Th.ln, RoundedCornerShape(17.dp)).tap { set = i }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center) {
                        Txt(if (i == 0 && ids.isNotEmpty()) "$name · ${ids.size}" else name, size = 13.sp, color = if (on) Th.ac else Th.ink,
                            weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val ids = groups.getOrNull(set)?.second ?: emptyList()
                if (set == 0 && ids.isEmpty()) EmptyMine(m, act)
                for (id in ids) BrushRow(m, act, tool, id, id == cur, compact = true)
            }
            return@Column
        }
        Row(Modifier.weight(1f, fill = docked)) {
            Column(Modifier.width(158.dp).verticalScroll(rememberScrollState()).padding(start = 8.dp, bottom = 8.dp)) {
                groups.forEachIndexed { i, (name, ids) ->
                    Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (i == set) Th.hi else Color.Transparent)
                        .tap { set = i }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(name, Modifier.weight(1f), color = if (i == set) Th.ac else Th.ink, weight = if (i == set) FontWeight.SemiBold else FontWeight.Normal)
                            if (i == 0 && ids.isNotEmpty()) Txt("${ids.size}", size = 12.sp, color = Th.mu)
                        }
                    }
                    if (i == 0) Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(Th.ln))
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val ids = groups.getOrNull(set)?.second ?: emptyList()
                if (set == 0 && ids.isEmpty()) EmptyMine(m, act)
                for (id in ids) BrushRow(m, act, tool, id, id == cur)
            }
        }
    }
}

@Composable
private fun EmptyMine(m: AppModel, act: Actions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Txt("Todavía no tienes pinceles propios", weight = FontWeight.SemiBold)
        Txt("Crea uno desde cero, duplica uno de la biblioteca (mantenlo apretado) o importa un archivo .trazopincel.",
            size = 13.sp, color = Th.mu, lines = 4)
        Btn("Crear pincel", icon = "plus", pri = true) { m.studio.pop = null; m.createBrush() }
        Btn("Importar pincel…", icon = "import") { act.importBrush() }
    }
}

@Composable
private fun BrushRow(m: AppModel, act: Actions, tool: String, id: String, on: Boolean, compact: Boolean = false) {
    var menu by remember { mutableStateOf(false) }
    val mine = m.brushLib.isMine(id)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Th.ac.copy(alpha = .18f) else Th.bg)
        .border(1.5.dp, if (on) Th.ac else Color.Transparent, RoundedCornerShape(10.dp))
        .pointerInput(id, on) { detectTapGestures(onTap = { if (on) m.openEditor(id) else m.pickBrush(tool, id) }, onLongPress = { menu = true }) }
        .padding(start = 10.dp, end = 2.dp, top = if (compact) 0.dp else 2.dp, bottom = if (compact) 0.dp else 6.dp)) {
        if (compact) {
            // fijo al costado: en una sola fila, para que quepan más
            Row(Modifier.height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(Brushes.def(id).name, Modifier.width(108.dp), size = 13.sp, color = if (on) Th.ac else Th.ink, weight = FontWeight.SemiBold)
                BrushSample(m, id, Modifier.weight(1f).height(34.dp))
                IconBtn("dots", size = 30.dp, iconSize = 18.dp, tint = Th.mu) { menu = true }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(Brushes.def(id).name, Modifier.weight(1f), size = 13.sp, color = if (on) Th.ac else Th.mu, weight = FontWeight.SemiBold)
                IconBtn("dots", size = 30.dp, iconSize = 18.dp, tint = Th.mu) { menu = true }
            }
            BrushSample(m, id, Modifier.fillMaxWidth().padding(end = 8.dp).height(40.dp))
        }
        if (menu) DropMenu(listOfNotNull(
            MenuItem("Editar", icon = "tune") { m.openEditor(id) },
            MenuItem("Duplicar", icon = "dup") { m.duplicateBrush(id) },
            MenuItem("Compartir", icon = "share") { act.shareBrush(id) },
            null,
            if (mine) MenuItem("Cambiar nombre", icon = "text") { m.editBrush = id; m.dialog = "renameBrush" } else null,
            if (mine) MenuItem("Eliminar", icon = "trash") { m.editBrush = id; m.brushDelBack = false; m.dialog = "deleteBrush" }
            else MenuItem("Restablecer", icon = "reset") { m.resetBrush(id) },
        ), onClose = { menu = false })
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
@Composable
fun BrushEditorDialog(m: AppModel, act: Actions, close: () -> Unit) {
    val id = m.editBrush
    val b = id?.let { m.brush[it] }
    if (id == null || b == null || !Brushes.isBrush(id)) { SideEffect(close); return }
    val mine = m.brushLib.get(id)
    var tab by remember { mutableStateOf("forma") }
    Dlg("Editor de pinceles", close, width = 920.dp, actions = {
        Btn("Duplicar", icon = "dup") { m.editBrush = m.duplicateBrush(id) }
        Btn("Compartir", icon = "share") { act.shareBrush(id) }
        if (mine != null) Btn("Eliminar", icon = "trash") { m.brushDelBack = true; m.dialog = "deleteBrush" }
        else Btn("Restablecer", icon = "reset") { m.resetBrush(id) }
        Gap(w = 12.dp)
        Btn("Listo", icon = "check", pri = true, onClick = close)
    }) {
        // nombre y tipo
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (mine != null) {
                var name by remember(id) { mutableStateOf(mine.name) }
                Field(name, { name = it.take(60) }, Modifier.weight(1f)) { m.renameBrush(id, name) }
                LaunchedEffect(name) { if (name.isNotBlank() && name.trim() != mine.name) { kotlinx.coroutines.delay(600); m.renameBrush(id, name) } }
                Seg(listOf("paint" to "Pinta", "erase" to "Borra", "smudge" to "Difumina"), when (mine.kind) { BrushKind.ERASE -> "erase"; BrushKind.SMUDGE -> "smudge"; else -> "paint" }) {
                    m.setBrushKind(id, when (it) { "erase" -> BrushKind.ERASE; "smudge" -> BrushKind.SMUDGE; else -> BrushKind.PAINT })
                }
            } else {
                Column(Modifier.weight(1f)) {
                    Txt(Brushes.def(id).name, weight = FontWeight.Bold, size = 16.sp)
                    Txt("Pincel de fábrica: los cambios se guardan, y «Restablecer» lo deja como venía. «Duplicar» crea uno tuyo.", size = 12.5.sp, color = Th.mu, lines = 2)
                }
            }
        }
        Gap(h = 10.dp)
        TestPad(m, id, Modifier.fillMaxWidth().height(170.dp))
        Gap(h = 10.dp)
        Row(Modifier.fillMaxWidth().height(340.dp)) {
            Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((k, label) in TABS) {
                    Box(Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp)).background(if (k == tab) Th.hi else Color.Transparent)
                        .tap { tab = k }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                        Txt(label, color = if (k == tab) Th.ac else Th.ink, weight = if (k == tab) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            Box(Modifier.padding(horizontal = 8.dp).width(1.dp).fillMaxSize().background(Th.ln))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 6.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
    }
}

private fun pct(v: Float) = "${(v * 100).roundToInt()} %"

@Composable
private fun ERow(label: String, v: Float, text: String, enabled: Boolean = true, onChange: (Float) -> Unit) {
    Row(Modifier.heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Txt(label, Modifier.width(150.dp), size = 13.5.sp, color = if (enabled) Th.mu else Th.mu.copy(alpha = .5f))
        HSlider(v, Modifier.weight(1f), enabled = enabled) { x, _ -> onChange(x) }
        Txt(text, Modifier.widthIn(min = 58.dp), size = 13.sp)
    }
}

@Composable
private fun Note(text: String) = Txt(text, Modifier.padding(vertical = 4.dp), size = 12.5.sp, color = Th.mu, lines = 3)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShapeTab(m: AppModel, act: Actions, id: String) {
    val b = m.brush[id] ?: return
    Txt("Punta", Modifier.padding(top = 4.dp, bottom = 6.dp), weight = FontWeight.SemiBold)
    val keys = Tips.builtin.map { it.first } + (if (b.tip.startsWith("img:")) listOf(b.tip) else emptyList())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in keys) TipTile(m, k, b.tip == k, b.hardness) { m.setBrush(id) { it.tip = k } }
        Column(Modifier.size(76.dp, 88.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Th.ln, RoundedCornerShape(10.dp))
            .tap { act.importTip(id) }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon("image", size = 26.dp, color = Th.mu)
            Gap(h = 4.dp)
            Txt("Importar imagen", size = 11.sp, color = Th.mu, lines = 2)
        }
    }
    if (b.tip.startsWith("img:")) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.tipUri != null && m.tipKey == b.tip) Btn("Invertir", icon = "invert") { act.importTip(id, invert = true) }
        Note("Lo oscuro (o lo opaco) de la imagen es la tinta.")
    }
    Gap(h = 8.dp)
    val round = b.tip.isEmpty()
    ERow("Dureza", b.hardness, if (round) pct(b.hardness) else "—", enabled = round) { v -> m.setBrush(id) { it.hardness = v } }
    ERow("Redondez", b.roundness, pct(b.roundness)) { v -> m.setBrush(id) { it.roundness = v.coerceAtLeast(.05f) } }
    ERow("Ángulo", (b.angle + 180f) / 360f, "${b.angle.roundToInt()}°") { v -> m.setBrush(id) { it.angle = (v * 360f - 180f).roundToInt().toFloat() } }
    ERow("Giro al azar", b.rotJitter, pct(b.rotJitter)) { v -> m.setBrush(id) { it.rotJitter = v } }
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Toggle("Seguir el trazo", b.follow, icon = "rot45") { v -> m.setBrush(id) { it.follow = v } }
        Note("La punta gira con la dirección de la línea.")
    }
}

/** Una punta para elegir: su imagen (o la redonda con su dureza) y su nombre. */
@Composable
private fun TipTile(m: AppModel, key: String, on: Boolean, hardness: Float, onClick: () -> Unit) {
    Column(Modifier.size(76.dp, 88.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Th.ac.copy(alpha = .18f) else Th.pn)
        .border(1.5.dp, if (on) Th.ac else Th.ln, RoundedCornerShape(10.dp)).tap(onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Th.st), contentAlignment = Alignment.Center) {
            if (key.isEmpty()) Canvas(Modifier.size(44.dp)) {
                val r = size.minDimension / 2
                val h = hardness.coerceIn(0f, .97f)
                drawCircle(Brush.radialGradient(h to Color.White, (h + (1 - h) * .3f) to Color.White.copy(alpha = .72f),
                    (h + (1 - h) * .6f) to Color.White.copy(alpha = .3f), 1f to Color.Transparent, center = center, radius = r), r)
            } else {
                val img = remember(key, m.brushLib.tips.size) { m.brushLib.tipBitmap(key)?.asImageBitmap() }
                if (img != null) Image(img, null, Modifier.size(50.dp), contentScale = ContentScale.Fit)
            }
        }
        Gap(h = 3.dp)
        Txt(Tips.name(key), size = 11.sp, color = if (on) Th.ac else Th.mu)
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

@Composable
private fun GrainTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    ERow("Grano", b.grain, pct(b.grain)) { v -> m.setBrush(id) { it.grain = v } }
    ERow("Escala del grano", (b.grainScale - .2f) / 3.8f, "×%.1f".format(b.grainScale)) { v -> m.setBrush(id) { it.grainScale = .2f + v * 3.8f } }
    Note("El grano es la textura del papel: queda fija en el lienzo, como la tiza sobre una hoja rugosa.")
}

@Composable
private fun PressureTab(m: AppModel, id: String) {
    val b = m.brush[id] ?: return
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Toggle("Presión → tamaño", b.pressureSize) { v -> m.setBrush(id) { it.pressureSize = v } }
        Toggle("Presión → opacidad", b.pressureOpacity) { v -> m.setBrush(id) { it.pressureOpacity = v } }
    }
    ERow("Tamaño mínimo", b.minSize, pct(b.minSize), enabled = b.pressureSize) { v -> m.setBrush(id) { it.minSize = v } }
    Note("La curva de la presión del lápiz está en Preferencias → Lápiz.")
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
                if (pad.again && ib != null) { pad.again = false; render() } else pad.again = false
            }
        }
        LaunchedEffect(b, kind, pad.strokes.size, pad.current, w, h, m.color) { render() }
        pad.img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(Modifier.fillMaxSize().pointerInput(id) {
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
                if (pts.size > 0) pad.strokes.add(pts.toList())
                pad.current = null
            }
        })
        if (pad.strokes.isEmpty() && pad.current == null) Txt("Prueba el pincel aquí", Modifier.align(Alignment.BottomStart).padding(10.dp), size = 12.sp,
            color = Color(0xFF8A8B92))
        else Btn("Limpiar", icon = "clear", modifier = Modifier.align(Alignment.TopEnd).padding(8.dp), height = 32.dp) { pad.strokes.clear(); pad.current = null }
    }
}
