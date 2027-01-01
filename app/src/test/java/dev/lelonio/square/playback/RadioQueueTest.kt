package dev.lelonio.square.playback

import dev.lelonio.square.data.CatalogTrack
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioQueueTest {
    private val seed = CatalogTrack("ytmusic:track:seed", "Selection", "Artist")
    private val next = seed.copy(uri = "ytmusic:track:next")

    @Test
    fun playbackScopeCanFinishAfterTheUiLeavesAndExcludesTheSeed() = runBlocking {
        val queue = RadioQueue(this)
        val response = CompletableDeferred<List<CatalogTrack>>()
        val started = CompletableDeferred<Unit>()
        val applied = mutableListOf<CatalogTrack>()
        val ui = launch {
            queue.start(RadioQueue.nextRequest(), seed.uri, {
                started.complete(Unit)
                response.await()
            }, { true }) { applied.addAll(it) }
            awaitCancellation()
        }
        started.await()
        ui.cancelAndJoin()
        response.complete(listOf(seed, next))
        yield()
        assertEquals(listOf(next), applied)
    }

    @Test
    fun videoSelectionDoesNotRepeatAsTheFirstRadioTrack() = runBlocking {
        val queue = RadioQueue(this)
        val applied = mutableListOf<CatalogTrack>()
        queue.start(RadioQueue.nextRequest(), "ytmusic:video:seed", { listOf(seed, next) }, { true }) {
            applied.addAll(it)
        }
        yield()
        assertEquals(listOf(next), applied)
    }

    @Test
    fun secondTapOnTheSameSongSupersedesEvenANonCooperativeLookup() = runBlocking {
        val queue = RadioQueue(this)
        val waiting = CompletableDeferred<Unit>()
        val applied = mutableListOf<CatalogTrack>()
        queue.start(RadioQueue.nextRequest(), seed.uri, {
            runCatching { waiting.await() }
            listOf(seed.copy(uri = "old"))
        }, { true }) { applied.addAll(it) }
        yield()
        queue.start(RadioQueue.nextRequest(), seed.uri, { listOf(next) }, { true }) { applied.addAll(it) }
        yield()
        assertEquals(listOf(next), applied)
    }

    @Test
    fun aManualQueueEditCancelsTheLookupWithoutRestartingIt() = runBlocking {
        val queue = RadioQueue(this)
        val request = RadioQueue.nextRequest()
        val waiting = CompletableDeferred<List<CatalogTrack>>()
        var loads = 0
        repeat(2) {
            queue.start(request, seed.uri, { loads++; waiting.await() }, { true }) { error("edited queue") }
            yield()
        }
        waiting.complete(listOf(next))
        yield()
        assertEquals(1, loads)
    }

    @Test
    fun keepTheShelfOnLookupFailureEmptyRadioOrChangedSession() = runBlocking {
        val queue = RadioQueue(this)
        queue.start(RadioQueue.nextRequest(), seed.uri, { throw IOException() }, { true }) { error("failed") }
        yield()
        queue.start(RadioQueue.nextRequest(), seed.uri, { listOf(seed) }, { true }) { error("no new tracks") }
        yield()
        queue.start(RadioQueue.nextRequest(), seed.uri, { listOf(next) }, { false }) { error("changed session") }
        yield()
    }
}
