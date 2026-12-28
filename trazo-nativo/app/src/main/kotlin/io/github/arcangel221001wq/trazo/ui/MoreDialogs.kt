package io.github.arcangel221001wq.trazo.ui

import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Refresh
import io.github.arcangel221001wq.trazo.engine.*
import io.github.arcangel221001wq.trazo.placeBitmap
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

// ---------- agregar texto ----------

private val FONTS = listOf("sans" to "Sans", "cond" to "Condensada", "serif" to "Serif", "mono" to "Mono", "hand" to "Manuscrita")

private fun typeface(k: String, bold: Boolean, italic: Boolean): Typeface {
    val base = when (k) {
        "serif" -> Typeface.SERIF; "mono" -> Typeface.MONOSPACE
        "cond" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        "hand" -> Typeface.create("casual", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }
    val st = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
    return Typeface.create(base, st)
}

/** Para mostrar un texto con la misma letra con la que se dibuja. */
private fun family(k: String, bold: Boolean = false, italic: Boolean = false) = FontFamily(typeface(k, bold, italic))
private val FAMILIES by lazy { FONTS.associate { (k, _) -> k to family(k) } }

/** El texto como imagen del tamaño del dibujo, centrado. */
fun renderText(text: String, w: Int, h: Int, sizePx: Float, font: String, bold: Boolean, italic: Boolean, align: String, rgb: Int): Bitmap {
    val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = android.graphics.Canvas(bm)
    val p = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
        color = 0xFF000000.toInt() or rgb; textSize = sizePx; typeface = typeface(font, bold, italic)
    }
    val maxW = (w * .92f).toInt().coerceAtLeast(16)
    val lineW = text.lines().maxOf { p.measureText(it) }.coerceAtMost(maxW.toFloat()).toInt().coerceAtLeast(1) + 2
    val a = when (align) { "left" -> Layout.Alignment.ALIGN_NORMAL; "right" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_CENTER }
    val lay = StaticLayout.Builder.obtain(text, 0, text.length, p, lineW).setAlignment(a).setIncludePad(true).build()
    cv.save()
    cv.translate((w - lineW) / 2f, ((h - lay.height) / 2f).coerceAtLeast(0f))
    lay.draw(cv)
    cv.restore()
    return bm
}

@Composable
fun AddTextDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    var text by remember { mutableStateOf("") }
    var font by remember { mutableStateOf(m.pref("txF", "sans")) }
    var bold by remember { mutableStateOf(m.prefB("txB", false)) }
    var italic by remember { mutableStateOf(m.prefB("txI", false)) }
    var align by remember { mutableStateOf(m.pref("txA", "center")) }
    // tamaño en px del dibujo: 8 … 1000, en escala logarítmica
    var size by remember { mutableStateOf(m.prefF("txS", (minOf(d.w, d.h) / 10f).coerceIn(8f, 1000f))) }
    val add = {
        close()
        val t = text.trimEnd()
        if (t.isNotBlank()) {
            m.setPref("txF", font); m.setPref("txB", bold); m.setPref("txI", italic); m.setPref("txA", align); m.setPref("txS", size)
            val c = m.color
            m.place("Agregando el texto…", "No se pudo crear el texto") {
                m.store.placeBitmap(renderText(t, d.w, d.h, size, font, bold, italic, align, c), t.lines().first { it.isNotBlank() }.trim().take(24))
            }
        }
    }
    val letter = remember(font, bold, italic) { family(font, bold, italic) }
    val touch = remember { MutableInteractionSource() }
    val focused by touch.collectIsFocusedAsState()
    Dlg("Agregar texto", close, width = 560.dp, outside = text.isBlank(), actions = {
        Btn("Cancelar", onClick = close); Btn("Agregar", icon = "text", pri = true, enabled = text.isNotBlank(), onClick = add)
    }) {
        BasicTextField(text, { text = it.take(2000) },
            Modifier.fillMaxWidth().semantics { contentDescription = "El texto" }.heightIn(min = 90.dp, max = 200.dp).fieldBox(focused).readyToType(),
            textStyle = TextStyle(color = rgbColor(m.color).let { if (it.luminanceish() < .12f && !Th.light) Th.ink else it }, fontSize = 22.sp,
                fontFamily = letter,
                textAlign = when (align) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center }),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences), cursorBrush = SolidColor(Th.ac), interactionSource = touch) { field ->
            // el texto usa todo el ancho del recuadro: así «Centro» y «Derecha» se ven donde van
            Box(Modifier.padding(12.dp), propagateMinConstraints = true) {
                if (text.isEmpty()) Txt("Escribe aquí", Modifier.fillMaxWidth().clearAndSetSemantics {}, size = 22.sp, color = Th.mu, font = letter,
                    align = when (align) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center })
                field()
            }
        }
        Para("Se pone en una capa nueva, con el color actual, y queda listo para moverlo y cambiarle el tamaño.", size = 12.5.sp)
        Seg(FONTS, font, font = FAMILIES::getValue) { font = it }
        Line {
            Toggle("Negrita", bold) { bold = it }
            Toggle("Cursiva", italic) { italic = it }
            Seg(listOf("left" to "Izquierda", "center" to "Centro", "right" to "Derecha"), align) { align = it }
        }
        val v = (ln(size / 8f) / ln(1000f / 8f)).coerceIn(0f, 1f)
        LabeledSlider("Tamaño", v, "${size.roundToInt()} px", width = 300.dp) { x, _ -> size = 8f * (1000f / 8f).pow(x) }
    }
}

