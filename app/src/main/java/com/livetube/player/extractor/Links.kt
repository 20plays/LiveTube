package com.livetube.player.extractor

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.ServiceList

/** Something the user pasted or shared that LiveTube knows how to open. */
sealed interface Link {
    /** A single video. [playlistUrl] is set when it was copied from inside a playlist. */
    data class Video(val id: String, val playlistUrl: String? = null) : Link
    data class Playlist(val url: String) : Link
    data class Channel(val url: String) : Link

    /** Any other web address, assumed to point straight at an audio or video file. */
    data class Media(val url: String) : Link
}

object Links {

    private val URL_IN_TEXT = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val VIDEO_ID = Regex("""[A-Za-z0-9_-]{11}""")
    private val VIDEO_PATHS = setOf("shorts", "live", "embed", "v")

    fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"

    /** The video ID in a YouTube address, or null if there isn't one. */
    fun videoId(url: String): String? = (parse(url) as? Link.Video)?.id

    /** Understands bare links ("youtu.be/…") as well as links inside shared text. */
    fun parse(text: String): Link? {
        val raw = URL_IN_TEXT.find(text)?.value?.trimEnd('.', ',', ')', '"', '\'', '>')
            ?: text.trim().takeIf { ' ' !in it && '.' in it }?.let { "https://$it" }
            ?: return null
        val url = raw.toHttpUrlOrNull() ?: return null
        if (!url.isYouTube()) {
            return if (url.encodedPath.length > 1) Link.Media(url.toString()) else null
        }

        val listId = url.queryParameter("list")?.takeIf { it.isNotBlank() }
        val playlistUrl = listId?.let { "https://www.youtube.com/playlist?list=$it" }
        url.videoId()?.let { id ->
            // "RD" lists are auto-generated endless mixes; they can't be saved.
            return Link.Video(id, playlistUrl.takeUnless { listId.orEmpty().startsWith("RD") })
        }
        if (playlistUrl != null) return Link.Playlist(playlistUrl)

        val isChannel = runCatching {
            ServiceList.YouTube.channelLHFactory.acceptUrl(url.toString())
        }.getOrDefault(false)
        return if (isChannel) Link.Channel(url.toString()) else null
    }

    private fun HttpUrl.isYouTube() =
        host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")

    private fun HttpUrl.videoId(): String? {
        val segments = pathSegments
        val candidate = when {
            host == "youtu.be" -> segments.firstOrNull()
            segments.firstOrNull() in VIDEO_PATHS -> segments.getOrNull(1)
            segments.firstOrNull() == "watch" -> queryParameter("v")
            else -> null
        }
        return candidate?.takeIf { VIDEO_ID.matches(it) }
    }
}
