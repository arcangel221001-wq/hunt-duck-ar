package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.deleteBrush
import io.github.arcangel221001wq.trazo.deleteGroup
import io.github.arcangel221001wq.trazo.renameBrush
import io.github.arcangel221001wq.trazo.renameGroup
import io.github.arcangel221001wq.trazo.Tools
import io.github.arcangel221001wq.trazo.engine.*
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
        "export" -> ExportDialog(m, act, close)
        "text" -> AddTextDialog(m, close)
        "canvas" -> CanvasSizeDialog(m, close)
        "guide" -> GuideDialog(m, close)
        "info" -> CanvasInfoDialog(m, close)
        "gpu" -> GpuDialog(m, act, close)
        "renameLayer" -> {
            val l = m.doc?.layers?.firstOrNull { it.id == m.renameLayerId }
            if (l == null) SideEffect(close) else TextDialog("Nombre de la capa", l.name, close) { n -> m.act { it.setProps(l.id) { x -> x.name = n } } }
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
                Btn("Eliminar", icon = "trash", pri = true) { close(); m.deleteBrush(b.id) }
            }) { Para("El pincel se borra de este dispositivo. Si lo compartiste, ese archivo sigue sirviendo para importarlo.") }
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
                Btn("Eliminar", icon = "trash", pri = true) { close(); m.deleteGroup(g) }
            }) {
                Txt((if (n == 1) "Se borra su pincel de este dispositivo. El archivo del que vino no cambia: "
                    else "Se borran sus $n pinceles de este dispositivo. El archivo del que vinieron no cambia: ") +
                    "puedes volver a importarlo.", color = Th.mu, lines = 3)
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
                Btn("Borrar", icon = "trash", pri = true) { close(); m.deleteDrawings(listOf(d.id)) }
            }) { Para("El dibujo se borra de este dispositivo y no se puede recuperar.") }
        }
        "unsaved" -> Dlg("No se pudo guardar el dibujo", close, width = 520.dp, actions = {
            Btn("Salir sin guardar") { m.leaveAnyway() }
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
        Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    val ok = { val n = v.trim(); if (n.isNotEmpty()) onOk(n.take(60)); close() }
    Dlg(title, close, width = 380.dp, actions = { Btn("Cancelar", onClick = close); Btn("Listo", pri = true, onClick = ok) }) {
        Field(v, { v = it.take(60) }, Modifier.fillMaxWidth(), onDone = ok)
    }
}

/** Lo que se puede escribir en una medida: dígitos y coma o punto (nada que después no se entienda como número). */
private fun numeric(s: String, max: Int) = s.filter { it in "0123456789.," }.take(max)

@Composable
fun NewDialog(m: AppModel, close: () -> Unit) {
    var pi by remember { mutableIntStateOf(0) }
    var dpi by remember { mutableStateOf("300") }
    val p = PRESETS[pi]
    var w by remember { mutableStateOf(if (p.mm) "%.1f".format(p.w) else p.w.toInt().toString()) }
    var h by remember { mutableStateOf(if (p.mm) "%.1f".format(p.h) else p.h.toInt().toString()) }
    var mm by remember { mutableStateOf(false) }
    var paper by remember { mutableIntStateOf(0xFFFFFF) }
    var name by remember { mutableStateOf("Sin título") }
    fun pick(i: Int) {
        pi = i; val q = PRESETS[i]; mm = q.mm
        w = if (q.mm) "%.1f".format(q.w) else q.w.toInt().toString(); h = if (q.mm) "%.1f".format(q.h) else q.h.toInt().toString()
    }
    val d = dpi.replace(',', '.').toFloatOrNull()?.coerceIn(30f, 1200f) ?: 300f
    fun px(s: String): Int { val v = s.replace(',', '.').toDoubleOrNull() ?: 0.0; return if (mm) (v / 25.4 * d).roundToInt() else v.roundToInt() }
    val pw = px(w); val ph = px(h)
    val less = maxOf(pw, ph) > m.maxSide
    val (fw, fh) = fitCanvas(pw, ph, m.maxSide)
    val create = { close(); m.newDrawing(fw, fh, d, paper, name.trim().ifEmpty { "Sin título" }) }
    Dlg("Nuevo dibujo", close, width = 560.dp, actions = { Btn("Cancelar", onClick = close); Btn("Crear", icon = "plus", pri = true, onClick = create) }) {
        BoxWithConstraints {
            // de a dos, o de a uno si la ventana es angosta o la letra, grande
            val cols = if (maxWidth < 420.dp * LocalDensity.current.fontScale) 1 else 2
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in PRESETS.indices.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in row) {
                        val q = PRESETS[i]; val on = i == pi
                        Row(Modifier.weight(1f).height(44.dp).clip(Th.r10).background(if (on) Th.hi else Th.pn).border(1.5.dp, if (on) Th.ac else Th.ln, Th.r10)
                            .tap { pick(i) }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Txt(q.name, Modifier.weight(1f), size = 13.5.sp, weight = FontWeight.SemiBold, fit = true); Txt(q.label, size = 12.sp, color = Th.mu)
                        }
                    }
                }
            }
        }
        Line {
            Txt("Ancho", color = Th.mu, size = 13.5.sp); Field(w, { w = numeric(it, 7) }, Modifier.width(86.dp), number = true)
            Txt("Alto", color = Th.mu, size = 13.5.sp); Field(h, { h = numeric(it, 7) }, Modifier.width(86.dp), number = true)
            Seg(listOf("px" to "px", "mm" to "mm"), if (mm) "mm" else "px") { u ->
                val nm = u == "mm"
                if (nm != mm) {
                    fun conv(s: String): String { val v = s.replace(',', '.').toDoubleOrNull() ?: return s; return if (nm) "%.1f".format(v / d * 25.4) else (v / 25.4 * d).roundToInt().toString() }
                    w = conv(w); h = conv(h); mm = nm
                }
            }
        }
        Line {
            Txt("Resolución", color = Th.mu, size = 13.5.sp); Field(dpi, { dpi = numeric(it, 5) }, Modifier.width(70.dp), number = true); Txt("ppp", color = Th.mu, size = 13.5.sp)
            for (q in listOf("72", "150", "300", "600")) Btn(q, on = dpi == q, height = 32.dp) { dpi = q }
        }
        Para("Lienzo: $fw × $fh px" + (if (less) " (reducido: el máximo es ${m.maxSide} px por lado)" else ""), size = 13.sp, color = if (less) Th.ac else Th.mu)
        Line {
            Txt("Papel", color = Th.mu, size = 13.5.sp)
            for (c in listOf(0xFFFFFF, 0xF7F1E3, 0xE8E8EA, 0x8A8A92, 0x232428, 0x000000)) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(rgbColor(c))
                    .border(if (c == paper) 2.5.dp else 1.dp, if (c == paper) Th.ac else Th.ln, RoundedCornerShape(7.dp)).tap { paper = c })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Txt("Nombre", color = Th.mu, size = 13.5.sp); Field(name, { name = it.take(60) }, Modifier.weight(1f))
        }
    }
}

