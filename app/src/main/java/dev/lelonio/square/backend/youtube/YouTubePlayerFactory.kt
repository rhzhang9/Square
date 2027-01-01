package dev.lelonio.square.backend.youtube

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dev.lelonio.square.playback.NetworkWatch
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.flow.drop
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.launch
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import dev.lelonio.square.R
import dev.lelonio.square.backend.PlaybackHost
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Keep one retry budget at the player level, including for the two halves of a video. */
@UnstableApi
private object YouTubeLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = C.TIME_UNSET
}

@UnstableApi
internal class YouTubePlaybackErrorListener(
    private val player: Player,
    private val context: Context,
) : Player.Listener {
    private val recovery = YouTubePlaybackRecovery()
    private val handler = Handler(player.applicationLooper)
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        cancelRetries()
        YouTubePlaybackNotice.clear()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) YouTubePlaybackNotice.clear() else cancelRetries()
    }

    override fun onPlayerErrorChanged(error: PlaybackException?) {
        if (error == null) {
            handler.removeCallbacksAndMessages(null)
            recovery.errorCleared()
        }
    }

    private fun cancelRetries() {
        handler.removeCallbacksAndMessages(null)
        recovery.reset()
    }

    override fun onPlayerError(error: PlaybackException) {
        handler.removeCallbacksAndMessages(null)
        val item = player.currentMediaItem ?: return
        val id = item.mediaId
        // Retitling a video can change mediaId while the opening URI stays the same.
        // Invalidate even if the failed seek was made while paused.
        val base = item.localConfiguration?.uri?.toString()?.substringBefore('#') ?: id
        for (source in setOf(base, id)) {
            val videoId = YouTubeBackend.videoIdOfUri(source)
            SignedInStreams.forget(videoId)
            YouTubeStreams.forget(videoId)
        }
        if (!player.playWhenReady) {
            recovery.reset()
            return
        }
        val causes = generateSequence<Throwable>(error) { it.cause }
        val accountError = causes.firstOrNull {
            it is SignedInStreams.SignInRequired || it is SignedInStreams.Refused ||
                it is YouTubeAvailability.Unavailable
        }
        val retry = recovery.schedule(id, player.currentMediaItemIndex, error, accountError != null)
        if (retry != null) {
            android.util.Log.w("SquareYT", "Playback failed (${error.errorCodeName}), retry in ${retry.delayMs} ms")
            handler.postDelayed({
                if ((player as? ExoPlayer)?.isReleased == true || !player.playWhenReady) return@postDelayed
                if (recovery.consume(retry, player.currentMediaItem?.mediaId, player.currentMediaItemIndex, player.playerError)) {
                    // Prepare resumes at the current position, respecting playWhenReady.
                    player.prepare()
                }
            }, retry.delayMs)
            return
        }

        // An account failure can affect every item. Keep the queue where it is
        // and wait for an explicit retry or a new selection.
        player.pause()
        when (accountError) {
            is YouTubeAvailability.Unavailable -> toast(R.string.youtube_area_unavailable)
            is SignedInStreams.SignInRequired -> toast(R.string.youtube_sign_in_required)
            is SignedInStreams.Refused -> YouTubePlaybackNotice.show(id, causes.any { it is MissingPlaybackEngine })
            else -> toast(R.string.youtube_playback_failed)
        }
    }

    private fun toast(message: Int) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * Builds the ExoPlayer the YouTube Music backend plays through.
 *
 * A real ExoPlayer, unlike the Spotify side: there is no engine to hand audio
 * to, the tracks are ordinary HTTPS files, and the queue, gapless transitions
 * and buffering are all things ExoPlayer already does properly.
 */
@UnstableApi
object YouTubePlayerFactory {

    fun create(host: PlaybackHost): Player {
        val app = host.context.applicationContext
        CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            if (SignedInStreams.available) PlayerChallenges.warmFromDisk(app)
        }

        fun loadControl() = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val crossfadeStore = (host.context.applicationContext as? dev.lelonio.square.SquareApplication)?.crossfade

        // One speaker for both players; see PcmMixer.
        val mixer = PcmMixer()
        val mainSlot = MixerSlot()
        val tailSlot = MixerSlot(follows = mainSlot, initialFade = 0f).apply { held = true }

