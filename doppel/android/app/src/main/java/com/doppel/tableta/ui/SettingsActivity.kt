package com.doppel.tableta.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doppel.tableta.DoppelApp
import com.doppel.tableta.input.PressureCurve
import com.doppel.tableta.settings.Action
import com.doppel.tableta.settings.AreaMode
import com.doppel.tableta.settings.Corner
import com.doppel.tableta.settings.KeyChord
import com.doppel.tableta.settings.MirrorQuality
import com.doppel.tableta.settings.Orientation
import com.doppel.tableta.settings.Presets
import com.doppel.tableta.settings.SideButton
import com.doppel.tableta.settings.TouchMode
import kotlin.math.roundToInt

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoppelTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    var version by remember { mutableIntStateOf(0) }
                    // Al restablecer, "version" cambia y todo se vuelve a leer.
                    androidx.compose.runtime.key(version) {
                        SettingsScreen(onReset = { version++ }, onBack = { finish() }, onBuy = { DoppelApp.instance.license.buy(this@SettingsActivity) })
                    }
                }
                ThanksDialog(DoppelApp.instance.license)
            }
        }
    }
}

/**
 * Opciones con explicación: una fila por opción. Toda la fila es el botón de
 * radio, y TalkBack la lee con su texto («Touchpad, seleccionado»).
 */
@Composable
private fun <T> ChoiceList(options: List<T>, selected: T, label: (T) -> String, detail: (T) -> String? = { null }, onSelect: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (o in options) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = o == selected, role = Role.RadioButton, onClick = { onSelect(o) }).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = o == selected, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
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
    "menu" -> "Rueda de herramientas"
    "grid" -> "Menú de botones"
    "none" -> "Nada"
    else -> "Atajo de teclado…"
}

@Composable
private fun GestureSetting(fingers: Int) {
    val s = DoppelApp.instance.settings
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
    GroupTitle("Toque con $fingers dedos")
    ChoiceChips(gestureChoices, kind, ::gestureLabel) {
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
private fun SettingsScreen(onReset: () -> Unit, onBack: () -> Unit, onBuy: () -> Unit) {
    val app = DoppelApp.instance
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
    var askForget by remember { mutableStateOf(false) }
    var askReset by remember { mutableStateOf(false) }

    Page("Ajustes", onBack) {
        LicenseCard(app.license, onBuy, showOwned = true)

        Section("Programa de dibujo") {
            Hint("Define los atajos de deshacer y rehacer, el menú de botones y la rueda de 4 dedos iniciales.")
            ChoiceChips(Presets.all.map { it.id }, preset, { Presets.byId(it).name }) { if (it != preset) askPreset = it }
            Spacer(Modifier.height(8.dp))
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
            GroupTitle("Botón lateral (S Pen)")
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
                GroupTitle("Calidad de la imagen")
                ChoiceList(MirrorQuality.entries, mirrorQuality, { it.label }, { it.description }) {
                    mirrorQuality = it
                    s.mirrorQuality = it
                }
                Hint("Por cable USB hay menos retraso que por Wi-Fi. La PC necesita Doppel 1.1 en Windows.")
            }
        }

        Section("Pantalla de la tableta") {
            GroupTitle("Zona activa")
            ChoiceList(AreaMode.entries, areaMode, { it.label }, { it.description }) {
                areaMode = it
                s.areaMode = it
            }
            if (mirror) Hint("Con la pantalla de la PC, la zona siempre tiene la forma del monitor: así el lápiz cae justo donde ves.")
            GroupTitle("Orientación")
            ChoiceChips(Orientation.entries, orientation, { it.label }) {
                orientation = it
                s.orientation = it
            }
            GroupTitle("Botón del menú en pantalla (se toca con el dedo)")
            ChoiceChips(Corner.entries, corner, { it.label }) {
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
            if (forgotten) {
                Hint("✓ Listo: cada PC pedirá su PIN la próxima vez.")
            } else {
                OutlinedButton(onClick = { askForget = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Bad)) {
                    Text("Olvidar las PCs emparejadas")
                }
            }
        }

        Section("Restablecer") {
            Hint("Vuelve todos estos ajustes, el menú de botones y la rueda de 4 dedos a como estaban al instalar Doppel. Las PCs emparejadas, la prueba gratis y la compra se conservan.")
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { askReset = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Bad)) {
                Text("Restablecer todos los ajustes")
            }
        }

        AboutSection()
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
    if (askForget) {
        ConfirmDialog(
            title = "¿Olvidar las PCs emparejadas?",
            text = "La próxima vez que te conectes, cada PC pedirá otra vez su PIN de 6 números.",
            confirm = "Olvidar",
            onConfirm = {
                app.forgetPairings()
                forgotten = true
            },
            onDismiss = { askForget = false },
        )
    }
    if (askReset) {
        ConfirmDialog(
            title = "¿Restablecer todos los ajustes?",
            text = "Se pierden tus gestos, el lápiz, la pantalla, el menú de botones y la rueda de 4 dedos. No se puede deshacer.",
            confirm = "Restablecer",
            onConfirm = {
                s.resetAll()
                onReset()
            },
            onDismiss = { askReset = false },
        )
    }
}
