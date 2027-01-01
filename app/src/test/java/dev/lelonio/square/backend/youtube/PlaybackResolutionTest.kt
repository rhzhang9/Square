package dev.lelonio.square.backend.youtube

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException

class PlaybackResolutionTest {
    private var now = 0L
    private var network: Long? = 5
    private val cache = SignedStreamCache({ network }) { now }
    private val audio = SignedStreamCache.Key("song", SignedInStreams.Kind.AUDIO, false)
    private val unavailable = ContentNotAvailableException("Got error UNPLAYABLE: \"This video is not available\"")

    @Test
    fun changingNetworksInvalidatesMemoryAndUpcomingMetadataEvenAtFixedQuality() {
        val next = audio.copy(id = "next")
        cache.getOrLoad(audio) { "wifi" }
        assertTrue(cache.prepareNext(next) { "wifi-next" })
        network = 6
        assertNull(cache.forPlayback(audio))
        assertNull(cache.takeNext(next) { _, _ -> error("old network") })
        assertEquals("cell", cache.getOrLoad(audio) { "cell" })
        network = null
        assertNull(cache.get(audio))
        assertFalse(cache.prepareNext(next) { error("unknown route") })
        assertEquals("uncached", cache.getOrLoad(audio) { "uncached" })
        assertNull(cache.get(audio))
    }

    @Test
    fun networkHandoverCannotPromoteInFlightOrAnonymousResults() {
        val info = StreamInfoEntry(now, 5, "old")
        assertEquals("old", info.onNetwork(network, now))
        assertNull(info.onNetwork(network, now + 3_600_000))
        assertThrows(PlaybackNetworkChanged::class.java) {
            cache.getOrLoad(audio, remember = true) {
                network = 6
                "old"
            }
        }
        assertNull(info.onNetwork(network, now))
        assertNull(cache.forPlayback(audio))
        assertTrue(cache.prepareNext(audio) { "next" })
        assertNull(cache.takeNext(audio) { _, _ -> network = 7 })
        assertNull(cache.forPlayback(audio))
    }

    @Test
    fun transportFailureDuringHandoffUsesTheBoundedRetryPath() {
        val error = assertThrows(PlaybackNetworkChanged::class.java) {
            cache.getOrLoad(audio) {
                network = 6
                throw SocketTimeoutException()
            }
        }
        assertNull(cache.get(audio))
        assertNotNull(YouTubePlaybackRecovery().schedule("song", 0, error, accountFailure = false))
        assertEquals("current", cache.getOrLoad(audio) { "current" })
    }

    @Test
    fun oldQueueCannotStartPreparationAfterSessionOrNetworkChanges() {
        val oldSession = cache.scope()
        cache.changeSession()
        assertFalse(cache.prepareNext(audio, oldSession) { error("sent to the new account") })
        val oldNetwork = cache.scope()
        network = 7
        assertFalse(cache.prepareNext(audio, oldNetwork) { error("stale prefetch") })
        assertTrue(cache.prepareNext(audio, cache.scope()) { "fresh" })
        assertEquals("fresh", cache.takeNext(audio) { _, _ -> })
    }

    @Test
    fun videoAudioNeverConsumesStandaloneAudioFromMemoryDiskOrQueue() {
        val song = audio.copy(kind = playbackKind(null, false))
        val videoSound = audio.copy(kind = playbackKind("audio", false))
        val videoPicture = audio.copy(kind = playbackKind("video", false))
        assertEquals(SignedInStreams.Kind.AUDIO, song.kind)
        assertEquals(SignedInStreams.Kind.VIDEO_AUDIO, videoSound.kind)
        assertEquals(SignedInStreams.Kind.VIDEO, videoPicture.kind)
        assertEquals(SignedInStreams.Kind.MUXED, playbackKind(null, true))
        val resume = AudioResume("song", false, "https://test.googlevideo.com/song", now, 1, 5)
        assertNull(resume.address(videoSound))
        assertTrue(cache.prepareNext(song) { "album" })
        assertNull(cache.takeNext(videoSound) { _, _ -> error("consumed the song") })
        assertEquals("album", cache.takeNext(song) { _, _ -> })
        assertNull(cache.forPlayback(videoSound))
        assertEquals("mv", cache.getOrLoad(videoSound) { "mv" })
        assertEquals("album", cache.forPlayback(song))
    }

