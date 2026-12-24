package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Refresh
import io.github.arcangel221001wq.trazo.engine.Guide
import io.github.arcangel221001wq.trazo.engine.Symmetry
import io.github.arcangel221001wq.trazo.engine.flipCanvas
import kotlin.math.roundToInt

/** El menú de la llave: añadir, lienzo, compartir, preferencias y ayuda. */
@Composable
fun ActionsPanel(m: AppModel, act: Actions) {
    val s = m.studio
    var tab by remember { mutableStateOf(m.pref("actTab", "add")) }
    val close = { s.pop = null }
    Column(Modifier.width(390.dp).heightIn(max = 640.dp)) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((k, ic, label) in listOf(Triple("add", "plus", "Añadir"), Triple("canvas", "image", "Lienzo"), Triple("share", "share", "Compartir"),
                Triple("prefs", "tune", "Preferencias"), Triple("help", "help", "Ayuda"))) {
                val on = tab == k
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent)
                    .tap { tab = k; m.setPref("actTab", k) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(ic, size = 22.dp, color = if (on) Th.ac else Th.mu)
                    Txt(label, size = 11.sp, color = if (on) Th.ac else Th.mu, weight = FontWeight.SemiBold)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
            when (tab) {
                "add" -> {
                    ActRow("Insertar una foto", "image") { close(); act.openImage(true) }
                    ActRow("Hacer una foto", "camera") { close(); act.takePhoto() }
                    ActRow("Agregar texto", "text") { close(); m.dialog = "text" }
                    ActSep()
                    ActRow("Cortar", "cut") { close(); s.cut() }
                    ActRow("Copiar", "copy") { close(); s.copy() }
                    ActRow("Copiar todo el lienzo", "copy") { close(); s.copy(merged = true) }
                    ActRow("Pegar", "paste") { close(); s.paste() }
                    ActSep()
                    ActLabel("Herramientas")
                    for ((t, ic, label) in listOf(Triple("frect", "frect", "Rectángulo"), Triple("fell", "fell", "Elipse"), Triple("flinea", "fline", "Línea"),
                        Triple("fpoli", "fpoli", "Polígono"), Triple("vertices", "vtx", "Vértices"), Triple("cubeta", "bucket", "Relleno"),
                        Triple("mano", "hand", "Mover la vista"))) {
                        ActRow(label, ic, on = m.tool == t) { close(); m.selectTool(t) }
                    }
                }
                "canvas" -> {
                    ActRow("Recortar y cambiar el tamaño", "crop") { close(); m.dialog = "canvas" }
                    val guideOn = s.guide.kind != 0 || s.sym.on
                    ActRow("Guía de dibujo", "grid", trailing = { Switch(guideOn) }) {
                        if (guideOn) { s.lastGuide = s.guide to s.sym; s.setGuide(s.guide.copy(kind = 0)); s.setSymmetry(Symmetry.OFF) }
                        else {
                            val (g, y) = s.lastGuide ?: (Guide(1, 100f) to Symmetry.OFF)
                            if (g.kind == 0 && !y.on) s.setGuide(Guide(1, 100f)) else { s.setGuide(g); s.setSymmetry(y) }
                        }
                    }
                    ActRow("Editar la guía de dibujo", "symm") { close(); m.dialog = "guide" }
                    ActRow("Voltear el lienzo en horizontal", "flip") { m.act { it.flipCanvas(true) } }
                    ActRow("Voltear el lienzo en vertical", "flipv") { m.act { it.flipCanvas(false) } }
                    ActRow("Color del papel", "bucket") { close(); m.dialog = "paper" }
                    ActRow("Información del lienzo", "info") { close(); m.dialog = "info" }
                }
                "share" -> {
                    ActLabel("Imagen")
                    ActRow("Compartir imagen…", "share") { close(); m.shapes.commit(); act.shareImage() }
                    ActRow("PNG en Imágenes", "down") { close(); m.shapes.commit(); act.exportImage(false) }
                    ActRow("JPG en Imágenes", "down") { close(); m.shapes.commit(); act.exportImage(true) }
                    ActLabel("Con capas")
                    ActRow("PSD (Photoshop y otras apps)", "layers") { close(); m.shapes.commit(); act.exportPsd() }
                    ActRow("Proyecto Trazo (.trazo)", "folder") { close(); m.shapes.commit(); act.saveProject() }
                    ActLabel("Versión completa")
                    ActRow("Abrir este dibujo en la versión completa", "swap") { close(); act.openFull(true) }
                }
                "prefs" -> {
                    ActLabel("Aceleración por hardware")
                    ActRow("Modo de alto rendimiento", "bolt", trailing = { Switch(m.hwAccel) }) { m.useHwAccel(!m.hwAccel); act.applyHwAccel(m.hwAccel) }
                    Txt(hwSummary(m), Modifier.padding(start = 48.dp, end = 16.dp, bottom = 4.dp), size = 12.sp, color = Th.mu, lines = 3)
                    ActRow("Mostrar rendimiento (Hz y FPS)", "gauge", trailing = { Switch(m.showPerf) }) { m.useShowPerf(!m.showPerf) }
                    ActRow("Información de la GPU…", "chip") { close(); m.dialog = "gpu" }
                    ActSep()
                    ActRow("Interfaz clara", "eye", trailing = { Switch(s.lightUi) }) { s.lightUi = !s.lightUi; Th.light = s.lightUi; m.setPref("light", s.lightUi) }
                    ActRow("Barra lateral a la derecha", "move", trailing = { Switch(s.rightHand) }) { s.rightHand = !s.rightHand; m.setPref("rightH", s.rightHand) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Largo de la barra", Modifier.width(130.dp), size = 13.5.sp, color = Th.mu)
                        HSlider((s.sideSize - 100) / 180f, Modifier.weight(1f)) { v, _ -> s.sideSize = (100 + v * 180).roundToInt(); m.setPref("sideS", s.sideSize) }
                    }
                    ActRow("Pantalla completa", "full", trailing = { Switch(m.fullscreen) }) {
                        m.fullscreen = !m.fullscreen; m.setPref("full", m.fullscreen); act.applyFullscreen(m.fullscreen)
                    }
                    ActRow("Mantener el dedo: cuentagotas", "picker", trailing = { Switch(s.holdPick) }) { s.holdPick = !s.holdPick; m.setPref("holdPick", s.holdPick) }
                    ActRow("Formas rápidas al sostener el trazo", "fpoli", trailing = { Switch(m.quickShapes) }) { m.quickShapes = !m.quickShapes; m.setPref("qs", m.quickShapes) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Cuatro dedos", Modifier.weight(1f), size = 14.sp)
                        Seg(listOf("wheel" to "Rueda", "full" to "Ocultar todo"), s.fourFinger) { s.fourFinger = it; m.setPref("four", it) }
                    }
                    ActSep()
                    ActLabel("Siempre a la vista (fijos al costado)")
                    for ((p, name, ic) in listOf(Triple("brushes", "Pinceles", "brush"), Triple("colors", "Colores", "palette"), Triple("layers", "Capas", "layers"))) {
                        val on = p in s.pinned
                        ActRow(name, ic, trailing = { Switch(on) }) { s.pin(p, !on) }
                    }
                    if (s.places.isNotEmpty()) ActRow("Volver a acomodarlos al costado", "reset") { s.resetPlaces() }
                    ActSep()
                    ActRow("Ajustes del S Pen…", "nib") { close(); m.dialog = "pen" }
                    ActRow("Ajustes de gestos y de la rueda…", "hand") { close(); m.dialog = "gest" }
                }
                else -> {
                    ActRow("Gestos y atajos", "help") { close(); m.dialog = "help" }
                    ActRow("Acerca de Trazo", "info") { close(); m.dialog = "about" }
                    Txt("Trazo 2.5 · dibujo con la GPU y el S Pen", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), size = 12.sp, color = Th.mu)
                }
            }
        }
    }
}

