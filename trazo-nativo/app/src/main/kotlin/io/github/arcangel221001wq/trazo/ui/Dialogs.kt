package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.PenActions
import io.github.arcangel221001wq.trazo.Tools
import io.github.arcangel221001wq.trazo.deleteBrush
import io.github.arcangel221001wq.trazo.deleteGroup
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.renameBrush
import io.github.arcangel221001wq.trazo.renameGroup
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun Dialogs(m: AppModel, act: Actions) {
    val close = { m.dialog = null }
    when (m.dialog) {
        "new" -> NewDialog(m, close)
        "pen" -> PenDialog(m, close)
        "gest" -> GestDialog(m, close)
        "help" -> HelpDialog(close)
        "about" -> AboutDialog(close)
        "paper" -> PaperDialog(m, close)
        "text" -> AddTextDialog(m, close)
        "canvas" -> CanvasSizeDialog(m, close)
        "guide" -> GuideDialog(m, close)
        "info" -> CanvasInfoDialog(m, close)
        "gpu" -> GpuDialog(m, act, close)
        "animate" -> AnimateDialog(m, close)
        "anim" -> AnimDialog(m, close)
        "animEnd" -> AnimEndDialog(m, close)
        "animExport" -> AnimExportDialog(m, act, close)
        "video" -> VideoDialog(m)
        "renameLayer" -> {
            val l = m.doc?.layers?.firstOrNull { it.id == m.renameLayerId }
            if (l == null) SideEffect(close) else TextDialog("Nombre de la capa", l.name, close) { n -> m.act { it.setProps(l.id) { x -> x.name = n } } }
        }
        // el que está abierto, desde el lienzo: el nombre va con el dibujo, y se guarda con él
        "renameDoc" -> {
            val d = m.doc
            if (d == null) SideEffect(close) else TextDialog("Nombre del dibujo", d.name, close) { n -> m.engine { it.rename(n) } }
        }
        "renameDrawing" -> {
            val d = m.galleryTarget
            if (d == null) SideEffect(close) else TextDialog("Nombre del dibujo", d.name, close) { n -> m.renameDrawing(d.id, n) }
        }
        "brush" -> BrushEditorDialog(m, act, close)
        "renameBrush" -> {
            val id = m.editBrush
            val b = id?.let { m.brushLib.get(it) }
            if (b == null) SideEffect(close) else TextDialog("Nombre del pincel", b.name, close) { n -> m.renameBrush(b.id, n) }
        }
        "deleteBrush" -> {
            val id = m.editBrush
            val b = id?.let { m.brushLib.get(it) }
            val back = { if (m.brushDelBack) m.dialog = "brush" else close() }
            if (b == null) SideEffect(close) else Dlg("¿Eliminar «${b.name}»?", back, actions = {
                Btn("Cancelar", onClick = back)
                Btn("Eliminar", icon = "trash", danger = true) { close(); m.deleteBrush(b.id) }
            }) { Para("El pincel se quita de esta tableta y no se puede recuperar. Si lo compartiste, ese archivo sigue sirviendo para importarlo.") }
        }
        "renameGroup" -> {
            val g = m.groupTarget
            if (g == null) SideEffect(close) else TextDialog("Nombre del grupo", g, close) { n -> m.renameGroup(g, n) }
        }
        "deleteGroup" -> {
            val g = m.groupTarget
            val n = m.brushLib.list.count { it.group == g }
            if (g == null || n == 0) SideEffect(close) else Dlg("¿Eliminar el grupo «$g»?", close, actions = {
                Btn("Cancelar", onClick = close)
                Btn("Eliminar", icon = "trash", danger = true) { close(); m.deleteGroup(g) }
            }) {
                Para((if (n == 1) "Su pincel se quita de esta tableta. El archivo del que vino no cambia: "
                    else "Sus $n pinceles se quitan de esta tableta. El archivo del que vinieron no cambia: ") + "puedes volver a importarlo.")
            }
        }
        "abrDone" -> AbrDoneDialog(m, close)
        "notice" -> {
            val n = m.notice
            if (n == null) SideEffect(close) else Dlg(n.title, close, width = 520.dp, actions = {
                Btn("Entendido", pri = true, onClick = close)
            }) {
                Para(n.text)
            }
        }
        "deleteDrawing" -> {
            val d = m.galleryTarget
            if (d == null) SideEffect(close) else Dlg("¿Borrar «${d.name}»?", close, actions = {
                Btn("Cancelar", onClick = close)
                Btn("Borrar", icon = "trash", danger = true) { close(); m.deleteDrawings(listOf(d.id)) }
            }) { Para("El dibujo se borra de esta tableta y no se puede recuperar.") }
        }
        "unsaved" -> Dlg("No se pudo guardar el dibujo", close, width = 520.dp, actions = {
            Btn("Salir sin guardar", danger = true) { m.leaveAnyway() }
            Btn("Quedarme", pri = true, onClick = close)
        }) { Para(m.unsaved) }
    }
}

