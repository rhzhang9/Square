package dev.lelonio.square.backend.youtube

import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException

internal const val PART_VIDEO = "video"
internal const val PART_AUDIO = "audio"

/** A route change can be retried by Media3 without involving the account UI. */
internal class PlaybackNetworkChanged : IOException("Playback network changed")

internal fun playbackKind(part: String?, video: Boolean): SignedInStreams.Kind = when {
    part == PART_VIDEO -> SignedInStreams.Kind.VIDEO
    part == PART_AUDIO -> SignedInStreams.Kind.VIDEO_AUDIO
    video -> SignedInStreams.Kind.MUXED
    else -> SignedInStreams.Kind.AUDIO
}

/** An anonymous extractor result may also contain network-specific media URLs. */
internal class StreamInfoEntry<T>(val created: Long, private val route: Long, private val value: T) {
    fun onNetwork(network: Long?, now: Long): T? =
        value.takeIf { route == network && now - created in 0L until 60 * 60_000L }
}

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

/** Never use credentials as keys or hold the lock across a network call. */
internal class SignedStreamCache(private val network: () -> Long?, private val clock: () -> Long) {
    data class Key(val id: String, val kind: SignedInStreams.Kind, val lowRate: Boolean)
    data class Scope(val session: Long, val network: Long?)

    private data class Entry(val issuedAt: Long, val url: String)

    private class Pending(val key: Key, val issuedAt: Long, val scope: Scope) {
        val result = CompletableFuture<String?>()
    }

    private val entries = linkedMapOf<Key, Entry>()
    private var next: Pending? = null
    private var session = 0L
    private var lastNetwork: Long? = null
    private var resume: AudioResumeStore? = null

    @Synchronized
    fun scope(): Scope {
        val current = network()
        if (current != lastNetwork) {
            entries.clear()
            discardNext()
            lastNetwork = current
        }
        return Scope(session, current)
    }

    @Synchronized
    fun forPlayback(key: Key): String? {
        val route = scope().network ?: return null
        return lookup(key) ?: resume?.restore(key, clock(), route)
    }

    /** Only one next item, held in memory. An unplayed suggestion never becomes the resume item. */
    fun prepareNext(key: Key, expected: Scope = scope(), metadata: () -> String): Boolean {
        val pending = synchronized(this) {
            if (expected.network == null || expected != scope()) return false
            val now = clock()
            if (lookup(key) != null || next?.let { it.key == key && now - it.issuedAt < NEXT_TTL_MS } == true) {
                return false
            }
            discardNext()
            Pending(key, now, expected).also { next = it }
        }
        try {
            val url = metadata()
            synchronized(this) {
                if (scope() != expected || next !== pending) return false
                if (lookup(key) != null) {
                    discardNext()
                    return false
                }
                return pending.result.complete(url)
            }
        } finally {
            synchronized(this) {
                if (next === pending && !pending.result.isDone) discardNext()
            }
        }
    }

    fun takeNext(key: Key, checkReady: (String, Long) -> Unit): String? {
        val pending = synchronized(this) {
            val current = scope()
            next?.takeIf { it.key == key && it.scope == current }
        } ?: return null
        try {
            // A quick skip may arrive partway through preparation. Bound the wait
            // and leave the cache unlocked so a session change can cancel it.
            val url = try {
                pending.result.get(JOIN_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                null
            } ?: return null
            synchronized(this) {
                if (scope() != pending.scope || next !== pending || clock() - pending.issuedAt >= NEXT_TTL_MS) return null
            }
            // Only the foreground request may check the resource.
            checkReady(url, pending.issuedAt)
            synchronized(this) {
                if (scope() != pending.scope || next !== pending) return null
                remember(key, Entry(pending.issuedAt, url), true, pending.scope.network ?: return null)
            }
            return url
        } finally {
            synchronized(this) {
                if (next === pending) discardNext()
            }
        }
    }

    private fun discardNext() {
        next?.result?.complete(null)
        next = null
    }

    private fun remember(key: Key, entry: Entry, persist: Boolean, network: Long) {
        entries[key] = entry
        if (persist) resume?.save(key, entry.url, entry.issuedAt, network)
        if (entries.size > 64) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun get(key: Key): String? {
        scope()
        return lookup(key)
    }

    private fun lookup(key: Key): String? {
        val entry = entries[key] ?: return null
        if (clock() - entry.issuedAt < URL_TTL_MS) return entry.url
        entries.remove(key)
        return null
    }

    fun getOrLoad(key: Key, remember: Boolean = false, load: () -> String): String {
        val startedIn = synchronized(this) {
            val current = scope()
            lookup(key)?.let { return it }
            current
        }
        val issuedAt = clock()
        val url = try {
            load()
        } catch (failure: IOException) {
            val current = scope()
            if (current.session == startedIn.session && current.network != startedIn.network) {
                throw PlaybackNetworkChanged()
            }
            throw failure
        }
        synchronized(this) {
            val current = scope()
            if (startedIn.session != current.session) throw IOException("Playback session changed")
            if (startedIn.network != null && current.network != startedIn.network) throw PlaybackNetworkChanged()
            startedIn.network?.let { remember(key, Entry(issuedAt, url), remember, it) }
        }
        return url
    }

    @Synchronized
    fun forget(id: String) {
        if (next?.key?.id == id) discardNext()
        entries.keys.removeAll { it.id == id }
        resume?.clear(id)
    }

    @Synchronized
    fun changeSession(store: AudioResumeStore? = null, update: () -> Unit = {}) {
        session++
        discardNext()
        entries.clear()
        resume?.clear()
        resume = store
        update()
    }

    private companion object {
        const val JOIN_MS = 1_500L
        const val NEXT_TTL_MS = 10 * 60_000L
        const val URL_TTL_MS = 60 * 60 * 1000L
    }
}