/** Qué hace el modo de aceleración por hardware en esta tableta, en una línea o dos. */
fun hwSummary(m: AppModel): String {
    if (!m.hwAccel) return "Apagado: la GPU dibuja igual, y el sistema elige la frecuencia de la pantalla."
    val hz = Refresh.label(m.maxHz)
    val cpu = when (m.hintOn) { true -> "procesador al ritmo de la pantalla"; false -> "el procesador lo maneja el sistema (esta tableta no da la sesión de rendimiento)"; null -> "procesador al ritmo de la pantalla" }
    return "Pantalla a $hz, $cpu, y guardado y miniaturas sin pausas. Gasta algo más de batería."
}

@Composable
private fun ActRow(label: String, icon: String? = null, on: Boolean = false, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(46.dp).alpha(if (enabled) 1f else .4f).padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp))
        .background(if (on) Th.hi else Color.Transparent).tap(enabled, onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) Icon(icon, size = 20.dp, color = if (on) Th.ac else Th.mu)
        Txt(label, Modifier.weight(1f), color = if (on) Th.ac else Th.ink)
        trailing?.invoke()
    }
}

@Composable
private fun ActLabel(text: String) = Txt(text, Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp), size = 12.sp, color = Th.mu, weight = FontWeight.SemiBold)

@Composable
private fun ActSep() = Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Th.ln))

/** Interruptor pequeño (solo el dibujo; el toque lo maneja la fila). */
@Composable
fun Switch(on: Boolean) {
    Box(Modifier.size(width = 40.dp, height = 24.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Th.ac else Th.ln)) {
        Box(Modifier.padding(start = if (on) 18.dp else 2.dp, top = 2.dp).size(20.dp).clip(RoundedCornerShape(10.dp)).background(Color.White))
    }
}