/** Lo que pasó al importar pinceles de Photoshop: dónde quedaron y lo que Trazo no tiene igual. */
@Composable
fun AbrDoneDialog(m: AppModel, close: () -> Unit) {
    val r = m.abrReport
    if (r == null) { SideEffect(close); return }
    Dlg(if (r.brushes == 1) "1 pincel importado" else "${r.brushes} pinceles importados", close, width = 560.dp, actions = {
        Btn("Listo", icon = "check", pri = true, onClick = close)
    }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).scrolls(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Para(if (r.groups.size == 1) "Están en la biblioteca de pinceles, en su propio grupo:" else "Están en la biblioteca de pinceles, en estos grupos:")
            for ((g, n) in r.groups) Txt("«$g» · $n ${if (n == 1) "pincel" else "pinceles"}", weight = FontWeight.SemiBold, lines = 2)
            if (r.skipped > 0) Para(if (r.skipped == 1) "1 pincel no se pudo usar: le faltaba la punta o estaba dañado."
                else "${r.skipped} pinceles no se pudieron usar: les faltaba la punta o estaban dañados.", size = 13.sp)
            if (r.failed.isNotEmpty()) Para("No se pudo leer: ${r.failed.joinToString()}", size = 13.sp)
            if (r.approx.isNotEmpty()) {
                Txt("Lo que Trazo no tiene igual quedó aproximado:", Modifier.padding(top = 8.dp), weight = FontWeight.SemiBold)
                for ((k, n) in r.approx) Para("• ${approxText(k)} (${if (n == 1) "1 pincel" else "$n pinceles"})", size = 13.sp)
            }
            Para("Cada pincel se puede ajustar en el editor de pinceles: toca dos veces el pincel elegido.", Modifier.padding(top = 8.dp),
                size = 13.sp)
        }
    }
}

private fun approxText(k: String) = when (k) {
    "pincel doble" -> "Pincel doble: se usa solo la punta principal"
    "color dinámico" -> "Color dinámico: se pinta con el color elegido"
    "bordes húmedos" -> "Bordes húmedos: no se usan"
    "aerógrafo" -> "Aerógrafo: no acumula tinta con el lápiz quieto"
    "ruido" -> "Ruido: no se usa"
    "inclinación" -> "Tamaño con la inclinación o la rueda del lápiz: se usa la presión"
    "giro del lápiz" -> "Ángulo con la inclinación o el giro del lápiz: queda fijo"
    "redondez variable" -> "Redondez variable: queda fija"
    "volteo al azar" -> "Volteo al azar: no se usa"
    "cerdas" -> "Punta de cerdas: se usa la punta «Cerdas» de Trazo"
    "punta que se gasta" -> "Punta que se gasta: queda fija"
    "mezclador" -> "Pincel mezclador: pinta como un pincel normal"
    "textura" -> "Textura que no venía en el archivo: se usa el grano del papel"
    "tamaño" -> "Tamaños de más de 500 px: quedan en 500"
    "desvanecer" -> "Desvanecer: el trazo se afila al final"
    else -> k
}

