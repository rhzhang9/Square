package dev.lelonio.square.backend.youtube

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class MissingPlaybackEngine : IllegalStateException("WebView lacks the required isolated script engine")

/** Only a foreground UI can offer to open a page. Never launch one from the player service. */
internal object YouTubePlaybackNotice {
    data class Failure(val mediaId: String, val missingEngine: Boolean)

    private val current = MutableStateFlow<Failure?>(null)
    val failure = current.asStateFlow()

    fun show(mediaId: String, missingEngine: Boolean) {
        current.value = Failure(mediaId, missingEngine)
    }

    fun clear() {
        current.value = null
    }
}

// Build a public watch link from an item ID, never from a stream URL or an exception.
private val watchItem = Regex("""ytmusic:(?:track|video):([A-Za-z0-9_-]{11})""")

internal fun watchPage(mediaId: String, music: Boolean = true): String? {
    val id = watchItem.matchEntire(mediaId)?.groupValues?.get(1) ?: return null
    val host = if (music) "music.youtube.com" else "www.youtube.com"
    return "https://$host/watch?v=$id"
}