        val resolver = YouTubeStreamResolver(app)
        val dataSources = ResolvingDataSource.Factory(
            // Files as well as the network: a kept song resolves to one on the
            // phone, which an HTTP source cannot open.
            ChunkedDataSource.Factory(
                androidx.media3.datasource.DefaultDataSource.Factory(
                    host.context,
                    DefaultHttpDataSource.Factory(),
                ),
            ),
            resolver,
        )

        fun buildPlayer(handleFocus: Boolean, slot: MixerSlot) =
            ExoPlayer.Builder(host.context, renderers(host, MixerOutputProvider(host.context, mixer, slot)))
            .setMediaSourceFactory(VideoAwareSourceFactory(DefaultMediaSourceFactory(dataSources), dataSources))
            .setLoadControl(loadControl())
            .setHandleAudioBecomingNoisy(true)
            // Ducks and pauses for whatever else wants the speaker. The Spotify
            // path gets this from its own output; ExoPlayer will not ask for focus
            // at all unless it is told to handle it.
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ handleFocus,
            )
            .setLooper(host.looper)
            .build()

        return buildPlayer(true, mainSlot).let { exo ->
                exo.addAnalyticsListener(Diagnostics)
                exo.addListener(YouTubePlaybackErrorListener(exo, host.context))
                // Video for a video, sound for a song, as the queue moves.
                exo.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                        YouTubeVideoMode.onItem(mediaItem?.mediaId)
                        // A video whose song is already known says so at once.
                        mediaItem?.mediaId?.takeIf { it.startsWith(YouTubeBackend.TRACK_PREFIX) }
                            ?.let(YouTubeBackend::videoIdOfUri)
                            ?.takeIf(SongCounterparts::wanted)
                            ?.let { video -> SongCounterparts.known(video)?.let { retitle(exo, video, it) } }
                        prefetched = null
                        if (exo.isPlaying) prefetchNext()
                    }

                    // On the first item prepare() may run before play(). Wait until the
                    // current track starts so its resolution has the network to itself.
                    private var prefetched: String? = null

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) prefetchNext()
                    }

                    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                        // A home or search radio may arrive after playback already began.
                        if (exo.isPlaying && reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) prefetchNext()
                    }

                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        if (exo.isPlaying) prefetchNext()
                    }

                    private fun prefetchNext() {
                        val next = exo.nextMediaItemIndex
                        if (next < 0 || next == exo.currentMediaItemIndex) return
                        val uri = exo.getMediaItemAt(next).mediaId
                        if (uri == prefetched || !uri.startsWith(YouTubeBackend.URI_SCHEME)) return
                        prefetched = uri
                        YouTubeStreams.prefetch(uri, resolver::prepareNext)
                    }
                })
                val fades = YouTubeFadeController(exo, crossfadeStore, mixer, mainSlot, tailSlot) {
                    buildPlayer(false, tailSlot)
                }
                val preferences = (host.context.applicationContext as? dev.lelonio.square.SquareApplication)
                    ?.preferences
                // What follows in the queue made again in the mode now chosen:
                // its sources were made in the old one, and the next song
                // came as sound alone under the last frame of the video. Only
                // the ones whose mode changed are made again; see ModeBound.
                CoroutineScope(SupervisorJob() + android.os.Handler(host.looper).asCoroutineDispatcher()).launch {
                    YouTubeVideoMode.enabled.drop(1).collect {
                        val from = exo.currentMediaItemIndex + 1
                        val until = exo.mediaItemCount
                        if (from in 1 until until) {
                            exo.replaceMediaItems(from, until, (from until until).map(exo::getMediaItemAt))
                        }
                    }
                }
                // Each song found for a video in the queue renames its entry, so
                // the player shows what it plays; see SongCounterparts.
                CoroutineScope(SupervisorJob() + android.os.Handler(host.looper).asCoroutineDispatcher()).launch {
                    SongCounterparts.resolved.collect { (video, song) ->
                        if (SongCounterparts.wanted(video)) retitle(exo, video, song)
                    }
                }
                // The talking and the sketches around a music video; see SponsorBlock.
                SponsorBlock(exo) { preferences?.sponsorBlock?.value ?: true }
                // Every change of song the listener asks for goes through the
                // fade; see SkipFadePlayer.
                mixer.skipFadeMs = { preferences?.skipFadeMs() ?: 0 }
                SkipFadePlayer(exo, fades) { preferences?.skipFadeMs() ?: 0 }
            }
    }

    /**
     * Shows [song] in place of [video] wherever the queue has it. Same stream
     * address, so nothing reloads: only the name, the picture and the id the
     * rest of the app reads (lyrics, credits, likes) change.
     */
    private fun retitle(player: ExoPlayer, video: String, song: com.metrolist.innertube.models.SongItem) {
        val listed = "${YouTubeBackend.TRACK_PREFIX}$video"
        for (index in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(index)
            if (item.mediaId != listed) continue
            val metadata = item.mediaMetadata.buildUpon()
                .setTitle(song.title)
                .setArtist(song.artists.joinToString(", ") { it.name })
                .setAlbumTitle(song.album?.name ?: item.mediaMetadata.albumTitle)
                .setArtworkUri(android.net.Uri.parse(song.thumbnail.atSize(COVER_SIZE)))
                .build()
            player.replaceMediaItem(
                index,
                item.buildUpon()
                    .setMediaId("${YouTubeBackend.TRACK_PREFIX}${song.id}")
                    .setMediaMetadata(metadata)
                    .build(),
            )
        }
    }

    /** Temporary: chasing a stall where the position stops with the sink idle. */
    private object Diagnostics : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onAudioUnderrun(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long,
        ) {
            android.util.Log.w(TAG, "underrun size=$bufferSize sinceFeed=${elapsedSinceLastFeedMs}ms")
        }

        override fun onPlaybackStateChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            state: Int,
        ) {
            android.util.Log.w(TAG, "state=$state pos=${eventTime.currentPlaybackPositionMs}")
        }

        override fun onPlayWhenReadyChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            playWhenReady: Boolean,
            reason: Int,
        ) {
            android.util.Log.w(TAG, "playWhenReady=$playWhenReady reason=$reason")
        }

        override fun onPlaybackParametersChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            parameters: androidx.media3.common.PlaybackParameters,
        ) {
            android.util.Log.w(TAG, "params speed=${parameters.speed} pitch=${parameters.pitch}")
            // Saved here as on the Spotify path (see LibrespotPlayer): never
            // saved for a YouTube song, the effects button went on reading the
            // speed of the last Spotify one, lit after "Original".
            dev.lelonio.square.playback.AudioEffects.rememberSpeedAndPitch(parameters.speed, parameters.pitch)
        }

        override fun onLoadError(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
            mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
            error: java.io.IOException,
            wasCanceled: Boolean,
        ) {
            android.util.Log.w(TAG, "load error=${error.javaClass.simpleName} canceled=$wasCanceled")
        }

        override fun onAudioSinkError(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            audioSinkError: Exception,
        ) {
            android.util.Log.e(TAG, "sink error", audioSinkError)
        }

        private const val TAG = "SquareYT"
    }

    /**
     * Renderers whose audio sink resamples in software.
     *
     * ExoPlayer would otherwise hand a non-unity speed straight to `AudioTrack`,
     * and on this hardware that track stops consuming: the session stays
     * PLAYING and its buffer keeps filling while the position stands still, so
     * the sound goes and the progress bar jumps back to where it stalled.
     * Sonic — the same resampler Media3 uses when the platform cannot oblige —
     * has no such trouble, and it is what the Spotify path already effectively
     * does through its own output.
     */
    private fun renderers(
        host: PlaybackHost,
        output: androidx.media3.exoplayer.audio.AudioOutputProvider,
    ) =
        object : androidx.media3.exoplayer.DefaultRenderersFactory(host.context) {
            // Video stays on the phone's hardware decoders: FFmpeg's are
            // software, and a 1080p picture through them falls behind and stalls.
            override fun buildVideoRenderers(
                context: android.content.Context,
                extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) = super.buildVideoRenderers(
                context,
                EXTENSION_RENDERER_MODE_OFF,
                mediaCodecSelector,
                enableDecoderFallback,
                eventHandler,
                eventListener,
                allowedVideoJoiningTimeMs,
                out,
            )

            init {
                // FFmpeg ahead of the phone's own decoders. Releasing a platform
                // audio codec while another song is starting aborts the whole
                // app on this hardware, inside MediaCodec's metrics
                // (`ubsan: sub-overflow` in updateMediametrics); a decoder of the
                // app's own has no such code to fall into. The platform ones stay
                // behind it for whatever FFmpeg cannot decode.
                setExtensionRendererMode(EXTENSION_RENDERER_MODE_PREFER)
            }

            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ) = androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(false)
                .setAudioOutputProvider(output)
                // Karaoke, ahead of Sonic. The default chain was all this sink
                // had, so the dial moved and the voice stayed: the removal is a
                // processor of this app's, and a chain that does not list it
                // does not run it. Before the stretcher, because it works on
                // what the two channels share and a stretched pair shares less.
                //
                // Speed and pitch by the app's own vocoder, as on Spotify and
                // for the phone's own files. The default chain left them to
                // Sonic, which was built for speech: on music it smears the
                // attacks and adds a metallic edge, and the same effect sounded
                // plainly worse on a YouTube song. See BungeeAudioProcessor.
                .setAudioProcessorChain(
                    // Then every stream at the mixer's rate, so a 44.1 kHz song
                    // and a 48 kHz one can be summed; see MixerRateProcessor.
                    dev.lelonio.square.playback.BungeeProcessorChain(after = arrayOf(MixerRateProcessor())),
                )
                .build()
        }
}

