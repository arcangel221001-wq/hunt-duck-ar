package com.dopler.tableta.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.DoplerApp
import com.dopler.tableta.input.PressureCurve
import com.dopler.tableta.settings.Action
import com.dopler.tableta.settings.AreaMode
import com.dopler.tableta.settings.Corner
import com.dopler.tableta.settings.KeyChord
import com.dopler.tableta.settings.MirrorQuality
import com.dopler.tableta.settings.Orientation
import com.dopler.tableta.settings.Presets
import com.dopler.tableta.settings.SideButton
import com.dopler.tableta.settings.TouchMode
import kotlin.math.roundToInt

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoplerTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    var version by remember { mutableIntStateOf(0) }
                    // Al restablecer, "version" cambia y todo se vuelve a leer.
                    androidx.compose.runtime.key(version) { SettingsScreen(onReset = { version++ }, onBack = { finish() }) }
                }
            }
        }
    }
}

@Composable
private fun <T> ChoiceList(options: List<T>, selected: T, label: (T) -> String, detail: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    Column {
        for (o in options) {
            Row(
                Modifier.fillMaxWidth().selectable(selected = o == selected, onClick = { onSelect(o) }).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = o == selected, onClick = { onSelect(o) })
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(label(o), fontSize = 16.sp)
                    detail(o)?.let { Hint(it) }
                }
            }
        }
    }
}

