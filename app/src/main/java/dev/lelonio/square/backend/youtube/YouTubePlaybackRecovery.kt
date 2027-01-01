package dev.lelonio.square.backend.youtube

import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException

/** A retry belongs to one failure of one player, even if a song occurs twice in its queue. */
internal class YouTubePlaybackRecovery {
    class Retry internal constructor(
        val delayMs: Long,
        val mediaId: String,
        val index: Int,
        val error: Throwable,
    )

    private var attempts = 0
    private var pending: Retry? = null

    fun reset() {
        pending = null
        attempts = 0
    }

    /** Preparing manually while a retry is pending starts a new attempt by the listener. */
    fun errorCleared() {
        if (pending != null) reset()
    }

    fun schedule(mediaId: String, index: Int, error: Throwable, accountFailure: Boolean): Retry? {
        pending = null
        if (accountFailure || attempts >= 3) return null
        // Media3 wraps extractor refusals as I/O errors. Retrying the same
        // refusal adds nine seconds without changing the request.
        if (generateSequence(error) { it.cause }.any { it is ContentNotAvailableException }) return null
        return Retry(1_500L * ++attempts, mediaId, index, error).also { pending = it }
    }

    fun consume(retry: Retry, mediaId: String?, index: Int, error: Throwable?): Boolean {
        if (pending !== retry) return false
        pending = null
        return retry.mediaId == mediaId && retry.index == index && retry.error === error
    }
}