/**
 * Turns a `ytmusic:track:` URI into the URL the audio really lives at.
 *
 * Resolved at load time rather than when the queue is built, and this is the
 * whole reason for the indirection: a YouTube stream URL is signed and expires
 * within hours, so a queue holding resolved URLs would be a queue that stops
 * working while it sits there. The URI keeps its meaning; only the resolution
 * is perishable.
 *
 * Runs on ExoPlayer's loading thread, so blocking here is correct.
 */
@UnstableApi
private class YouTubeStreamResolver(
    private val context: android.content.Context,
) : ResolvingDataSource.Resolver {

    /** The existing anonymous lookup asked for an account. Only queue metadata is needed. */
    fun prepareNext(uri: String, expected: SignedStreamCache.Scope) {
        if (!uri.startsWith(YouTubeBackend.TRACK_PREFIX) || YouTubeVideoMode.wantsVideo(uri) ||
            dev.lelonio.square.playback.OfflineMode.active.value ||
            dev.lelonio.square.download.YouTubeDownloads.fileFor(context, uri) != null
        ) return
        val id = YouTubeBackend.videoIdOfUri(uri)
        if (!SongCounterparts.wanted(id)) SignedInStreams.prepareNext(context, id, wantsLowRate(), expected)
    }

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec = try {
        resolve(dataSpec)
    } catch (cancelled: InterruptedException) {
        throw java.io.InterruptedIOException("Playback request cancelled").apply { initCause(cancelled) }
    }

    private fun resolve(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri.toString()
        if (!uri.startsWith(YouTubeBackend.TRACK_PREFIX) && !uri.startsWith(YouTubeBackend.VIDEO_PREFIX)) {
            return dataSpec
        }
        // "#video" and "#audio" are the two halves of a video played in high
        // quality; see VideoAwareSourceFactory.
        val part = dataSpec.uri.fragment
        val base = uri.substringBefore('#')
        val video = part == null && YouTubeVideoMode.wantsVideo(base)

        // A song kept on the phone plays from the phone. Not while the video is
        // showing and there is a network to fetch it over: the file is the
        // sound alone.
        val kept = dev.lelonio.square.download.YouTubeDownloads.fileFor(context, base)
        // Never for half of a video: the picture is the official video's, and
        // its sound has to be that video's too or the two drift apart.
        if (kept != null && part == null &&
            (!video || dev.lelonio.square.playback.OfflineMode.active.value)
        ) {
            return dataSpec.withUri(android.net.Uri.fromFile(kept))
        }

        val songId = YouTubeBackend.videoIdOfUri(base)
        val kind = playbackKind(part, video)
        val lowRate = wantsLowRate()
        val started = android.os.SystemClock.elapsedRealtime()
        val cached = SignedInStreams.cached(songId, kind, lowRate)
        var route = if (cached == null) "anonymous" else "cache"
        val url = resolvePlaybackUrl(
            cached, SignedInStreams.available,
            anonymous = { resolveAnonymously(base, songId, part, video, lowRate) },
            areaUnavailable = YouTubeAvailability::checkBlocking,
            account = {
                // Preparation can start while the anonymous request is in flight.
                SignedInStreams.cached(songId, kind, lowRate)?.let {
                    route = "cache"
                    return@resolvePlaybackUrl it
                }
                route = "account"
                android.util.Log.i("SquareYT", "anonymous fallback afterMs=${android.os.SystemClock.elapsedRealtime() - started}")
                try {
                    SignedInStreams.url(context, songId, kind, lowRate, remember = part == null && !video)
                } catch (cancelled: InterruptedException) {
                    throw cancelled
                } catch (changed: PlaybackNetworkChanged) {
                    throw changed
                } catch (refused: SignedInStreams.SignInRequired) {
                    throw refused
                } catch (unavailable: YouTubeAvailability.Unavailable) {
                    android.util.Log.i("SquareYT", "Service reported area unavailable")
                    throw unavailable
                } catch (refused: Exception) {
                    android.util.Log.w("SquareYTSignedIn", "Signed-in playback failed: ${refused.javaClass.simpleName}")
                    throw SignedInStreams.Refused(songId, refused)
                }
            },
        )
        val elapsed = android.os.SystemClock.elapsedRealtime() - started
        android.util.Log.i("SquareYT", "route=$route offset=${dataSpec.position > 0} resolveMs=$elapsed")
        // Preserve the extractor's requested byte position and length.
        return dataSpec.withUri(android.net.Uri.parse(url))
    }

    private fun resolveAnonymously(base: String, songId: String, part: String?, video: Boolean, lowRate: Boolean): String {
        YouTubeStreams.ensureNewPipe()
        // A song watched rather than heard is its official video, sound and
        // all; see YouTubeStreams.watchSource. A video is already itself.
        val watching = part != null || video
        val (videoId, info) = if (watching && base.startsWith(YouTubeBackend.TRACK_PREFIX)) {
            YouTubeStreams.watchSource(songId)
        } else {
            // A music video from a list, heard: its song, found now if the list
            // did not get to it before the row was tapped; see SongCounterparts.
            val heard = if (!watching && base.startsWith(YouTubeBackend.TRACK_PREFIX) &&
                SongCounterparts.wanted(songId)
            ) {
                runCatching { SongCounterparts.findBlocking(songId) }.getOrNull()?.id
            } else {
                null
            } ?: songId
            heard to YouTubeStreams.info(heard)
        }

        // The picture alone, as sharp as is worth it on a phone: H.264 first,
        // which every phone decodes in hardware, then whatever else there is.
        if (part == PART_VIDEO) {
            val picture = info.videoOnlyStreams
                .filter { !it.content.isNullOrEmpty() && it.height in 1..MAX_VIDEO_HEIGHT }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.VideoStream> { it.height }
                        .thenByDescending { it.format == org.schabi.newpipe.extractor.MediaFormat.MPEG_4 },
                )
                .firstOrNull()?.content
                ?: info.videoStreams.filter { !it.content.isNullOrEmpty() }.maxByOrNull { it.height }?.content
                ?: error("nessun video per $videoId")
            return picture
        }

        // With the video showing, one of YouTube's muxed streams: those are the
        // only ones carrying picture and sound in a single file, and a single
        // file is what a progressive source can play. They top out at 720p,
        // which is the price of not building a DASH manifest here.
        val url = if (video && part == null) {
            info.videoStreams
                .filter { !it.content.isNullOrEmpty() }
                .maxByOrNull { it.height }
                ?.content
        } else {
            null
        }
        // Audio-only otherwise, best bitrate: a muxed stream would carry a video
        // track nobody is going to look at, over a connection that is often the
        // scarce resource. Also the fallback when a track has no muxed stream.
            // AAC before Opus, even at a lower rate: the app decodes AAC itself
            // (FFmpeg, see renderers), while Opus goes to the platform decoder,
            // whose release aborts the app on this hardware.
            //
            // At the rate the listener asked for: the highest, the lowest, or
            // the highest on Wi-Fi and the lowest on a metered connection.
            ?: info.audioStreams
                .filter { !it.content.isNullOrEmpty() }
                .sortedWith(
                    compareByDescending<org.schabi.newpipe.extractor.stream.AudioStream> {
                        it.format == org.schabi.newpipe.extractor.MediaFormat.M4A
                    }.thenBy { if (lowRate) it.averageBitrate else -it.averageBitrate },
                )
                .firstOrNull()
                ?.content
            ?: error("nessuna traccia audio per $videoId")

        return url
    }

    /** Whether the lower rate is wanted now; see PreferencesStore.youtubeQuality. */
    private fun wantsLowRate(): Boolean {
        val chosen = (context.applicationContext as? dev.lelonio.square.SquareApplication)
            ?.preferences?.youtubeQuality?.value
        return when (chosen) {
            dev.lelonio.square.data.PreferencesStore.YouTubeQuality.LOW -> true
            dev.lelonio.square.data.PreferencesStore.YouTubeQuality.HIGH -> false
            else -> context.getSystemService(android.net.ConnectivityManager::class.java)
                ?.isActiveNetworkMetered == true
        }
    }

}

