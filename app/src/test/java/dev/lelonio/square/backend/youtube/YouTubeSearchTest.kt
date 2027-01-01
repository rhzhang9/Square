package dev.lelonio.square.backend.youtube

import com.metrolist.innertube.YouTube.SearchFilter
import com.metrolist.innertube.models.ArtistItem
import com.metrolist.innertube.models.YouTubeClient
import com.metrolist.innertube.models.YouTubeLocale
import com.metrolist.innertube.models.body.SearchBody
import com.metrolist.innertube.pages.SearchResult
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeSearchTest {
    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun musicOmitsRejectedCountryFromJsonAndPreservesLanguage() {
        val locale = YouTubeLocale(gl = "CN", hl = "zh")
        val context = YouTubeClient.WEB_REMIX.toContext(locale, null, null)
        val body = SearchBody(context, "周杰伦", SearchFilter.FILTER_SONG.value)
        val json = Json {
            explicitNulls = false
            encodeDefaults = true
        }
        val client = json.encodeToJsonElement(body).jsonObject
            .getValue("context").jsonObject.getValue("client").jsonObject
        assertFalse(client.containsKey("gl"))
        assertEquals("zh", client.getValue("hl").jsonPrimitive.content)
        assertEquals("CN", YouTubeClient.WEB.toContext(locale, null, null).client.gl)
    }

    @Test
    fun keepsOtherCountriesEvenWhenTheLanguageIsChinese() {
        for (region in listOf("US", "HK", "TW", "SG")) {
            val locale = YouTubeLocale(gl = region, hl = "zh")
            assertEquals(region, YouTubeClient.WEB_REMIX.toContext(locale, null, null).client.gl)
        }
    }

    @Test
    fun successfulEmptySearchIsNotAnError() = runBlocking {
        val items = searchCategories { Result.success(SearchResult(emptyList())) }
        assertEquals(7, items.size)
        assertTrue(items.values.all { it.isEmpty() })
    }

    @Test
    fun artistSurvivesFailuresInOtherCategories() = runBlocking {
        val artist = ArtistItem("id", "Artist", null, shuffleEndpoint = null, radioEndpoint = null)
        val items = searchCategories { filter ->
            if (filter == SearchFilter.FILTER_ARTIST) Result.success(SearchResult(listOf(artist)))
            else Result.failure(IOException())
        }
        assertEquals(listOf(artist), items.getValue(SearchFilter.FILTER_ARTIST))
        assertTrue(items.getValue(SearchFilter.FILTER_SONG).isEmpty())
    }

    @Test
    fun anEmptyCategoryCannotMaskOtherFailures() = runBlocking {
        val error = runCatching {
            searchCategories { filter ->
                if (filter == SearchFilter.FILTER_PODCAST) Result.success(SearchResult(emptyList()))
                else Result.failure(IOException())
            }
        }.exceptionOrNull()
        assertTrue(error is YouTubeSearchException)
    }

    @Test
    fun totalFailureReportsAnErrorWithoutRequestDetails() = runBlocking {
        val error = runCatching {
            searchCategories { Result.failure(IOException("sensitive response")) }
        }.exceptionOrNull()
        assertTrue(error is YouTubeSearchException)
        assertFalse(error?.message.orEmpty().contains("sensitive"))
    }

    @Test
    fun cancelledSearchDoesNotBecomeAnEmptyPage() = runBlocking {
        val cancelled = CancellationException("replaced")
        val error = runCatching {
            searchCategories { filter ->
                if (filter == SearchFilter.FILTER_SONG) Result.failure(cancelled)
                else Result.success(SearchResult(emptyList()))
            }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(cancelled.message, error?.message)
    }
}
