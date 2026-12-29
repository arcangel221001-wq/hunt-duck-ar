package com.doppel.tableta

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import com.doppel.tableta.license.License
import com.doppel.tableta.license.NoStore
import com.doppel.tableta.license.PlayStore
import com.doppel.tableta.net.TokenStore
import com.doppel.tableta.net.hexToBytes
import com.doppel.tableta.net.toHex
import com.doppel.tableta.settings.Settings
import java.security.SecureRandom

class DoppelApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var tokens: TokenStore
        private set
    lateinit var deviceId: ByteArray
        private set

    /** La prueba gratis y la compra (las pruebas la cambian por una con reloj falso). */
    lateinit var license: License
        internal set

    override fun onCreate() {
        super.onCreate()
        instance = this
        val prefs = getSharedPreferences("doppel", Context.MODE_PRIVATE)
        settings = Settings(prefs)

        val stored = prefs.getString(Settings.DEVICE_ID, null)
        deviceId = if (stored != null && stored.length == 32) {
            stored.hexToBytes()
        } else {
            ByteArray(16).also {
                SecureRandom().nextBytes(it)
                prefs.edit { putString(Settings.DEVICE_ID, it.toHex()) }
            }
        }

        license = License(getSharedPreferences(License.PREFS, Context.MODE_PRIVATE))
        // En las pruebas (Robolectric) no hay Play Store: usan una tienda falsa o ninguna.
        license.useStore(if (Build.FINGERPRINT == "robolectric") NoStore else PlayStore(this))

        val tokenPrefs = getSharedPreferences("doppel_tokens", Context.MODE_PRIVATE)
        tokens = object : TokenStore {
            override fun get(serverId: ByteArray): ByteArray? =
                tokenPrefs.getString(serverId.toHex(), null)?.takeIf { it.length == 64 }?.hexToBytes()

            override fun put(serverId: ByteArray, token: ByteArray) {
                tokenPrefs.edit { putString(serverId.toHex(), token.toHex()) }
            }
        }
    }

    /** Nombre con el que la PC ve a esta tableta. */
    fun deviceName(): String {
        val named = runCatching {
            android.provider.Settings.Global.getString(contentResolver, "device_name")
        }.getOrNull()
        if (!named.isNullOrBlank()) return named
        val model = Build.MODEL ?: "Tableta"
        val maker = Build.MANUFACTURER ?: ""
        return if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
    }

    fun forgetPairings() {
        getSharedPreferences("doppel_tokens", Context.MODE_PRIVATE).edit { clear() }
    }

    companion object {
        lateinit var instance: DoppelApp
            private set
    }
}