@Composable
fun PenDialog(m: AppModel, close: () -> Unit) {
    Dlg("Ajustes del S Pen", close, width = 520.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Txt("Con el dedo", weight = FontWeight.SemiBold)
        Seg(listOf("auto" to "Automático", "draw" to "Dibujar", "nav" to "Solo mover"), m.finger) { m.finger = it }
        Para("Automático: con el dedo se dibuja hasta que uses el S Pen; desde entonces el dedo mueve, gira y hace zoom.", size = 13.sp)
        Txt("Presión", weight = FontWeight.SemiBold)
        // gamma .4 … 2.5, como la versión web
        val v = (ln(m.gamma / .4f) / ln(2.5f / .4f)).coerceIn(0f, 1f)
        LabeledSlider("Suave", v, if (m.gamma < .85f) "Suave" else if (m.gamma > 1.18f) "Firme" else "Normal", width = 220.dp) { x, _ ->
            m.changeGamma(.4f * (2.5f / .4f).pow(x))
        }
        Txt("Botón del lápiz", weight = FontWeight.SemiBold)
        Seg(listOf("pick" to "Cuentagotas", "none" to "Nada"), m.penButton) { m.penButton = it }
        Toggle("Ignorar la palma (toques grandes)", m.palmReject) { m.palmReject = it }
        Toggle("Formas rápidas: dejar el lápiz quieto al final del trazo", m.quickShapes) { m.quickShapes = it }
    }
}

