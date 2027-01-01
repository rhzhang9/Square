package dev.lelonio.square.backend.youtube

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubePlaybackRecoveryTest {
    private val recovery = YouTubePlaybackRecovery()
    private val error = IOException("test")

    private fun retry() = checkNotNull(recovery.schedule("song", 0, error, accountFailure = false))

    @Test
    fun accountFailureCancelsPendingRetryAndNeverSchedulesAnother() {
        val pending = retry()
        assertNull(recovery.schedule("song", 0, error, accountFailure = true))
        assertFalse(recovery.consume(pending, "song", 0, error))
    }

    @Test
    fun automaticPrepareDoesNotResetTheThreeRetryLimit() {
        for (delay in listOf(1500L, 3000L, 4500L)) {
            val pending = retry()
            assertEquals(delay, pending.delayMs)
            assertTrue(recovery.consume(pending, "song", 0, error))
            recovery.errorCleared()
        }
        assertNull(recovery.schedule("song", 0, error, accountFailure = false))
    }

    @Test
    fun pauseOrMediaTransitionCancelsThePreviousRetry() {
        val pending = retry()
        recovery.reset()
        assertFalse(recovery.consume(pending, "song", 0, error))
        assertEquals(1500L, retry().delayMs)
    }

    @Test
    fun manualPrepareResetsPendingRetry() {
        val pending = retry()
        recovery.errorCleared()
        assertFalse(recovery.consume(pending, "song", 0, error))
        assertEquals(1500L, retry().delayMs)
    }

    @Test
    fun retryBelongsToTheSameQueueEntryAndError() {
        assertFalse(recovery.consume(retry(), "other", 0, error))
        assertFalse(recovery.consume(retry(), "song", 1, error))
        assertFalse(recovery.consume(retry(), "song", 0, IOException("test")))
    }

    @Test
    fun staleCallbackCannotConsumeTheLatestRetryOrPrepareTwice() {
        val stale = retry()
        val current = retry()
        assertFalse(recovery.consume(stale, "song", 0, error))
        assertTrue(recovery.consume(current, "song", 0, error))
        assertFalse(recovery.consume(current, "song", 0, error))
    }
}
