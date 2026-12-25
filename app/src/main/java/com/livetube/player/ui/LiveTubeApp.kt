package com.livetube.player.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.livetube.player.R
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.extractor.Link
import com.livetube.player.extractor.Links
import com.livetube.player.playback.PlaybackService
import kotlinx.coroutines.launch

@Composable
fun LiveTubeApp(
    sharedText: String?,
    onSharedTextHandled: () -> Unit,
    showPlayer: Boolean,
    onShowPlayerHandled: () -> Unit,
) {
    val playerModel: PlayerViewModel = viewModel()
    val library: LibraryViewModel = viewModel()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    val playing by playerModel.state.collectAsStateWithLifecycle()
    val player by playerModel.player.collectAsStateWithLifecycle()
    val settings by playerModel.settings.collectAsStateWithLifecycle()
    val sleepTimerEndsAt by playerModel.sleepTimerEndsAt.collectAsStateWithLifecycle()
    val position by rememberPlaybackPosition(player)

    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var addText by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            addText = sharedText
            fullscreen = false
            playerOpen = false
            onSharedTextHandled()
        }
    }
    LaunchedEffect(showPlayer) {
        if (showPlayer) {
            playerOpen = true
            onShowPlayerHandled()
        }
    }

    // Once connected, an empty queue means playback was stopped, so don't reopen by surprise later.
    val nothingPlaying = player != null && playing == null
    LaunchedEffect(nothingPlaying) {
        if (nothingPlaying) {
            playerOpen = false
            fullscreen = false
        }
    }

    val startDownload = rememberDownloadAction(
        start = { request ->
            playerModel.download(request.videoId, request.title, request.audioOnly)
            scope.launch {
                snackbar.showSnackbar(resources.getString(R.string.download_started, request.title))
            }
        },
        onDenied = {
            scope.launch { snackbar.showSnackbar(resources.getString(R.string.download_permission)) }
        },
    )

    val actions = remember(playerModel) { playerModel.asActions() }

    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                val current = playing
                Box(
                    Modifier.weight(1f).then(
                        // The mini player already keeps clear of the system navigation bar.
                        if (current != null) {
                            Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                        } else {
                            Modifier
                        },
                    ),
                ) {
                    Screens(
                        nav = nav,
                        library = library,
                        snackbar = snackbar,
                        playingUrl = current?.url,
                        onAdd = { addText = "" },
                        onSettings = { settingsOpen = true },
                        onPlay = { list, stream ->
                            playerModel.play(list, stream)
                            if (!settings.audioOnly) playerOpen = true
                        },
                        onDownload = startDownload,
                    )
                }
                AnimatedVisibility(
                    visible = current != null,
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    // Holds on to the last item so there's something to show while sliding away.
                    val shown = rememberLastNonNull(current) ?: return@AnimatedVisibility
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        MiniPlayer(
                            shown,
                            position,
                            actions,
                            onExpand = { playerOpen = true },
                            modifier = Modifier.navigationBarsPadding(),
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = playerOpen && playing != null,
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
            ) {
                val shown = rememberLastNonNull(playing) ?: return@AnimatedVisibility
                BackHandler { playerOpen = false }
                VideoVisibleEffect(!settings.audioOnly)
                PlayerScreen(
                    state = shown,
                    position = position,
                    settings = settings,
                    sleepTimerEndsAt = sleepTimerEndsAt,
                    // Only one surface at a time can show the picture.
                    player = player.takeUnless { fullscreen },
                    actions = actions,
                    snackbar = snackbar,
                    onCollapse = { playerOpen = false },
                    onFullscreen = { fullscreen = true },
                    onDownload = { audioOnly ->
                        shown.videoId?.let {
                            startDownload(DownloadRequest(it, shown.title, audioOnly))
                        }
                    },
                )
            }

            val current = playing
            val activePlayer = player
            if (fullscreen && playerOpen && current != null && activePlayer != null) {
                BackHandler { fullscreen = false }
                ImmersiveEffect()
                FullscreenVideo(
                    state = current,
                    position = position,
                    player = activePlayer,
                    actions = actions,
                    onExit = { fullscreen = false },
                )
            }
        }
    }

    addText?.let { text ->
        AddLinkDialog(
            initialText = text,
            onOpen = { link ->
                when (link) {
                    is Link.Video -> playerModel.play(link)
                    is Link.Media -> playerModel.play(link)
                    is Link.Channel -> nav.openDetail(library.add(link).id)
                    is Link.Playlist -> nav.openDetail(library.add(link).id)
                }
                if (link is Link.Video || link is Link.Media) playerOpen = true
            },
            onDismiss = { addText = null },
        )
    }

    if (settingsOpen) {
        SettingsSheet(
            settings = settings,
            onAudioOnly = playerModel::setAudioOnly,
            onAutoNext = playerModel::setAutoNext,
            onMaxVideoHeight = playerModel::setMaxVideoHeight,
            onDismiss = { settingsOpen = false },
        )
    }
}

