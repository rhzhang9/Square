package dev.lelonio.square.backend.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubePlaybackNoticeTest {
    @Test
    fun watchLinksUseTheOfficialHostsAndOnlyThePublicId() {
        val id = "test_ID-123"
        assertEquals("https://music.youtube.com/watch?v=$id", watchPage("ytmusic:track:$id"))
        assertEquals("https://www.youtube.com/watch?v=$id", watchPage("ytmusic:video:$id", music = false))
    }

    @Test
    fun badIdsAndUnrelatedItemsDoNotOpenPages() {
        listOf("spotify:track:test_ID-123", "ytmusic:track:", "ytmusic:track:test_ID-123&extra=1",
            "ytmusic:album:test_ID-123", "ytmusic:video:https://example.com").forEach {
            assertNull(watchPage(it))
        }
    }

    @Test
    fun failureIsRemovedWhenPlaybackChanges() {
        val id = "ytmusic:track:test_ID-123"
        YouTubePlaybackNotice.show(id, missingEngine = true)
        assertEquals(YouTubePlaybackNotice.Failure(id, true), YouTubePlaybackNotice.failure.value)
        YouTubePlaybackNotice.clear()
        assertNull(YouTubePlaybackNotice.failure.value)
    }
}