private fun Color.luminanceish() = .2126f * red + .7152f * green + .0722f * blue

// ---------- recortar y cambiar el tamaño ----------

@Composable
fun CanvasSizeDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    var w by remember { mutableStateOf(d.w.toString()) }
    var h by remember { mutableStateOf(d.h.toString()) }
    var scale by remember { mutableStateOf(false) }
    var keep by remember { mutableStateOf(true) }
    var anchor by remember { mutableIntStateOf(4) }
    val max = m.maxSide
    val wantW = w.toIntOrNull() ?: d.w; val wantH = h.toIntOrNull() ?: d.h
    // sin deformar, si un lado pasa del máximo se achican los dos por igual
    val (nw, nh) = if (scale && keep) fitCanvas(wantW, wantH, max) else wantW.coerceIn(16, max) to wantH.coerceIn(16, max)
    fun put(a: Int, b: Int) { w = a.toString(); h = b.toString() }
    /** El alto que le toca al ancho escrito (y al revés), si se mantiene la proporción. */
    fun followW() { if (scale && keep) w.toIntOrNull()?.let { h = (it.toLong() * d.h / d.w.toDouble()).roundToInt().toString() } }
    fun followH() { if (scale && keep) h.toIntOrNull()?.let { w = (it.toLong() * d.w / d.h.toDouble()).roundToInt().toString() } }
    val ax = anchor % 3; val ay = anchor / 3
    val ox = if (scale) 0 else ((nw - d.w) * ax / 2f).roundToInt()
    val oy = if (scale) 0 else ((nh - d.h) * ay / 2f).roundToInt()
    val apply = { close(); if (nw != d.w || nh != d.h) m.act { it.resizeCanvas(nw, nh, ox, oy, scale) } }
    Dlg("Recortar y cambiar el tamaño", close, width = 560.dp, actions = { Btn("Cancelar", onClick = close); Btn("Aplicar", icon = "check", pri = true, onClick = apply) }) {
        Line(gap = 16.dp, vertical = Alignment.Top) {
            // vista: el lienzo de antes (gris) y el nuevo (borde naranja)
            Canvas(Modifier.size(200.dp, 160.dp).clip(Th.r8).background(Th.st)) {
                val bw = if (scale) nw.toFloat() else maxOf(nw, d.w).toFloat() + kotlin.math.abs(ox.toFloat()).coerceAtMost(nw.toFloat())
                val bh = if (scale) nh.toFloat() else maxOf(nh, d.h).toFloat() + kotlin.math.abs(oy.toFloat()).coerceAtMost(nh.toFloat())
                val k = minOf(size.width * .86f / bw, size.height * .86f / bh)
                val cx = size.width / 2; val cy = size.height / 2
                val nx0 = cx - nw * k / 2; val ny0 = cy - nh * k / 2
                if (!scale) drawRect(Color(0xFF8A8A92), Offset(nx0 + ox * k, ny0 + oy * k), Size(d.w * k, d.h * k))
                else drawRect(Color(0xFF8A8A92), Offset(nx0, ny0), Size(nw * k, nh * k))
                drawRect(Th.ac, Offset(nx0, ny0), Size(nw * k, nh * k), style = Stroke(2.dp.toPx()))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("Ancho", Modifier.widthIn(min = 48.dp), color = Th.mu, size = 13.5.sp)
                    Field(w, { v -> w = v.filter { it in '0'..'9' }.take(4); followW() }, "Ancho en píxeles", Modifier.width(90.dp), KeyboardType.Number)
                    Txt("px", color = Th.mu, size = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("Alto", Modifier.widthIn(min = 48.dp), color = Th.mu, size = 13.5.sp)
                    Field(h, { v -> h = v.filter { it in '0'..'9' }.take(4); followH() }, "Alto en píxeles", Modifier.width(90.dp), KeyboardType.Number)
                    Txt("px", color = Th.mu, size = 13.sp)
                }
                Txt("%.1f × %.1f cm a %d ppp".format(nw / d.dpi * 2.54f, nh / d.dpi * 2.54f, d.dpi.roundToInt()), size = 12.5.sp, color = Th.mu)
            }
        }
        if (maxOf(wantW, wantH) > max) Para("Queda en $nw × $nh px: el máximo es $max px por lado.", size = 12.5.sp, color = Th.acTx)
        Toggle("Estirar el dibujo al tamaño nuevo", scale) { scale = it; followW() }
        if (scale) Toggle("Mantener la proporción", keep) { keep = it; followW() }
        else Line(gap = 12.dp) {
            Txt("Dónde queda el dibujo", size = 13.5.sp, color = Th.mu)
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (r in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (c in 0..2) {
                        val i = r * 3 + c
                        Box(Modifier.size(42.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(if (i == anchor) Th.ac else Th.hi)
                            .semantics { contentDescription = ANCHORS[i] }.pick(i == anchor) { anchor = i }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(if (i == anchor) 10.dp else 6.dp).clip(CircleShape).background(if (i == anchor) Th.onAc else Th.mu))
                        }
                    }
                }
            }
        }
        Line(gap = 6.dp) {
            Btn("Original") { put(d.w, d.h) }
            // un cuadrado, o los lados cambiados, no tienen la proporción del dibujo
            Btn("Cuadrado") { if (scale) keep = false; val s = minOf(d.w, d.h); put(s, s) }
            Btn("Ancho ↔ alto") { if (scale) keep = false; put(nh, nw) }
            Btn("× 2") { scale = true; val (a, b) = fitCanvas(nw * 2, nh * 2, max); put(a, b); followW() }
            Btn("÷ 2") { scale = true; val (a, b) = fitCanvas(nw / 2, nh / 2, max); put(a, b); followW() }
        }
        if (!scale) Para("Lo que quede fuera del lienzo nuevo se recorta (se puede deshacer).", size = 12.5.sp)
    }
}