/**
 * Plays a video as two sources side by side: the picture alone and the sound
 * alone. YouTube serves anything sharper than 360p only that way; the file that
 * carries both is the small one.
 *
 * Decided when the item is added, so it applies to videos (which always want
 * their picture) and to songs added while the video button is on.
 */
@UnstableApi
private class VideoAwareSourceFactory(
    private val base: DefaultMediaSourceFactory,
    dataSources: androidx.media3.datasource.DataSource.Factory,
) : androidx.media3.exoplayer.source.MediaSource.Factory by base {

    private val progressive = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dataSources)
        .setLoadErrorHandlingPolicy(YouTubeLoadPolicy)

    init {
        base.setLoadErrorHandlingPolicy(YouTubeLoadPolicy)
    }

    override fun createMediaSource(mediaItem: androidx.media3.common.MediaItem): androidx.media3.exoplayer.source.MediaSource {
        val given = mediaItem.localConfiguration?.uri?.toString() ?: return base.createMediaSource(mediaItem)
        // An item handed back with a half's address, as a merged source names
        // itself after its first half: the song is the address before the mark.
        val uri = given.substringBefore('#')
        val item = if (uri == given) mediaItem else mediaItem.buildUpon().setUri(uri).build()
        val ours = uri.startsWith(YouTubeBackend.TRACK_PREFIX) || uri.startsWith(YouTubeBackend.VIDEO_PREFIX)
        if (!ours) return base.createMediaSource(mediaItem)
        val video = YouTubeVideoMode.wantsVideo(uri)
        val made = if (!video) {
            base.createMediaSource(item)
        } else {
            fun half(part: String) = progressive.createMediaSource(
                item.buildUpon().setUri("$uri#$part").build(),
            )
            androidx.media3.exoplayer.source.MergingMediaSource(half(PART_VIDEO), half(PART_AUDIO))
        }
        return ModeBound(made, item, uri, video)
    }

    /**
     * A source that stands only for the mode it was made in.
     *
     * The video button reloads the song by putting the same item back, and the
     * player keeps the source it has for an item it can update in place: the
     * song came back as sound alone, with the picture never asked for. Refused
     * once the mode has changed, so the item is given a new source made for it.
     */
    private class ModeBound(
        source: androidx.media3.exoplayer.source.MediaSource,
        private val item: androidx.media3.common.MediaItem,
        private val uri: String,
        private val video: Boolean,
    ) : androidx.media3.exoplayer.source.WrappingMediaSource(source) {
        // The song's own item, not the first half's: a merged source answers
        // with its video half, whose address the player then hands back.
        override fun getMediaItem(): androidx.media3.common.MediaItem = item

        // And the same in what it reports as playing: the player reads the
        // item off the timeline's window, which the video half fills in.
        override fun onChildSourceInfoRefreshed(newTimeline: androidx.media3.common.Timeline) {
            if (!video) return super.onChildSourceInfoRefreshed(newTimeline)
            refreshSourceInfo(
                object : androidx.media3.exoplayer.source.ForwardingTimeline(newTimeline) {
                    override fun getWindow(
                        windowIndex: Int,
                        window: Window,
                        defaultPositionProjectionUs: Long,
                    ): Window {
                        super.getWindow(windowIndex, window, defaultPositionProjectionUs)
                        window.mediaItem = item
                        return window
                    }
                },
            )
        }

        override fun canUpdateMediaItem(mediaItem: androidx.media3.common.MediaItem): Boolean =
            YouTubeVideoMode.wantsVideo(uri) == video && super.canUpdateMediaItem(mediaItem)
    }
}

