package com.livetube.player

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.data.LibraryItemEntity
import com.livetube.player.extractor.Link
import com.livetube.player.ui.AddLinkDialog
import com.livetube.player.ui.DetailScreen
import com.livetube.player.ui.DetailState
import com.livetube.player.ui.LibraryScreen
import com.livetube.player.ui.theme.LiveTubeTheme
import com.livetube.player.util.UserMessageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UiTest {

    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<Link>()
    private var dismissed = false

    private fun showAddLink(text: String = "", onOpen: suspend (Link) -> Unit = { opened += it }) =
        compose.setContent {
            LiveTubeTheme { AddLinkDialog(text, onOpen, onDismiss = { dismissed = true }) }
        }

    @Test
    fun `a channel link is saved`() {
        showAddLink()
        compose.onNode(hasSetTextAction()).performTextInput("https://www.youtube.com/@lexfridman")
        compose.onNodeWithText("Save to library").performClick()
        compose.waitForIdle()
        assertEquals(listOf<Link>(Link.Channel("https://www.youtube.com/@lexfridman")), opened)
        assertTrue(dismissed)
    }

    @Test
    fun `a video inside a playlist offers both`() {
        showAddLink("https://www.youtube.com/watch?v=Ghu6Od2nCuA&list=PL123")
        compose.onNodeWithText("Play video").assertIsDisplayed()
        compose.onNodeWithText("Save playlist").performClick()
        compose.waitForIdle()
        assertEquals(
            listOf<Link>(Link.Playlist("https://www.youtube.com/playlist?list=PL123")),
            opened,
        )
    }

    @Test
    fun `a failure is explained and the dialog stays open`() {
        showAddLink("https://youtu.be/Ghu6Od2nCuA") { throw UserMessageException("This video is private.") }
        compose.onNodeWithText("Play").performClick()
        compose.onNodeWithText("This video is private.").assertIsDisplayed()
        assertFalse(dismissed)
    }

    @Test
    fun `an empty library explains what to do`() {
        compose.setContent {
            LiveTubeTheme { LibraryScreen(emptyList(), false, SnackbarHostState(), {}, {}, {}, {}) }
        }
        compose.onNodeWithText("Your library is empty").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add link").assertIsDisplayed()
    }

    private fun showDetail(
        streams: List<CachedStreamEntity>,
        onLoadMore: () -> Unit = {},
        onRemove: () -> Unit = {},
    ) = compose.setContent {
        val item = LibraryItemEntity("UC1", "channel", "", "A channel", null, "more", 0)
        LiveTubeTheme {
            DetailScreen(
                state = DetailState(item, streams),
                playingUrl = null,
                snackbar = SnackbarHostState(),
                onBack = {},
                onRefresh = {},
                onLoadMore = onLoadMore,
                onLoadAll = {},
                onRemove = onRemove,
                onPlay = {},
                onDownload = { _, _ -> },
            )
        }
    }

    @Test
    fun `reaching the end of the list loads the next page`() {
        var loads = 0
        showDetail(
            listOf(CachedStreamEntity("UC1", 0, "Episode", "url", null, 60, false)),
            onLoadMore = { loads++ },
        )
        compose.onNodeWithText("Episode").assertIsDisplayed()
        assertTrue(loads > 0)
    }

    @Test
    fun `removing asks first`() {
        var removed = false
        showDetail(emptyList(), onRemove = { removed = true })
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Remove from library").performClick()
        assertFalse(removed)
        compose.onNodeWithText("Remove").performClick()
        assertTrue(removed)
    }
}
