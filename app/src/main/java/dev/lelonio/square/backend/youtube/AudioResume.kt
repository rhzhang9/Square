package dev.lelonio.square.backend.youtube

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.provider.Settings
import java.net.URI
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One short-lived audio address, stored with the account in its encrypted
 * preferences. The server still authorizes every read. Never log the address.
 */
@Serializable
internal class AudioResume(
    private val id: String,
    private val lowRate: Boolean,
    private val url: String,
    private val issuedAt: Long,
    private val boot: Int,
    private val network: Long,
) {
    fun expired(now: Long, currentBoot: Int, currentNetwork: Long): Boolean =
        now - issuedAt !in 0L until 15 * 60_000L || boot != currentBoot || network != currentNetwork

    fun matches(videoId: String): Boolean = id == videoId

    fun address(key: SignedStreamCache.Key): String? {
        if (!matches(key.id) || key.kind != SignedInStreams.Kind.AUDIO || key.lowRate != lowRate) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        return url.takeIf { uri.scheme == "https" && uri.host?.endsWith(".googlevideo.com") == true }
    }
}

internal class AudioResumeStore(context: Context, private val encrypted: SharedPreferences) {
    private val app = context.applicationContext
    private val boot by lazy { Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT) }
    private val network: Long?
        get() = app.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.networkHandle

    fun save(key: SignedStreamCache.Key, url: String, issuedAt: Long) {
        if (key.kind != SignedInStreams.Kind.AUDIO) return
        runCatching {
            val entry = AudioResume(key.id, key.lowRate, url, issuedAt, boot, network ?: return)
            if (entry.address(key) == null) return
            encrypted.edit().putString(KEY, Json.encodeToString(AudioResume.serializer(), entry)).apply()
        }
    }

    private fun read(): AudioResume? = encrypted.getString(KEY, null)?.let {
        Json.decodeFromString(AudioResume.serializer(), it)
    }

    fun restore(key: SignedStreamCache.Key, now: Long): String? = runCatching {
        val entry = read() ?: return null
        if (entry.expired(now, boot, network ?: return null)) {
            clear()
            return null
        }
        entry.address(key)
    }.getOrNull()

    fun clear(id: String? = null) {
        runCatching {
            if (id == null || read()?.matches(id) == true) encrypted.edit().remove(KEY).apply()
        }
    }

    companion object {
        const val KEY = "last_playback_address"
    }
}
