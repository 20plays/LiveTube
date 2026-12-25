package com.livetube.player.extractor

import android.util.Log
import com.livetube.player.util.Http
import com.livetube.player.util.UserMessageException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabExtractor
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException

/** The only place that talks to NewPipeExtractor. */
object Yt {

    const val KIND_CHANNEL = "channel"
    const val KIND_PLAYLIST = "playlist"

    private const val TAG = "LiveTube"

    fun init() {
        NewPipe.init(OkHttpDownloader, Localization.DEFAULT, ContentCountry("US"))
    }

    data class StreamRow(
        val title: String,
        val videoUrl: String,
        val thumb: String?,
        val durationSec: Long,
        val isLive: Boolean,
        val uploader: String?,
        val uploadedAt: Long?,
    )

    /** A channel or playlist with its first page of videos. */
    data class Feed(
        val id: String,
        val kind: String,
        val url: String,
        val name: String,
        val thumbnail: String?,
        val rows: List<StreamRow>,
        val nextPage: Page?,
    )

    data class NextPage(val rows: List<StreamRow>, val page: Page?)

    private val service: StreamingService get() = ServiceList.YouTube

    suspend fun fetchFeed(kind: String, url: String): Feed = extracting {
        if (kind == KIND_CHANNEL) fetchChannel(url) else fetchPlaylist(url)
    }

    suspend fun fetchNext(kind: String, id: String, url: String, page: Page): NextPage =
        extracting {
            // Neither extractor needs its own page fetched first; the Page carries the state.
            val result = if (kind == KIND_CHANNEL) {
                service.getChannelTabExtractorFromId(id, ChannelTabs.VIDEOS).getPage(page)
            } else {
                service.getPlaylistExtractor(url).getPage(page)
            }
            NextPage(result.rows(), result.nextPage)
        }

    private fun fetchChannel(url: String): Feed {
        val channel = service.getChannelExtractor(url)
        channel.fetchPage()
        val tab = channelVideosTab(url, channel.tabs.associateBy { it.contentFilters.firstOrNull() })
        val page = tab.initialPage
        return Feed(
            id = channel.id,
            kind = KIND_CHANNEL,
            url = url,
            name = channel.name,
            thumbnail = channel.avatars.bestUrl(minWidth = 160),
            rows = page.rows(),
            nextPage = page.nextPage,
        )
    }

    private fun channelVideosTab(
        url: String,
        tabs: Map<String?, org.schabi.newpipe.extractor.linkhandler.ListLinkHandler>,
    ): ChannelTabExtractor {
        val wantsStreams = url.substringBefore('?').trimEnd('/').endsWith("/streams")
        val order = if (wantsStreams) {
            listOf(ChannelTabs.LIVESTREAMS, ChannelTabs.VIDEOS)
        } else {
            listOf(ChannelTabs.VIDEOS, ChannelTabs.LIVESTREAMS)
        }
        val handler = order.firstNotNullOfOrNull { tabs[it] }
            ?: throw UserMessageException("This channel has no videos.")
        return service.getChannelTabExtractor(handler).apply { fetchPage() }
    }

    private fun fetchPlaylist(url: String): Feed {
        val playlist = service.getPlaylistExtractor(url)
        playlist.fetchPage()
        val page = playlist.initialPage
        return Feed(
            id = playlist.id,
            kind = KIND_PLAYLIST,
            url = playlist.url,
            name = playlist.name,
            thumbnail = playlist.thumbnails.bestUrl(minWidth = 320),
            rows = page.rows(),
            nextPage = page.nextPage,
        )
    }

    /** Looks up the current stream URLs of a video. Blocks; call it off the main thread. */
    fun resolveVideo(videoId: String): ResolvedVideo = translatingErrors {
        val info = StreamInfo.getInfo(service, Links.watchUrl(videoId))
        // POST_LIVE streams have just ended; YouTube still only serves them as HLS.
        val isLive = info.streamType == StreamType.LIVE_STREAM ||
            info.streamType == StreamType.AUDIO_LIVE_STREAM ||
            info.streamType == StreamType.POST_LIVE_STREAM ||
            info.streamType == StreamType.POST_LIVE_AUDIO_STREAM
        val hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() }
        if (isLive && hlsUrl == null) throw UserMessageException("This live stream isn't available.")

