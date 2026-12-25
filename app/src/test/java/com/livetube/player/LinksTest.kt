package com.livetube.player

import com.livetube.player.extractor.Link
import com.livetube.player.extractor.Links
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinksTest {

    private val id = "Ghu6Od2nCuA"

    @Test
    fun `every form of video address gives the video`() {
        listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://m.youtube.com/watch?v=$id&t=42s",
            "https://youtu.be/$id?si=abc",
            "youtu.be/$id",
            "https://www.youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id?feature=share",
            "https://music.youtube.com/watch?v=$id",
            "Have a listen: https://youtu.be/$id.",
        ).forEach { assertEquals(it, Link.Video(id), Links.parse(it)) }
    }

    @Test
    fun `a video copied from a playlist keeps both`() {
        assertEquals(
            Link.Video(id, "https://www.youtube.com/playlist?list=PL123"),
            Links.parse("https://www.youtube.com/watch?v=$id&list=PL123&index=4"),
        )
    }

    @Test
    fun `an auto-generated mix is only a video`() {
        assertEquals(Link.Video(id), Links.parse("https://www.youtube.com/watch?v=$id&list=RD$id"))
    }

    @Test
    fun `playlists and channels`() {
        assertEquals(
            Link.Playlist("https://www.youtube.com/playlist?list=PL123"),
            Links.parse("https://music.youtube.com/playlist?list=PL123&si=x"),
        )
        assertEquals(
            Link.Channel("https://www.youtube.com/@lexfridman"),
            Links.parse("youtube.com/@lexfridman".let { "https://www.$it" }),
        )
        assertEquals(
            Link.Channel("https://www.youtube.com/channel/UCSHZKyawb77ixDdsGog4iWA/videos"),
            Links.parse("https://www.youtube.com/channel/UCSHZKyawb77ixDdsGog4iWA/videos"),
        )
    }

    @Test
    fun `other addresses are media files`() {
        assertEquals(
            Link.Media("https://example.com/episode.mp3?x=1"),
            Links.parse("https://example.com/episode.mp3?x=1"),
        )
    }

    @Test
    fun `lookalike hosts are not YouTube`() {
        assertEquals(
            Link.Media("https://notyoutube.com/watch?v=$id"),
            Links.parse("https://notyoutube.com/watch?v=$id"),
        )
    }

    @Test
    fun `nothing useful`() {
        listOf("", "hello there", "https://www.youtube.com/", "https://example.com")
            .forEach { assertNull(it, Links.parse(it)) }
    }
}
