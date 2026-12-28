package com.dopler.tableta.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.IconStyle
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.Ring
import com.dopler.tableta.settings.SlotRef
import com.dopler.tableta.settings.SlotIcon
import com.dopler.tableta.settings.WheelSlot
import com.dopler.tableta.settings.Wheels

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

/**
 * El fondo oscuro detrás de un panel. Tocarlo llama a [onClick] (cerrar), pero
 * no es un botón para TalkBack: cada panel tiene su propio «Cerrar» o «Cancelar».
 */
@Composable
internal fun Scrim(onClick: () -> Unit, content: @Composable () -> Unit) {
    val tap by rememberUpdatedState(onClick)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .pointerInput(Unit) { detectTapGestures(onTap = { tap() }) }
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Un panel que no deja pasar los toques al fondo (tocarlo no lo cierra).
 * [title] es lo que TalkBack anuncia al abrirse.
 */
@Composable
internal fun DialogPanel(modifier: Modifier = Modifier, title: String? = null, content: @Composable () -> Unit) {
    Card(
        modifier = modifier
            .keepTouches()
            .semantics { if (title != null) paneTitle = title },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Panel, contentColor = Ink),
    ) { content() }
}

/**
 * Se queda con el toque que empieza en el panel, después de que lo vieron sus
 * botones: así no llega al fondo. Solo el primer contacto: consumir también
 * los movimientos cancelaría los toques de los botones.
 */
private fun Modifier.keepTouches() = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickMenu(ui: TabletUi, cb: OverlayCallbacks) {
    Scrim(onClick = cb::closeMenu) {
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 860.dp).fillMaxWidth(), title = "Menú de botones") {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text("Menú de botones", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                        val sub = if (ui.connected) listOf(ui.serverName, ui.transport, ui.monitorLabel).filter { it.isNotBlank() }.joinToString(" · ") else "Sin conexión"
                        Hint(sub, Modifier.padding(top = 2.dp))
                    }
                    TextButton(onClick = cb::closeMenu) { Text("Cerrar", fontSize = 16.sp) }
                }
                Spacer(Modifier.height(10.dp))
                // Lo que se enciende y se apaga: con palomita cuando está encendido.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip(ui.eraser, "Lápiz borrador", "eraser", ui.iconStyle, cb::toggleEraser)
                    ToggleChip(ui.touchOn, "Tacto en la PC", "touch_off", ui.iconStyle, cb::toggleTouch)
                    if (ui.mirrorAvailable) ToggleChip(ui.mirror, "Pantalla de la PC", "pc_screen", ui.iconStyle, cb::toggleMirror)
                }
                // Lo que lleva a otro lado.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NavChip("Cambiar monitor", Icons.Rounded.Monitor, cb::nextMonitor)
                    NavChip("Editar menú", Icons.Rounded.Edit, cb::editMenu)
                    NavChip("Editar rueda", Icons.Rounded.DonutLarge, cb::editWheel)
                    NavChip("Ajustes", Icons.Rounded.Settings, cb::openSettings)
                }
                Spacer(Modifier.height(10.dp))
                if (ui.items.isEmpty()) {
                    Hint("El menú está vacío. Toca «Editar menú» para agregar herramientas y atajos.")
                } else {
                    // Toma lo que quede de alto y se desliza si no cabe todo.
                    TileGrid(ui.items, minCellWidth = 172.dp, modifier = Modifier.weight(1f, fill = false)) { item, width, mod ->
                        Tile(item, ui, cb, width, mod)
                    }
                }
                Spacer(Modifier.height(14.dp))
                // Desconectar va aparte, lejos de lo que se toca seguido.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Hint("Se abre desde el centro de la rueda de 4 dedos o con el botón Atrás.", Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    OutlinedButton(onClick = cb::disconnect, colors = ButtonDefaults.outlinedButtonColors(contentColor = Bad)) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Desconectar")
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleChip(on: Boolean, text: String, icon: String, style: IconStyle, onClick: () -> Unit) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = {
            if (on) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
            } else {
                SlotGlyph(SlotIcon.icon(icon), style, FilterChipDefaults.IconSize)
            }
        },
    )
}

@Composable
private fun NavChip(text: String, icon: ImageVector, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
    )
}

/** Lo que dice una ficha debajo de su nombre: el atajo, o si está encendida. */
private fun tileDetail(a: Action, ui: TabletUi, active: Boolean): String = when (a) {
    is Action.Keys -> KeyChord.pretty(a.chord, ui.os)
    is Action.Hold -> if (active) "Presionada · toca para soltar" else "mantener " + KeyChord.pretty(a.chord, ui.os)
    Action.Undo -> KeyChord.pretty(ui.undoChord, ui.os)
    Action.Redo -> KeyChord.pretty(ui.redoChord, ui.os)
    Action.EraserToggle -> if (ui.eraser) "Encendido" else "Apagado"
    Action.TouchToggle -> if (ui.touchOn) "Encendido" else "Apagado"
    Action.MirrorToggle -> if (ui.mirror) "Encendida" else "Apagada"
    Action.NextMonitor -> ui.monitorLabel
    else -> ""
}

@Composable
private fun Tile(item: MenuItem, ui: TabletUi, cb: OverlayCallbacks, width: Dp, modifier: Modifier) {
    val a = item.action
    val active = isActive(a, ui)
    val detail = tileDetail(a, ui, active)
    Surface(
        onClick = { cb.runItem(item) },
        shape = RoundedCornerShape(16.dp),
        color = if (active) ActiveFill else PanelHi,
        contentColor = Ink,
        border = if (active) BorderStroke(1.5.dp, Coral) else null,
        modifier = modifier.heightIn(min = 84.dp),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SlotGlyph(SlotIcon.decode(item.icon) ?: Wheels.defaultIcon(a), ui.iconStyle, 26.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                // Lo que queda para el texto: el ancho de la ficha menos el icono y los márgenes.
                FitText(item.label, width - 62.dp, 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
                if (detail.isNotEmpty()) {
                    // Tres líneas para «Presionada · toca para soltar» en las fichas angostas (teléfono).
                    Text(detail, fontSize = 13.sp, lineHeight = 17.sp, color = if (active) ActiveDetail else Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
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
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 520.dp).fillMaxWidth(), title = "Emparejar con la PC") {
            Column(Modifier.padding(24.dp)) {
                Text("Emparejar con «${req.server}»", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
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
        DialogPanel(Modifier.padding(24.dp).widthIn(max = 560.dp).fillMaxWidth(), title = "No se pudo conectar") {
            Column(Modifier.padding(24.dp)) {
                Text("No se pudo conectar", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(10.dp))
                Text(reason, fontSize = 16.sp, lineHeight = 22.sp)
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    OutlinedButton(onClick = cb::exit) { Text("Volver") }
                    Button(onClick = cb::retry) { Text("Reintentar") }
                }
            }
        }
    }
}
