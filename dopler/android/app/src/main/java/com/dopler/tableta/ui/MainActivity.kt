package com.dopler.tableta.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dopler.tableta.BuildConfig
import com.dopler.tableta.DoplerApp
import com.dopler.tableta.net.Discovery
import com.dopler.tableta.net.FoundPc
import com.dopler.tableta.net.LocalAddress
import com.dopler.tableta.net.LocalNetwork
import com.dopler.tableta.net.Wire

class MainActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var found by mutableStateOf(emptyList<FoundPc>())
    private var discovery: Discovery? = null
    private var stylus by mutableStateOf(false)
    private var locals by mutableStateOf(emptyList<LocalAddress>())
    internal var showTips by mutableStateOf(false)
        private set
    internal val foundCount: Int get() = found.size
    private var searchStartMs = 0L

    /** Cada 2 s: las redes de la tableta y, si no aparece ninguna PC, los consejos. */
    private val tick = object : Runnable {
        override fun run() {
            locals = LocalNetwork.addresses()
            showTips = found.isEmpty() && SystemClock.elapsedRealtime() - searchStartMs > TIPS_AFTER_MS
            main.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DoplerTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    Home()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        stylus = hasStylus()
        discovery = Discovery({ list -> main.post { found = list } }).also { it.start() }
        searchStartMs = SystemClock.elapsedRealtime()
        main.post(tick)
    }

    override fun onPause() {
        super.onPause()
        discovery?.stop()
        discovery = null
        main.removeCallbacks(tick)
    }

    private fun open(host: String, port: Int, name: String) {
        startActivity(TabletActivity.intent(this, host, port, name))
    }

    /** "192.168.1.20" o "192.168.1.20:47800". */
    private fun parseAddress(text: String): Pair<String, Int>? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val i = t.lastIndexOf(':')
        if (i > 0 && t.indexOf(':') == i) {
            val port = t.substring(i + 1).toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return t.substring(0, i) to port
        }
        return t to Wire.DEFAULT_PORT
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun Home() {
        val settings = DoplerApp.instance.settings
        var address by remember { mutableStateOf(settings.lastHost) }
        var addressError by remember { mutableStateOf<String?>(null) }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Dopler", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Coral)
                        Hint("Tu tableta como tableta de dibujo para la PC: lápiz con presión e inclinación, tacto y gestos.")
                    }
                }

                Section("PCs encontradas") {
                    if (found.isEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                            Spacer(Modifier.width(14.dp))
                            Hint("Buscando… Abre el programa Dopler en tu PC. Por Wi-Fi, las dos deben estar en la misma red; por cable, conéctalo con la depuración USB activada.")
                        }
                        if (showTips) {
                            Spacer(Modifier.height(14.dp))
                            NotFoundTips()
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (pc in found) PcRow(pc) { open(pc.host, pc.port, pc.name) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Hint(tabletNetworkText())
                }

                Section("Cable USB") {
                    Hint(
                        "1. En la tableta activa «Opciones de desarrollador» → «Depuración USB».\n" +
                            "2. Conecta el cable y abre Dopler en la PC: prepara el cable solo (acepta el aviso de depuración en la tableta).\n" +
                            "3. La PC aparece arriba como «por cable USB». También puedes conectar directo:",
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { open("127.0.0.1", Wire.DEFAULT_PORT, "PC por USB") }) { Text("Conectar por USB") }
                }

                Section("Conectar por dirección IP") {
                    Hint("Si tu red no deja buscar equipos, escribe la IP que muestra el programa de la PC.")
                    Spacer(Modifier.height(10.dp))
                    val go = {
                        val a = parseAddress(address)
                        if (a == null) {
                            addressError = "Escribe una dirección como 192.168.1.20"
                        } else {
                            addressError = null
                            open(a.first, a.second, a.first)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = address,
                            onValueChange = {
                                address = it
                                addressError = null
                            },
                            label = { Text("IP de la PC") },
                            singleLine = true,
                            isError = addressError != null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { go() }),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = go) { Text("Conectar") }
                    }
                    addressError?.let { Text(it, color = Bad, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
                    if (addressError == null) {
                        LocalNetwork.otherNetworkHint(parseAddress(address)?.first ?: "", locals)?.let {
                            Text(it, color = Coral, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, PenTestActivity::class.java)) }) { Text("Probar lápiz y gestos") }
                    OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, MenuEditorActivity::class.java)) }) { Text("Menú rápido") }
                    OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }) { Text("Ajustes") }
                }

                Hint(
                    (if (stylus) "✓ Lápiz detectado (S Pen u otro con presión). " else "No se detectó un lápiz activo: también funciona con el dedo, pero sin presión. ") +
                        "Versión ${BuildConfig.VERSION_NAME}.",
                )
            }
        }
    }

    private fun tabletNetworkText(): String {
        val lan = locals.filter { it.isLan }
        return if (lan.isEmpty()) "Esta tableta no está conectada a ninguna red Wi-Fi (por cable USB no hace falta)."
        else "Esta tableta: ${lan.joinToString(", ")}. La IP de la PC debe ser de la misma red."
    }

    @Composable
    private fun NotFoundTips() {
        val start = locals.firstOrNull { it.isLan && it.prefix == 24 }?.networkText()?.removeSuffix("x")
        val sameStart = if (start != null) " (que empiece con $start)" else ""
        Surface(shape = RoundedCornerShape(16.dp), color = PanelHi, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("¿No aparece tu PC?", fontWeight = FontWeight.SemiBold, color = Coral)
                Hint("• En la PC abre Dopler y deja su ventana abierta: debe decir «Esperando a la tableta…».")
                Hint("• Las dos en la misma red Wi-Fi: la IP que muestra la PC debe ser de la misma red que esta tableta$sameStart. Puedes escribirla abajo.")
                Hint("• En Windows: si la ventana de Dopler dice «ATENCIÓN: el firewall…», escribe F en ella, pulsa Enter y acepta el aviso. Si avisa que un antivirus (McAfee, Norton…) tiene firewall, permite a Dopler en ese antivirus.")
                Hint("• Las redes de escuela, de oficina o de invitados no dejan que los equipos se vean: usa el cable USB.")
                Hint("• Usa Dopler en las dos: el programa viejo «Trazo» no es compatible.")
            }
        }
    }

    @Composable
    private fun PcRow(pc: FoundPc, onClick: () -> Unit) {
        Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = PanelHi, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).background(if (pc.usb) Indigo else Coral, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (pc.usb) "USB" else "Wi‑Fi", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Bg)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(pc.name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    val how = if (pc.usb) "Por cable USB" else "Wi-Fi · ${pc.host}"
                    Hint("$how · ${Wire.osName(pc.os)} · Dopler ${pc.version}")
                }
                Text("Conectar", color = Coral, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    companion object {
        /** Tras este tiempo sin encontrar PCs se muestran los consejos. */
        const val TIPS_AFTER_MS = 8000L
    }
}
