package io.github.arcangel221001wq.trazo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.arcangel221001wq.trazo.AppModel
import io.github.arcangel221001wq.trazo.Refresh
import io.github.arcangel221001wq.trazo.engine.*
import kotlin.math.roundToInt

/** El menú de la llave: agregar, lienzo, compartir, preferencias y ayuda. */
@Composable
fun ActionsPanel(m: AppModel, act: Actions) {
    val s = m.studio
    var tab by remember { mutableStateOf(m.pref("actTab", "add")) }
    val close = { s.pop = null }
    Column(Modifier.width(390.dp).heightIn(max = 640.dp)) {
        Row(Modifier.fillMaxWidth().padding(6.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((k, ic, label) in listOf(Triple("add", "plus", "Agregar"), Triple("canvas", "image", "Lienzo"), Triple("share", "share", "Compartir"),
                Triple("prefs", "tune", "Preferencias"), Triple("help", "help", "Ayuda"))) {
                val on = tab == k
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent)
                    .pick(on, Role.Tab) { tab = k; m.setPref("actTab", k) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(ic, size = 22.dp, color = if (on) Th.acTx else Th.mu)
                    Txt(label, size = 12.sp, color = if (on) Th.acTx else Th.mu, weight = FontWeight.SemiBold, fit = true)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Th.ln))
        Column(Modifier.weight(1f, fill = false).scrolls().padding(vertical = 6.dp)) {
            when (tab) {
                "add" -> {
                    ActRow("Insertar una foto", "image") { close(); act.openImage(true) }
                    ActRow("Tomar una foto", "camera") { close(); act.takePhoto() }
                    ActRow("Insertar un video", "video") { close(); act.openVideo(true) }
                    ActRow("Agregar texto", "text") { close(); m.dialog = "text" }
                    ActSep()
                    ActRow("Cortar", "cut") { close(); s.cut() }
                    ActRow("Copiar", "copy") { close(); s.copy() }
                    ActRow("Copiar todo el lienzo", "copyall") { close(); s.copy(merged = true) }
                    ActRow("Pegar", "paste") { close(); s.paste() }
                    if (m.film.anim != null) ActRow("Pegar en la capa elegida", "clip") { close(); s.pasteInto() }
                    ActSep()
                    ActLabel("Herramientas")
                    for ((t, ic, label) in listOf(Triple("frect", "frect", "Rectángulo"), Triple("fell", "fell", "Elipse"), Triple("flinea", "fline", "Línea"),
                        Triple("fpoli", "fpoli", "Polígono"), Triple("vertices", "vtx", "Vértices"), Triple("cubeta", "bucket", "Bote de pintura"),
                        Triple("mano", "hand", "Mano: mover la vista"))) {
                        ActRow(label, ic, on = m.tool == t) { close(); m.selectTool(t) }
                    }
                }
                "canvas" -> {
                    ActRow("Cambiar el nombre del dibujo", "text") { close(); m.dialog = "renameDoc" }
                    ActRow("Recortar y cambiar el tamaño", "crop") { close(); m.dialog = "canvas" }
                    val moving = m.film.anim != null
                    ActSwitch("Animación", "film", moving) { close(); if (moving) m.film.askEnd(back = false) else m.film.begin() }
                    if (moving) ActRow("Ajustes de la animación", "tune") { close(); m.dialog = "anim" }
                    val guideOn = s.guide.kind != 0 || s.sym.on
                    ActSwitch("Guía de dibujo", "grid", guideOn) {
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
                    val moving = m.film.anim != null
                    if (moving) {
                        ActLabel("Animación")
                        ActRow("Exportar la animación", "film") { close(); m.dialog = "animExport" }
                        ActSep()
                    }
                    ActLabel(if (moving) "El cuadro que se ve" else "Imagen")
                    ActRow("Compartir imagen…", "share") { close(); act.shareImage() }
                    ActRow("PNG en Imágenes", "down") { close(); act.exportImage(false) }
                    ActRow("JPG en Imágenes", "down") { close(); act.exportImage(true) }
                    ActSep()
                    ActLabel("Con capas")
                    ActRow(if (moving) "PSD, solo con el cuadro que se ve" else "PSD (Photoshop y otras apps)", "layers") { close(); act.exportPsd() }
                    ActRow("Proyecto Trazo (.trazo)", "folder") { close(); act.saveProject() }
                    ActSep()
                    ActLabel("Versión completa")
                    ActRow("Abrir este dibujo en la versión completa", "swap") { close(); act.openFull(true) }
                }
                "prefs" -> {
                    ActLabel("La interfaz")
                    ActSwitch("Interfaz clara", "eye", s.lightUi) { s.lightUi = !s.lightUi; Th.light = s.lightUi }
                    ActSwitch("Pantalla completa", "full", m.fullscreen) { m.fullscreen = !m.fullscreen; act.applyFullscreen(m.fullscreen) }
                    ActSwitch("Barra lateral a la derecha", "move", s.rightHand) { s.rightHand = !s.rightHand }
                    Row(Modifier.fillMaxWidth().padding(start = 48.dp, end = 10.dp).sliderRow(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Largo de la barra", Modifier.width(112.dp), size = 13.5.sp, color = Th.mu, fit = true)
                        HSlider((s.sideSize - 100) / 180f, Modifier.weight(1f)) { v, _ -> s.sideSize = (100 + v * 180).roundToInt() }
                    }
                    ActSep()
                    ActLabel("Paneles fijos, siempre a la vista")
                    for ((p, name, ic) in listOf(Triple("brushes", "Pinceles", "brush"), Triple("colors", "Colores", "palette"), Triple("layers", "Capas", "layers"))) {
                        val on = p in s.pinned
                        ActSwitch(name, ic, on) { s.pin(p, !on) }
                    }
                    if (s.places.isNotEmpty()) ActRow("Volver a acomodarlos al costado", "reset") { s.resetPlaces() }
                    ActSep()
                    ActLabel("Lápiz y gestos")
                    ActRow("Ajustes del S Pen…", "nib") { close(); m.dialog = "pen" }
                    ActRow("Ajustes de gestos y de la rueda…", "hand") { close(); m.dialog = "gest" }
                    ActSwitch("Mantener el dedo: cuentagotas", "picker", s.holdPick) { s.holdPick = !s.holdPick }
                    ActSwitch("Formas rápidas al sostener el trazo", "fpoli", m.quickShapes) { m.quickShapes = !m.quickShapes }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Toque con cuatro dedos", Modifier.weight(1f), size = 14.sp, lines = 2)
                        Seg(FOUR_FINGERS, s.fourFinger) { s.fourFinger = it }
                    }
                    ActSep()
                    ActLabel("Rendimiento")
                    ActSwitch("Modo de alto rendimiento", "bolt", m.hwAccel) { m.useHwAccel(!m.hwAccel); act.applyHwAccel(m.hwAccel) }
                    Para(hwSummary(m), Modifier.padding(start = 48.dp, end = 16.dp, bottom = 4.dp), size = 12.5.sp)
                    ActSwitch("Mostrar rendimiento (Hz y FPS)", "gauge", m.showPerf) { m.useShowPerf(!m.showPerf) }
                    ActRow("Información de la GPU…", "chip") { close(); m.dialog = "gpu" }
                }
                else -> {
                    ActRow("Gestos y atajos", "help") { close(); m.dialog = "help" }
                    ActRow("Acerca de Trazo", "info") { close(); m.dialog = "about" }
                    Txt("Trazo ${appVersion()} · dibujo con la GPU y el S Pen", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), size = 12.5.sp, color = Th.mu, lines = 2)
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

/** Lo que hacen cuatro dedos en el lienzo. */
internal val FOUR_FINGERS = listOf("wheel" to "Rueda", "full" to "Ocultar todo")

@Composable
private fun ActLine(icon: String, on: Boolean, touch: Modifier, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Th.hi else Color.Transparent)
        .then(touch).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, size = 20.dp, color = if (on) Th.acTx else Th.mu)
        content()
    }

@Composable
private fun ActRow(label: String, icon: String, on: Boolean = false, onClick: () -> Unit) = ActLine(icon, on, Modifier.chosen(on).tap(onClick = onClick)) {
    Txt(label, Modifier.weight(1f), color = if (on) Th.acTx else Th.ink, lines = 2)
}

/** Una opción que se prende y se apaga. */
@Composable
private fun ActSwitch(label: String, icon: String, on: Boolean, onFlip: () -> Unit) = ActLine(icon, false, Modifier.flip(on) { onFlip() }) {
    Txt(label, Modifier.weight(1f), lines = 2)
    Switch(on)
}

@Composable
private fun ActLabel(text: String) =
    Txt(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp).semantics { heading() }, size = 12.5.sp, color = Th.mu, weight = FontWeight.SemiBold, lines = 2)

@Composable
private fun ActSep() = Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Th.ln))