/** Past this a phone screen shows no difference, and the data plan does. */
private const val MAX_VIDEO_HEIGHT = 1080

/** NewPipe's one-time setup, shared by the player and the downloads. */
object YouTubeStreams {
    const val WATCH_URL = "https://www.youtube.com/watch?v="

    private val infos = java.util.concurrent.ConcurrentHashMap<String, StreamInfoEntry<StreamInfo>>()
    private val watched = java.util.concurrent.ConcurrentHashMap<String, StreamInfoEntry<Pair<String, StreamInfo>>>()
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** One fetch per key at a time: the two halves of a video ask at once. */
    private fun lockFor(key: String): Any = locks.computeIfAbsent(key) { Any() }

    /**
     * What YouTube says about a video, kept for a while: the two halves of a
     * video ask within milliseconds of each other, and the URLs stay good for
     * hours.
     */
    fun info(videoId: String): StreamInfo = synchronized(lockFor(videoId)) {
        val now = android.os.SystemClock.elapsedRealtime()
        val network = NetworkWatch.defaultNetworkHandle
        infos[videoId]?.onNetwork(network, now)?.let { return it }
        ensureNewPipe()
        val fresh = StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$videoId")
        if (network != null && network == NetworkWatch.defaultNetworkHandle) {
            infos[videoId] = StreamInfoEntry(now, network, fresh)
            if (infos.size > 64) infos.entries.minByOrNull { it.value.created }?.let { infos.remove(it.key) }
        }
        fresh
    }

