package dev.lelonio.square.backend.youtube

import java.io.IOException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException

/**
 * A seek can reopen the source. Keep a working URL ahead of another anonymous
 * lookup, which may return a different status even for the same track.
 */
internal fun resolvePlaybackUrl(
    cached: String?,
    signedIn: Boolean,
    anonymous: () -> String,
    account: () -> String,
    areaUnavailable: () -> Boolean = { false },
): String {
    if (signedIn && cached != null) return cached
    try {
        return anonymous()
    } catch (error: Exception) {
        // The anonymous Android client sometimes answers with a generic
        // UNPLAYABLE for a track that just played in the active session.
        // Do not prompt guests to sign in for that ambiguous response.
        val unavailable = generateSequence<Throwable>(error) { it.cause }.any {
            it.javaClass == ContentNotAvailableException::class.java &&
                it.message.orEmpty().startsWith("Got error UNPLAYABLE:")
        }
        if (unavailable && !signedIn) {
            if (areaUnavailable()) throw YouTubeAvailability.Unavailable()
            throw error
        }
        if (!unavailable && !SignedInStreams.needsAccount(error)) throw error
        return account()
    }
}

/** Memory only. Never use credentials as keys or hold the lock across a network call. */
internal class SignedStreamCache(private val clock: () -> Long) {
    data class Key(val id: String, val kind: SignedInStreams.Kind, val lowRate: Boolean)

    private data class Entry(val issuedAt: Long, val url: String)

    private val entries = linkedMapOf<Key, Entry>()
    private var session = 0L

    @Synchronized
    fun get(key: Key): String? {
        val entry = entries[key] ?: return null
        if (clock() - entry.issuedAt < URL_TTL_MS) return entry.url
        entries.remove(key)
        return null
    }

    fun getOrLoad(key: Key, load: () -> String): String {
        val startedIn = synchronized(this) {
            get(key)?.let { return it }
            session
        }
        val issuedAt = clock()
        val url = load()
        synchronized(this) {
            if (startedIn != session) throw IOException("Playback session changed")
            entries[key] = Entry(issuedAt, url)
            if (entries.size > 64) entries.remove(entries.keys.first())
        }
        return url
    }

    @Synchronized
    fun forget(id: String) {
        entries.keys.removeAll { it.id == id }
    }

    @Synchronized
    fun changeSession() {
        session++
        entries.clear()
    }

    private companion object {
        const val URL_TTL_MS = 60 * 60 * 1000L
    }
}