@Composable
fun TextDialog(title: String, value: String, close: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(value) }
    // sin nada escrito no se cierra: «Listo» está apagado y la tecla ✓ hace lo mismo
    val ok = { if (v.isNotBlank()) { onOk(v.trim().take(60)); close() } }
    Dlg(title, close, width = 380.dp, actions = { Btn("Cancelar", onClick = close); Btn("Listo", pri = true, enabled = v.isNotBlank(), onClick = ok) }) {
        Field(v, { v = it.take(60) }, title, Modifier.fillMaxWidth(), ready = true, onDone = ok)
    }
}

/** Lo que se puede escribir en una medida: dígitos y coma o punto (nada que después no se entienda como número). */
private fun numeric(s: String, max: Int) = s.filter { it in "0123456789.," }.take(max)

/** Los colores de papel que se ofrecen. */
private val PAPERS = listOf(0xFFFFFF to "Blanco", 0xF7F1E3 to "Crema", 0xE8E8EA to "Gris claro", 0x8A8A92 to "Gris", 0x232428 to "Grafito", 0x000000 to "Negro")

@Composable
private fun Papers(now: Int?, onPick: (Int) -> Unit) = Line(Modifier.selectableGroup(), gap = 4.dp) {
    for ((c, name) in PAPERS) Swatch(c, name, on = c == now) { onPick(c) }
}

