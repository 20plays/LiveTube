package com.livetube.player.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.livetube.player.extractor.ResolvedVideo
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.util.Settings
import com.livetube.player.util.UserMessageException

/** Turns queue items into something ExoPlayer can load, looking up YouTube URLs on demand. */
@UnstableApi
class StreamMediaSourceFactory(
    context: Context,
    private val http: HttpDataSource.Factory,
    private val resolver: StreamResolver,
    private val settings: () -> Settings,
) : MediaSource.Factory {

    private val errorPolicy = RetryPolicy()
    private val directFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))
        .setLoadErrorHandlingPolicy(errorPolicy)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val videoId = mediaItem.localConfiguration?.uri?.youTubeId
            ?: return directFactory.createMediaSource(mediaItem)

        if (mediaItem.isLiveStream) return liveSource(mediaItem)

        val settings = settings()
        val audio = trackSource(mediaItem, videoId) { it.bestAudio() ?: it.bestMuxed(maxHeight = 0) }
        if (settings.audioOnly) return audio
        val video = trackSource(mediaItem, videoId) { it.pictureFor(settings.maxVideoHeight) }
        return MergingMediaSource(/* adjustPeriodTimeOffsets= */ true, video, audio)
    }

    /** Falls back to a combined file, whose own sound is ignored in favour of the audio track. */
    private fun ResolvedVideo.pictureFor(maxHeight: Int) =
        bestVideo(maxHeight) ?: bestMuxed(maxHeight) ?: bestAudio()

    private fun trackSource(
        item: MediaItem,
        videoId: String,
        pick: (ResolvedVideo) -> com.livetube.player.extractor.Track?,
    ): MediaSource {
        val data = ChunkedDataSource.Factory(http, TrackSource(videoId, resolver, pick))
        return ProgressiveMediaSource.Factory(data)
            .setLoadErrorHandlingPolicy(errorPolicy)
            .createMediaSource(item)
    }

    private fun liveSource(item: MediaItem): MediaSource {
        val data: DataSource.Factory = ResolvingDataSource.Factory(http) { spec ->
            val id = spec.uri.youTubeId ?: return@Factory spec
            val video = try {
                resolver.resolve(id)
            } catch (e: UserMessageException) {
                throw UnplayableException(e.message)
            }
            if (!video.isLive) throw LiveStatusChangedException(isLive = false)
            spec.withUri(android.net.Uri.parse(video.hlsUrl))
        }
        return HlsMediaSource.Factory(data)
            .setLoadErrorHandlingPolicy(errorPolicy)
            .createMediaSource(item)
    }

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this

    override fun getSupportedTypes(): IntArray = directFactory.supportedTypes

    /** Rides out short connection losses, but gives up at once when retrying is pointless. */
    private class RetryPolicy : DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount= */ 8) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (info.exception is UnplayableException || info.exception is LiveStatusChangedException) {
                C.TIME_UNSET
            } else {
                super.getRetryDelayMsFor(info)
            }
    }
}
