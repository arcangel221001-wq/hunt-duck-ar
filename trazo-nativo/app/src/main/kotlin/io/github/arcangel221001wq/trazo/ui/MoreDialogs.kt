package io.github.arcangel221001wq.trazo.ui

import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Refresh
import io.github.arcangel221001wq.trazo.engine.Engine
import io.github.arcangel221001wq.trazo.engine.Guide
import io.github.arcangel221001wq.trazo.engine.Symmetry
import io.github.arcangel221001wq.trazo.engine.resizeCanvas
import io.github.arcangel221001wq.trazo.engine.selectNone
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

private fun family(k: String) = when (k) { "serif" -> FontFamily.Serif; "mono" -> FontFamily.Monospace; "hand" -> FontFamily.Cursive; else -> FontFamily.SansSerif }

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
        val t = text.trimEnd()
        if (t.isNotBlank()) {
            close()
            m.setPref("txF", font); m.setPref("txB", bold); m.setPref("txI", italic); m.setPref("txA", align); m.setPref("txS", size)
            val c = m.color
            m.busy = "Agregando el texto…"
            if (m.studio.hasSel) m.rt.post { it.selectNone() }
            m.store.io.execute {
                val bm = runCatching { renderText(t, d.w, d.h, size, font, bold, italic, align, c) }.getOrNull()
                if (bm == null) m.main.post { m.busy = null; m.say("No se pudo crear el texto") }
                else m.store.placeBitmap(bm, t.lines().first().take(24).ifBlank { "Texto" }, m.rt) { ok ->
                    m.main.post { m.busy = null; if (ok) m.transformNew() else m.say("No se pudo crear el texto") }
                }
            }
        } else close()
    }
    Dlg("Agregar texto", close, width = 560.dp, actions = { Btn("Cancelar", onClick = close); Btn("Agregar", icon = "text", pri = true, onClick = add) }) {
        BasicTextField(text, { text = it.take(2000) },
            Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 200.dp).clip(Th.r8).background(Th.pn).border(1.dp, Th.ln, Th.r8).padding(12.dp),
            textStyle = TextStyle(color = rgbColor(m.color).let { if (it.luminanceish() < .12f && !Th.light) Th.ink else it }, fontSize = 22.sp,
                fontFamily = family(font), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                textAlign = when (align) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center }),
            cursorBrush = SolidColor(Th.ac))
        if (text.isEmpty()) Txt("Escribe arriba. El texto se pone en una capa nueva, con el color actual, y queda listo para moverlo y escalarlo.",
            size = 12.5.sp, color = Th.mu, lines = 3)
        Seg(FONTS, font) { font = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Toggle("Negrita", bold) { bold = it }
            Toggle("Cursiva", italic) { italic = it }
            Seg(listOf("left" to "Izq.", "center" to "Centro", "right" to "Der."), align) { align = it }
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
    val nw = w.toIntOrNull()?.coerceIn(16, Engine.MAX_DOC) ?: d.w
    val nh = h.toIntOrNull()?.coerceIn(16, Engine.MAX_DOC) ?: d.h
    val ax = anchor % 3; val ay = anchor / 3
    val ox = if (scale) 0 else ((nw - d.w) * ax / 2f).roundToInt()
    val oy = if (scale) 0 else ((nh - d.h) * ay / 2f).roundToInt()
    val apply = { close(); if (nw != d.w || nh != d.h) m.act { it.resizeCanvas(nw, nh, ox, oy, scale) } }
    Dlg("Recortar y cambiar el tamaño", close, width = 560.dp, actions = { Btn("Cancelar", onClick = close); Btn("Listo", icon = "check", pri = true, onClick = apply) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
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
                    Txt("Ancho", Modifier.width(48.dp), color = Th.mu, size = 13.5.sp)
                    Field(w, { v -> w = v.filter { it.isDigit() }.take(4); if (keep && scale) w.toIntOrNull()?.let { h = (it * d.h / d.w.toFloat()).roundToInt().toString() } },
                        Modifier.width(90.dp), number = true)
                    Txt("px", color = Th.mu, size = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt("Alto", Modifier.width(48.dp), color = Th.mu, size = 13.5.sp)
                    Field(h, { v -> h = v.filter { it.isDigit() }.take(4); if (keep && scale) h.toIntOrNull()?.let { w = (it * d.w / d.h.toFloat()).roundToInt().toString() } },
                        Modifier.width(90.dp), number = true)
                    Txt("px", color = Th.mu, size = 13.sp)
                }
                Txt("%.1f × %.1f cm a %d ppp".format(nw / d.dpi * 2.54f, nh / d.dpi * 2.54f, d.dpi.roundToInt()), size = 12.5.sp, color = Th.mu)
            }
        }
        Toggle("Remuestrear (estirar el dibujo al tamaño nuevo)", scale) { scale = it }
        if (scale) Toggle("Mantener la proporción", keep) { keep = it }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("Dónde queda el dibujo", size = 13.5.sp, color = Th.mu)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (r in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (c in 0..2) {
                        val i = r * 3 + c
                        Box(Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(if (i == anchor) Th.ac else Th.hi).tap { anchor = i })
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("Original", height = 32.dp) { w = d.w.toString(); h = d.h.toString() }
            Btn("Cuadrado", height = 32.dp) { val s = minOf(d.w, d.h); w = s.toString(); h = s.toString() }
            Btn("Girar", height = 32.dp) { val t = w; w = h; h = t }
            Btn("× 2", height = 32.dp) { w = (nw * 2).coerceAtMost(Engine.MAX_DOC).toString(); h = (nh * 2).coerceAtMost(Engine.MAX_DOC).toString(); scale = true }
            Btn("÷ 2", height = 32.dp) { w = (nw / 2).coerceAtLeast(16).toString(); h = (nh / 2).coerceAtLeast(16).toString(); scale = true }
        }
        Txt("Lo que quede fuera del lienzo nuevo se pierde (se puede deshacer).", size = 12.sp, color = Th.mu, lines = 2)
    }
}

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt("Color", size = 13.5.sp, color = Th.mu)
                for (c in listOf(0x3B85FF, 0xFF5A36, 0x4CB86A, 0xB04CE0, 0x111114, 0xFFFFFF)) {
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).background(rgbColor(c))
                        .border(if (c == g.rgb) 2.5.dp else 1.dp, if (c == g.rgb) Th.ac else Th.ln, RoundedCornerShape(14.dp)).tap { s.setGuide(s.guide.copy(rgb = c)) })
                }
            }
        }
        if (kind == "sym") {
            Seg(listOf("1" to "Vertical", "2" to "Horizontal", "3" to "Cuadrante", "4" to "Radial"), s.sym.mode.toString()) { s.setSymmetry(Symmetry(it.toInt(), s.sym.rotational)) }
            Toggle("Simetría rotacional (gira en vez de reflejar)", s.sym.rotational) { s.setSymmetry(Symmetry(s.sym.mode, it)) }
            Txt("Lo que dibujas se repite en espejo alrededor del centro del lienzo; las líneas azules muestran los ejes.", size = 12.5.sp, color = Th.mu, lines = 3)
        }
    }
}