@Composable
private fun ChordField(label: String, initial: String, onValid: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val err = KeyChord.validate(text)
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            if (KeyChord.validate(it) == null) onValid(it.trim())
        },
        label = { Text(label) },
        singleLine = true,
        isError = err != null,
        supportingText = { Text(err ?: KeyChord.pretty(text)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

private val gestureChoices = listOf("undo", "redo", "menu", "grid", "none", "keys")

private fun gestureLabel(k: String) = when (k) {
    "undo" -> "Deshacer"
    "redo" -> "Rehacer"
    "menu" -> "Abrir la rueda de herramientas"
    "grid" -> "Abrir el menú de botones"
    "none" -> "Nada"
    else -> "Un atajo de teclado…"
}

@Composable
private fun GestureSetting(fingers: Int) {
    val s = DoplerApp.instance.settings
    val current = s.gesture(fingers)
    var kind by remember {
        mutableStateOf(
            when (current) {
                Action.Undo -> "undo"
                Action.Redo -> "redo"
                Action.Menu -> "menu"
                Action.Grid -> "grid"
                is Action.Keys -> "keys"
                else -> "none"
            },
        )
    }
    var chord by remember { mutableStateOf((current as? Action.Keys)?.chord ?: "mod+s") }
    fun save() = s.setGesture(
        fingers,
        when (kind) {
            "undo" -> Action.Undo
            "redo" -> Action.Redo
            "menu" -> Action.Menu
            "grid" -> Action.Grid
            "keys" -> if (KeyChord.validate(chord) == null) Action.Keys(chord) else Action.None
            else -> Action.None
        },
    )
    Text("Toque con $fingers dedos", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
    ChoiceList(gestureChoices, kind, ::gestureLabel) {
        kind = it
        save()
    }
    if (kind == "keys") {
        ChordField("Atajo", chord) {
            chord = it
            save()
        }
    }
}

@Composable
private fun CurvePreview(min: Float, max: Float, sens: Float) {
    val curve = PressureCurve(min, max.coerceAtLeast(min + 0.05f), PressureCurve.gammaFor(sens))
    Canvas(Modifier.size(120.dp).background(PanelHi)) {
        val p = Path()
        for (i in 0..40) {
            val x = i / 40f
            val y = curve.apply(x)
            val px = x * size.width
            val py = size.height - y * size.height
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        drawLine(Muted.copy(alpha = 0.4f), Offset(0f, size.height), Offset(size.width, 0f))
        drawPath(p, Coral, style = Stroke(width = 3.dp.toPx()))
    }
}

@Composable
private fun SettingsScreen(onReset: () -> Unit, onBack: () -> Unit) {
    val app = DoplerApp.instance
    val s = app.settings
    var preset by remember { mutableStateOf(s.presetId) }
    var askPreset by remember { mutableStateOf<String?>(null) }
    var touchMode by remember { mutableStateOf(s.touchMode) }
    var penBlocks by remember { mutableStateOf(s.penBlocksTouch) }
    var cooldown by remember { mutableFloatStateOf(s.penCooldownMs.toFloat()) }
    var maxFinger by remember { mutableFloatStateOf(s.maxFingerMm) }
    var edge by remember { mutableFloatStateOf(s.edgeMarginMm) }
    var tapMax by remember { mutableFloatStateOf(s.tapMaxMs.toFloat()) }
    var tpSpeed by remember { mutableFloatStateOf(s.touchpadSpeed) }
    var sens by remember { mutableFloatStateOf(s.pressureSensitivity) }
    var pMin by remember { mutableFloatStateOf(s.pressureMin) }
    var pMax by remember { mutableFloatStateOf(s.pressureMax) }
    var activation by remember { mutableFloatStateOf(s.activation) }
    var side by remember { mutableStateOf(s.sideButton) }
    var tilt by remember { mutableStateOf(s.tiltEnabled) }
    var areaMode by remember { mutableStateOf(s.areaMode) }
    var mirror by remember { mutableStateOf(s.mirrorScreen) }
    var mirrorQuality by remember { mutableStateOf(s.mirrorQuality) }
    var orientation by remember { mutableStateOf(s.orientation) }
    var corner by remember { mutableStateOf(s.menuCorner) }
    var showInk by remember { mutableStateOf(s.showInk) }
    var showCursor by remember { mutableStateOf(s.showCursor) }
    var showTouches by remember { mutableStateOf(s.showTouches) }
    var dim by remember { mutableStateOf(s.dimScreen) }
    var haptics by remember { mutableStateOf(s.haptics) }
    var volume by remember { mutableStateOf(s.volumeKeys) }
    var udp by remember { mutableStateOf(s.useUdp) }
    var autoUsb by remember { mutableStateOf(s.autoUsb) }
    var undoKey by remember { mutableIntStateOf(0) }
    var forgotten by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ajustes", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("Listo") }
            }

            Section("Programa de dibujo") {
                Hint("Define los atajos de deshacer y rehacer, el menú de botones y la rueda de 4 dedos iniciales.")
                ChoiceList(Presets.all.map { it.id }, preset, { Presets.byId(it).name }) { askPreset = it }
                androidx.compose.runtime.key(undoKey) {
                    ChordField("Atajo para deshacer", s.undoChord) { s.undoChord = it }
                    Spacer(Modifier.height(8.dp))
                    ChordField("Atajo para rehacer", s.redoChord) { s.redoChord = it }
                }
                Hint("«mod» es Ctrl en Windows y Linux, y Cmd en Mac.")
            }

            Section("Gestos con los dedos") {
                Hint("Toca la pantalla con varios dedos a la vez y levántalos rápido. Mientras el lápiz está cerca, los dedos se ignoran.")
                GestureSetting(2)
                GestureSetting(3)
                GestureSetting(4)
                SliderRow("Duración máxima del toque", tapMax, 150f..500f, "${tapMax.roundToInt()} ms", "Más corto = menos gestos por accidente.") {
                    tapMax = it
                    s.tapMaxMs = it.roundToInt()
                }
            }

            Section("Dedos en la PC") {
                ChoiceList(TouchMode.entries, touchMode, { it.label }, { it.description }) {
                    touchMode = it
                    s.touchMode = it
                }
                if (touchMode == TouchMode.TOUCHPAD) {
                    SliderRow("Velocidad del cursor", tpSpeed, 0.5f..4f, "%.1f×".format(tpSpeed)) {
                        tpSpeed = it
                        s.touchpadSpeed = it
                    }
                }
            }

            Section("Rechazo de palma") {
                SwitchRow("Ignorar los dedos cuando el lápiz está cerca", penBlocks, "Recomendado: la mano que dibuja no hace nada.") {
                    penBlocks = it
                    s.penBlocksTouch = it
                }
                SliderRow("Espera después de usar el lápiz", cooldown, 0f..1500f, "${cooldown.roundToInt()} ms", steps = 14) {
                    cooldown = it
                    s.penCooldownMs = it.roundToInt()
                }
                SliderRow("Tamaño máximo de un dedo", maxFinger, 10f..40f, "${maxFinger.roundToInt()} mm", "Un contacto más grande se toma como palma.") {
                    maxFinger = it
                    s.maxFingerMm = it
                }
                SliderRow("Ignorar los bordes", edge, 0f..15f, if (edge < 0.5f) "no" else "${edge.roundToInt()} mm", "Para cuando sostienes la tableta con la mano.") {
                    edge = it
                    s.edgeMarginMm = it
                }
            }

            Section("Lápiz") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SliderRow("Sensibilidad a la presión", sens, -1f..1f, if (sens < -0.05f) "firme" else if (sens > 0.05f) "suave" else "normal") {
                            sens = it
                            s.pressureSensitivity = it
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                    CurvePreview(pMin, pMax, sens)
                }
                SliderRow("Ignorar presión por debajo de", pMin, 0f..0.3f, "${(pMin * 100).roundToInt()} %") {
                    pMin = it
                    s.pressureMin = it
                }
                SliderRow("Presión completa con", pMax, 0.5f..1f, "${(pMax * 100).roundToInt()} %", "Bájalo si cuesta llegar al trazo más grueso.") {
                    pMax = it
                    s.pressureMax = it
                }
                SliderRow("Fuerza mínima para empezar a trazar", activation, 0f..0.2f, if (activation < 0.005f) "la del sistema" else "${(activation * 100).roundToInt()} %", "Evita puntos sueltos al acercar el lápiz.") {
                    activation = it
                    s.activation = it
                }
                SwitchRow("Inclinación", tilt, "Envía la inclinación del lápiz (si la tableta la detecta).") {
                    tilt = it
                    s.tiltEnabled = it
                }
                Text("Botón lateral (S Pen)", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                ChoiceList(SideButton.entries, side, { it.label }) {
                    side = it
                    s.sideButton = it
                }
                if (side == SideButton.KEYS) ChordField("Atajo mientras se mantiene", s.sideChord) { s.sideChord = it }
                Hint("En Samsung, si el botón abre «Air command», desactiva en Ajustes → S Pen la opción de abrirlo con el botón.")
            }

            Section("Pantalla de la PC") {
                SwitchRow(
                    "Ver la pantalla de la PC en la tableta",
                    mirror,
                    "Dibuja viendo la imagen ahí mismo, como en un monitor de dibujo. El trazo aparece al instante en la tableta y la imagen de la PC lo alcanza enseguida.",
                ) {
                    mirror = it
                    s.mirrorScreen = it
                }
                if (mirror) {
                    Text("Calidad de la imagen", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                    ChoiceList(MirrorQuality.entries, mirrorQuality, { it.label }, { it.description }) {
                        mirrorQuality = it
                        s.mirrorQuality = it
                    }
                    Hint("Por cable USB hay menos retraso que por Wi-Fi. La PC necesita Dopler 1.1 en Windows.")
                }
            }

            Section("Pantalla de la tableta") {
                Text("Zona activa", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                ChoiceList(AreaMode.entries, areaMode, { it.label }, { it.description }) {
                    areaMode = it
                    s.areaMode = it
                }
                if (mirror) Hint("Con la pantalla de la PC, la zona siempre tiene la forma del monitor: así el lápiz cae justo donde ves.")
                Text("Orientación", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                ChoiceList(Orientation.entries, orientation, { it.label }) {
                    orientation = it
                    s.orientation = it
                }
                Text("Botón del menú en pantalla (se toca con el dedo)", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                ChoiceList(Corner.entries, corner, { it.label }) {
                    corner = it
                    s.menuCorner = it
                }
                SwitchRow("Mostrar el trazo en la tableta", showInk, "Una estela breve para ver qué dibujas.") {
                    showInk = it
                    s.showInk = it
                }
                SwitchRow("Mostrar el cursor del lápiz", showCursor) {
                    showCursor = it
                    s.showCursor = it
                }
                SwitchRow("Mostrar los toques (diagnóstico)", showTouches, "Azul: enviado · gris: esperando · rojo: palma ignorada.") {
                    showTouches = it
                    s.showTouches = it
                }
                SwitchRow("Atenuar la pantalla al dibujar", dim, "Ahorra batería: igual miras el monitor.") {
                    dim = it
                    s.dimScreen = it
                }
                SwitchRow("Vibrar con los gestos", haptics) {
                    haptics = it
                    s.haptics = it
                }
                SwitchRow("Botones de volumen: deshacer y rehacer", volume, "Bajar = deshacer, subir = rehacer.") {
                    volume = it
                    s.volumeKeys = it
                }
            }

            Section("Conexión") {
                SwitchRow(
                    "Conectarse sola por cable USB",
                    autoUsb,
                    "Al conectar el cable (con la depuración USB activa) se conecta por él, aunque esté usando Wi-Fi: el cable tiene menos retraso.",
                ) {
                    autoUsb = it
                    s.autoUsb = it
                }
                SwitchRow("Usar UDP por Wi-Fi", udp, "Más rápido. Desactívalo solo si la red bloquea UDP (todo irá por TCP).") {
                    udp = it
                    s.useUdp = it
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    app.forgetPairings()
                    forgotten = true
                }) { Text(if (forgotten) "Listo: se pedirá PIN otra vez" else "Olvidar las PCs emparejadas") }
            }

            OutlinedButton(onClick = {
                s.resetAll()
                onReset()
            }) { Text("Restablecer todos los ajustes") }
            Spacer(Modifier.height(24.dp))
        }
    }

    askPreset?.let { id ->
        val p = Presets.byId(id)
        AlertDialog(
            onDismissRequest = { askPreset = null },
            title = { Text("Usar el perfil de ${p.name}") },
            text = { Text("Se reemplazan el menú de botones, la rueda de 4 dedos y los atajos de deshacer (${KeyChord.pretty(p.undo)}) y rehacer (${KeyChord.pretty(p.redo)}).") },
            confirmButton = {
                TextButton(onClick = {
                    s.applyPreset(p)
                    preset = id
                    undoKey++
                    askPreset = null
                }) { Text("Usar") }
            },
            dismissButton = { TextButton(onClick = { askPreset = null }) { Text("Cancelar") } },
        )
    }
}
