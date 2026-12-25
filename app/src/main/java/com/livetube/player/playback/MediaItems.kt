package com.livetube.player.playback

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.livetube.player.extractor.Links

/** What the UI asks to have played. [url] is a YouTube watch address or a direct media address. */
data class Playable(
    val url: String,
    val title: String,
    val uploader: String? = null,
    val thumbnail: String? = null,
    val isLive: Boolean = false,
)

private const val EXTRA_LIVE = "live"
private const val YOUTUBE_SCHEME = "livetube"

fun Playable.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(url)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(uploader)
            .setArtworkUri(thumbnail?.toUri())
            .setExtras(Bundle().apply { putBoolean(EXTRA_LIVE, isLive) })
            .build(),
    )
    .build()

val MediaItem.isLiveStream: Boolean
    get() = mediaMetadata.extras?.getBoolean(EXTRA_LIVE) == true

fun MediaItem.withLive(isLive: Boolean): MediaItem = buildUpon()
    .setMediaMetadata(
        mediaMetadata.buildUpon()
            .setExtras(Bundle().apply { putBoolean(EXTRA_LIVE, isLive) })
            .build(),
    )
    .build()

/**
 * Items reach the service without a URI (Media3 strips it), so it's rebuilt from the media ID.
 * YouTube videos get a private "livetube:VIDEO_ID" URI that is only resolved when they're loaded.
 */
fun MediaItem.withPlayableUri(): MediaItem {
    val videoId = Links.videoId(mediaId)
    val uri = if (videoId != null) Uri.fromParts(YOUTUBE_SCHEME, videoId, null) else mediaId.toUri()
    return buildUpon().setUri(uri).build()
}

val Uri.youTubeId: String?
    get() = schemeSpecificPart.takeIf { scheme == YOUTUBE_SCHEME }
