package dev.lelonio.square.backend.youtube

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lelonio.square.R
import dev.lelonio.square.ui.components.GlassActionSheet
import dev.lelonio.square.ui.components.GlassActionSheetAction

@Composable
internal fun YouTubePlaybackPrompt(mediaId: String?, wantsPlay: Boolean, trackTitle: String) {
    val failure by YouTubePlaybackNotice.failure.collectAsStateWithLifecycle()
    val item = failure?.takeIf { it.mediaId == mediaId && !wantsPlay } ?: return
    val context = LocalContext.current
    val url = watchPage(item.mediaId)
    var open by remember(item) { mutableStateOf(false) }
    if (open) {
        OfficialPlayerPage(item.mediaId, YouTubePlaybackNotice::clear)
        return
    }
    GlassActionSheet(
        visible = true,
        title = trackTitle.ifBlank { stringResource(R.string.backend_youtube) },
        message = stringResource(
            when {
                item.missingEngine -> R.string.youtube_engine_missing
                else -> R.string.youtube_signed_in_unplayable
            },
        ),
        onDismiss = YouTubePlaybackNotice::clear,
    ) {
        if (url != null) {
            GlassActionSheetAction(stringResource(R.string.youtube_open_web), onClick = { open = true })
            GlassActionSheetAction(stringResource(R.string.youtube_open_browser), onClick = {
                if (context.openWatchLink(url)) YouTubePlaybackNotice.clear()
            })
        }
    }
}

private fun Context.openWatchLink(url: String): Boolean =
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(this, R.string.youtube_web_error, Toast.LENGTH_SHORT).show() }
        .isSuccess

/** The official site controls authentication and playback. No bridge, injected code or copied credentials. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OfficialPlayerPage(mediaId: String, onClose: () -> Unit) {
    var music by remember { mutableStateOf(true) }
    val url = watchPage(mediaId, music) ?: return
    val context = LocalContext.current
    var failed by remember(url) { mutableStateOf(false) }
    var loading by remember(url) { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { onClose() }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface.copy(alpha = 1f)) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { music = !music }) {
                        Text(if (music) "YouTube" else "YouTube Music")
                    }
                    TextButton(onClick = { if (context.openWatchLink(url)) onClose() }) {
                        Text(stringResource(R.string.youtube_open_browser))
                    }
                }
                if (failed) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(stringResource(R.string.youtube_web_error))
                        TextButton(onClick = { failed = false; loading = true }) {
                            Text(stringResource(R.string.retry))
                        }
                    }
                } else key(url) {
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.domStorageEnabled = true
                                settings.mediaPlaybackRequiresUserGesture = true
                                settings.javaScriptEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val uri = request.url
                                        return uri.scheme != "https" || uri.host !in allowedHosts
                                    }

                                    override fun onPageFinished(view: WebView, url: String) {
                                        loading = false
                                    }

                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) failed = true
                                    }
                                }
                                loadUrl(url)
                            }
                        },
                        onRelease = {
                            it.stopLoading()
                            it.onPause()
                            it.destroy()
                        },
                    )
                }
            }
        }
    }
}

private val allowedHosts = setOf(
    "music.youtube.com", "www.youtube.com", "m.youtube.com", "youtube.com",
    "consent.youtube.com", "consent.google.com", "accounts.google.com",
)
