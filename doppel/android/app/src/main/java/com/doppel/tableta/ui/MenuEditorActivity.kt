package com.doppel.tableta.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doppel.tableta.DoppelApp
import com.doppel.tableta.settings.Action
import com.doppel.tableta.settings.IconStyle
import com.doppel.tableta.settings.KeyChord
import com.doppel.tableta.settings.MenuItem
import com.doppel.tableta.settings.Presets
import com.doppel.tableta.settings.SlotIcon
import com.doppel.tableta.settings.Wheels
import kotlinx.coroutines.launch

/** Editor del menú de botones: herramientas y atajos con su nombre. */
class MenuEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoppelTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    MenuEditor(onBack = { finish() })
                }
            }
        }
    }
}

private enum class Kind(val label: String) {
    KEYS("Atajo (tocar)"),
    HOLD("Mantener atajo"),
    UNDO("Deshacer"),
    REDO("Rehacer"),
    ERASER("Lápiz borrador sí/no"),
    TOUCH("Tacto sí/no"),
    MONITOR("Cambiar monitor"),
    MIRROR("Pantalla de la PC sí/no"),
    SETTINGS("Ajustes"),
    DISCONNECT("Desconectar"),
}

private fun kindOf(a: Action) = when (a) {
    is Action.Keys -> Kind.KEYS
    is Action.Hold -> Kind.HOLD
    Action.Undo -> Kind.UNDO
    Action.Redo -> Kind.REDO
    Action.EraserToggle -> Kind.ERASER
    Action.TouchToggle -> Kind.TOUCH
    Action.NextMonitor -> Kind.MONITOR
    Action.MirrorToggle -> Kind.MIRROR
    Action.OpenSettings -> Kind.SETTINGS
    Action.Disconnect -> Kind.DISCONNECT
    Action.Menu, Action.Grid, Action.None -> Kind.KEYS
}

