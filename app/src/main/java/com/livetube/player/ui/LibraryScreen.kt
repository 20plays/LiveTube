package com.livetube.player.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livetube.player.R
import com.livetube.player.data.LibraryRow
import com.livetube.player.extractor.Yt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    items: List<LibraryRow>?,
    refreshing: Boolean,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onOpen: (LibraryRow) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    AppIconButton(R.drawable.ic_settings, stringResource(R.string.settings), onSettings)
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.add_link)) },
                // The button hides its text from screen readers, so the icon has to carry the label.
                icon = { AppIcon(R.drawable.ic_add, stringResource(R.string.add_link)) },
                onClick = onAdd,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            when {
                items == null -> Unit
                items.isEmpty() -> Box(
                    // Scrollable so that it doesn't get cut off on small or sideways screens.
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyMessage(
                        R.drawable.ic_headphones,
                        stringResource(R.string.empty_library_title),
                        body = stringResource(R.string.empty_library_body),
                    )
                }
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 88.dp), // room for the button
                ) {
                    items(items, key = { it.item.id }) { row ->
                        LibraryListItem(row, { onOpen(row) }, Modifier.animateItem())
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryListItem(row: LibraryRow, onClick: () -> Unit, modifier: Modifier) {
    val isChannel = row.item.kind == Yt.KIND_CHANNEL
    val kind = stringResource(if (isChannel) R.string.channel else R.string.playlist)
    ListItem(
        onClick = onClick,
        modifier = modifier,
        leadingContent = {
            Thumbnail(
                row.item.thumbnail,
                shape = if (isChannel) CircleShape else MaterialTheme.shapes.medium,
                placeholder = if (isChannel) R.drawable.ic_video_library else R.drawable.ic_playlist,
                modifier = Modifier.size(56.dp),
            )
        },
        supportingContent = {
            Text(
                row.latestUpload?.let {
                    stringResource(R.string.library_subtitle_updated, kind, relativeDate(it))
                } ?: kind,
            )
        },
    ) {
        Text(row.item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
