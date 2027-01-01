package dev.lelonio.square.backend.youtube

import android.os.SystemClock
import dev.lelonio.square.playback.NetworkWatch
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * The catalogue can return HTTP 200 with no songs, while the artist still
 * exists. Only the service's own explicit area notice confirms this case.
 */
internal object YouTubeAvailability {
    class Unavailable : IOException("YouTube Music reported that it is unavailable in this area")

    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(2500, TimeUnit.MILLISECONDS)
            .build()
    }
    private val notice = Regex(
        """<title>\s*YouTube Music is not available in your area\s*</title>""",
        RegexOption.IGNORE_CASE,
    )
    private var checkedAt: Long? = null
    private var checkedNetwork: Long? = null
    private var unavailable = false

    internal fun hasAreaNotice(html: String): Boolean = notice.containsMatchIn(html)

    suspend fun unavailableInArea(): Boolean = withContext(Dispatchers.IO) { checkBlocking() }

    /** Only after an empty catalogue or a refusal, never on normal playback. */
    @Synchronized
    fun checkBlocking(): Boolean {
        val now = SystemClock.elapsedRealtime()
        val network = NetworkWatch.defaultNetworkHandle
        checkedAt?.let { if (network != null && checkedNetwork == network && now - it < 10_000L) return unavailable }
        // A public page with no cookies, account data, search term or track ID.
        val request = Request.Builder()
            .url("https://music.youtube.com/")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        unavailable = try {
            client.newCall(request).execute().use { response ->
                response.code == 200 && hasAreaNotice(response.peekBody(8192).string())
            }
        } catch (_: IOException) {
            // A timeout, captive portal or DNS failure cannot confirm the region.
            false
        }
        if (network != NetworkWatch.defaultNetworkHandle) {
            checkedAt = null
            return false
        }
        checkedNetwork = network
        checkedAt = now
        return unavailable
    }
}