// ---------- información del lienzo ----------

@Composable
fun CanvasInfoDialog(m: AppModel, close: () -> Unit) {
    val d = m.doc ?: run { SideEffect(close); return }
    Dlg("Información del lienzo", close, width = 460.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        @Composable fun row(k: String, v: String) = Row { Txt(k, Modifier.width(170.dp), color = Th.mu, size = 13.5.sp); Txt(v, size = 13.5.sp, lines = 2) }
        row("Nombre", d.name)
        row("Tamaño", "${d.w} × ${d.h} px")
        row("Resolución", "${d.dpi.roundToInt()} ppp")
        row("Tamaño impreso", "%.1f × %.1f cm  (%.2f × %.2f in)".format(d.w / d.dpi * 2.54f, d.h / d.dpi * 2.54f, d.w / d.dpi, d.h / d.dpi))
        row("Capas", "${d.layers.size} (${d.layers.count { it.visible }} visibles)")
        val mb = d.w.toLong() * d.h * 4 / (1024 * 1024)
        row("Memoria por capa", "$mb MB")
        row("Papel", if (d.paperOn) hexUpper(d.paper) else "transparente")
        row("Deshacer", d.undoLabel ?: "nada")
        row("Guardado", if (m.saved) "sí" else "pendiente")
    }
}

private fun hexUpper(c: Int) = "#%06X".format(c and 0xFFFFFF)

// ---------- aceleración por hardware ----------

/** Lo que tiene esta tableta (GPU, pantalla) y lo que hace el modo de aceleración por hardware. */
@Composable
fun GpuDialog(m: AppModel, act: Actions, close: () -> Unit) {
    Dlg("Aceleración por hardware", close, width = 500.dp, actions = { Btn("Listo", pri = true, onClick = close) }) {
        @Composable fun row(k: String, v: String) = Row { Txt(k, Modifier.width(190.dp), color = Th.mu, size = 13.5.sp); Txt(v, size = 13.5.sp, lines = 3) }
        Toggle("Modo de alto rendimiento", m.hwAccel) { on -> m.useHwAccel(on); act.applyHwAccel(on) }
        Txt(hwSummary(m), color = Th.mu, size = 13.sp, lines = 3)
        val g = m.gpu
        row("GPU", g?.renderer ?: "sin OpenGL")
        row("OpenGL ES", g?.version?.removePrefix("OpenGL ES ")?.take(48) ?: "—")
        row("Textura más grande", if (g != null) "${g.maxTex} px (lienzos de hasta ${minOf(g.maxTex, io.github.arcangel221001wq.trazo.engine.Engine.MAX_DOC)} px)" else "—")
        row("Precisión del trazo", if (g?.halfFloat == true) "16 bits (el aerógrafo acumula sin escalones)" else "8 bits")
        row("Pantalla", "${Refresh.label(m.refreshHz)} ahora · hasta ${Refresh.label(m.maxHz)}")
        row("Procesador", when {
            !m.hwAccel -> "lo maneja el sistema"
            m.hintOn == true -> "al ritmo de la pantalla (sesión de rendimiento)"
            m.hintOn == false -> "lo maneja el sistema: esta tableta no da la sesión de rendimiento (hace falta Android 12 o más nuevo)"
            else -> "pidiendo la sesión de rendimiento…"
        })
        row("Guardar y miniaturas", if (m.hwAccel) "se copian de la GPU sin frenar el dibujo" else "se copian esperando a la GPU")
        if (m.maxHz < 90f) Txt("Esta pantalla no pasa de ${Refresh.label(m.maxHz)}. Si sabes que llega a 120 Hz, en los Ajustes de la tableta elige Pantalla → Fluidez de movimientos → Adaptable.",
            color = Th.mu, size = 12.5.sp, lines = 4)
    }
}

@Suppress("unused")
private val keep2 = Modifier.height(0.dp).hashCode() + Color.Unspecified.hashCode() + Guide().hashCode()