        ResolvedVideo(
            id = videoId,
            title = info.name,
            uploader = info.uploaderName?.takeIf { it.isNotBlank() },
            thumbnail = info.thumbnails.bestUrl(minWidth = 640),
            isLive = isLive,
            hlsUrl = hlsUrl,
            audio = info.audioStreams.filter { it.isDirect() }.originalLanguage().map { it.toTrack() },
            video = info.videoOnlyStreams.filter { it.isDirect() }.map { it.toTrack() },
            muxed = info.videoStreams.filter { it.isDirect() }.map { it.toTrack() },
        )
    }

    private fun org.schabi.newpipe.extractor.stream.Stream.isDirect() =
        isUrl && deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP

    private fun List<AudioStream>.originalLanguage(): List<AudioStream> =
        filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
            .ifEmpty { filter { it.audioTrackType != AudioTrackType.DUBBED } }

    private fun AudioStream.toTrack() = Track(
        key = "a:$itag:${audioTrackId.orEmpty()}",
        url = content,
        mp4 = format?.suffix == "m4a",
        codec = codec.orEmpty(),
        bitrate = maxOf(averageBitrate, bitrate / 1000),
    )

    private fun VideoStream.toTrack() = Track(
        key = "v:$itag",
        url = content,
        mp4 = format?.suffix == "mp4",
        codec = codec.orEmpty(),
        height = height.takeIf { it > 0 } ?: getResolution().takeWhile(Char::isDigit).toIntOrNull() ?: 0,
        bitrate = bitrate,
    )

    private fun InfoItemsPage<out InfoItem>.rows(): List<StreamRow> =
        items.filterIsInstance<StreamInfoItem>().map {
            StreamRow(
                title = it.name,
                videoUrl = it.url,
                thumb = it.thumbnails.bestUrl(minWidth = 320),
                durationSec = it.duration,
                isLive = it.streamType == StreamType.LIVE_STREAM,
                uploader = it.uploaderName?.takeIf(String::isNotBlank),
                uploadedAt = it.uploadDate?.instant?.toEpochMilli(),
            )
        }

    /** The smallest image that is at least [minWidth] wide, else the largest available. */
    private fun List<Image>.bestUrl(minWidth: Int): String? =
        (filter { it.width >= minWidth }.minByOrNull { it.width } ?: maxByOrNull { it.width })?.url

    private suspend fun <T> extracting(block: () -> T): T =
        withContext(Dispatchers.IO) { translatingErrors(block) }

    private fun <T> translatingErrors(block: () -> T): T =
        try {
            block()
        } catch (e: UserMessageException) {
            throw e
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Extraction failed", e)
            throw UserMessageException(messageFor(e), e)
        }

    private fun messageFor(e: Exception): String = when (e) {
        is SignInConfirmNotBotException, is ReCaptchaException ->
            "YouTube is limiting this network. Wait a while or switch networks."
        is AgeRestrictedContentException -> "This video is age-restricted."
        is GeographicRestrictionException -> "This video isn't available in your country."
        is PrivateContentException -> "This video is private."
        is PaidContentException, is YoutubeMusicPremiumContentException ->
            "This video is only for paying members."
        is ContentNotAvailableException -> "This isn't available on YouTube."
        else -> "Couldn't read this from YouTube. LiveTube may need an update."
    }

    private object OkHttpDownloader : Downloader() {
        override fun execute(
            request: org.schabi.newpipe.extractor.downloader.Request,
        ): Response {
            val builder = Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .header("User-Agent", Http.USER_AGENT)
            // The extractor imitates several YouTube clients, so its own headers (User-Agent
            // included) have to win over the default above.
            request.headers().forEach { (name, values) ->
                builder.removeHeader(name)
                values.forEach { builder.addHeader(name, it) }
            }
            return Http.client.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) {
                    throw ReCaptchaException("Too many requests", request.url())
                }
                Response(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    response.body?.string().orEmpty(),
                    response.request.url.toString(),
                )
            }
        }
    }
}