/** Dónde puede quedar el dibujo en el lienzo nuevo (de izquierda a derecha y de arriba abajo). */
private val ANCHORS = listOf("Arriba a la izquierda", "Arriba", "Arriba a la derecha", "A la izquierda", "En el centro", "A la derecha",
    "Abajo a la izquierda", "Abajo", "Abajo a la derecha")

// ---------- guía de dibujo ----------

@Composable
fun GuideDialog(m: AppModel, close: () -> Unit) {
    val s = m.studio
    val kind = when { s.sym.on -> "sym"; s.guide.kind == 1 -> "grid"; s.guide.kind == 2 -> "iso"; else -> "none" }
    Dlg("Guía de dibujo", close, width = 520.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Seg(listOf("none" to "Ninguna", "grid" to "Cuadrícula", "iso" to "Isométrica", "sym" to "Simetría"), kind) { k ->
            when (k) {
                "none" -> { s.setGuide(s.guide.copy(kind = 0)); s.setSymmetry(Symmetry.OFF) }
                "grid" -> { s.setSymmetry(Symmetry.OFF); s.setGuide(s.guide.copy(kind = 1)) }
                "iso" -> { s.setSymmetry(Symmetry.OFF); s.setGuide(s.guide.copy(kind = 2)) }
                else -> { s.setGuide(s.guide.copy(kind = 0)); s.setSymmetry(Symmetry(if (s.sym.mode == 0) 1 else s.sym.mode, s.sym.rotational)) }
            }
        }
        if (kind == "grid" || kind == "iso") {
            val g = s.guide
            val v = (ln(g.step / 10f) / ln(50f)).coerceIn(0f, 1f)
            LabeledSlider("Tamaño", v, "${g.step.roundToInt()} px", width = 280.dp) { x, _ -> s.setGuide(g.copy(step = (10f * 50f.pow(x)).roundToInt().toFloat())) }
            LabeledSlider("Opacidad", g.opacity, "${(g.opacity * 100).roundToInt()} %", width = 280.dp) { x, _ -> s.setGuide(s.guide.copy(opacity = x.coerceAtLeast(.05f))) }
            Line(Modifier.selectableGroup(), gap = 4.dp) {
                Txt("Color", Modifier.padding(end = 4.dp), size = 13.5.sp, color = Th.mu)
                for ((c, name) in listOf(0x3B85FF to "Azul", 0xFF5A36 to "Naranja", 0x4CB86A to "Verde", 0xB04CE0 to "Violeta", 0x111114 to "Negro", 0xFFFFFF to "Blanco"))
                    Swatch(c, name, on = c == g.rgb, round = true) { s.setGuide(s.guide.copy(rgb = c)) }
            }
        }
        if (kind == "sym") {
            Seg(listOf("1" to "Vertical", "2" to "Horizontal", "3" to "Cuadrante", "4" to "Radial"), s.sym.mode.toString()) { s.setSymmetry(Symmetry(it.toInt(), s.sym.rotational)) }
            Toggle("Simetría rotacional (gira en vez de reflejar)", s.sym.rotational) { s.setSymmetry(Symmetry(s.sym.mode, it)) }
            Para("Lo que dibujas se repite en espejo alrededor del centro del lienzo; las líneas azules muestran los ejes.", size = 12.5.sp)
        }
    }
}

