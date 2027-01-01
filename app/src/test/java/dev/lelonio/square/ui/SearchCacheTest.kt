package dev.lelonio.square.ui

import dev.lelonio.square.backend.BackendId
import dev.lelonio.square.data.CatalogTrack
import dev.lelonio.square.data.SearchItem
import dev.lelonio.square.data.SearchResults
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchCacheTest {
    private val artist = SearchItem("artist", "Artist", "Artist", null)
    private val song = CatalogTrack("song", "Song", "Artist")

    @Test
    fun partialYouTubeResultsDoNotPreventRetryingTheSongCategory() {
        val artists = SearchResults(artists = listOf(artist))
        val videos = SearchResults(videos = listOf(song.copy(uri = "video")))
        for (page in listOf(artists, videos)) {
            assertFalse(page.isEmpty)
            assertFalse(page.canCacheSearch(BackendId.YOUTUBE_MUSIC))
            assertTrue(page.copy(tracks = listOf(song)).canCacheSearch(BackendId.YOUTUBE_MUSIC))
        }
    }

    @Test
    fun spotifyStillCachesArtistOnlyHitsAndNeitherBackendCachesEmptyPages() {
        assertTrue(SearchResults(artists = listOf(artist)).canCacheSearch(BackendId.SPOTIFY))
        assertFalse(SearchResults().canCacheSearch(BackendId.SPOTIFY))
        assertFalse(SearchResults().canCacheSearch(BackendId.YOUTUBE_MUSIC))
    }
}