@Composable
fun GestDialog(m: AppModel, close: () -> Unit) {
    Dlg("Ajustes de gestos", close, width = 560.dp, actions = {
        Btn("Probar la rueda") { close(); m.openWheel(StageBox.w / 2, StageBox.h / 2) }
        Btn("Listo", pri = true, onClick = close)
    }) {
        Para("Toque con dos dedos: deshacer · tres dedos: rehacer · cuatro dedos: rueda de color", size = 13.5.sp)
        Txt("Tamaño de la rueda", weight = FontWeight.SemiBold)
        LabeledSlider("", (m.wheelSize - 60) / 90f, "${m.wheelSize} %", width = 260.dp) { x, _ ->
            m.wheelSize = ((60 + 90 * x) / 5).roundToInt() * 5
        }
        Txt("Herramientas de la rueda (hasta 12)", weight = FontWeight.SemiBold)
        BoxWithConstraints {
            val cols = if (maxWidth < 420.dp) 2 else 3
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for (row in Tools.all.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (t in row) {
                        val on = t.id in m.wheelTools
                        Row(Modifier.weight(1f).height(38.dp).clip(Th.r8).background(if (on) Th.hi else Th.pn).border(1.dp, if (on) Th.ac else Th.ln, Th.r8)
                            .tap {
                                if (on) m.wheelTools.remove(t.id)
                                else if (m.wheelTools.size >= 12) m.say("Caben hasta 12 herramientas") else m.wheelTools.add(t.id)
                                m.saveWheelTools()
                            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(t.icon, size = 17.dp, color = if (on) Th.ink else Th.mu); Txt(t.name, size = 12.5.sp, color = if (on) Th.ink else Th.mu, fit = true)
                        }
                    }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun HelpDialog(close: () -> Unit) {
    Dlg("Gestos y atajos", close, width = 600.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        for ((t, d) in listOf(
            "S Pen" to "Dibuja con presión. Con el botón del lápiz apretado tomas un color (se cambia en Ajustes del S Pen). La goma del lápiz borra.",
            "Dedos" to "Dos dedos mueven, giran y hacen zoom. Toque con dos dedos: deshacer; con tres: rehacer; con cuatro: rueda de color.",
            "Rueda de color" to "Toca un color para elegirlo; mantenlo presionado para dejarlo como color secundario. El anillo de herramientas cambia de herramienta con un toque. Gírala con el dedo y pellízcala con dos dedos para cambiar su tamaño.",
            "Formas rápidas" to "Al terminar un trazo, deja el lápiz quieto un momento y se vuelve una línea, un arco, una polilínea, una elipse, un triángulo, un rectángulo o un polígono. Sin soltar, mueve el lápiz para girarla o cambiar su tamaño. Apoya un dedo en la pantalla para la versión perfecta. Al soltar, arrastra sus nodos o toca «+» para agregar uno.",
            "Vértices" to "Toca para poner puntos; toca el primero para cerrar la figura. En cada vértice la línea hace una punta o pasa en curva: «Punta» o «Curva» en la barra cambian todos (y los que pongas después). Toca un vértice para elegirlo: a su lado salen dos botones, punta o curva, y la papelera para quitarlo (en el primero o el último de una línea abierta, los botones dejan el extremo redondo o en punta). También puedes tocarlo dos veces seguidas para cambiarlo. Se pinta con el último pincel que elegiste.",
            "Licuar" to "La varita (Ajustes) → Licuar deforma la capa, o solo lo seleccionado, como si la pintura estuviera fresca: empujar, inflar, encoger y remolino; «Restaurar» devuelve lo que tocas a como estaba, y la goma del lápiz también. Con más presión, más efecto; y si dejas el lápiz quieto, sigue (menos al empujar). El tamaño y la fuerza están abajo y en la barra lateral. Deshacer quita un trazo a la vez; al tocar «Listo» todo queda como un solo paso.",
            "Aceleración por hardware" to "Acciones → Preferencias → Modo de alto rendimiento. La pantalla va a su frecuencia más alta (120 Hz en las tabletas que la tienen), el procesador sigue el ritmo de la pantalla mientras dibujas (Android 12 o más nuevo) y el guardado automático y las miniaturas se copian de la GPU sin frenar el trazo. Gasta algo más de batería; apagado, todo funciona como antes. «Mostrar rendimiento» pone junto al zoom la frecuencia de la pantalla, los cuadros por segundo mientras algo se mueve, lo que tarda cada cuadro y cuántas muestras por segundo manda el S Pen (quieto, el lienzo no dibuja: «en reposo»). Si la pantalla se queda en 60 Hz, en los Ajustes de la tableta elige Pantalla → Fluidez de movimientos → Adaptable.",
            "Paneles fijos" to "Toca la chincheta de Pinceles, Color o Capas para dejar ese panel siempre a la vista mientras dibujas (también en Acciones → Preferencias). Arrastra su título (los puntitos) para moverlo a donde quieras: se pega a los costados, a la barra lateral y a los otros paneles. La franja de abajo cambia el tamaño: las esquinas, el ancho y el alto; el medio, solo el alto. También puedes arrastrar el título de un panel abierto desde la barra: queda fijo donde lo sueltes. La flecha lo pliega a solo su título. «Volver a acomodarlos al costado», en Preferencias, los devuelve a la columna. Toca otra vez la chincheta para soltarlo.",
            "Pinceles propios" to "En Pinceles, «Crear» hace uno nuevo y «Mis pinceles» guarda los tuyos. Toca otra vez el pincel elegido (o mantenlo apretado → Editar) para abrir el editor: punta (o una imagen tuya), espaciado, dispersión, afilado, grano y presión, con una zona para probarlo. «Compartir» lo manda como archivo .trazopincel; ábrelo en otra tableta para importarlo.",
            "Pinceles de Photoshop (.abr)" to "En Pinceles, el botón de importar (la flecha) abre un archivo .abr de Photoshop, o un .zip con varios; también «Importar» → Pinceles en la galería, o abrirlo desde la app de archivos o compartirlo con Trazo. Si los pinceles vienen en un .rar o un .7z, primero descomprímelo con una app de archivos. Cada archivo queda en su propio grupo de la biblioteca (o uno por carpeta, si las trae). Pasan la punta, el tamaño, la separación, el ángulo, la redondez, la dureza, la presión, la dispersión, la variación, la textura (como grano propio), la opacidad, el flujo y la estabilización. Lo que Trazo no tiene igual (pincel doble, color dinámico, bordes húmedos, inclinación) se aproxima, y al terminar un aviso dice qué. Mantén apretado el nombre de un grupo para cambiarlo o eliminar el grupo.",
            "La mano" to "Con el S Pen en uso, la palma y los toques grandes no pintan ni mueven la vista.",
            "Versión tablet y versión completa" to "Trazo trae dos versiones en la misma app: la versión tablet (esta, hecha para dibujar con el S Pen, rápida y fluida) y la versión completa (con edición de fotos, 3D, texto, filtros y selecciones). Mientras dibujas, el botón «Completa» de la barra de arriba (en una ventana angosta, solo las dos flechas) sigue este mismo dibujo en la otra versión, y allá «Tablet» lo trae de vuelta: es el mismo en las dos galerías, no quedan copias. Si lo cambias en las dos sin pasarlo, se conservan los dos. En la galería, «Tablet» y «Completa» pasan de una versión a la otra sin llevar nada; la app abre la que usaste por última vez, y cada una tiene su galería. Al importar no hay tope de tamaño ni de cantidad: el límite es el espacio libre de la tableta.",
        )) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) { Txt(t, weight = FontWeight.Bold); Para(d, size = 13.5.sp) }
        }
    }
}

/** La versión de la app que está instalada («2.7»). */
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
        Para("Tus dibujos se guardan en este dispositivo. Abre y guarda proyectos .trazo (los mismos de la versión completa), y exporta PSD con capas para otras apps.", size = 13.5.sp)
    }
}

@Composable
fun PaperDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    Dlg("Papel", close, width = 420.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Toggle("Mostrar el papel (sin papel, el fondo es transparente)", d.paperOn) { on -> m.act { it.setPaper(it.doc.paper, on) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in listOf(0xFFFFFF, 0xF7F1E3, 0xE8E8EA, 0x8A8A92, 0x232428, 0x000000)) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(rgbColor(c))
                    .border(if (c == d.paper) 2.5.dp else 1.dp, if (c == d.paper) Th.ac else Th.ln, RoundedCornerShape(8.dp)).tap { m.act { it.setPaper(c, true) } })
            }
        }
        Btn("Usar el color actual", icon = "bucket") { val c = m.color; m.act { it.setPaper(c, true) } }
    }
}

@Composable
fun ExportDialog(m: AppModel, act: Actions, close: () -> Unit) {
    Dlg("Exportar imagen", close, width = 420.dp, actions = { Btn("Cancelar", onClick = close) }) {
        Txt("Se guarda en Imágenes › Trazo, con el papel.", color = Th.mu, size = 13.5.sp)
        Btn("PNG (sin pérdida)", icon = "down", modifier = Modifier.fillMaxWidth()) { close(); act.exportImage(false) }
        Btn("JPG (más liviano)", icon = "down", modifier = Modifier.fillMaxWidth()) { close(); act.exportImage(true) }
        Btn("Compartir…", icon = "share", modifier = Modifier.fillMaxWidth()) { close(); act.shareImage() }
    }
}