    @Test
    fun coldResumeIsShortLivedAndBoundToTheSameNetworkBootAndAudioFormat() {
        val url = "https://test.googlevideo.com/example"
        val resume = AudioResume("song", false, url, 10L, 2, 5L)
        val json = kotlinx.serialization.json.Json
        val restored = json.decodeFromString(AudioResume.serializer(), json.encodeToString(AudioResume.serializer(), resume))
        assertFalse(restored.expired(100, 2, 5))
        assertTrue(restored.expired(900_010, 2, 5))
        assertTrue(restored.expired(0, 2, 5))
        assertTrue(restored.expired(100, 3, 5))
        assertTrue(restored.expired(100, 2, 6))
        assertEquals(url, restored.address(audio))
        assertNull(restored.address(audio.copy(lowRate = true)))
        assertNull(restored.address(audio.copy(id = "other")))
        assertNull(restored.address(audio.copy(kind = SignedInStreams.Kind.VIDEO)))
        assertNull(AudioResume("song", false, "https://unrelated.example", 10, 2, 5).address(audio))
    }

    @Test
    fun emptyResultsOrAnUnplayableSongDoNotEstablishServiceUnavailability() {
        assertTrue(YouTubeAvailability.hasAreaNotice("<title>YouTube Music is not available in your area</title>"))
        assertFalse(YouTubeAvailability.hasAreaNotice("<title>YouTube Music</title>"))
        assertFalse(YouTubeAvailability.hasAreaNotice("YouTube Music is not available in your area"))
        assertFalse(YouTubeAvailability.hasAreaNotice("This video is not available"))
        assertFalse(YouTubeAvailability.hasAreaNotice(""))
    }

    @Test
    fun signedInReopenUsesSessionBeforeRepeatingAnAnonymousRefusal() {
        var anonymousCalls = 0
        var signedCalls = 0
        fun open() = resolvePlaybackUrl(
            cache.get(audio), signedIn = true,
            anonymous = { anonymousCalls++; throw IOException("wrapped", unavailable) },
            account = { cache.getOrLoad(audio) { signedCalls++; "stream" } },
        )
        assertEquals("stream", open())
        now += 30 * 60_000
        repeat(4) { assertEquals("stream", open()) }
        assertEquals(1, anonymousCalls)
        assertEquals(1, signedCalls)
        now += 30 * 60_000
        assertEquals("stream", open())
        assertEquals(2, anonymousCalls)
        assertEquals(2, signedCalls)
    }

    @Test
    fun unplayableGuestDoesNotPromptOrWaitForThreeRetries() {
        val error = assertThrows(ContentNotAvailableException::class.java) {
            resolvePlaybackUrl("old", false, { throw unavailable }, { error("guest") })
        }
        assertSame(unavailable, error)
        assertNull(YouTubePlaybackRecovery().schedule("id", 0, IOException(error), accountFailure = false))
        assertThrows(YouTubeAvailability.Unavailable::class.java) {
            resolvePlaybackUrl(null, false, { throw unavailable }, { error("guest") }, areaUnavailable = { true })
        }
    }

    @Test
    fun ordinaryPlaybackStaysAnonymousAndLoginChallengesStillReachTheAccountPath() {
        assertEquals("public", resolvePlaybackUrl(null, true, { "public" }, { error("unexpected") }))
        val challenge = ContentNotAvailableException("Got error LOGIN_REQUIRED")
        assertEquals("account", resolvePlaybackUrl(null, true, { throw challenge }, { "account" }))
        assertThrows(SignedInStreams.SignInRequired::class.java) {
            resolvePlaybackUrl(null, false, { throw challenge }, { throw SignedInStreams.SignInRequired("song") })
        }
    }

    @Test
    fun unrelatedFailureDoesNotSendAccountRequestAndTimeoutCanRetry() {
        val timeout = SocketTimeoutException()
        assertSame(timeout, assertThrows(SocketTimeoutException::class.java) {
            resolvePlaybackUrl(null, true, { throw timeout }, { error("unexpected") })
        })
        assertNotNull(YouTubePlaybackRecovery().schedule("id", 0, timeout, accountFailure = false))
        val other = ContentNotAvailableException("Video removed")
        assertSame(other, assertThrows(ContentNotAvailableException::class.java) {
            resolvePlaybackUrl(null, true, { throw other }, { error("unexpected") })
        })
    }