@Composable
private fun Screens(
    nav: NavHostController,
    library: LibraryViewModel,
    snackbar: SnackbarHostState,
    playingUrl: String?,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onPlay: (
        List<CachedStreamEntity>,
        CachedStreamEntity,
    ) -> Unit,
    onDownload: (DownloadRequest) -> Unit,
) {
    NavHost(nav, startDestination = "library") {
        composable("library") {
            val items by library.items.collectAsStateWithLifecycle()
            val refreshing by library.refreshing.collectAsStateWithLifecycle()
            LaunchedEffect(library) { library.messages.collect { snackbar.showSnackbar(it) } }
            LibraryScreen(
                items = items,
                refreshing = refreshing,
                snackbar = snackbar,
                onRefresh = library::refreshAll,
                onOpen = { nav.openDetail(it.item.id) },
                onAdd = onAdd,
                onSettings = onSettings,
            )
        }
        composable("detail/{itemId}") { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            val model = viewModel { DetailViewModel(itemId) }
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(model) { model.messages.collect { snackbar.showSnackbar(it) } }
            DetailScreen(
                state = state,
                playingUrl = playingUrl,
                snackbar = snackbar,
                onBack = { nav.popBackStack("library", inclusive = false) },
                onRefresh = model::refresh,
                onLoadMore = model::loadMore,
                onLoadAll = model::loadAll,
                onRemove = {
                    library.remove(itemId)
                    nav.popBackStack("library", inclusive = false)
                },
                onPlay = { onPlay(state.streams, it) },
                onDownload = { stream, audioOnly ->
                    Links.videoId(stream.videoUrl)?.let {
                        onDownload(DownloadRequest(it, stream.title, audioOnly))
                    }
                },
            )
        }
    }
}

private fun NavHostController.openDetail(itemId: String) =
    navigate("detail/${Uri.encode(itemId)}") {
        popUpTo("library")
        launchSingleTop = true
    }

private fun PlayerViewModel.asActions() = object : PlayerActions {
    private val model = this@asActions
    override fun togglePlay() = model.togglePlay()
    override fun seekTo(positionMs: Long) = model.seekTo(positionMs)
    override fun seekBack() = model.seekBack()
    override fun seekForward() = model.seekForward()
    override fun next() = model.next()
    override fun previous() = model.previous()
    override fun stop() = model.stop()
    override fun setSpeed(speed: Float) = model.setSpeed(speed)
    override fun setAudioOnly(value: Boolean) = model.setAudioOnly(value)
    override fun setAutoNext(value: Boolean) = model.setAutoNext(value)
    override fun setSleepTimer(minutes: Int?) = model.setSleepTimer(minutes)
}

@Composable
private fun <T : Any> rememberLastNonNull(value: T?): T? {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (value != null) holder[0] = value
    @Suppress("UNCHECKED_CAST")
    return holder[0] as T?
}

/** Tells the service whether anyone can see the video, so it can stop fetching it when not. */
@Composable
private fun VideoVisibleEffect(visible: Boolean) {
    val view = LocalView.current
    LifecycleStartEffect(visible) {
        PlaybackService.videoVisible.value = visible
        view.keepScreenOn = visible
        onStopOrDispose {
            PlaybackService.videoVisible.value = false
            view.keepScreenOn = false
        }
    }
}

/** Turns the screen sideways and hides the system bars for as long as it's shown. */
@Composable
private fun ImmersiveEffect() {
    val activity: Activity = LocalActivity.current ?: return
    DisposableEffect(activity) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            // During the rotation itself this effect is about to start again, so leave it be.
            if (!activity.isChangingConfigurations) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
}

data class DownloadRequest(val videoId: String, val title: String, val audioOnly: Boolean)

/** Android 9 and older need permission to write to the shared Downloads folder. */
@Composable
private fun rememberDownloadAction(
    start: (DownloadRequest) -> Unit,
    onDenied: () -> Unit,
): (DownloadRequest) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<DownloadRequest?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val request = pending
        pending = null
        if (granted && request != null) start(request) else onDenied()
    }
    return { request ->
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        val allowed = Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (allowed) {
            start(request)
        } else {
            pending = request
            launcher.launch(permission)
        }
    }
}
