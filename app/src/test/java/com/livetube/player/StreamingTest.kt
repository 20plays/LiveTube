package com.livetube.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.livetube.player.download.TrackDownloader
import com.livetube.player.extractor.ResolvedVideo
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.extractor.Track
import com.livetube.player.playback.ChunkedDataSource
import com.livetube.player.playback.LiveStatusChangedException
import com.livetube.player.playback.TrackSource
import com.livetube.player.playback.UnplayableException
import com.livetube.player.util.UserMessageException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

/** Playback and downloads against a server that expires URLs the way YouTube does. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
class StreamingTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = Random(1).nextBytes(1_050)
    private val server = MockWebServer()
    private val client = OkHttpClient()

    /** URLs carry the lookup that produced them; only ones from [validFrom] on are accepted. */
    @Volatile
    private var validFrom = 1
    private var expireAfterRequests = Int.MAX_VALUE
    private var lookUps = 0
    private val ranges = mutableListOf<String>()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val lookUp = request.path!!.trim('/').substringBefore('/').toInt()
                if (lookUp < validFrom) return MockResponse().setResponseCode(403)
                val range = request.getHeader("Range")!!.removePrefix("bytes=")
                ranges += range
                if (ranges.size == expireAfterRequests) validFrom++
                val from = range.substringBefore('-').toInt()
                val to = minOf(range.substringAfter('-').toInt(), content.size - 1)
                return MockResponse()
                    .setResponseCode(206)
                    .setHeader("Content-Range", "bytes $from-$to/${content.size}")
                    .setBody(Buffer().write(content, from, to - from + 1))
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private val resolver = StreamResolver(now = { 0L }) { id ->
        lookUps++
        testVideo(id, audio = listOf(track("best", 128), track("other", 64)))
    }

    private fun track(key: String, bitrate: Int) =
        Track(key, server.url("/$lookUps/$key").toString(), mp4 = true, bitrate = bitrate)

    private fun source(pick: (ResolvedVideo) -> Track? = { it.bestAudio() }) =
        TrackSource("abcdefghijk", resolver, pick)

    private fun dataSource(source: TrackSource = source()) =
        ChunkedDataSource(OkHttpDataSource.Factory(client).createDataSource(), source, chunkSize = 100)

    private fun spec(position: Long = 0, length: Long = C.LENGTH_UNSET.toLong()) =
        DataSpec.Builder().setUri(Uri.EMPTY).setPosition(position).setLength(length).build()

    private fun ChunkedDataSource.readAll(): ByteArray {
        val out = Buffer()
        val buffer = ByteArray(64)
        while (true) {
            val count = read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) break
            out.write(buffer, 0, count)
        }
        close()
        return out.readByteArray()
    }

    @Test
    fun `reads the whole file in chunks and reports its size`() {
        val data = dataSource()
        assertEquals(content.size.toLong(), data.open(spec()))
        assertArrayEquals(content, data.readAll())
        assertEquals("0-99", ranges.first())
        assertEquals("1000-1049", ranges.last())
        assertEquals(11, ranges.size)
    }

    @Test
    fun `reads part of the file`() {
        val data = dataSource()
        assertEquals(230L, data.open(spec(position = 500, length = 230)))
        assertArrayEquals(content.copyOfRange(500, 730), data.readAll())
        assertEquals(listOf("500-599", "600-699", "700-729"), ranges)
    }

    @Test
    fun `carries on with a new URL when the old one is rejected midway`() {
        expireAfterRequests = 4
        val data = dataSource()
        data.open(spec())
        assertArrayEquals(content, data.readAll())
        assertEquals(2, lookUps)
    }

    @Test
    fun `gives up when the new URL is rejected too`() {
        validFrom = 99
        val error = assertThrows(HttpDataSource.InvalidResponseCodeException::class.java) {
            dataSource().open(spec())
        }
        assertEquals(403, error.responseCode)
        assertEquals(2, lookUps)
    }

    @Test
    fun `audio and video failing together only look the video up once`() {
        val first = source()
        val second = source()
        first.url()
        second.url()
        assertEquals(first.refreshedUrl(), second.refreshedUrl())
        assertEquals(2, lookUps)
    }

    @Test
    fun `sticks to the same track when the preferred one changes`() {
        var wanted = "other"
        val source = source { video -> video.audio.first { it.key == wanted } }
        assertEquals("other", source.url().substringAfterLast('/'))
        wanted = "best"
        assertEquals("other", source.refreshedUrl().substringAfterLast('/'))
    }

    @Test
    fun `explains why a video can't be played`() {
        val failing = StreamResolver(now = { 0L }) { throw UserMessageException("Private") }
        val error = assertThrows(UnplayableException::class.java) {
            TrackSource("abcdefghijk", failing) { null }.url()
        }
        assertEquals("Private", error.message)
        val live = StreamResolver(now = { 0L }) { testVideo(isLive = true) }
        assertThrows(LiveStatusChangedException::class.java) {
            TrackSource("abcdefghijk", live) { null }.url()
        }
    }

    @Test
    fun `lookups are reused until they get old`() {
        var now = 0L
        var count = 0
        val resolver = StreamResolver(now = { now }) { count++; testVideo(it) }
        resolver.resolve("a")
        resolver.resolve("a")
        assertEquals(1, count)
        now += 4 * 60 * 60 * 1000
        resolver.resolve("a")
        assertEquals(2, count)
    }

    @Test
    fun `downloads the whole file across an expired URL`() = runBlocking {
        expireAfterRequests = 3
        val file = folder.newFile()
        var last = 0L to 0L
        TrackDownloader(client, chunkSize = 100, retryDelayMs = 0)
            .download(source(), file) { saved, total -> last = saved to total }
        assertArrayEquals(content, file.readBytes())
        assertEquals(content.size.toLong() to content.size.toLong(), last)
        assertEquals(2, lookUps)
    }
}