// ---------- información del lienzo ----------

/** Un dato: cómo se llama y cuánto vale. */
@Composable
private fun Fact(name: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Txt(name, Modifier.width(144.dp), color = Th.mu, size = 13.5.sp, fit = true)
    Para(value, Modifier.weight(1f), size = 13.5.sp, color = Th.ink)
}

@Composable
fun CanvasInfoDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    Dlg("Información del lienzo", close, width = 460.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Fact("Nombre", d.name)
        Fact("Tamaño", "${d.w} × ${d.h} px")
        Fact("Resolución", "${d.dpi.roundToInt()} ppp")
        Fact("Tamaño impreso", "%.1f × %.1f cm  (%.2f × %.2f in)".format(d.w / d.dpi * 2.54f, d.h / d.dpi * 2.54f, d.w / d.dpi, d.h / d.dpi))
        Fact("Capas", "${d.layers.size} (${d.layers.count { it.visible }} visibles)")
        val mb = d.w.toLong() * d.h * 4 / (1024 * 1024)
        Fact("Memoria por capa", if (mb < 1) "Menos de 1 MB" else "$mb MB")
        Fact("Papel", if (d.paperOn) hexUpper(d.paper) else "Transparente")
        Fact("Último cambio", d.undoLabel ?: "Ninguno")
        Fact("Guardado", if (m.saved) "Sí" else "Todavía no: se guarda solo en un momento")
    }
}

private fun hexUpper(c: Int) = "#%06X".format(c and 0xFFFFFF)

// ---------- aceleración por hardware ----------

/** Lo que tiene esta tableta (GPU, pantalla) y lo que hace el modo de aceleración por hardware. */
@Composable
fun GpuDialog(m: AppModel, act: Actions, close: () -> Unit) {
    Dlg("Aceleración por hardware", close, width = 500.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        Toggle("Modo de alto rendimiento", m.hwAccel) { on -> m.useHwAccel(on); act.applyHwAccel(on) }
        Para(hwSummary(m), size = 13.sp)
        val g = m.gpu
        Fact("GPU", g?.renderer ?: "Sin OpenGL")
        Fact("OpenGL ES", g?.version?.removePrefix("OpenGL ES ")?.take(48) ?: "—")
        Fact("Textura más grande", if (g != null) "${g.maxTex} px (lienzos de hasta ${m.maxSide} px)" else "—")
        Fact("Precisión del trazo", if (g?.halfFloat == true) "16 bits (el aerógrafo acumula sin escalones)" else "8 bits")
        Fact("Pantalla", "${Refresh.label(m.refreshHz)} ahora · hasta ${Refresh.label(m.maxHz)}")
        Fact("Procesador", when {
            !m.hwAccel -> "Lo maneja el sistema"
            m.hintOn == true -> "Al ritmo de la pantalla (sesión de rendimiento)"
            m.hintOn == false -> "Lo maneja el sistema: esta tableta no da la sesión de rendimiento (hace falta Android 12 o más nuevo)"
            else -> "Pidiendo la sesión de rendimiento…"
        })
        Fact("Guardar y miniaturas", if (m.hwAccel) "Se copian de la GPU sin frenar el dibujo" else "Se copian esperando a la GPU")
        if (m.maxHz < 90f) Para("Esta pantalla no pasa de ${Refresh.label(m.maxHz)}. Si sabes que llega a 120 Hz, en los Ajustes de la tableta elige Pantalla → Fluidez de movimientos → Adaptable.",
            size = 12.5.sp)
    }
}
