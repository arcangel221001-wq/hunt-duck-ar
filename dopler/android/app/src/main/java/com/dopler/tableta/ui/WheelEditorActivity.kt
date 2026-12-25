package com.dopler.tableta.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.dopler.tableta.DoplerApp
import com.dopler.tableta.net.Wire
import com.dopler.tableta.settings.IconStyle
import com.dopler.tableta.settings.Presets
import com.dopler.tableta.settings.SlotRef
import com.dopler.tableta.settings.WheelConfig
import com.dopler.tableta.settings.WheelSize
import com.dopler.tableta.settings.WheelSlot
import com.dopler.tableta.settings.Wheels

/** Configurar la rueda de 4 dedos: sus ranuras, iconos, tamaño y animación. */
class WheelEditorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoplerTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    WheelEditor(onBack = { finish() })
                }
            }
        }
    }
}

@Composable
private fun WheelEditor(onBack: () -> Unit) {
    val s = DoplerApp.instance.settings
    val context = LocalContext.current
    var wheel by remember { mutableStateOf(s.wheel) }
    var size by remember { mutableStateOf(s.wheelSize) }
    var style by remember { mutableStateOf(s.iconStyle) }
    var animate by remember { mutableStateOf(s.wheelAnimate) }
    var closeOnPick by remember { mutableStateOf(s.wheelCloseOnPick) }
    var editing by remember { mutableStateOf<SlotRef?>(null) }
    var askPreset by remember { mutableStateOf(false) }
    var replay by remember { mutableIntStateOf(0) }
    fun save(w: WheelConfig) {
        wheel = w
        s.wheel = w
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        val wide = w > h
        val preview = @Composable { m: Modifier ->
            Box(m) {
                key(replay) {
                    RadialWheel(
                        config = wheel,
                        look = WheelLook(style, size, animate),
                        open = true,
                        dim = false,
                        centerLabel = "Aquí el centro abre el menú de botones",
                        onPick = { editing = it },
                        onEdit = { editing = it },
                        onCenter = {},
                        onDismiss = {},
                    )
                }
            }
        }
        val options = @Composable { m: Modifier ->
            Options(
                modifier = m,
                wheel = wheel,
                size = size,
                style = style,
                animate = animate,
                closeOnPick = closeOnPick,
                onBack = onBack,
                onResize = { inner, outer -> save(wheel.resized(inner, outer)) },
                onSize = {
                    size = it
                    s.wheelSize = it
                },
                onStyle = {
                    style = it
                    s.iconStyle = it
                },
                onAnimate = {
                    animate = it
                    s.wheelAnimate = it
                    replay++
                },
                onCloseOnPick = {
                    closeOnPick = it
                    s.wheelCloseOnPick = it
                },
                onReplay = { replay++ },
                onLoadPreset = { askPreset = true },
                onEditMenu = { context.startActivity(Intent(context, MenuEditorActivity::class.java)) },
            )
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                preview(Modifier.weight(1f).fillMaxHeight())
                options(Modifier.width(min(480.dp, w * 0.46f)).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                preview(Modifier.fillMaxWidth().height(h * 0.5f))
                options(Modifier.fillMaxWidth().weight(1f))
            }
        }
    }

    editing?.let { ref ->
        key(ref) {
            val preset = s.preset
            SlotEditor(
                initial = wheel[ref] ?: WheelSlot.EMPTY,
                where = slotPlace(ref),
                style = style,
                presetName = preset.name,
                presetItems = preset.items,
                menuItems = s.menuItems,
                os = Wire.OS_OTHER,
                onStyle = {
                    style = it
                    s.iconStyle = it
                },
                onSave = {
                    save(wheel.with(ref, it))
                    editing = null
                },
                onCancel = { editing = null },
            )
        }
    }

    if (askPreset) {
        AlertDialog(
            onDismissRequest = { askPreset = false },
            title = { Text("Rueda de un programa") },
            text = {
                Column {
                    Hint("Pone en la rueda las herramientas más usadas de ese programa. No cambia el menú de botones ni deshacer/rehacer.")
                    Spacer(Modifier.height(8.dp))
                    for (p in Presets.all) {
                        TextButton(onClick = {
                            save(Wheels.forPreset(p).resized(wheel.inner.size.coerceAtLeast(Wheels.INNER), wheel.outer.size.coerceAtLeast(Wheels.OUTER)))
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
private fun Options(
    modifier: Modifier,
    wheel: WheelConfig,
    size: WheelSize,
    style: IconStyle,
    animate: Boolean,
    closeOnPick: Boolean,
    onBack: () -> Unit,
    onResize: (Int, Int) -> Unit,
    onSize: (WheelSize) -> Unit,
    onStyle: (IconStyle) -> Unit,
    onAnimate: (Boolean) -> Unit,
    onCloseOnPick: (Boolean) -> Unit,
    onReplay: () -> Unit,
    onLoadPreset: () -> Unit,
    onEditMenu: () -> Unit,
) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Rueda de 4 dedos", fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("Listo") }
        }
        Hint(
            "Toca la tableta con 4 dedos y la rueda se abre donde tocaste. Toca un icono para usarlo, o desliza el dedo " +
                "hasta él y suéltalo. Para cambiar qué hace un icono y cómo se ve, mantenlo presionado (aquí basta con tocarlo).",
        )
        Section("Ranuras") {
            Stepper("Anillo interior", wheel.inner.size, WheelConfig.MIN_INNER, WheelConfig.MAX_INNER) { onResize(it, wheel.outer.size) }
            Stepper("Anillo exterior", wheel.outer.size, WheelConfig.MIN_OUTER, WheelConfig.MAX_OUTER) { onResize(wheel.inner.size, it) }
            Hint("Las ranuras nuevas quedan vacías: tócalas para elegir qué hacen.")
        }
        Section("Aspecto") {
            Text("Tamaño", fontSize = 16.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (z in WheelSize.entries) FilterChip(selected = size == z, onClick = { onSize(z) }, label = { Text(z.label) })
            }
            Spacer(Modifier.height(8.dp))
            Text("Estilo de los iconos", fontSize = 16.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (st in IconStyle.entries) FilterChip(selected = style == st, onClick = { onStyle(st) }, label = { Text(st.label) })
            }
            SwitchRow("Animación al abrir y cerrar", animate, "Sin ella aparece y desaparece al instante.", onAnimate)
            if (animate) OutlinedButton(onClick = onReplay) { Text("Ver la animación") }
        }
        Section("Al elegir") {
            SwitchRow(
                "Cerrar la rueda al elegir",
                closeOnPick,
                "Apágalo para elegir varias cosas seguidas; se cierra tocando fuera de ella.",
                onCloseOnPick,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onLoadPreset) { Text("Cargar la de un programa") }
            OutlinedButton(onClick = onEditMenu) { Text("Menú de botones") }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Stepper(label: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 16.sp, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onChange(value - 1) }, enabled = value > min) { Text("−", fontSize = 18.sp) }
        Text("$value", fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(min = 44.dp).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { onChange(value + 1) }, enabled = value < max) { Text("+", fontSize = 18.sp) }
    }
}