    /**
     * What to show for a song when it is watched: its official video where
     * there is one that can be played, the song's own upload otherwise. Decided
     * once per song and kept, so the picture and the sound — asked for
     * separately — always come from the same upload. A video that answers
     * "age-restricted" cannot be watched without an account, and is passed over.
     */
    fun watchSource(songId: String): Pair<String, StreamInfo> = synchronized(lockFor("watch:$songId")) {
        val now = android.os.SystemClock.elapsedRealtime()
        val network = NetworkWatch.defaultNetworkHandle
        watched[songId]?.onNetwork(network, now)?.let { return it }
        val song = info(songId)
        val chosen = runCatching { OfficialVideos.forSong(songId, song) }.getOrNull()
            ?.let { id ->
                runCatching { id to info(id) }
                    .onFailure {
                        android.util.Log.i("SquareYTVideo", "official video $id unplayable: ${it.message}")
                        // Said under the picture, so the cover standing in for
                        // the video is not mistaken for a bug.
                        YouTubeVideoMode.markUnavailable(
                            songId,
                            if (it is org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException) {
                                YouTubeVideoMode.Unavailable.AGE_RESTRICTED
                            } else {
                                YouTubeVideoMode.Unavailable.OTHER
                            },
                        )
                    }
                    .getOrNull()
            }
            ?: (songId to song)
        if (network != null && network == NetworkWatch.defaultNetworkHandle) {
            watched[songId] = StreamInfoEntry(now, network, chosen)
            if (watched.size > 64) watched.entries.minByOrNull { it.value.created }?.let { watched.remove(it.key) }
        }
        chosen
    }

