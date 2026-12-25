package com.livetube.player.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.livetube.player.R
import com.livetube.player.data.Repo
import com.livetube.player.extractor.Links
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.ui.MainActivity
import com.livetube.player.util.Http
import com.livetube.player.util.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Owns the player. Media3 supplies the notification, lock-screen controls and foreground state. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val resolver = StreamResolver.shared
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession

    private var failuresInARow = 0

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("playback")
                .setChannelName(R.string.channel_playback)
                .build()
                .apply { setSmallIcon(R.drawable.ic_headphones) },
        )

        player = ExoPlayer.Builder(this)
            // Some phones' hardware decoders refuse to start; use another one instead of failing.
            .setRenderersFactory(DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(
                StreamMediaSourceFactory(
                    context = this,
                    http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.USER_AGENT),
                    resolver = resolver,
                    settings = { Prefs.settings.value },
                ),
            )
            // Speech makes other apps' sounds pause playback instead of talking over it.
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus= */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .build()
        player.setPlaybackSpeed(Prefs.settings.value.speed)
        player.addListener(PlayerListener())

        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(openAppIntent())
            .setMediaButtonPreferences(notificationButtons())
            .build()

        observeSettings()
        scope.launch { saveProgressPeriodically() }
        scope.launch { runSleepTimer() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onDestroy() {
        saveProgress()
        SleepTimer.cancel()
        scope.cancel()
        session.release()
        player.release()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_SHOW_PLAYER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notificationButtons() = listOf(
        CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setDisplayName(getString(R.string.back_10))
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30)
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setDisplayName(getString(R.string.forward_30))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder(CommandButton.ICON_NEXT)
            .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .setDisplayName(getString(R.string.next))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
    )

    private fun observeSettings() {
        val settings = Prefs.settings
        scope.launch {
            settings.map { it.autoNext }.distinctUntilChanged().collect { autoNext ->
                player.pauseAtEndOfMediaItems = !autoNext
            }
        }
        scope.launch {
            // Don't fetch pictures nobody can see: audio-only mode, or the player is off screen.
            combine(settings.map { it.audioOnly }, videoVisible) { audioOnly, visible ->
                audioOnly || !visible
            }.distinctUntilChanged().collect { disableVideo ->
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disableVideo)
                    .build()
            }
        }
        scope.launch {
            // Going back to audio only just drops the video track (above). Wanting video, or
            // another quality, means loading the current item again.
            settings.map { if (it.audioOnly) null else it.maxVideoHeight }
                .distinctUntilChanged()
                .drop(1)
                .collect { height -> if (height != null) reloadQueue() }
        }
    }

    /** Recreates every source with the current settings, keeping the place in the queue. */
    private fun reloadQueue(change: (Int, MediaItem) -> MediaItem = { _, item -> item }) {
        if (player.mediaItemCount == 0) return
        val index = player.currentMediaItemIndex
        val items = List(player.mediaItemCount) { change(it, player.getMediaItemAt(it)) }
        val position = if (items[index].isLiveStream) C.TIME_UNSET else player.currentPosition
        player.setMediaItems(items, index, position)
        player.prepare()
    }

    private suspend fun runSleepTimer() {
        SleepTimer.endsAt.collectLatest { endsAt ->
            if (endsAt == null) return@collectLatest
            delay(endsAt - SystemClock.elapsedRealtime())
            player.pause()
            SleepTimer.cancel()
        }
    }

    // --- Remembering where the user stopped ---

    private suspend fun saveProgressPeriodically() {
        while (true) {
            delay(10_000)
            if (player.isPlaying) saveProgress()
        }
    }

    private fun saveProgress() {
        val item = player.currentMediaItem ?: return
        saveProgress(item, player.currentPosition, player.duration)
    }

    private fun saveProgress(item: MediaItem, positionMs: Long, durationMs: Long) {
        if (item.isLiveStream || durationMs == C.TIME_UNSET || durationMs <= 0) return
        Repo.saveProgress(item.mediaId, positionMs, durationMs)
    }

    private fun resumeSavedPosition(item: MediaItem) {
        if (item.isLiveStream) return
        scope.launch {
            val saved = Repo.resumePosition(item.mediaId)
            val stillAtStart = player.currentMediaItem?.mediaId == item.mediaId &&
                player.currentPosition < saved
            if (saved > 0 && stillAtStart) player.seekTo(saved)
        }
    }

    private inner class PlayerListener : Player.Listener {

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failuresInARow = 0 else saveProgress()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            val item = oldPosition.mediaItem ?: return
            if (oldPosition.mediaItemIndex == newPosition.mediaItemIndex) return
            if (reason == Player.DISCONTINUITY_REASON_REMOVE) return
            if (oldPosition.mediaItemIndex >= player.mediaItemCount) return
            val window = player.currentTimeline
                .getWindow(oldPosition.mediaItemIndex, Timeline.Window())
            saveProgress(item, oldPosition.positionMs, window.durationMs)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // A new queue already starts where the user left off; see PlayerViewModel.play.
            if (mediaItem != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                resumeSavedPosition(mediaItem)
            }
        }

        override fun onPlayerError(error: PlaybackException) = recoverFrom(error)
    }

    // --- Recovering from errors ---

    private fun recoverFrom(error: PlaybackException) {
        val item = player.currentMediaItem ?: return
        val liveStatus = error.findCause<LiveStatusChangedException>()
        failuresInARow++
        when {
            failuresInARow > MAX_FAILURES -> Unit // Leave the error showing; play retries.

            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                player.seekToDefaultPosition()
                player.prepare()
            }

            liveStatus != null -> {
                val current = player.currentMediaItemIndex
                reloadQueue { index, it -> if (index == current) it.withLive(liveStatus.isLive) else it }
            }

            error.findCause<UnplayableException>() != null -> {
                if (Prefs.settings.value.autoNext && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }

            // Most likely an expired URL that the data source couldn't replace on its own.
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
                Links.videoId(item.mediaId)?.let(resolver::invalidate)
                if (item.isLiveStream) player.seekToDefaultPosition()
                player.prepare()
            }
        }
    }

    private inline fun <reified T : Throwable> Throwable.findCause(): T? =
        generateSequence(this) { it.cause }.filterIsInstance<T>().firstOrNull()

    private inner class SessionCallback : MediaSession.Callback {
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            saveProgress() // for whatever is about to be replaced
            return super.onSetMediaItems(
                mediaSession,
                controller,
                mediaItems,
                startIndex,
                startPositionMs,
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { it.withPlayableUri() })
    }

    companion object {
        const val SEEK_BACK_MS = 10_000L
        const val SEEK_FORWARD_MS = 30_000L
        private const val MAX_FAILURES = 3

        /** Set by the player screen while its picture is actually on display. */
        val videoVisible = MutableStateFlow(false)
    }
}
