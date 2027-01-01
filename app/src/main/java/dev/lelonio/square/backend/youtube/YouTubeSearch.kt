package dev.lelonio.square.backend.youtube

import com.metrolist.innertube.YouTube.SearchFilter
import com.metrolist.innertube.models.YTItem
import com.metrolist.innertube.pages.SearchResult
import io.ktor.client.plugins.ResponseException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private val filters = listOf(
    SearchFilter.FILTER_SONG,
    SearchFilter.FILTER_ALBUM,
    SearchFilter.FILTER_ARTIST,
    SearchFilter.FILTER_COMMUNITY_PLAYLIST,
    SearchFilter.FILTER_VIDEO,
    SearchFilter.FILTER_PODCAST,
    SearchFilter.FILTER_EPISODE,
)

// Ktor exceptions may contain response bodies. Only pass the status or type to the UI log.
internal class YouTubeSearchException(error: Throwable) : IOException(
    "YouTube Music search failed: " + when (error) {
        is ResponseException -> "HTTP ${error.response.status.value}"
        else -> error.javaClass.simpleName
    },
)

/** Keep partial matches. Every category must answer before we can say nothing matched. */
internal suspend fun searchCategories(
    search: suspend (SearchFilter) -> Result<SearchResult>,
): Map<SearchFilter, List<YTItem>> = coroutineScope {
    val pages = filters.map { filter ->
        async {
            val page = search(filter).onFailure { if (it is CancellationException) throw it }
            filter to page
        }
    }.awaitAll().toMap()
    val items = pages.mapValues { (_, result) -> result.getOrNull()?.items.orEmpty() }
    if (items.values.all { it.isEmpty() }) {
        pages.values.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw YouTubeSearchException(it) }
    }
    items
}
