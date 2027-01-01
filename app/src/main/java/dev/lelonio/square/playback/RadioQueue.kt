package dev.lelonio.square.playback

import dev.lelonio.square.backend.youtube.YouTubeBackend
import dev.lelonio.square.data.CatalogTrack
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** One radio lookup per selection, owned by the playback service on its player thread. */
internal class RadioQueue(private val scope: CoroutineScope) {
    private var lastRequest = 0L
    private var lookup: Job? = null

    fun cancel() {
        lookup?.cancel()
        lookup = null
    }

    fun start(
        request: Long,
        seed: String,
        load: suspend () -> List<CatalogTrack>,
        stillCurrent: () -> Boolean,
        replaceUpcoming: (List<CatalogTrack>) -> Unit,
    ) {
        cancel()
        // A manual edit publishes another playlist with the same seed marker.
        // It supersedes the pending result and must never restart that lookup.
        if (request <= lastRequest || request != counter.get()) return
        lastRequest = request
        lookup = scope.launch {
            val tracks = try {
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@launch // The original queue is already playable.
            }
            ensureActive()
            // Video searches and radio results can prefix the same ID differently.
            val seedId = YouTubeBackend.videoIdOfUri(seed)
            val upcoming = tracks.filterNot { YouTubeBackend.videoIdOfUri(it.uri) == seedId }
            if (request == counter.get() && upcoming.isNotEmpty() && stillCurrent()) replaceUpcoming(upcoming)
        }
    }

    companion object {
        const val EXTRA_REQUEST = "dev.lelonio.square.RADIO_REQUEST"
        private val counter = AtomicLong()
        fun nextRequest(): Long = counter.incrementAndGet()
    }
}
