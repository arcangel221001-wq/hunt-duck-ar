package com.doppel.tableta.license

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/**
 * ¿Puede conectarse esta tableta? Con la prueba gratis en marcha (o sin
 * empezar) o con Doppel comprado. Se guarda aparte de los ajustes, así que
 * «Restablecer todos los ajustes» no la toca.
 *
 * Los campos son estado de Compose: las pantallas se actualizan solas.
 */
class License(
    private val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
) : StoreListener {

    var trial by mutableStateOf(Trial(prefs.getLong(FIRST, 0L), prefs.getLong(LATEST, 0L)))
        private set

    /** Comprado (lo último que dijo Google Play; sirve sin internet). */
    var owned by mutableStateOf(prefs.getBoolean(OWNED, false))
        private set

    /** Pagado, pero Google aún no lo confirma (por ejemplo, pago en efectivo). */
    var pending by mutableStateOf(false)
        private set

    /** Precio con moneda, o null mientras Google Play no lo dice. */
    var price by mutableStateOf<String?>(null)
        private set

    /** Por qué no se pudo comprar, o null. */
    var problem by mutableStateOf<String?>(null)
        private set

    /** Alguien intentó conectarse sin prueba ni compra: la pantalla principal muestra la compra. */
    var paywall by mutableStateOf(false)

    /** Se acaba de comprar (para dar las gracias una vez). */
    var justBought by mutableStateOf(false)

    private var store: Store? = null

    /** Usa esta tienda (las pruebas usan una falsa). */
    fun useStore(s: Store) {
        store = s
        s.start(this)
    }

    /** Vuelve a preguntar a la tienda; al abrir la pantalla principal. */
    fun refresh() {
        store?.refresh()
    }

    fun buy(activity: Activity) {
        val s = store
        if (s == null) onProblem(NoStore.NO_PLAY) else s.buy(activity)
    }

    fun canConnect(): Boolean = owned || !trial.expired(clock())

    fun remainingMs(): Long = trial.remainingMs(clock())

    /** Se conectó a una PC: la primera vez empieza la prueba. */
    fun onConnected() = save(trial.connected(clock()))

    /** Anota la hora: atrasar el reloj después no alarga la prueba. */
    fun observe() = save(trial.seen(clock()))

    private fun save(t: Trial) {
        if (t == trial) return
        trial = t
        prefs.edit { putLong(FIRST, t.firstConnectionMs).putLong(LATEST, t.latestSeenMs) }
    }

    private fun markOwned(v: Boolean) {
        if (v && !owned) justBought = true
        if (v) paywall = false
        if (v == owned) return
        owned = v
        prefs.edit { putBoolean(OWNED, v) }
    }

    override fun onPrice(price: String?) {
        this.price = price
    }

    override fun onPurchases(owned: Boolean, pending: Boolean, complete: Boolean) {
        if (owned) {
            markOwned(true)
            problem = null
        } else if (complete) {
            // Google Play dio la lista completa y no está: nunca se compró o se reembolsó.
            markOwned(false)
        }
        this.pending = pending
        if (pending) problem = null
    }

    override fun onProblem(message: String?) {
        problem = message
    }

    companion object {
        const val PREFS = "doppel_licencia"
        private const val FIRST = "prueba_inicio"
        private const val LATEST = "prueba_ultima_hora"
        private const val OWNED = "comprado"
    }
}
