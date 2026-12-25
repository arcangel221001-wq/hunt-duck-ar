package com.dopler.tableta.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.DoplerApp
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.Presets

/** Editor del menú de botones: herramientas y atajos con su nombre. */
class MenuEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoplerTheme {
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
    ERASER("Borrador sí/no"),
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

private fun describe(a: Action) = when (a) {
    is Action.Keys -> KeyChord.pretty(a.chord)
    is Action.Hold -> "mantener " + KeyChord.pretty(a.chord)
    else -> kindOf(a).label
}

@Composable
private fun MenuEditor(onBack: () -> Unit) {
    val s = DoplerApp.instance.settings
    var items by remember { mutableStateOf(s.menuItems) }
    var editing by remember { mutableStateOf<Int?>(null) } // -1 = nuevo
    var askPreset by remember { mutableStateOf(false) }
    fun save(list: List<MenuItem>) {
        items = list
        s.menuItems = list
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Menú de botones", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("Listo") }
            }
            Hint("Se abre desde el centro de la rueda de 4 dedos o con el botón Atrás. Cada botón manda un atajo de teclado a la PC: elige herramientas, zoom, capas, lo que uses. Lo que pongas aquí también se puede poner en la rueda.")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { editing = -1 }) { Text("Agregar botón") }
                OutlinedButton(onClick = { askPreset = true }) { Text("Cargar perfil de programa") }
            }
            if (items.isEmpty()) Hint("No hay botones todavía.")
            items.forEachIndexed { i, item ->
                Surface(shape = RoundedCornerShape(16.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.label, fontSize = 17.sp)
                            Hint(describe(item.action))
                        }
                        TextButton(onClick = { if (i > 0) save(items.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) { Text("↑") }
                        TextButton(onClick = { if (i < items.size - 1) save(items.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < items.size - 1) { Text("↓") }
                        TextButton(onClick = { editing = i }) { Text("Editar") }
                        TextButton(onClick = { save(items.toMutableList().apply { removeAt(i) }) }) { Text("Quitar", color = Bad) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (k in Kind.entries) FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) })
                }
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
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (ex in listOf("mod", "shift", "alt", "espacio", "mod+z", "[", "]")) {
                            FilterChip(selected = false, onClick = { chord = if (chord.isBlank() || ex.contains('+')) ex else "$chord+$ex" }, label = { Text(ex) })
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
