package com.doppel.tableta.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Coral = Color(0xFFFF8A65)
val Indigo = Color(0xFF8C9EFF)
val Bg = Color(0xFF12121A)
val Panel = Color(0xFF1E1E2A)
val PanelHi = Color(0xFF2A2A3A)
val Muted = Color(0xFFA0A0B8)
val Ok = Color(0xFF69F0AE)
val Bad = Color(0xFFFF6E6E)

/** El texto de todo lo claro: títulos, nombres, botones (14:1 sobre los paneles). */
val Ink = Color(0xFFEDEDF5)

/** Fondo de lo que está encendido o elegido (borrador, tecla mantenida, la acción de una ranura). */
val ActiveFill = Coral.copy(alpha = 0.28f)

/** Texto secundario sobre [ActiveFill]: el gris de [Muted] no se lee bien ahí (3,3:1; este, 6:1). */
val ActiveDetail = Color(0xFFF3D6CC)

private val scheme = darkColorScheme(
    primary = Coral,
    onPrimary = Color(0xFF2B0E05),
    secondary = Indigo,
    // Lo elegido en las opciones (chips) toma el mismo tono que las fichas encendidas.
    secondaryContainer = Color(0xFF5D3C3B),
    onSecondaryContainer = Color(0xFFFFDBD0),
    background = Bg,
    surface = Panel,
    surfaceVariant = PanelHi,
    onSurface = Ink,
    onSurfaceVariant = Muted,
    // Los diálogos y los menús, con los grises azulados de la app (no los morados de Material).
    surfaceContainerLowest = Bg,
    surfaceContainerLow = Color(0xFF1A1A24),
    surfaceContainer = Panel,
    surfaceContainerHigh = PanelHi,
    surfaceContainerHighest = Color(0xFF34344A),
    outline = Color(0xFF8C8CA6),
    outlineVariant = Color(0xFF45455A),
    inverseSurface = Color(0xFF3A3A50),
    inverseOnSurface = Ink,
    inversePrimary = Coral,
    error = Bad,
)

@Composable
fun DoppelTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        // El texto fuera de tarjetas y paneles también es claro sobre el fondo oscuro.
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
    }
}

/**
 * Una pantalla de ajustes: el título y «Listo» quedan fijos arriba (no se van
 * al desplazarse) y el contenido, centrado y a lo más de 760 dp, se desplaza.
 */
@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
            ScreenHeader(title, onBack, Modifier.widthIn(max = 760.dp))
        }
        // Una línea bajo el título cuando hay contenido debajo de él.
        HorizontalDivider(color = if (scroll.value > 0) PanelHi else Color.Transparent)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp), content = content)
        }
    }
}

/** El título de una pantalla y su botón «Listo», igual en todas. */
@Composable
fun ScreenHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Con su propio alto de renglón: en un teléfono el título puede ocupar dos.
        Text(title, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        TextButton(onClick = onBack) { Text("Listo", fontSize = 16.sp) }
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Panel, contentColor = Ink),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** El título de un grupo de opciones dentro de una sección. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = modifier.padding(top = 10.dp, bottom = 2.dp))
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)
}

/**
 * Un interruptor con su texto. Toda la fila es el control (más fácil de
 * tocar) y TalkBack lo lee con su nombre: «Inclinación, activado».
 */
@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) Hint(subtitle)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    subtitle: String? = null,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = Coral, fontSize = 15.sp)
        }
        if (subtitle != null) Hint(subtitle)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                inactiveTrackColor = Color(0xFF3E3E54),
                activeTickColor = Color(0xFF2B0E05),
                inactiveTickColor = Muted,
            ),
            // TalkBack dice el valor como se ve en pantalla («400 ms»), no en porcentaje.
            modifier = Modifier.semantics { stateDescription = valueText },
        )
    }
}

/** Un chip para elegir una opción: lo elegido lleva una palomita, no solo otro color. */
@Composable
fun ChoiceChip(selected: Boolean, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
        modifier = modifier,
    )
}

/** Opciones cortas en chips: ocupan una o dos líneas en vez de una fila por opción. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    FlowRow(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in options) ChoiceChip(o == selected, label(o)) { onSelect(o) }
    }
}

/** Pregunta antes de algo que no se puede deshacer. [confirm] dice qué pasará («Restablecer»). */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, fontSize = 16.sp, lineHeight = 22.sp) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm, color = Bad) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