    @Test
    fun failedTrackEvictionIsLocalAndCannotMixQualityOrVideo() {
        val other = audio.copy(id = "other")
        cache.getOrLoad(audio) { "full" }
        cache.getOrLoad(other) { "second" }
        assertNull(cache.get(audio.copy(lowRate = true)))
        assertNull(cache.get(audio.copy(kind = SignedInStreams.Kind.VIDEO)))
        assertNull(cache.get(audio.copy(kind = SignedInStreams.Kind.MUXED)))
        cache.forget("song")
        assertNull(cache.get(audio))
        assertEquals("second", cache.get(other))
    }

    @Test
    fun accountChangeDiscardsCachedAndInFlightStreams() {
        cache.getOrLoad(audio) { "previous" }
        val next = audio.copy(id = "next")
        assertThrows(IOException::class.java) {
            cache.getOrLoad(next) {
                cache.changeSession()
                "previous"
            }
        }
        assertNull(cache.get(audio))
        assertNull(cache.get(next))
        assertEquals("new", cache.getOrLoad(audio) { "new" })
    }

    @Test
    fun queuedMetadataIsValidatedOnlyOnSelection() {
        cache.prepareNext(audio) { "next" }
        assertNull(cache.forPlayback(audio))
        assertNull(cache.takeNext(audio.copy(id = "elsewhere")) { _, _ -> error("wrong song") })
        now = 5000L
        assertEquals("next", cache.takeNext(audio) { url, at ->
            assertEquals("next", url)
            assertEquals(0L, at)
        })
        assertEquals("next", cache.forPlayback(audio))
        assertNull(cache.takeNext(audio) { _, _ -> error("consumed") })
    }

    @Test
    fun quickSkipSharesPendingMetadataWithNoDuplicateLookup() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val preparation = FutureTask {
            cache.prepareNext(audio) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                "next"
            }
        }
        Thread(preparation).start()
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertFalse(cache.prepareNext(audio) { error("duplicate request") })
            assertNull(cache.takeNext(audio.copy(lowRate = true)) { _, _ -> error("wrong quality") })
            val playback = FutureTask {
                cache.takeNext(audio) { url, _ -> assertEquals("next", url) }
            }
            Thread(playback).start()
            assertThrows(java.util.concurrent.TimeoutException::class.java) {
                playback.get(50, TimeUnit.MILLISECONDS)
            }
            release.countDown()
            assertTrue(preparation.get(5, TimeUnit.SECONDS))
            assertEquals("next", playback.get(5, TimeUnit.SECONDS))
            assertEquals("next", cache.forPlayback(audio))
        } finally {
            release.countDown()
        }
    }

    @Test
    fun supersededPreparationAndEvictedReadinessChecksCannotRestoreOldUrls() {
        val other = audio.copy(id = "new")
        assertFalse(cache.prepareNext(audio) {
            assertTrue(cache.prepareNext(other) { "new" })
            "late"
        })
        assertNull(cache.takeNext(audio) { _, _ -> error("superseded") })
        assertNull(cache.takeNext(other) { _, _ -> cache.forget(other.id) })
        assertNull(cache.forPlayback(other))
        assertFalse(cache.prepareNext(audio) {
            cache.changeSession()
            "previous session"
        })
        assertNull(cache.takeNext(audio) { _, _ -> error("previous session") })
    }

    @Test
    fun failedAndInterruptedPreparationLeaveNoStaleCandidate() {
        assertThrows(IOException::class.java) {
            cache.prepareNext(audio) { throw IOException("offline") }
        }
        assertNull(cache.takeNext(audio) { _, _ -> error("failed") })
        assertTrue(cache.prepareNext(audio) { "first" })
        assertThrows(InterruptedException::class.java) {
            cache.takeNext(audio) { _, _ -> throw InterruptedException() }
        }
        assertNull(cache.forPlayback(audio))
        assertTrue(cache.prepareNext(audio) { "retry" })
    }

    @Test
    fun staleAndRefusedQueueMetadataCannotBecomeAPlayableEntry() {
        cache.prepareNext(audio) { "first" }
        now += 600_000
        assertNull(cache.takeNext(audio) { _, _ -> error("expired") })
        cache.prepareNext(audio) { "second" }
        cache.changeSession()
        assertNull(cache.takeNext(audio) { _, _ -> error("signed out") })
        cache.prepareNext(audio) { "third" }
        assertThrows(IllegalStateException::class.java) {
            cache.takeNext(audio) { _, _ -> error("refused") }
        }
        assertNull(cache.forPlayback(audio))
    }
}
