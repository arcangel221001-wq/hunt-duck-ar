package com.doppel.tableta.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DonutLarge
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doppel.tableta.BuildConfig
import com.doppel.tableta.DoppelApp
import com.doppel.tableta.net.Discovery
import com.doppel.tableta.net.FoundPc
import com.doppel.tableta.net.LocalAddress
import com.doppel.tableta.net.LocalNetwork
import com.doppel.tableta.net.Wire

class MainActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private var found by mutableStateOf(emptyList<FoundPc>())
    private var discovery: Discovery? = null
    private var cable by mutableStateOf(UsbCable.State())
    private lateinit var usbCable: UsbCable
    private var resumed = false

    /**
     * Abrir sola la PC del cable en cuanto aparezca. Se desarma al abrirla (al
     * volver con «Desconectar» no se reconecta sola) y se arma otra vez al
     * desconectar el cable.
     */
    private var autoUsbArmed = true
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
        autoUsbArmed = savedInstanceState?.getBoolean(KEY_ARMED, true) ?: true
        usbCable = UsbCable(this, ::onCable)
        if (savedInstanceState == null) handleUsbIntent(intent)
        setContent {
            DoppelTheme {
                Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().imePadding()) {
                    Home()
                }
                PaywallDialog(DoppelApp.instance.license, ::buy)
                ThanksDialog(DoppelApp.instance.license)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ARMED, autoUsbArmed)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        DoppelApp.instance.license.observe()
        DoppelApp.instance.license.refresh()
        stylus = hasStylus()
        discovery = Discovery({ list ->
            main.post {
                found = list
                autoUsb(list)
            }
        }).also { it.start() }
        searchStartMs = SystemClock.elapsedRealtime()
        usbCable.start()
        main.post(tick)
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        discovery?.stop()
        discovery = null
        usbCable.stop()
        main.removeCallbacks(tick)
    }

    /** La PC abrió la app al conectar el cable: conectarse ya por USB. */
    private fun handleUsbIntent(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_USB, false) != true) return
        i.removeExtra(EXTRA_USB)
        // Abierta otra vez desde «Recientes»: el aviso del cable ya es viejo.
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (!DoppelApp.instance.settings.autoUsb) return
        autoUsbArmed = false
        open("127.0.0.1", Wire.DEFAULT_PORT, "PC por USB")
    }

    /** Con «Conectar sola por cable», abre la PC del cable en cuanto aparece. */
    private fun autoUsb(list: List<FoundPc>) {
        val usb = list.firstOrNull { it.usb } ?: return
        if (!autoUsbArmed || !resumed || !DoppelApp.instance.settings.autoUsb) return
        autoUsbArmed = false
        open(usb.host, usb.port, usb.name)
    }

    private fun onCable(st: UsbCable.State) {
        val was = cable
        cable = st
        if (was.connected && !st.connected) autoUsbArmed = true
        if (st.connected && !was.connected) discovery?.probeUsbNow()
    }

    /** Conectarse a una PC: con la prueba gratis en marcha (o sin empezar) o con Doppel comprado. */
    private fun open(host: String, port: Int, name: String) {
        val license = DoppelApp.instance.license
        if (!license.canConnect()) {
            license.paywall = true
            return
        }
        startActivity(TabletActivity.intent(this, host, port, name))
    }

    private fun buy() = DoppelApp.instance.license.buy(this)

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

    @Composable
    private fun Home() {
        // Aquí y no en la sección: lo escrito no se pierde si cambia el diseño (al girar la tableta).
        var address by rememberSaveable { mutableStateOf(DoppelApp.instance.settings.lastHost) }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // En una tableta horizontal todo cabe en dos columnas, sin desplazarse.
            val twoColumns = maxWidth >= 1000.dp
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.widthIn(max = if (twoColumns) 1240.dp else 760.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Header()
                    LicenseCard(DoppelApp.instance.license, ::buy)
                    if (twoColumns) {
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                PcsSection()
                                AddressSection(address) { address = it }
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                                CableSection()
                                ToolsSection()
                            }
                        }
                    } else {
                        PcsSection()
                        CableSection()
                        AddressSection(address) { address = it }
                        ToolsSection()
                    }
                    Hint(
                        (if (stylus) "✓ Lápiz detectado (S Pen u otro con presión). " else "No se detectó un lápiz activo: también funciona con el dedo, pero sin presión. ") +
                            "Versión ${BuildConfig.VERSION_NAME}.",
                    )
                }
            }
        }
    }

    @Composable
    private fun Header() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Doppel", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Coral, modifier = Modifier.semantics { heading() })
                Hint("Tu tableta como tableta de dibujo para la PC: lápiz con presión e inclinación, tacto y gestos.")
            }
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Ajustes", fontSize = 16.sp)
            }
        }
    }

    @Composable
    private fun PcsSection() {
        Section("PCs encontradas") {
            if (found.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(Modifier.width(14.dp))
                    Hint("Buscando… Abre el programa Doppel en tu PC. Por Wi-Fi, las dos deben estar en la misma red; por cable, conéctalo con la depuración USB activada.")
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
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun CableSection() {
        Section("Cable USB (menos retraso)") {
            CableStatus()
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { open("127.0.0.1", Wire.DEFAULT_PORT, "PC por USB") }) {
                    Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Conectar por USB")
                }
                if (!cable.debugging) {
                    OutlinedButton(onClick = { UsbCable.openDebuggingSettings(this@MainActivity, cable.developerOptions) }) {
                        Text("Activar la depuración USB")
                    }
                }
            }
        }
    }

    @Composable
    private fun AddressSection(address: String, onAddress: (String) -> Unit) {
        var addressError by remember { mutableStateOf<String?>(null) }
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
                        onAddress(it)
                        addressError = null
                    },
                    label = { Text("IP de la PC") },
                    placeholder = { Text("192.168.1.20") },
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
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun ToolsSection() {
        Section("Probar y personalizar") {
            Hint("Prueba el lápiz y los gestos, y elige qué hay en la rueda de 4 dedos y en el menú de botones.")
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ToolButton("Probar lápiz y gestos", Icons.Rounded.Gesture, PenTestActivity::class.java)
                ToolButton("Rueda de 4 dedos", Icons.Rounded.DonutLarge, WheelEditorActivity::class.java)
                ToolButton("Menú de botones", Icons.Rounded.GridView, MenuEditorActivity::class.java)
            }
        }
    }

    @Composable
    private fun ToolButton(text: String, icon: ImageVector, screen: Class<*>) {
        OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, screen)) }) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text)
        }
    }

    /** Qué pasa con el cable y qué falta, en palabras simples. */
    @Composable
    private fun CableStatus() {
        val usbPc = found.firstOrNull { it.usb }
        val settings = DoppelApp.instance.settings
        when {
            usbPc != null -> Hint(
                "✓ Cable listo con ${usbPc.name}." +
                    if (settings.autoUsb) " Al conectar el cable, Doppel se conecta sola por él." else "",
            )
            // Sin depuración, Android puede dejar el USB en «solo carga» aunque el
            // cable sí pase datos: primero hay que activarla.
            (cable.connected || cable.chargeOnly) && !cable.debugging -> {
                Warn("El cable está conectado, pero falta activar la «Depuración USB».")
                Hint(
                    if (cable.developerOptions) "Toca «Activar la depuración USB», busca «Depuración USB» y actívala."
                    else "Primero muestra las opciones de desarrollador: toca «Activar la depuración USB», entra a «Información de software» " +
                        "y toca 7 veces «Número de compilación». Luego, en Ajustes → «Opciones de desarrollador», activa «Depuración USB».",
                )
            }
            cable.chargeOnly -> Warn(
                "La tableta carga pero el cable no pasa datos. Usa un cable de datos (el original suele servir) o prueba otro puerto de la PC.",
            )
            cable.connected -> Hint(
                "Cable conectado y depuración USB activa. Abre Doppel en la PC: prepara el cable sola. Si la tableta pregunta " +
                    "«¿Permitir depuración USB?», toca «Permitir» (marca «Permitir siempre»). En Samsung, apaga «Bloqueador automático».",
            )
            else -> Hint(
                "1. Activa la «Depuración USB» (botón de abajo).\n" +
                    "2. Conecta la tableta a la PC con un cable de datos y abre Doppel en la PC.\n" +
                    "3. Acepta «¿Permitir depuración USB?» en la tableta: Doppel se conecta sola por el cable.",
            )
        }
    }

    @Composable
    private fun Warn(text: String) {
        Text(text, color = Coral, fontSize = 15.sp, fontWeight = FontWeight.Medium)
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
        Surface(shape = RoundedCornerShape(16.dp), color = PanelHi, contentColor = Ink, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("¿No aparece tu PC?", fontWeight = FontWeight.SemiBold, color = Coral)
                Hint("• En la PC abre Doppel y deja su ventana abierta: debe decir «Esperando a la tableta…».")
                Hint("• Las dos en la misma red Wi-Fi: la IP que muestra la PC debe ser de la misma red que esta tableta$sameStart. Puedes escribirla abajo.")
                Hint("• En Windows: si la ventana de Doppel dice «ATENCIÓN: el firewall…», escribe F en ella, pulsa Enter y acepta el aviso. Si avisa que un antivirus (McAfee, Norton…) tiene firewall, permite a Doppel en ese antivirus.")
                Hint("• Las redes de escuela, de oficina o de invitados no dejan que los equipos se vean: usa el cable USB.")
                Hint("• Usa Doppel en las dos: los programas viejos «Dopler» y «Trazo» no son compatibles con esta app.")
            }
        }
    }

    @Composable
    private fun PcRow(pc: FoundPc, onClick: () -> Unit) {
        Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = PanelHi, contentColor = Ink, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).background(if (pc.usb) Indigo else Coral, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    // Decorativo: el texto de abajo dice si es por cable o por Wi-Fi.
                    Icon(if (pc.usb) Icons.Rounded.Usb else Icons.Rounded.Wifi, contentDescription = null, tint = Bg, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.width(14.dp))
                // En un teléfono, «Conectar» va abajo: así el nombre de la PC
                // (por ejemplo «DESKTOP-AB12CDE») cabe sin partirse a la mitad.
                val narrow = LocalConfiguration.current.screenWidthDp < 480
                Column(Modifier.weight(1f)) {
                    Text(pc.name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    val how = if (pc.usb) "Por cable USB" else "Wi-Fi · ${pc.host}"
                    Hint("$how · ${Wire.osName(pc.os)} · Doppel ${pc.version}")
                    if (narrow) Text("Conectar", color = Coral, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
                if (!narrow) Text("Conectar", color = Coral, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    companion object {
        /** Tras este tiempo sin encontrar PCs se muestran los consejos. */
        const val TIPS_AFTER_MS = 8000L

        /** Lo pone la PC al abrir la app por el cable (ver server.AppUSBExtra). */
        const val EXTRA_USB = "com.doppel.tableta.USB"
        private const val KEY_ARMED = "auto_usb_armed"
    }
}
