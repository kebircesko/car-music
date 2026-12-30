package al.car.music

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    // Large and rarely changed; the position in "settings" is written every few seconds.
    private val queuePrefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)
    private val secure = context.getSharedPreferences("credentials", Context.MODE_PRIVATE)
    var carMode: Boolean
        get() = prefs.getBoolean("carMode", false)
        set(value) {
            prefs.edit().putBoolean("carMode", value).apply()
        }

    /** Offer this phone's songs to the laptop panel. */
    var shareSongs: Boolean
        get() = prefs.getBoolean("shareSongs", false)
        set(value) {
            prefs.edit().putBoolean("shareSongs", value).apply()
        }

    /** Continue the last song when the app is opened. */
    var autoPlay: Boolean
        get() = prefs.getBoolean("autoPlay", true)
        set(value) {
            prefs.edit().putBoolean("autoPlay", value).apply()
        }

    var equalizerPreset: String
        get() = prefs.getString("equalizerPreset", "off")!!
        set(value) {
            prefs.edit().putString("equalizerPreset", value).apply()
        }

    var normalizeVolume: Boolean
        get() = prefs.getBoolean("normalizeVolume", false)
        set(value) {
            prefs.edit().putBoolean("normalizeVolume", value).apply()
        }

    var equalizerAvailable: Boolean
        get() = prefs.getBoolean("equalizerAvailable", false)
        set(value) {
            if (equalizerAvailable != value)
                prefs.edit().putBoolean("equalizerAvailable", value).apply()
        }

    var boostAvailable: Boolean
        get() = prefs.getBoolean("boostAvailable", false)
        set(value) {
            if (boostAvailable != value) prefs.edit().putBoolean("boostAvailable", value).apply()
        }

    val deviceId: String
        get() =
            synchronized(this) {
                prefs.getString("deviceId", null)
                    ?: java.util.UUID.randomUUID().toString().also {
                        prefs.edit().putString("deviceId", it).commit()
                    }
            }

    var deviceName: String
        get() =
            prefs.getString(
                "deviceName",
                "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            )!!
        set(value) {
            prefs.edit().putString("deviceName", value.trim().take(120)).apply()
        }

    var lastSyncAt: String
        get() = prefs.getString("lastSyncAt", "")!!
        set(value) {
            prefs.edit().putString("lastSyncAt", value).apply()
        }

    fun onAudioChanged(action: () -> Unit): AutoCloseable {
        val listener =
            android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == "equalizerPreset" || key == "normalizeVolume") action()
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    var darkTheme: Boolean
        get() = prefs.getBoolean("darkTheme", true)
        set(value) {
            prefs.edit().putBoolean("darkTheme", value).apply()
        }

    var language: String
        get() = prefs.getString("language", "sq")!!.let { if (it == "en") "en" else "sq" }
        set(value) {
            prefs.edit().putString("language", if (value == "en") "en" else "sq").apply()
        }

    var baseUrl: String
        get() = prefs.getString("server", "")!!
        set(value) {
            prefs.edit().putString("server", value.trim().trimEnd('/') + "/").commit()
        }

    var metered: Boolean
        get() = prefs.getBoolean("metered", false)
        set(value) {
            prefs.edit().putBoolean("metered", value).commit()
        }

    var paused: Boolean
        get() = prefs.getBoolean("paused", false)
        set(value) {
            prefs.edit().putBoolean("paused", value).commit()
        }

    var manifestVersion: Long
        get() = prefs.getLong("manifestVersion", 0)
        set(value) {
            prefs.edit().putLong("manifestVersion", value).commit()
        }

    var lastSong: String
        get() = prefs.getString("lastSong", "")!!
        set(value) {
            prefs.edit().putString("lastSong", value).apply()
        }

    var lastPosition: Long
        get() = prefs.getLong("lastPosition", 0)
        set(value) {
            prefs.edit().putLong("lastPosition", value).apply()
        }

    var queue: String
        get() = queuePrefs.getString("queue", null) ?: prefs.getString("queue", "[]")!!
        set(value) {
            queuePrefs.edit().putString("queue", value).apply()
            if (prefs.contains("queue")) prefs.edit().remove("queue").apply()
        }

    var shuffle: Boolean
        get() = prefs.getBoolean("shuffle", false)
        set(value) {
            prefs.edit().putBoolean("shuffle", value).apply()
        }

    var repeatMode: Int
        // In the car the queue never just ends: "off" from older versions becomes "all" (2).
        get() = prefs.getInt("repeat", 2).let { if (it == 1) 1 else 2 }
        set(value) {
            prefs.edit().putInt("repeat", value).apply()
        }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("car-music-auth", null) as? SecretKey)?.let {
            return it
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                            "car-music-auth",
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }
            .generateKey()
    }

    // Decrypted once per process; the hardware keystore is slow on some head units.
    private val tokenCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun readToken(name: String): String = tokenCache[name] ?: decryptToken(name)

    @Synchronized
    private fun decryptToken(name: String): String =
        try {
            val stored = secure.getString(name, null)
            if (stored == null) ""
            else {
                val parts = stored.split(":")
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    key(),
                    GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)),
                )
                String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
                    .also { tokenCache[name] = it }
            }
        } catch (_: Exception) {
            ""
        }

    @Synchronized
    fun saveTokens(tokens: Tokens) {
        val edit = secure.edit()
        for ((name, value) in
            listOf("access" to tokens.accessToken, "refresh" to tokens.refreshToken)) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            edit.putString(
                name,
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
                    ":" +
                    Base64.encodeToString(cipher.doFinal(value.toByteArray()), Base64.NO_WRAP),
            )
        }
        edit.commit()
        tokenCache["access"] = tokens.accessToken
        tokenCache["refresh"] = tokens.refreshToken
    }

    val accessToken
        get() = readToken("access")

    val refreshToken
        get() = readToken("refresh")

    @Synchronized
    fun logout() {
        tokenCache.clear()
        secure.edit().clear().commit()
    }
}
