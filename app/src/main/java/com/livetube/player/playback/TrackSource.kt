package com.livetube.player.playback

import com.livetube.player.extractor.ResolvedVideo
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.extractor.Track
import com.livetube.player.util.UserMessageException
import java.io.IOException

/** A failure that retrying the same request won't fix. */
class UnplayableException(message: String?) : IOException(message)

/** The stream turned out to be live when it was opened as a recording, or the other way round. */
class LiveStatusChangedException(val isLive: Boolean) : IOException("isLive=$isLive")

/**
 * Hands out the URL of one track of one video, and a new URL when the old one stops working.
 *
 * The first pick is remembered: byte offsets are only meaningful within one encoding, so a refresh
 * must return the same track even if the quality setting has changed since.
 */
class TrackSource(
    private val videoId: String,
    private val resolver: StreamResolver,
    private val pick: (ResolvedVideo) -> Track?,
) {
    private var current: ResolvedVideo? = null
    private var pinnedKey: String? = null

    @Synchronized
    fun url(): String = trackIn(resolving { resolver.resolve(videoId) }).url

    @Synchronized
    fun refreshedUrl(): String {
        val stale = current ?: return url()
        return trackIn(resolving { resolver.replace(stale) }).url
    }

    private fun trackIn(video: ResolvedVideo): Track {
        if (video.isLive) throw LiveStatusChangedException(isLive = true)
        current = video
        val key = pinnedKey
        val track = if (key == null) {
            pick(video)
        } else {
            (video.audio + video.video + video.muxed).firstOrNull { it.key == key }
        } ?: throw UnplayableException("No playable stream was found for this video.")
        pinnedKey = track.key
        return track
    }

    private inline fun <T> resolving(block: () -> T): T =
        try {
            block()
        } catch (e: UserMessageException) {
            throw UnplayableException(e.message)
        }
}
