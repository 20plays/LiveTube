package com.livetube.player.ui

import android.content.res.Configuration
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import com.livetube.player.R
import com.livetube.player.util.Settings
import com.livetube.player.util.formatDuration
import kotlinx.coroutines.delay
import java.text.DecimalFormat

data class PlaybackPosition(val positionMs: Long = 0, val durationMs: Long = 0) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Follows the player's position while the app is on screen. */
@Composable
fun rememberPlaybackPosition(player: Player?): State<PlaybackPosition> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(PlaybackPosition(), player, lifecycle) {
        if (player == null) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = PlaybackPosition(
                    player.currentPosition.coerceAtLeast(0),
                    player.duration.takeIf { it != C.TIME_UNSET } ?: 0,
                )
                delay(250)
            }
        }
    }
}

/** Everything the player UI can ask for. */
interface PlayerActions {
    fun togglePlay()
    fun seekTo(positionMs: Long)
    fun seekBack()
    fun seekForward()
    fun next()
    fun previous()
    fun stop()
    fun setSpeed(speed: Float)
    fun setAudioOnly(value: Boolean)
    fun setAutoNext(value: Boolean)
    fun setSleepTimer(minutes: Int?)
}

@Composable
fun MiniPlayer(
    state: PlayerState,
    position: PlaybackPosition,
    actions: PlayerActions,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Column {
            LinearProgressIndicator(
                progress = { position.fraction },
                modifier = Modifier.fillMaxWidth(),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Row(
                Modifier
                    .clickable(onClickLabel = stringResource(R.string.player_open), onClick = onExpand)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Thumbnail(
                    state.artwork,
                    MaterialTheme.shapes.small,
                    Modifier.size(48.dp),
                    placeholder = R.drawable.ic_headphones,
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        state.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = state.error ?: state.uploader
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.error != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.isLoading) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    }
                } else {
                    AppIconButton(
                        if (state.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play,
                        stringResource(if (state.wantsToPlay) R.string.pause else R.string.play),
                        actions::togglePlay,
                    )
                }
                AppIconButton(R.drawable.ic_close, stringResource(R.string.stop), actions::stop)
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerState,
    position: PlaybackPosition,
    settings: Settings,
    sleepTimerEndsAt: Long?,
    player: Player?,
    actions: PlayerActions,
    snackbar: SnackbarHostState,
    onCollapse: () -> Unit,
    onFullscreen: () -> Unit,
    onDownload: (audioOnly: Boolean) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    AppIconButton(
                        R.drawable.ic_expand_more,
                        stringResource(R.string.player_close),
                        onCollapse,
                    )
                },
                actions = {
                    if (state.videoId != null && !state.isLive) DownloadMenu(onDownload)
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val picture: @Composable (Modifier) -> Unit = { modifier ->
            Picture(state, settings.audioOnly, player, onFullscreen, modifier)
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(
                modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Titles(state)
                SeekBar(state, position, actions::seekTo)
                TransportControls(state, actions)
                OptionChips(settings, sleepTimerEndsAt, actions)
            }
        }
        val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (sideways) {
            Row(
                Modifier.padding(padding).padding(horizontal = 24.dp).fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                picture(Modifier.weight(1f))
                controls(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(
                Modifier.padding(padding).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                picture(Modifier.widthIn(max = 640.dp).padding(horizontal = 24.dp))
                controls(Modifier.widthIn(max = 640.dp).padding(horizontal = 24.dp).weight(1f))
            }
        }
    }
}

@Composable
private fun DownloadMenu(onDownload: (audioOnly: Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppIconButton(
            R.drawable.ic_download,
            stringResource(R.string.download),
            onClick = { open = true },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            listOf(true to R.string.download_audio, false to R.string.download_video)
                .forEach { (audioOnly, label) ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            open = false
                            onDownload(audioOnly)
                        },
                    )
                }
        }
    }
}

/** The video, or its thumbnail in audio-only mode and while the video is still loading. */
@Composable
private fun Picture(
    state: PlayerState,
    audioOnly: Boolean,
    player: Player?,
    onFullscreen: () -> Unit,
    modifier: Modifier,
) {
    val hasVideo = !audioOnly && state.videoAspectRatio != null
    Box(
        modifier.fillMaxWidth().aspectRatio(16f / 9).clip(MaterialTheme.shapes.large)
            .background(if (hasVideo) Color.Black else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        if (!audioOnly && player != null) VideoSurface(player, state.videoAspectRatio)
        if (!hasVideo) {
            Thumbnail(
                state.artwork,
                MaterialTheme.shapes.large,
                Modifier.fillMaxSize(),
                placeholder = R.drawable.ic_headphones,
            )
        } else {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                AppIconButton(
                    R.drawable.ic_fullscreen,
                    stringResource(R.string.fullscreen),
                    onFullscreen,
                    Modifier.align(Alignment.BottomEnd),
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(player: Player, aspectRatio: Float?) {
    PlayerSurface(player, Modifier.aspectRatio(aspectRatio ?: (16f / 9)))
}

@Composable
private fun Titles(state: PlayerState) {
    Column(
        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            state.title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        state.uploader?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.error?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun SeekBar(state: PlayerState, position: PlaybackPosition, onSeek: (Long) -> Unit) {
    if (state.isLive) {
        Text(
            stringResource(R.string.live),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onError,
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.error)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
        return
    }
    var dragging by remember { mutableStateOf(false) }
    val slider = rememberSliderState()
    // Follow playback, except while the user is choosing a new position.
    LaunchedEffect(position, dragging) { if (!dragging) slider.value = position.fraction }
    val label = stringResource(R.string.playback_position)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            state = slider,
            onValueChange = {
                dragging = true
                slider.value = it
            },
            onValueChangeFinished = {
                onSeek((slider.value * position.durationMs).toLong())
                dragging = false
            },
            enabled = position.durationMs > 0,
            modifier = Modifier.semantics { contentDescription = label },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val style = MaterialTheme.typography.labelMedium
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            val shownMs = if (dragging) {
                (slider.value * position.durationMs).toLong()
            } else {
                position.positionMs
            }
            Text(formatDuration(shownMs / 1000), style = style, color = color)
            if (position.durationMs > 0) {
                Text(formatDuration(position.durationMs / 1000), style = style, color = color)
            }
        }
    }
}

@Composable
private fun TransportControls(
    state: PlayerState,
    actions: PlayerActions,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconButton(
            R.drawable.ic_skip_previous,
            stringResource(R.string.previous),
            actions::previous,
        )
        AppIconButton(
            R.drawable.ic_replay_10,
            stringResource(R.string.back_10),
            actions::seekBack,
        )
        PlayButton(state, actions::togglePlay)
        AppIconButton(
            R.drawable.ic_forward_30,
            stringResource(R.string.forward_30),
            actions::seekForward,
        )
        AppIconButton(
            R.drawable.ic_skip_next,
            stringResource(R.string.next),
            actions::next,
            enabled = state.hasNext,
        )
    }
}

@Composable
private fun PlayButton(state: PlayerState, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton(onClick, Modifier.size(72.dp)) {
            AppIcon(
                if (state.wantsToPlay) R.drawable.ic_pause else R.drawable.ic_play,
                stringResource(if (state.wantsToPlay) R.string.pause else R.string.play),
                Modifier.size(36.dp),
            )
        }
        if (state.isLoading) CircularProgressIndicator(Modifier.size(84.dp))
    }
}

@Composable
private fun OptionChips(settings: Settings, sleepTimerEndsAt: Long?, actions: PlayerActions) {
    FlowRow(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        FilterChip(
            selected = settings.audioOnly,
            onClick = { actions.setAudioOnly(!settings.audioOnly) },
            label = { Text(stringResource(R.string.audio_only)) },
            leadingIcon = { AppIcon(R.drawable.ic_headphones, null, Modifier.size(18.dp)) },
        )
        FilterChip(
            selected = settings.autoNext,
            onClick = { actions.setAutoNext(!settings.autoNext) },
            label = { Text(stringResource(R.string.auto_next)) },
            leadingIcon = { AppIcon(R.drawable.ic_playlist, null, Modifier.size(18.dp)) },
        )
        MenuChip(
            icon = R.drawable.ic_speed,
            label = speedLabel(settings.speed),
            description = stringResource(R.string.speed),
            selected = settings.speed != 1f,
            options = SPEEDS.map { speed -> speedLabel(speed) to { actions.setSpeed(speed) } },
        )
        SleepTimerChip(sleepTimerEndsAt, actions::setSleepTimer)
    }
}

@Composable
private fun SleepTimerChip(endsAt: Long?, onSet: (Int?) -> Unit) {
    val minutesLeft by produceState<Int?>(null, endsAt) {
        while (endsAt != null) {
            // Rounded up, so it never says 0 while still counting down.
            value = ((endsAt - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt()
            delay(5_000)
        }
        value = null
    }
    val off = stringResource(R.string.sleep_timer_off) to { onSet(null) }
    val times = SLEEP_MINUTES.map { minutes ->
        stringResource(R.string.sleep_timer_minutes, minutes) to { onSet(minutes) }
    }
    MenuChip(
        icon = R.drawable.ic_bedtime,
        label = minutesLeft?.let { stringResource(R.string.sleep_timer_remaining, it) }
            ?: stringResource(R.string.sleep_timer),
        description = stringResource(R.string.sleep_timer),
        selected = endsAt != null,
        options = if (endsAt != null) listOf(off) + times else times,
    )
}

@Composable
private fun MenuChip(
    icon: Int,
    label: String,
    description: String,
    selected: Boolean,
    options: List<Pair<String, () -> Unit>>,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { open = true },
            label = { Text(label) },
            leadingIcon = { AppIcon(icon, description, Modifier.size(18.dp)) },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { (text, action) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)
private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

private fun speedLabel(speed: Float) = DecimalFormat("0.##").format(speed) + "×"

/** Video filling the screen. Tapping shows the controls, which hide again after a moment. */
@Composable
fun FullscreenVideo(
    state: PlayerState,
    position: PlaybackPosition,
    player: Player,
    actions: PlayerActions,
    onExit: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    val counting = remember(actions) { CountingActions(actions) { interactions++ } }
    LaunchedEffect(controlsVisible, interactions, state.wantsToPlay) {
        if (controlsVisible && state.wantsToPlay) {
            delay(3_500)
            controlsVisible = false
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { controlsVisible = !controlsVisible },
        contentAlignment = Alignment.Center,
    ) {
        VideoSurface(player, state.videoAspectRatio)
        if (state.isLoading && !controlsVisible) CircularProgressIndicator()
        if (controlsVisible) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .safeDrawingPadding()
                        .padding(PaddingValues(horizontal = 24.dp, vertical = 8.dp)),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            state.error ?: state.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.weight(1f),
                        )
                        AppIconButton(
                            R.drawable.ic_fullscreen_exit,
                            stringResource(R.string.exit_fullscreen),
                            onExit,
                        )
                    }
                    TransportControls(state, counting, Modifier.widthIn(max = 480.dp))
                    SeekBar(state, position, counting::seekTo)
                }
            }
        }
    }
}

/** Restarts the hide countdown whenever a control is used. */
private class CountingActions(
    private val actions: PlayerActions,
    private val onUse: () -> Unit,
) : PlayerActions by actions {
    override fun togglePlay() = actions.togglePlay().also { onUse() }
    override fun seekTo(positionMs: Long) = actions.seekTo(positionMs).also { onUse() }
    override fun seekBack() = actions.seekBack().also { onUse() }
    override fun seekForward() = actions.seekForward().also { onUse() }
    override fun next() = actions.next().also { onUse() }
    override fun previous() = actions.previous().also { onUse() }
}