    private val prefetcher = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "SquareYTPrefetch").apply { isDaemon = true }
    }

    /** Asks ahead for what [uri] will need, so the next item starts at once. */
    @Volatile private var requested: Any? = null

    internal fun prefetch(uri: String, prepareNext: (String, SignedStreamCache.Scope) -> Unit) {
        val id = YouTubeBackend.videoIdOfUri(uri)
        val request = Any()
        val expected = SignedInStreams.playbackScope()
        requested = request
        prefetcher.execute {
            if (requested !== request || dev.lelonio.square.playback.OfflineMode.active.value ||
                expected != SignedInStreams.playbackScope()
            ) return@execute
            val failure = runCatching {
                if (uri.startsWith(YouTubeBackend.TRACK_PREFIX) && YouTubeVideoMode.wantsVideo(uri)) {
                    watchSource(id)
                } else {
                    info(id)
                }
            }.exceptionOrNull()
            if (failure != null && requested === request && SignedInStreams.needsAccount(failure)) {
                runCatching { prepareNext(uri, expected) }
            }
        }
    }

    /** Drops what is kept about [videoId], so its addresses are asked for again. */
    fun forget(videoId: String) {
        infos.remove(videoId)
        watched.remove(videoId)
    }

    @Volatile
    private var initialised = false

    /** Idempotent: several tracks resolve on the same thread pool. */
    @Synchronized
    fun ensureNewPipe() {
        if (initialised) return
        NewPipe.init(NewPipeDownloader.create(), Localization.DEFAULT)
        initialised = true
    }
}