@Composable
fun NewDialog(m: AppModel, close: () -> Unit) {
    // el tamaño de la lista que se eligió; ninguno (-1) si después se escribió otro
    var pi by remember { mutableIntStateOf(0) }
    var dpi by remember { mutableStateOf("300") }
    val p = PRESETS[0]
    var w by remember { mutableStateOf(if (p.mm) "%.1f".format(p.w) else p.w.toInt().toString()) }
    var h by remember { mutableStateOf(if (p.mm) "%.1f".format(p.h) else p.h.toInt().toString()) }
    var mm by remember { mutableStateOf(false) }
    var paper by remember { mutableIntStateOf(0xFFFFFF) }
    var name by remember { mutableStateOf("Sin título") }
    var film by remember { mutableStateOf(false) }
    fun pick(i: Int) {
        pi = i; val q = PRESETS[i]; mm = q.mm
        w = if (q.mm) "%.1f".format(q.w) else q.w.toInt().toString(); h = if (q.mm) "%.1f".format(q.h) else q.h.toInt().toString()
    }
    val d = dpi.replace(',', '.').toFloatOrNull()?.coerceIn(30f, 1200f) ?: 300f
    fun px(s: String): Int { val v = s.replace(',', '.').toDoubleOrNull() ?: 0.0; return if (mm) (v / 25.4 * d).roundToInt() else v.roundToInt() }
    val pw = px(w); val ph = px(h)
    val less = maxOf(pw, ph) > m.maxSide
    val (fw, fh) = fitCanvas(pw, ph, m.maxSide)
    // en milímetros se escriben decimales
    val keys = if (mm) KeyboardType.Decimal else KeyboardType.Number
    val create = { close(); m.newDrawing(fw, fh, d, paper, name.trim().ifEmpty { "Sin título" }, film) }
    Dlg("Nuevo dibujo", close, width = 560.dp, actions = { Btn("Cancelar", onClick = close); Btn("Crear", icon = "plus", pri = true, onClick = create) }) {
        Line {
            Txt("Ancho", color = Th.mu, size = 13.5.sp); Field(w, { w = numeric(it, 7); pi = -1 }, "Ancho", Modifier.width(86.dp), keys)
            Txt("Alto", color = Th.mu, size = 13.5.sp); Field(h, { h = numeric(it, 7); pi = -1 }, "Alto", Modifier.width(86.dp), keys)
            Seg(listOf("px" to "px", "mm" to "mm"), if (mm) "mm" else "px") { u ->
                val nm = u == "mm"
                if (nm != mm) {
                    fun conv(s: String): String { val v = s.replace(',', '.').toDoubleOrNull() ?: return s; return if (nm) "%.1f".format(v / d * 25.4) else (v / 25.4 * d).roundToInt().toString() }
                    w = conv(w); h = conv(h); mm = nm
                }
            }
        }
        Line {
            Txt("Resolución", color = Th.mu, size = 13.5.sp); Field(dpi, { dpi = numeric(it, 5) }, "Resolución en puntos por pulgada", Modifier.width(70.dp), KeyboardType.Decimal)
            Txt("ppp", color = Th.mu, size = 13.5.sp)
            Seg(listOf("72", "150", "300", "600").map { it to it }, dpi) { dpi = it }
        }
        Para("Lienzo: $fw × $fh px" + (if (less) " (reducido: el máximo es ${m.maxSide} px por lado)" else ""), size = 13.sp, color = if (less) Th.acTx else Th.mu)
        Line {
            Txt("Color del papel", color = Th.mu, size = 13.5.sp)
            Papers(paper) { paper = it }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Nombre", color = Th.mu, size = 13.5.sp); Field(name, { name = it.take(60) }, "Nombre del dibujo", Modifier.weight(1f))
        }
        Toggle("Es una animación, con varios cuadros", film, icon = "film") { film = it }
        Title("Tamaños listos")
        BoxWithConstraints {
            // de a dos, o de a uno si la ventana es angosta o la letra, grande
            val cols = if (maxWidth < 420.dp * LocalDensity.current.fontScale) 1 else 2
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in PRESETS.indices.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in row) {
                        val q = PRESETS[i]; val on = i == pi
                        Row(Modifier.weight(1f).height(44.dp).clip(Th.r10).background(if (on) Th.ac.copy(alpha = .16f) else Th.pn).border(1.5.dp, if (on) Th.ac else Th.ln, Th.r10)
                            .pick(on) { pick(i) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Txt(q.name, Modifier.weight(1f), size = 13.5.sp, weight = FontWeight.SemiBold, fit = true); Txt(q.label, size = 12.sp, color = if (on) Th.ink else Th.mu)
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun PenDialog(m: AppModel, close: () -> Unit) {
    Dlg("Ajustes del S Pen", close, width = 560.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        PenButtonChoice(m)
        Title("Con el dedo")
        Seg(listOf("auto" to "Automático", "draw" to "Dibujar", "nav" to "Solo mover"), m.finger) { m.finger = it }
        Para("Automático: con el dedo se dibuja hasta que uses el S Pen; desde entonces el dedo mueve, gira y hace zoom.", size = 13.sp)
        // gamma .4 … 2.5, como la versión web
        val v = (ln(m.gamma / .4f) / ln(2.5f / .4f)).coerceIn(0f, 1f)
        val feel = if (m.gamma < .85f) "Suave" else if (m.gamma > 1.18f) "Firme" else "Normal"
        Title("Presión: ${feel.lowercase()}")
        Row(Modifier.widthIn(max = 380.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt("Suave", size = 13.5.sp, color = Th.mu)
            HSlider(v, Modifier.weight(1f), center = true, name = "Presión", say = feel) { x, _ -> m.changeGamma(.4f * (2.5f / .4f).pow(x)) }
            Txt("Firme", size = 13.5.sp, color = Th.mu)
        }
        Para("Suave: basta con apoyar el lápiz para que el trazo sea grueso. Firme: hay que apretar más.", size = 13.sp)
        Toggle("Ignorar la palma (toques grandes)", m.palmReject) { m.palmReject = it }
        Toggle("Formas rápidas: dejar el lápiz quieto al final del trazo", m.quickShapes) { m.quickShapes = it }
    }
}

/** Qué hace el botón del lápiz, y un lugar para probar que la tableta avisa cuando se aprieta. */
@Composable
private fun ColumnScope.PenButtonChoice(m: AppModel) {
    val now = PenActions.of(m.penButton)
    Title("Botón del lápiz")
    BoxWithConstraints {
        val cols = if (maxWidth < 420.dp * LocalDensity.current.fontScale) 2 else 3
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            for ((title, list) in listOf("Mientras lo aprietas" to PenActions.held, "Cada vez que lo aprietas, también sin tocar la pantalla" to PenActions.once)) {
                Txt(title, Modifier.padding(top = if (list === PenActions.held) 0.dp else 5.dp), size = 13.5.sp, color = Th.mu, lines = 2)
                for (row in list.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (a in row) {
                        val on = a === now
                        Row(Modifier.weight(1f).height(44.dp).clip(Th.r8).background(if (on) Th.ac.copy(alpha = .16f) else Th.pn).border(1.5.dp, if (on) Th.ac else Th.ln, Th.r8)
                            .pick(on) { m.choosePenButton(a.id) }.padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Icon(a.icon, size = 18.dp, color = if (on) Th.ink else Th.mu); Txt(a.name, size = 13.sp, color = if (on) Th.ink else Th.mu, fit = true)
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
    val pressed = m.penKey.on
    val before = remember { m.penKey.times }
    val seen = m.penKey.times > before
    Row(Modifier.fillMaxWidth().testTag("pen-test").clip(Th.r8).background(if (pressed) Th.ac.copy(alpha = .16f) else Color.Transparent)
        .border(1.5.dp, if (pressed) Th.ac else Th.ln, Th.r8).semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (seen) "check" else "nib", size = 20.dp, color = if (seen) Th.acTx else Th.mu)
        Txt(if (seen) "Funciona: Trazo nota cuando aprietas el botón" else "Para probarlo, apriétalo y toca aquí con el lápiz", Modifier.weight(1f), size = 13.5.sp,
            color = if (seen) Th.ink else Th.mu, lines = 3)
    }
    Para("Vale en las dos versiones, tablet y completa. Si al apretarlo sin tocar la pantalla se abre un menú de la tableta, apágalo en los ajustes de la tableta, en la parte del S Pen.",
        size = 13.sp)
}

@Composable
fun GestDialog(m: AppModel, close: () -> Unit) {
    val s = m.studio
    Dlg("Ajustes de gestos y de la rueda", close, width = 560.dp, actions = {
        EndButtons({ Btn("Restablecer") { s.resetGestures() } }) {
            Btn("Probar la rueda") { close(); m.openWheel(StageBox.w / 2, StageBox.h / 2) }
            Btn("Listo", pri = true, onClick = close)
        }
    }) {
        Para("Un toque con dos dedos deshace, y con tres rehace.", size = 13.5.sp)
        Line {
            Txt("Con cuatro dedos", size = 13.5.sp)
            Seg(FOUR_FINGERS, s.fourFinger) { s.fourFinger = it }
        }
        val dens = LocalDensity.current.density
        val size = m.wheelPercent(StageBox.w / dens, StageBox.h / dens)
        LabeledSlider("Tamaño de la rueda", (size - 60) / 90f, "$size %", width = 240.dp) { x, _ ->
            m.wheelSize = ((60 + 90 * x) / 5).roundToInt() * 5
        }
        Para("Mientras no elijas un tamaño, es el más grande que se ve entero. También puedes cambiarlo pellizcando la rueda con dos dedos.", size = 13.sp)
        Title("Herramientas de la rueda: ${m.wheelTools.size} de 12")
        BoxWithConstraints {
            val cols = if (maxWidth < 420.dp) 2 else 3
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (row in Tools.all.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (t in row) {
                        val on = t.id in m.wheelTools
                        // el aviso sale debajo del cuadro: con las 12 puestas, las otras se ven apagadas
                        val full = !on && m.wheelTools.size >= 12
                        Row(Modifier.weight(1f).height(44.dp).alpha(if (full) .5f else 1f).clip(Th.r8).background(if (on) Th.ac.copy(alpha = .16f) else Th.pn)
                            .border(1.5.dp, if (on) Th.ac else Th.ln, Th.r8).flip(on, Role.Checkbox) {
                                if (on) m.wheelTools.remove(t.id)
                                else if (full) m.say("Caben hasta 12 herramientas: quita otra primero") else m.wheelTools.add(t.id)
                                m.saveWheelTools()
                            }.padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Icon(t.icon, size = 18.dp, color = if (on) Th.ink else Th.mu); Txt(t.name, size = 13.sp, color = if (on) Th.ink else Th.mu, fit = true)
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Un tema de la ayuda: lo que se ve en la lista y lo que explica. */
private class Topic(val icon: String, val title: String, vararg val points: String)

private val HELP = listOf(
    Topic("nib", "S Pen, dedos y la mano",
        "S Pen: dibuja con presión. La goma del lápiz borra, y con su botón apretado tomas un color, o haces lo que elijas en Acciones → Preferencias → «Ajustes del S Pen…».",
        "Dos dedos mueven, giran y hacen zoom. Un pellizco rápido deja el lienzo entero a la vista.",
        "Un toque con dos dedos deshace; con tres, rehace; con cuatro, abre la rueda de color o esconde la interfaz (se elige en Preferencias).",
        "Tres dedos: frotar borra la capa, y deslizarlos hacia abajo abre Copiar y pegar.",
        "Un dedo quieto toma el color que tiene debajo.",
        "La mano: con el S Pen en uso, la palma y los toques grandes no pintan ni mueven la vista.",
        "¿Qué hace este botón? Mantenlo apretado, o acércale el S Pen sin tocarlo, y sale su nombre."),
    Topic("brush", "Pinceles",
        "En Pinceles, «Crear» hace uno nuevo y «Mis pinceles» guarda los tuyos.",
        "Toca otra vez el pincel elegido para abrir el editor: punta (o una imagen tuya), espaciado, dispersión, afilado, grano y presión, con una zona para probarlo.",
        "«⋯» tiene lo demás: duplicar, compartir, cambiar el nombre o eliminar. Un pincel compartido es un archivo .trazopincel: ábrelo en otra tableta para importarlo."),
    Topic("import", "Pinceles de Photoshop (.abr)",
        "En Pinceles, el botón de importar abre un archivo .abr, o un .zip con varios. También sirve «Importar» en la galería, abrirlo desde la app de archivos o compartirlo con Trazo. Si vienen en un .rar o un .7z, primero descomprímelo con una app de archivos.",
        "Cada archivo queda en su propio grupo (o uno por carpeta, si las trae). Mantén apretado el nombre del grupo para cambiarlo o eliminar el grupo.",
        "Pasan la punta, el tamaño, la separación, el ángulo, la redondez, la dureza, la presión, la dispersión, la variación, la textura (como grano propio), la opacidad, el flujo y la estabilización.",
        "Lo que Trazo no tiene igual (pincel doble, color dinámico, bordes húmedos, inclinación) se aproxima, y al terminar un aviso dice qué."),
    Topic("palette", "Colores y rueda de color",
        "Arrastra el círculo de color al lienzo para rellenar una zona. Sin soltar, desliza a los lados para cambiar el umbral.",
        "Rueda de color: toca un color para elegirlo; mantenlo apretado para dejarlo como color secundario. El anillo de herramientas cambia de herramienta con un toque.",
        "Gira la rueda con el dedo y pellízcala con dos para cambiar su tamaño."),
    Topic("layers", "Capas",
        "Toca la miniatura de la capa elegida para ver sus opciones, y la letra para cambiar su opacidad y su modo.",
        "Desliza una capa a la izquierda para bloquearla, duplicarla o eliminarla. Mantenla apretada y arrástrala para cambiar el orden."),
    Topic("fpoli", "Formas rápidas",
        "Al terminar un trazo, deja el lápiz quieto un momento y se vuelve una línea, un arco, una polilínea, una elipse, un triángulo, un rectángulo o un polígono.",
        "Sin soltar, mueve el lápiz para girarla o cambiar su tamaño, y apoya un dedo en la pantalla para la versión perfecta.",
        "Al soltar, arrastra sus vértices o toca «+» para agregar uno."),
    Topic("vtx", "Vértices",
        "Toca para poner vértices, y toca el primero para cerrar la figura. Se pinta con el último pincel que elegiste.",
        "En cada vértice la línea hace una punta o pasa en curva: «Punta» y «Curva», en la barra, cambian todos (y los que pongas después).",
        "Toca un vértice para elegirlo: a su lado salen los botones para dejarlo en punta o en curva y para quitarlo. En el primero o el último de una línea abierta, dejan el extremo redondo o en punta. Tocarlo dos veces seguidas también lo cambia."),
    Topic("film", "Animación",
        "Para empezar, en la galería toca «+» y «Animación»; o en un dibujo que ya tienes, enciende «Animación» en Acciones → Lienzo.",
        "Abajo está la línea de tiempo. «Agregar» pone un cuadro vacío después del que ves, y «Duplicar», uno igual. Toca un cuadro para verlo; toca otra vez el que ves para elegir cuánto dura, llevarlo a otro lugar o eliminarlo. También puedes mantenerlo apretado y arrastrarlo.",
        "Papel cebolla: mientras dibujas ves los cuadros de al lado, en naranja los de antes y en azul los de después. En «Ajustes» eliges cuántos se ven, la velocidad y qué pasa al llegar al final.",
        "Un fondo que no se mueve va en su propia capa, con «Igual en todos los cuadros» encendido en las opciones de la capa.",
        "Al reproducir, toca el lienzo para detenerte en el cuadro que estás viendo. Con dos dedos puedes acercarte sin detenerla."),
    Topic("lasso", "Seleccionar y transformar",
        "A mano alzada, arrastra para dibujar el lazo o toca para poner puntos; toca el primero para cerrarlo.",
        "Automática: toca una zona y, sin soltar, desliza a los lados para cambiar el umbral.",
        "Al transformar, arrastra dentro del cuadro para mover, una esquina para cambiar el tamaño y el asa naranja para girar."),
    Topic("liquify", "Ajustes y licuar",
        "En la varita, elige un ajuste y desliza el dedo o el lápiz a los lados sobre el lienzo para cambiar su valor.",
        "Licuar deforma la capa, o solo lo seleccionado, como si la pintura estuviera fresca: empujar, inflar, encoger y remolino. «Restaurar» devuelve lo que tocas a como estaba, y la goma del lápiz también.",
        "Con más presión, más efecto; y si dejas el lápiz quieto, sigue (menos al empujar). El tamaño y la fuerza están abajo y en la barra lateral.",
        "Deshacer quita un trazo a la vez; al tocar «Listo», todo queda como un solo paso."),
    Topic("pin", "Paneles fijos",
        "La chincheta de Pinceles, Colores o Capas deja ese panel siempre a la vista mientras dibujas (también en Acciones → Preferencias). Tócala otra vez para soltarlo.",
        "Arrastra su título (los puntitos) para moverlo: se pega a los costados, a la barra lateral y a los otros paneles. La franja de abajo cambia el tamaño, y la flecha lo pliega a solo su título.",
        "También puedes arrastrar el título de un panel abierto desde la barra: queda fijo donde lo sueltes. «Volver a acomodarlos al costado», en Preferencias, los devuelve a la columna."),
    Topic("bolt", "Modo de alto rendimiento",
        "Está en Acciones → Preferencias. La pantalla va a su frecuencia más alta (120 Hz en las tabletas que la tienen), el procesador sigue el ritmo de la pantalla mientras dibujas (Android 12 o más nuevo) y el guardado automático y las miniaturas se copian de la GPU sin frenar el trazo. Gasta algo más de batería; apagado, todo funciona como antes.",
        "«Mostrar rendimiento» pone junto al zoom la frecuencia de la pantalla, los cuadros por segundo mientras algo se mueve, lo que tarda cada cuadro y cuántas muestras por segundo manda el S Pen. Quieto, el lienzo no dibuja: «en reposo».",
        "Si la pantalla se queda en 60 Hz, en los Ajustes de la tableta elige Pantalla → Fluidez de movimientos → Adaptable."),
    Topic("swap", "Versión tablet y versión completa",
        "Trazo trae dos versiones en la misma app: la versión tablet (esta, hecha para dibujar con el S Pen, rápida y fluida) y la versión completa (con edición de fotos, 3D, texto, filtros y selecciones).",
        "Mientras dibujas, el botón «Completa» de la barra de arriba (en una ventana angosta, solo las dos flechas) sigue este mismo dibujo en la otra versión, y allá «Tablet» lo trae de vuelta: es el mismo en las dos galerías, no quedan copias. Si lo cambias en las dos sin pasarlo, se conservan los dos.",
        "En la galería, «Tablet» y «Completa» pasan de una versión a la otra sin llevar nada; la app abre la que usaste por última vez, y cada una tiene su galería.",
        "Al importar no hay tope de tamaño ni de cantidad: el límite es el espacio libre de la tableta."),
)

/** La ayuda, por temas: la lista entra de un vistazo y cada uno se abre al tocarlo. */
@Composable
fun HelpDialog(close: () -> Unit) {
    val open = remember { mutableStateListOf(HELP[0].title) }
    Dlg("Gestos y atajos", close, width = 600.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Column {
            for (t in HELP) {
                val on = t.title in open
                val turn = { if (on) open.remove(t.title) else open.add(t.title) }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(Th.r10).semantics { if (on) collapse { turn() } else expand { turn() } }.tap { turn() }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(t.icon, size = 20.dp, color = if (on) Th.acTx else Th.mu)
                    Txt(t.title, Modifier.weight(1f), weight = FontWeight.SemiBold, lines = 2)
                    Icon(if (on) "chevu" else "chev", size = 18.dp, color = Th.mu)
                }
                if (on) Column(Modifier.padding(start = 40.dp, end = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    for (p in t.points) Row { Txt("•", Modifier.width(14.dp), size = 13.5.sp, color = Th.mu); Para(p, Modifier.weight(1f), size = 13.5.sp) }
                }
                Sep(vertical = false)
            }
        }
    }
}

/** El título de una parte de un diálogo. */
@Composable
internal fun Title(text: String) = Txt(text, Modifier.semantics { heading() }, weight = FontWeight.SemiBold)

/** La versión de la app que está instalada («2.11»). */
@Composable
fun appVersion(): String {
    val ctx = LocalContext.current
    return remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
}

@Composable
fun AboutDialog(close: () -> Unit) {
    Dlg("Acerca de Trazo", close, width = 460.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Wordmark(34.dp, fontSize = 28.sp)
        Txt("Trazo ${appVersion()} · versión tablet", weight = FontWeight.SemiBold)
        Para("La versión tablet de Trazo: el lienzo se dibuja con la GPU (OpenGL ES 3) y el S Pen llega con todas sus muestras y la predicción del sistema, para que el trazo siga a la punta.", size = 13.5.sp)
        Para("La versión completa (fotos, 3D, texto, filtros y selecciones) está en la misma app: «Completa», arriba en la galería y en el lienzo.", size = 13.5.sp)
        Para("Tus dibujos se guardan en esta tableta. Abre y guarda proyectos .trazo (los mismos de la versión completa), y exporta PSD con capas para otras apps.", size = 13.5.sp)
    }
}

@Composable
fun PaperDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    Dlg("Color del papel", close, width = 420.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Toggle("Mostrar el papel (sin papel, el fondo es transparente)", d.paperOn) { on -> m.act { it.setPaper(it.doc.paper, on) } }
        Papers(d.paper.takeIf { d.paperOn }) { c -> m.act { it.setPaper(c, true) } }
        Btn("Usar el color actual", icon = "bucket") { val c = m.color; m.act { it.setPaper(c, true) } }
    }
}
