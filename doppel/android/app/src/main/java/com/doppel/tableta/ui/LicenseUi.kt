package com.doppel.tableta.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doppel.tableta.license.License
import com.doppel.tableta.license.remainingText
import kotlinx.coroutines.delay

/** Lo que dice cada estado; aparte para poder probar los textos. */
object LicenseText {
    const val NOT_STARTED = "Prueba gratis de 3 días: empieza la primera vez que te conectes a tu PC. " +
        "Después, Doppel completo es un pago único, sin suscripción."
    const val ENDED_TITLE = "Terminó tu prueba gratis"
    const val ENDED = "Compra Doppel completo para seguir usando tu tableta como tableta de dibujo. " +
        "Es un pago único, sin suscripción ni anuncios, y sirve en tus otros dispositivos con la misma cuenta de Google."
    const val PENDING = "Tu pago está pendiente. Doppel se desbloquea solo en cuanto Google Play lo confirme " +
        "(los pagos en efectivo pueden tardar un poco)."
    const val OWNED = "✓ Doppel completo: comprado. ¡Gracias por apoyar Doppel!"
    const val RESTORE = "Ya la compré"
    const val THANKS_TITLE = "¡Gracias!"
    const val THANKS = "Doppel completo ya está activado. Sirve también en tus otros dispositivos con la misma cuenta de Google."

    fun active(remaining: String) = "Te quedan $remaining. Después, Doppel completo es un pago único, sin suscripción."

    fun buy(price: String?) = if (price != null) "Comprar Doppel completo · $price" else "Comprar Doppel completo"
}

/** El reloj de la tarjeta: avanza solo para que «te quedan…» no se quede viejo. */
@Composable
private fun rememberNow(license: License): Long {
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(license) {
        while (true) {
            license.observe()
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    return now
}

/**
 * Estado de la prueba o de la compra. En la pantalla principal ([showOwned] =
 * false) no aparece una vez comprado.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LicenseCard(license: License, onBuy: () -> Unit, showOwned: Boolean = false) {
    rememberNow(license) // relee el tiempo que queda cada 30 s
    val owned = license.owned
    if (owned && !showOwned) return
    Section(if (owned) "Doppel completo" else if (license.canConnect()) "Prueba gratis" else LicenseText.ENDED_TITLE) {
        when {
            owned -> Text(LicenseText.OWNED, color = Ok, fontSize = 15.sp)
            license.pending -> Hint(LicenseText.PENDING)
            !license.trial.started -> Hint(LicenseText.NOT_STARTED)
            license.canConnect() -> Hint(LicenseText.active(remainingText(license.remainingMs())))
            else -> Text(LicenseText.ENDED, color = Coral, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        if (!owned) {
            Spacer(Modifier.height(12.dp))
            BuyButtons(license, onBuy)
        }
        license.problem?.let { Text(it, color = Coral, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuyButtons(license: License, onBuy: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!license.pending) {
            Button(onClick = onBuy) {
                Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(LicenseText.buy(license.price))
            }
        }
        OutlinedButton(onClick = { license.refresh() }) { Text(LicenseText.RESTORE) }
    }
}

/** Se intentó conectar sin prueba ni compra. */
@Composable
fun PaywallDialog(license: License, onBuy: () -> Unit) {
    if (!license.paywall || license.owned) return
    AlertDialog(
        onDismissRequest = { license.paywall = false },
        title = { Text(if (license.pending) "Pago pendiente" else LicenseText.ENDED_TITLE) },
        text = {
            // Los botones van aquí, uno bajo otro: «Comprar» a lo ancho y destacado.
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (license.pending) LicenseText.PENDING else LicenseText.ENDED)
                license.problem?.let { Text(it, color = Coral, fontSize = 14.sp) }
                if (!license.pending) {
                    Button(onClick = onBuy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(LicenseText.buy(license.price))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { license.refresh() }) { Text(LicenseText.RESTORE) }
                    TextButton(onClick = { license.paywall = false }) { Text("Ahora no") }
                }
            }
        },
        confirmButton = {},
    )
}

/** Una vez, al terminar la compra. */
@Composable
fun ThanksDialog(license: License) {
    if (!license.justBought) return
    AlertDialog(
        onDismissRequest = { license.justBought = false },
        title = { Text(LicenseText.THANKS_TITLE) },
        text = { Text(LicenseText.THANKS) },
        confirmButton = { TextButton(onClick = { license.justBought = false }) { Text("Listo") } },
    )
}
