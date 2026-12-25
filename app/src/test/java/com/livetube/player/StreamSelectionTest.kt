package com.livetube.player

import com.livetube.player.extractor.ResolvedVideo
import com.livetube.player.extractor.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamSelectionTest {

    private fun h264(height: Int) = Track("h$height", "", mp4 = true, "avc1.64", height)
    private fun av1(height: Int) = Track("a$height", "", mp4 = true, "av01.0", height)
    private fun vp9(height: Int) = Track("v$height", "", mp4 = false, "vp9", height)

    private fun video(vararg tracks: Track, audio: List<Track> = emptyList()) =
        testVideo(audio = audio, video = tracks.toList())

    @Test
    fun `picks the sharpest within the limit, preferring H264`() {
        val v = video(vp9(1080), h264(1080), av1(720), vp9(720), h264(720), h264(360))
        assertEquals("h720", v.bestVideo(720)?.key)
        assertEquals("h1080", v.bestVideo(1080)?.key)
    }

    @Test
    fun `sharper beats H264`() =
        assertEquals("v720", video(h264(480), vp9(720)).bestVideo(720)?.key)

    @Test
    fun `everything over the limit gives the smallest`() =
        assertEquals("h480", video(vp9(480), h264(480), vp9(720)).bestVideo(360)?.key)

    @Test
    fun `downloads only use what fits in an MP4 without converting`() {
        assertEquals("h480", video(vp9(720), av1(720), h264(480)).bestVideo(720, h264Only = true)?.key)
        assertNull(video(vp9(720)).bestVideo(720, h264Only = true))
        val audio = listOf(
            Track("opus", "", mp4 = false, bitrate = 160),
            Track("aac", "", mp4 = true, bitrate = 128),
            Track("aac-low", "", mp4 = true, bitrate = 48),
        )
        assertEquals("opus", video(audio = audio).bestAudio()?.key)
        assertEquals("aac", video(audio = audio).bestAudio(mp4Only = true)?.key)
    }
}

fun testVideo(
    id: String = "abcdefghijk",
    audio: List<Track> = emptyList(),
    video: List<Track> = emptyList(),
    isLive: Boolean = false,
) = ResolvedVideo(id, "Title", null, null, isLive, null, audio, video, muxed = emptyList())
