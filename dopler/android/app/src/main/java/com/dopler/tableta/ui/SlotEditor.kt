package com.dopler.tableta.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.IconStyle
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MenuItem
import com.dopler.tableta.settings.Presets
import com.dopler.tableta.settings.SlotIcon
import com.dopler.tableta.settings.WheelSlot
import com.dopler.tableta.settings.Wheels
import com.dopler.tableta.ui.icons.IconCat
import com.dopler.tableta.ui.icons.WheelIcons

/** Colores para los iconos y textos de la rueda. */
val WheelColors: List<Pair<String, Int>> = listOf(
    "Blanco" to 0xFFFFFFFF.toInt(),
    "Coral" to 0xFFFF8A65.toInt(),
    "Rojo" to 0xFFEF5350.toInt(),
    "Naranja" to 0xFFFFA726.toInt(),
    "Ámbar" to 0xFFFFCA28.toInt(),
    "Amarillo" to 0xFFFFEE58.toInt(),
    "Lima" to 0xFFD4E157.toInt(),
    "Verde" to 0xFF66BB6A.toInt(),
    "Verde azulado" to 0xFF26A69A.toInt(),
    "Cian" to 0xFF26C6DA.toInt(),
    "Celeste" to 0xFF29B6F6.toInt(),
    "Índigo" to 0xFF7986CB.toInt(),
    "Morado" to 0xFFAB47BC.toInt(),
    "Rosa" to 0xFFEC407A.toInt(),
    "Café" to 0xFFA1887F.toInt(),
    "Gris" to 0xFFBDBDBD.toInt(),
)

/** Emoji para las ranuras (además se puede escribir cualquier otro). */
val WheelEmoji: List<String> = (
    "🎨 🖌️ ✏️ 🖊️ 🖍️ ✒️ 📝 📐 📏 ✂️ 🧽 🪣 💧 🔍 🔎 🗑️ 💾 📁 📂 🖼️ 📷 🎞️ 🧩 🔒 🔓 ⚙️ 🛠️ 🔧 🔨 🧲 " +
        "⭐ 🌟 ✨ ⚡ 🔥 💥 ❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 🔴 🟠 🟡 🟢 🔵 🟣 ⚫ ⚪ 🟤 🟥 🟦 🟩 🟨 ⬛ ⬜ " +
        "🔺 🔻 🔶 🔷 ➕ ➖ ✖️ ✔️ ❌ ⭕ ❓ ❗ 💡 🌙 ☀️ ☁️ 🌈 🌸 🌿 🍀 🌊 🐱 🐶 🦊 🐼 🐸 🦋 👀 👆 ✋ " +
        "👌 👍 🙌 😀 😎 🤔 😴 🎯 🎲 🎵 🚀 💎 🏠 🔄 ↩️ ↪️ ⬆️ ⬇️ ⬅️ ➡️"
    ).split(' ').filter { it.isNotBlank() }

private enum class ActCat { PROFILE, MENU, COMMON, DOPLER, CUSTOM }
private enum class IconTab(val label: String) { ICONS("Iconos"), EMOJI("Emoji"), TEXT("Texto") }

/** El primer carácter que se ve (un emoji puede ocupar varios). */
internal fun firstGrapheme(s: String): String {
    val t = s.trim()
    if (t.isEmpty()) return ""
    val it = android.icu.text.BreakIterator.getCharacterInstance()
    it.setText(t)
    val end = it.next()
    return if (end == android.icu.text.BreakIterator.DONE || end <= 0) t else t.substring(0, end)
}

