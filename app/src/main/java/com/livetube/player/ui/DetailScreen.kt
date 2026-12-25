package com.livetube.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.livetube.player.R
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.data.Repo
import com.livetube.player.util.formatDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    state: DetailState,
    playingUrl: String?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onLoadAll: () -> Unit,
    onRemove: () -> Unit,
    onPlay: (CachedStreamEntity) -> Unit,
    onDownload: (CachedStreamEntity, audioOnly: Boolean) -> Unit,
) {
    var confirming by rememberSaveable { mutableStateOf<Confirm?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(state.item?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    AppIconButton(R.drawable.ic_arrow_back, stringResource(R.string.back), onBack)
                },
                actions = {
                    OverflowMenu(
                        listOfNotNull(
                            MenuAction(R.drawable.ic_queue, stringResource(R.string.load_all)) {
                                confirming = Confirm.LOAD_ALL
                            }.takeIf { state.hasMore },
                            MenuAction(R.drawable.ic_delete, stringResource(R.string.remove)) {
                                confirming = Confirm.REMOVE
                            },
                        ),
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.work == DetailState.Work.REFRESHING,
            onRefresh = onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            StreamList(state, playingUrl, onLoadMore, onPlay, onDownload)
        }
    }

    when (confirming) {
        Confirm.LOAD_ALL -> ConfirmDialog(
            title = stringResource(R.string.load_all_title),
            message = stringResource(R.string.load_all_message),
            confirm = stringResource(R.string.load_all_confirm),
            onConfirm = onLoadAll,
            onDismiss = { confirming = null },
        )
        Confirm.REMOVE -> ConfirmDialog(
            title = stringResource(R.string.remove_title, state.item?.name.orEmpty()),
            message = stringResource(R.string.remove_message),
            confirm = stringResource(R.string.remove_confirm),
            onConfirm = onRemove,
            onDismiss = { confirming = null },
        )
        null -> Unit
    }
}

private enum class Confirm { LOAD_ALL, REMOVE }

@Composable
private fun StreamList(
    state: DetailState,
    playingUrl: String?,
    onLoadMore: () -> Unit,
    onPlay: (CachedStreamEntity) -> Unit,
    onDownload: (CachedStreamEntity, Boolean) -> Unit,
) {
    val listState = rememberLazyListState()
    val nearEnd by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount > 0 && last >= layout.totalItemsCount - 5
        }
    }
    LaunchedEffect(nearEnd, state.streams.size, state.work) {
        val idle = state.work == null && !state.loadMoreFailed
        if (nearEnd && idle && state.hasMore && state.streams.isNotEmpty()) onLoadMore()
    }

    LazyColumn(Modifier.fillMaxSize(), listState, PaddingValues(bottom = 16.dp)) {
        itemsIndexed(state.streams, key = { _, stream -> stream.position }) { _, stream ->
            StreamItem(
                stream = stream,
                watched = state.progress[Repo.progressKey(stream.videoUrl)],
                isPlaying = stream.videoUrl == playingUrl,
                onPlay = { onPlay(stream) },
                onDownload = { audioOnly -> onDownload(stream, audioOnly) },
            )
        }
        if (state.item != null && state.streams.isEmpty() && state.work == null) {
            item {
                Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyMessage(R.drawable.ic_video_library, stringResource(R.string.empty_feed))
                }
            }
        }
        item(key = "footer") { ListFooter(state, onLoadMore) }
    }
}

@Composable
private fun ListFooter(state: DetailState, onRetry: () -> Unit) {
    val loading = state.work == DetailState.Work.LOADING_MORE ||
        state.work == DetailState.Work.LOADING_ALL
    if (!loading && !state.loadMoreFailed) return
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (loading) CircularProgressIndicator()
        if (state.work == DetailState.Work.LOADING_ALL) {
            Text(
                stringResource(R.string.loading_all, state.streams.size),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (state.loadMoreFailed) {
            TextButton(onRetry) { Text(stringResource(R.string.load_more_retry)) }
        }
    }
}

@Composable
private fun StreamItem(
    stream: CachedStreamEntity,
    watched: Float?,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onDownload: (audioOnly: Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isPlaying) colors.secondaryContainer else Color.Transparent)
            .clickable(onClick = onPlay)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(128.dp).aspectRatio(16f / 9).clip(MaterialTheme.shapes.medium)) {
            Thumbnail(stream.thumbnail, MaterialTheme.shapes.medium, Modifier.fillMaxSize())
            DurationBadge(stream, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            if (watched != null && watched > 0f) {
                LinearProgressIndicator(
                    progress = { watched },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(
                stream.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            stream.uploadedAt?.let {
                Text(
                    relativeDate(it),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        OverflowMenu(
            listOf(
                MenuAction(R.drawable.ic_headphones, stringResource(R.string.download_audio)) {
                    onDownload(true)
                },
                MenuAction(R.drawable.ic_download, stringResource(R.string.download_video)) {
                    onDownload(false)
                },
            ),
        )
    }
}

@Composable
private fun DurationBadge(stream: CachedStreamEntity, modifier: Modifier) {
    val text = when {
        stream.isLive -> stringResource(R.string.live)
        stream.durationSec > 0 -> formatDuration(stream.durationSec)
        else -> return
    }
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (stream.isLive) MaterialTheme.colorScheme.onError else Color.White,
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(
                if (stream.isLive) MaterialTheme.colorScheme.error else Color.Black.copy(alpha = 0.75f),
            )
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

class MenuAction(val icon: Int, val label: String, val onClick: () -> Unit)

@Composable
fun OverflowMenu(actions: List<MenuAction>) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppIconButton(
            R.drawable.ic_more_vert,
            stringResource(R.string.more_options),
            onClick = { open = true },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = { AppIcon(action.icon, null) },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