private fun describe(a: Action, undo: String, redo: String) = when (a) {
    is Action.Keys -> KeyChord.pretty(a.chord)
    is Action.Hold -> "mantener " + KeyChord.pretty(a.chord)
    Action.Undo -> "Deshacer · " + KeyChord.pretty(undo)
    Action.Redo -> "Rehacer · " + KeyChord.pretty(redo)
    else -> kindOf(a).label
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MenuEditor(onBack: () -> Unit) {
    val s = DoppelApp.instance.settings
    var items by remember { mutableStateOf(s.menuItems) }
    var editing by remember { mutableStateOf<Int?>(null) } // -1 = nuevo
    var askPreset by remember { mutableStateOf(false) }
    val style = remember { s.iconStyle }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    fun save(list: List<MenuItem>) {
        items = list
        s.menuItems = list
    }
    fun move(from: Int, to: Int) = save(items.toMutableList().apply { add(to, removeAt(from)) })

    /** Quitar no pregunta: deja deshacerlo unos segundos. */
    fun remove(i: Int) {
        val gone = items.getOrNull(i) ?: return
        save(items.toMutableList().apply { removeAt(i) })
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar("Se quitó «${gone.label}»", actionLabel = "Deshacer", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) save(items.toMutableList().apply { add(i.coerceAtMost(size), gone) })
        }
    }

    Box(Modifier.fillMaxSize()) {
        Page("Menú de botones", onBack) {
            Hint(
                "Se abre desde el centro de la rueda de 4 dedos o con el botón Atrás. Cada botón manda un atajo de teclado a la PC " +
                    "(herramientas, zoom, capas…) y también se puede poner en la rueda. Toca un botón para cambiarlo.",
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { editing = -1 }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Agregar botón")
                }
                OutlinedButton(onClick = { askPreset = true }) { Text("Cargar perfil de programa") }
            }
            if (items.isEmpty()) {
                Hint("No hay botones todavía. Toca «Agregar botón» o carga el perfil de tu programa de dibujo.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items.forEachIndexed { i, item ->
                        ItemRow(
                            item = item,
                            detail = describe(item.action, s.undoChord, s.redoChord),
                            style = style,
                            first = i == 0,
                            last = i == items.lastIndex,
                            onEdit = { editing = i },
                            onUp = { move(i, i - 1) },
                            onDown = { move(i, i + 1) },
                            onRemove = { remove(i) },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 600.dp)) { data ->
            Snackbar(data, containerColor = Color(0xFF3A3A50), contentColor = Ink, actionColor = Coral)
        }
    }

    editing?.let { idx ->
        val initial = if (idx >= 0) items.getOrNull(idx) else null
        ItemDialog(
            initial = initial,
            onDismiss = { editing = null },
            onSave = { item ->
                save(items.toMutableList().apply { if (idx >= 0 && idx < size) set(idx, item) else add(item) })
                editing = null
            },
        )
    }

    if (askPreset) {
        AlertDialog(
            onDismissRequest = { askPreset = false },
            title = { Text("Cargar perfil") },
            text = {
                Column {
                    Hint("Reemplaza los botones del menú, la rueda de 4 dedos y los atajos de deshacer y rehacer.")
                    Spacer(Modifier.height(8.dp))
                    for (p in Presets.all) {
                        TextButton(onClick = {
                            s.applyPreset(p)
                            items = s.menuItems
                            askPreset = false
                        }) { Text(p.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { askPreset = false }) { Text("Cancelar") } },
        )
    }
}

/** Un botón del menú: tocar la fila lo edita; las flechas lo mueven y el bote lo quita. */
@Composable
private fun ItemRow(
    item: MenuItem,
    detail: String,
    style: IconStyle,
    first: Boolean,
    last: Boolean,
    onEdit: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(shape = RoundedCornerShape(16.dp), color = Panel, contentColor = Ink, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.clickable(onClickLabel = "editar", onClick = onEdit).padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp).background(PanelHi, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                SlotGlyph(SlotIcon.decode(item.icon) ?: Wheels.defaultIcon(item.action), style, 24.dp)
            }
            Spacer(Modifier.width(14.dp))
            // La letra se achica si una palabra no cabe (en un teléfono, con las tres
            // flechas al lado), en vez de partirla a la mitad.
            BoxWithConstraints(Modifier.weight(1f)) {
                val room = maxWidth
                Column {
                    FitText(item.label, room, 17.sp, lineHeight = 22.sp)
                    Hint(detail)
                }
            }
            IconButton(onClick = onUp, enabled = !first) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Subir «${item.label}»") }
            IconButton(onClick = onDown, enabled = !last) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Bajar «${item.label}»") }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Quitar «${item.label}»", tint = Bad) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ItemDialog(initial: MenuItem?, onDismiss: () -> Unit, onSave: (MenuItem) -> Unit) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var kind by remember { mutableStateOf(initial?.action?.let(::kindOf) ?: Kind.KEYS) }
    var chord by remember {
        mutableStateOf(
            when (val a = initial?.action) {
                is Action.Keys -> a.chord
                is Action.Hold -> a.chord
                else -> ""
            },
        )
    }
    val needsChord = kind == Kind.KEYS || kind == Kind.HOLD
    val chordError = if (needsChord) KeyChord.validate(chord) else null
    val finalLabel = label.trim().ifEmpty { if (needsChord && chordError == null) KeyChord.pretty(chord) else kind.label }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nuevo botón" else "Editar botón") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = label, onValueChange = { label = it.take(40) }, label = { Text("Nombre (p. ej. Pincel)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Text("Qué hace", fontWeight = FontWeight.Medium)
                ChoiceChips(Kind.entries, kind, { it.label }) { kind = it }
                if (needsChord) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = chord,
                        onValueChange = { chord = it },
                        label = { Text("Atajo") },
                        singleLine = true,
                        isError = chord.isNotEmpty() && chordError != null,
                        supportingText = {
                            Text(
                                if (chord.isEmpty()) "Ejemplos: b · mod+z · mod+shift+s · espacio · [ · f5" else chordError ?: ("Se enviará: " + KeyChord.pretty(chord)),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Atajos para escribir el atajo: agregan una tecla (no son opciones que se eligen).
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (ex in listOf("mod", "shift", "alt", "espacio", "mod+z", "[", "]")) {
                            SuggestionChip(onClick = { chord = if (chord.isBlank() || ex.contains('+')) ex else "$chord+$ex" }, label = { Text(ex) })
                        }
                    }
                    if (kind == Kind.HOLD) Hint("Queda presionado hasta que vuelvas a tocar el botón (útil para Espacio = mover lienzo).")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !needsChord || chordError == null,
                onClick = {
                    val action = when (kind) {
                        Kind.KEYS -> Action.Keys(chord.trim())
                        Kind.HOLD -> Action.Hold(chord.trim())
                        Kind.UNDO -> Action.Undo
                        Kind.REDO -> Action.Redo
                        Kind.ERASER -> Action.EraserToggle
                        Kind.TOUCH -> Action.TouchToggle
                        Kind.MONITOR -> Action.NextMonitor
                        Kind.MIRROR -> Action.MirrorToggle
                        Kind.SETTINGS -> Action.OpenSettings
                        Kind.DISCONNECT -> Action.Disconnect
                    }
                    // Si sigue haciendo lo mismo, conserva su icono de la rueda.
                    onSave(MenuItem(finalLabel, action, initial?.icon?.takeIf { initial.action == action }))
                },
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
