package com.dopler.tableta.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.Ring
import com.dopler.tableta.settings.SlotRef
import com.dopler.tableta.settings.WheelSlot

@Composable
fun TabletOverlay(ui: TabletUi, cb: OverlayCallbacks) {
    RadialWheel(
        config = ui.wheel,
        look = WheelLook(ui.iconStyle, ui.wheelSize, ui.wheelAnimate),
        open = ui.wheelOpen,
        at = ui.wheelAt,
        isActive = { isActive(it, ui) },
        onPick = cb::pickSlot,
        onEdit = cb::editSlot,
        onCenter = cb::openGridMenu,
        onDismiss = cb::closeWheel,
    )
    ui.wheelEdit?.let { ref ->
        key(ref) {
            SlotEditor(
                initial = ui.wheel[ref] ?: WheelSlot.EMPTY,
                where = slotPlace(ref),
                style = ui.iconStyle,
                presetName = ui.presetName,
                presetItems = ui.presetItems,
                menuItems = ui.items,
                os = ui.os,
                onStyle = cb::setIconStyle,
                onSave = { cb.saveSlot(ref, it) },
                onCancel = cb::closeSlotEditor,
            )
        }
    }
    if (ui.menuOpen) QuickMenu(ui, cb)
    ui.pin?.let { PinDialog(it, cb) }
    ui.fatal?.let { FatalCard(it, cb) }
}

/** Dónde está una ranura, para el título del editor. */
fun slotPlace(ref: SlotRef) = (if (ref.ring == Ring.INNER) "Anillo interior" else "Anillo exterior") + " · ranura ${ref.index + 1}"

/** Lo que está encendido (borrador, tecla mantenida…) se marca en la rueda y en el menú. */
fun isActive(a: Action, ui: TabletUi) = (a is Action.Hold && a.chord in ui.held) || (a == Action.EraserToggle && ui.eraser) ||
    (a == Action.TouchToggle && !ui.touchOn) || (a == Action.MirrorToggle && ui.mirror)

@Composable
internal fun Scrim(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Un panel que no deja pasar los toques al fondo. */
@Composable
internal fun DialogPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) { content() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickMenu(ui: TabletUi, cb: OverlayCallbacks) {
    Scrim(onClick = cb::closeMenu) {
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 860.dp).fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Menú de botones", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        val sub = if (ui.connected) listOf(ui.serverName, ui.transport, ui.monitorLabel).filter { it.isNotBlank() }.joinToString(" · ") else "Sin conexión"
                        Hint(sub, Modifier.padding(top = 2.dp))
                    }
                    TextButton(onClick = cb::closeMenu) { Text("Cerrar") }
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = ui.eraser, onClick = cb::toggleEraser, label = { Text("Borrador") })
                    FilterChip(selected = ui.touchOn, onClick = cb::toggleTouch, label = { Text("Tacto en la PC") })
                    if (ui.mirrorAvailable) FilterChip(selected = ui.mirror, onClick = cb::toggleMirror, label = { Text("Pantalla de la PC") })
                    FilterChip(selected = false, onClick = cb::nextMonitor, label = { Text("Monitor ▸") })
                    FilterChip(selected = false, onClick = cb::editMenu, label = { Text("Editar menú") })
                    FilterChip(selected = false, onClick = cb::editWheel, label = { Text("Editar rueda") })
                    FilterChip(selected = false, onClick = cb::openSettings, label = { Text("Ajustes") })
                    FilterChip(selected = false, onClick = cb::disconnect, label = { Text("Desconectar", color = Bad) })
                }
                Spacer(Modifier.height(12.dp))
                if (ui.items.isEmpty()) {
                    Hint("El menú está vacío. Toca «Editar menú» para agregar herramientas y atajos.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(150.dp),
                        modifier = Modifier.heightIn(max = 520.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(ui.items) { item -> Tile(item, ui, cb) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Hint("Este menú se abre desde el centro de la rueda de 4 dedos o con el botón Atrás.", Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Tile(item: MenuItem, ui: TabletUi, cb: OverlayCallbacks) {
    val a = item.action
    val active = isActive(a, ui)
    val detail = when (a) {
        is Action.Keys -> KeyChord.pretty(a.chord, ui.os)
        is Action.Hold -> "mantener " + KeyChord.pretty(a.chord, ui.os)
        Action.Undo -> "deshacer"
        Action.Redo -> "rehacer"
        Action.EraserToggle -> "borrador"
        Action.TouchToggle -> "tacto"
        Action.NextMonitor -> "monitor"
        Action.MirrorToggle -> "pantalla de la PC"
        Action.OpenSettings -> "ajustes"
        Action.Disconnect -> "desconectar"
        Action.Grid -> "menú de botones"
        Action.Menu -> "rueda"
        Action.None -> ""
    }
    Surface(
        onClick = { cb.runItem(item) },
        shape = RoundedCornerShape(16.dp),
        color = if (active) Coral.copy(alpha = 0.28f) else PanelHi,
        modifier = Modifier.fillMaxWidth().height(76.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.Center) {
            Text(item.label, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, fontSize = 13.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PinDialog(req: PinRequest, cb: OverlayCallbacks) {
    var pin by remember(req.serial) { mutableStateOf("") }
    var sent by remember(req.serial) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(req.serial) { runCatching { focus.requestFocus() } }
    Scrim(onClick = {}) {
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 520.dp).fillMaxWidth()) {
            Column(Modifier.padding(24.dp)) {
                Text("Emparejar con «${req.server}»", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Hint("Escribe el PIN de 6 números que aparece en la ventana de Dopler en la PC. Solo se pide la primera vez.")
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { v ->
                        pin = v.filter { it.isDigit() }.take(6)
                        if (pin.length < 6) sent = false
                        if (pin.length == 6 && !sent) {
                            sent = true
                            cb.submitPin(pin)
                        }
                    },
                    singleLine = true,
                    label = { Text("PIN") },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 28.sp, letterSpacing = 6.sp, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (req.error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(req.error, color = Bad, fontSize = 15.sp)
                }
                Hint(
                    if (req.attempts == 1) "Te queda 1 intento." else "Te quedan ${req.attempts} intentos.",
                    Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = cb::exit) { Text("Cancelar") }
                    Button(
                        onClick = {
                            sent = true
                            cb.submitPin(pin)
                        },
                        enabled = pin.length == 6 && !sent,
                    ) { Text(if (sent) "Comprobando…" else "Emparejar") }
                }
            }
        }
    }
}

@Composable
private fun FatalCard(reason: String, cb: OverlayCallbacks) {
    Scrim(onClick = {}) {
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 560.dp).fillMaxWidth()) {
            Column(Modifier.padding(24.dp)) {
                Text("No se pudo conectar", fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Text(reason, fontSize = 16.sp, lineHeight = 22.sp)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = cb::exit) { Text("Volver") }
                    Button(onClick = cb::retry) { Text("Reintentar") }
                }
            }
        }
    }
}
