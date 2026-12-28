package com.dopler.tableta

import android.app.Application
import android.content.Context
import android.os.Build
import com.dopler.tableta.net.TokenStore
import com.dopler.tableta.net.hexToBytes
import com.dopler.tableta.net.toHex
import com.dopler.tableta.settings.Settings
import java.security.SecureRandom

class DoplerApp : Application() {
    lateinit var settings: Settings
        private set
    lateinit var tokens: TokenStore
        private set
    lateinit var deviceId: ByteArray
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        val prefs = getSharedPreferences("dopler", Context.MODE_PRIVATE)
        settings = Settings(prefs)

        val stored = prefs.getString(Settings.DEVICE_ID, null)
        deviceId = if (stored != null && stored.length == 32) {
            stored.hexToBytes()
        } else {
            ByteArray(16).also {
                SecureRandom().nextBytes(it)
                prefs.edit().putString(Settings.DEVICE_ID, it.toHex()).apply()
            }
        }

        val tokenPrefs = getSharedPreferences("dopler_tokens", Context.MODE_PRIVATE)
        tokens = object : TokenStore {
            override fun get(serverId: ByteArray): ByteArray? =
                tokenPrefs.getString(serverId.toHex(), null)?.takeIf { it.length == 64 }?.hexToBytes()

            override fun put(serverId: ByteArray, token: ByteArray) {
                tokenPrefs.edit().putString(serverId.toHex(), token.toHex()).apply()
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
        getSharedPreferences("dopler_tokens", Context.MODE_PRIVATE).edit().clear().apply()
    }

    companion object {
        lateinit var instance: DoplerApp
            private set
    }
}
