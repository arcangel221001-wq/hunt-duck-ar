package com.doppel.tableta.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.doppel.tableta.BuildConfig

/** Direcciones públicas de Doppel. */
object Links {
    const val SITE = "https://arcangel221001-wq.github.io/doppel/"
    const val PRIVACY = SITE + "privacidad.html"
    const val CONTACT = "arcangel221001@gmail.com"
    const val PLAY = "https://play.google.com/store/apps/details?id=com.doppel.tableta"
}

/** Las bibliotecas que van dentro de la app y su licencia. */
val ThirdParty = listOf(
    "Jetpack Compose, AndroidX y Material Icons (Google)" to "Apache License 2.0",
    "Kotlin y kotlinx.coroutines (JetBrains)" to "Apache License 2.0",
    "Google Play Billing Library (Google)" to "Términos del SDK de Android",
)

fun openLink(context: Context, url: String) {
    val intent = if (url.contains('@') && !url.startsWith("http")) Intent(Intent.ACTION_SENDTO, "mailto:$url".toUri())
    else Intent(Intent.ACTION_VIEW, url.toUri())
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, url, Toast.LENGTH_LONG).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutSection() {
    val context = LocalContext.current
    var licenses by remember { mutableStateOf(false) }
    Section("Acerca de Doppel") {
        Hint("Doppel ${BuildConfig.VERSION_NAME}. El programa para la PC (Windows, macOS y Linux) es gratis y se descarga en el sitio de Doppel.")
        Spacer(Modifier.height(4.dp))
        Hint("Sin cuentas, anuncios ni rastreadores: el lápiz, los gestos y la imagen de la pantalla solo viajan entre esta tableta y tu PC. La compra la procesa Google Play.")
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { openLink(context, Links.SITE) }) { Text("Sitio y programa para la PC") }
            OutlinedButton(onClick = { openLink(context, Links.PRIVACY) }) { Text("Política de privacidad") }
            OutlinedButton(onClick = { openLink(context, Links.CONTACT) }) { Text("Escribir a soporte") }
            OutlinedButton(onClick = { licenses = true }) { Text("Licencias") }
        }
    }
    if (licenses) {
        AlertDialog(
            onDismissRequest = { licenses = false },
            title = { Text("Licencias de terceros") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((name, license) in ThirdParty) {
                        Column {
                            Text(name, fontWeight = FontWeight.Medium)
                            Hint(license)
                        }
                    }
                    Hint("Los iconos de la rueda de 4 dedos son Material Icons (Apache License 2.0) o propios de Doppel.")
                }
            },
            confirmButton = {
                TextButton(onClick = { openLink(context, "https://www.apache.org/licenses/LICENSE-2.0") }) { Text("Ver Apache 2.0") }
            },
            dismissButton = { TextButton(onClick = { licenses = false }) { Text("Cerrar") } },
        )
    }
}