/**
 * Cambiar una ranura de la rueda: qué hace (herramientas del programa, del
 * menú, comunes, de Dopler o un atajo propio) y cómo se ve (un icono de la
 * biblioteca, un emoji o un texto corto, con su color).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlotEditor(
    initial: WheelSlot,
    where: String,
    style: IconStyle,
    presetName: String,
    presetItems: List<MenuItem>,
    menuItems: List<MenuItem>,
    os: Int,
    onStyle: (IconStyle) -> Unit,
    onSave: (WheelSlot) -> Unit,
    onCancel: () -> Unit,
    startOnIcon: Boolean = false,
) {
    var action by remember { mutableStateOf(initial.action) }
    var name by remember { mutableStateOf(initial.name) }
    var icon by remember { mutableStateOf(if (initial.isEmpty) SlotIcon.icon("keyboard") else initial.icon) }
    var nameTouched by remember { mutableStateOf(false) }
    var iconTouched by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(if (startOnIcon) 1 else 0) }

    fun choose(m: MenuItem) {
        action = m.action
        if (!nameTouched) name = m.label
        if (!iconTouched) icon = (SlotIcon.decode(m.icon) ?: Wheels.defaultIcon(m.action)).copy(color = icon.color)
    }

    Scrim(onClick = onCancel) {
        BoxWithConstraints {
            val maxH = maxHeight * 0.92f
            DialogPanel(Modifier.padding(12.dp).widthIn(max = 780.dp).fillMaxWidth().heightIn(max = maxH)) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(68.dp).background(Color(0xFF2E2E33), RoundedCornerShape(20.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (action == Action.None) {
                                Text("—", color = Muted, fontSize = 24.sp)
                            } else {
                                SlotGlyph(icon, style, 36.dp)
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Hint(where)
                            OutlinedTextField(
                                value = name,
                                onValueChange = {
                                    name = it.take(40)
                                    nameTouched = true
                                },
                                label = { Text("Nombre (se ve al tocarla)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Qué hace", fontSize = 15.sp) })
                        FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Icono", fontSize = 15.sp) })
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f, fill = false)) {
                        if (tab == 0) {
                            ActionPicker(action, presetName, presetItems, menuItems, os, style, ::choose) { a, pretty ->
                                action = a
                                if (!nameTouched) name = pretty
                                if (!iconTouched) icon = SlotIcon.icon("keyboard", icon.color)
                            }
                        } else {
                            IconPicker(icon, style, onStyle) {
                                icon = it
                                iconTouched = true
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onSave(WheelSlot.EMPTY) }) { Text("Vaciar", color = Bad) }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = onCancel) { Text("Cancelar") }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = {
                            onSave(if (action == Action.None) WheelSlot.EMPTY else WheelSlot(action, icon, name.trim()))
                        }) { Text("Guardar") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionPicker(
    current: Action,
    presetName: String,
    presetItems: List<MenuItem>,
    menuItems: List<MenuItem>,
    os: Int,
    style: IconStyle,
    onChoose: (MenuItem) -> Unit,
    onCustom: (Action, String) -> Unit,
) {
    val initialCat = when {
        current is Action.Keys || current is Action.Hold ->
            if (presetItems.any { it.action == current }) ActCat.PROFILE else if (menuItems.any { it.action == current }) ActCat.MENU else ActCat.CUSTOM
        Wheels.doplerActions.any { it.second == current } -> ActCat.DOPLER
        else -> ActCat.PROFILE
    }
    var cat by remember { mutableStateOf(initialCat) }
    Column {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = cat == ActCat.PROFILE, onClick = { cat = ActCat.PROFILE }, label = { Text(presetName) })
            FilterChip(selected = cat == ActCat.MENU, onClick = { cat = ActCat.MENU }, label = { Text("Mi menú de botones") })
            FilterChip(selected = cat == ActCat.COMMON, onClick = { cat = ActCat.COMMON }, label = { Text("Comunes") })
            FilterChip(selected = cat == ActCat.DOPLER, onClick = { cat = ActCat.DOPLER }, label = { Text("Dopler") })
            FilterChip(selected = cat == ActCat.CUSTOM, onClick = { cat = ActCat.CUSTOM }, label = { Text("Atajo propio") })
        }
        Spacer(Modifier.height(8.dp))
        when (cat) {
            ActCat.PROFILE -> ActionGrid(presetItems, current, os, style, onChoose)
            ActCat.MENU ->
                if (menuItems.isEmpty()) Hint("El menú de botones está vacío.") else ActionGrid(menuItems, current, os, style, onChoose)
            ActCat.COMMON -> ActionGrid(Presets.GENERIC.items, current, os, style, onChoose)
            ActCat.DOPLER -> ActionGrid(
                Wheels.doplerActions.map { (label, a) -> MenuItem(label, a, Wheels.defaultIcon(a).encode()) },
                current,
                os,
                style,
                onChoose,
            )
            ActCat.CUSTOM -> CustomShortcut(current, os, onCustom)
        }
    }
}

@Composable
private fun ActionGrid(items: List<MenuItem>, current: Action, os: Int, style: IconStyle, onChoose: (MenuItem) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(168.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items) { m ->
            val selected = m.action == current
            Surface(
                onClick = { onChoose(m) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) Coral.copy(alpha = 0.28f) else PanelHi,
                modifier = Modifier.fillMaxWidth().height(60.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SlotGlyph(SlotIcon.decode(m.icon) ?: Wheels.defaultIcon(m.action), style, 24.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val detail = when (val a = m.action) {
                            is Action.Keys -> KeyChord.pretty(a.chord, os)
                            is Action.Hold -> "mantener " + KeyChord.pretty(a.chord, os)
                            else -> ""
                        }
                        if (detail.isNotEmpty()) Text(detail, fontSize = 12.sp, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomShortcut(current: Action, os: Int, onCustom: (Action, String) -> Unit) {
    var chord by remember {
        mutableStateOf(
            when (current) {
                is Action.Keys -> current.chord
                is Action.Hold -> current.chord
                else -> ""
            },
        )
    }
    var hold by remember { mutableStateOf(current is Action.Hold) }
    val err = if (chord.isBlank()) null else KeyChord.validate(chord)
    fun apply(c: String, h: Boolean) {
        if (c.isNotBlank() && KeyChord.validate(c) == null) {
            onCustom(if (h) Action.Hold(c.trim()) else Action.Keys(c.trim()), KeyChord.pretty(c, os))
        }
    }
    Column {
        OutlinedTextField(
            value = chord,
            onValueChange = {
                chord = it
                apply(it, hold)
            },
            label = { Text("Atajo de teclado") },
            singleLine = true,
            isError = err != null,
            supportingText = {
                Text(if (chord.isBlank()) "Ejemplos: b · mod+z · mod+shift+s · espacio · [ · f5" else err ?: ("Se enviará: " + KeyChord.pretty(chord, os)))
            },
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (ex in KeyChord.examples) {
                FilterChip(selected = false, onClick = {
                    chord = ex
                    apply(ex, hold)
                }, label = { Text(ex) })
            }
        }
        SwitchRow("Mantener presionada", hold, "Queda presionada hasta que la vuelvas a tocar (como Espacio para mover el lienzo).") {
            hold = it
            apply(chord, it)
        }
        Hint("«mod» es Ctrl en Windows y Linux, y Cmd en Mac.")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconPicker(icon: SlotIcon, style: IconStyle, onStyle: (IconStyle) -> Unit, onIcon: (SlotIcon) -> Unit) {
    var tab by remember { mutableStateOf(if (icon.type == SlotIcon.Type.ICON) IconTab.ICONS else if (icon.type == SlotIcon.Type.EMOJI) IconTab.EMOJI else IconTab.TEXT) }
    var query by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf<IconCat?>(null) }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in IconTab.entries) FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) })
        }
        if (tab != IconTab.EMOJI) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(WheelColors) { (label, argb) ->
                    val selected = icon.color == argb
                    Box(
                        Modifier
                            .size(34.dp)
                            .border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) Coral else Color(0x55FFFFFF)), CircleShape)
                            .padding(5.dp)
                            .background(Color(argb), CircleShape)
                            .clickable(onClickLabel = label) { onIcon(icon.copy(color = argb)) },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            IconTab.ICONS -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Estilo:", color = Muted, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterVertically))
                    for (s in IconStyle.entries) FilterChip(selected = style == s, onClick = { onStyle(s) }, label = { Text(s.label) })
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    label = { Text("Buscar icono (pincel, capa, zoom…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(selected = cat == null, onClick = { cat = null }, label = { Text("Todos") }) }
                    items(IconCat.entries) { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c.label) }) }
                }
                val found = remember(query, cat) { WheelIcons.search(query, cat) }
                if (found.isEmpty()) Hint("No hay iconos con «$query».", Modifier.padding(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(58.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(found, key = { it.id }) { info ->
                        val selected = icon.type == SlotIcon.Type.ICON && icon.value == info.id
                        Choice(selected, onClick = { onIcon(SlotIcon(SlotIcon.Type.ICON, info.id, icon.color)) }) {
                            SlotGlyph(SlotIcon(SlotIcon.Type.ICON, info.id, icon.color), style, 28.dp, description = info.name)
                        }
                    }
                }
            }
            IconTab.EMOJI -> {
                var other by remember { mutableStateOf(if (icon.type == SlotIcon.Type.EMOJI && icon.value !in WheelEmoji) icon.value else "") }
                OutlinedTextField(
                    value = other,
                    onValueChange = {
                        other = firstGrapheme(it)
                        if (other.isNotEmpty()) onIcon(SlotIcon(SlotIcon.Type.EMOJI, other, icon.color))
                    },
                    label = { Text("Otro emoji (escríbelo o pégalo)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(54.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(WheelEmoji) { e ->
                        Choice(icon.type == SlotIcon.Type.EMOJI && icon.value == e, onClick = { onIcon(SlotIcon(SlotIcon.Type.EMOJI, e, icon.color)) }) {
                            SlotGlyph(SlotIcon(SlotIcon.Type.EMOJI, e), style, 30.dp)
                        }
                    }
                }
            }
            IconTab.TEXT -> {
                var text by remember { mutableStateOf(if (icon.type == SlotIcon.Type.TEXT) icon.value else "") }
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it.replace("\n", "").take(SlotIcon.MAX_TEXT)
                        if (text.isNotBlank()) onIcon(SlotIcon(SlotIcon.Type.TEXT, text.trim(), icon.color))
                    },
                    label = { Text("Texto (hasta ${SlotIcon.MAX_TEXT} letras: Esc, F5, 1:1…)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (t in listOf("Esc", "F5", "1:1", "Tab", "Supr", "A", "B", "1", "2", "3", "+", "−", "?", "!")) {
                        FilterChip(selected = icon.type == SlotIcon.Type.TEXT && icon.value == t, onClick = {
                            text = t
                            onIcon(SlotIcon(SlotIcon.Type.TEXT, t, icon.color))
                        }, label = { Text(t) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(54.dp)
            .background(if (selected) Coral.copy(alpha = 0.22f) else Color(0xFF2E2E33), RoundedCornerShape(14.dp))
            .border(if (selected) 2.dp else 0.dp, if (selected) Coral else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (selected) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = null,
                tint = Coral,
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp),
            )
        }
    }
}
