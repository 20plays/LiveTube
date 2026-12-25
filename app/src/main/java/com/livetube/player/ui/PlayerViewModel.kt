package com.livetube.player.ui

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.livetube.player.R
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.data.Repo
import com.livetube.player.download.DownloadWorker
import com.livetube.player.extractor.Link
import com.livetube.player.extractor.Links
import com.livetube.player.extractor.StreamResolver
import com.livetube.player.playback.Playable
import com.livetube.player.playback.PlaybackService
import com.livetube.player.playback.SleepTimer
import com.livetube.player.playback.UnplayableException
import com.livetube.player.playback.isLiveStream
import com.livetube.player.playback.toMediaItem
import com.livetube.player.util.Prefs
import com.livetube.player.util.UserMessageException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** What the player UI shows. The position isn't here because it changes constantly. */
data class PlayerState(
    val url: String,
    val title: String,
    val uploader: String?,
    val artwork: String?,
    val isLive: Boolean,
    /** Playing, or about to be once enough has loaded. */
    val wantsToPlay: Boolean,
    val isLoading: Boolean,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
    val videoAspectRatio: Float?,
    val error: String?,
) {
    val videoId: String? get() = Links.videoId(url)
}

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<PlayerState?>(null)

    /** Null when nothing is loaded. */
    val state = _state.asStateFlow()

    private val _player = MutableStateFlow<Player?>(null)
    val player = _player.asStateFlow()

    val settings = Prefs.settings
    val sleepTimerEndsAt = SleepTimer.endsAt

    private val controllerFuture = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java)),
    ).buildAsync()

    init {
        viewModelScope.launch {
            val controller = controllerFuture.await()
            controller.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = publish(player)
            })
            publish(controller)
            _player.value = controller
        }
    }

    override fun onCleared() {
        MediaController.releaseFuture(controllerFuture)
    }

    private fun publish(player: Player) {
        val item = player.currentMediaItem
        _state.value = item?.let {
            val metadata = player.mediaMetadata
            val size = player.videoSize
            PlayerState(
                url = it.mediaId,
                title = (it.mediaMetadata.title ?: metadata.title ?: it.mediaId).toString(),
                uploader = it.mediaMetadata.artist?.toString(),
                artwork = it.mediaMetadata.artworkUri?.toString(),
                isLive = it.isLiveStream || player.isCurrentMediaItemLive,
                wantsToPlay = player.playWhenReady && player.playbackState != Player.STATE_ENDED &&
                    player.playbackState != Player.STATE_IDLE,
                isLoading = player.playbackState == Player.STATE_BUFFERING,
                hasNext = player.hasNextMediaItem(),
                hasPrevious = player.hasPreviousMediaItem(),
                videoAspectRatio = if (size.width > 0 && size.height > 0) {
                    size.width * size.pixelWidthHeightRatio / size.height
                } else {
                    null
                },
                error = player.playerError?.let(::describe),
            )
        }
    }

    private fun describe(error: PlaybackException): String {
        val cause = error.cause
        val message = when {
            cause is UnplayableException -> return cause.message.orEmpty()
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                R.string.playback_offline
            else -> R.string.playback_failed
        }
        return getApplication<Application>().getString(message)
    }

    // --- Starting playback ---

    /** Plays [start] and queues the rest of the list around it. */
    fun play(list: List<CachedStreamEntity>, start: CachedStreamEntity) {
        val index = list.indexOf(start).coerceAtLeast(0)
        val from = (index - QUEUE_BEFORE).coerceAtLeast(0)
        val queue = list.subList(from, (index + QUEUE_AFTER).coerceAtMost(list.size)).map {
            Playable(it.videoUrl, it.title, it.uploader, it.thumbnail, it.isLive)
        }
        viewModelScope.launch { start(queue, index - from) }
    }

    /** Looks up a pasted link and plays it. Throws an exception with a readable message. */
    suspend fun play(link: Link.Video) {
        val video = withContext(Dispatchers.IO) { StreamResolver.shared.resolve(link.id) }
        start(
            listOf(
                Playable(
                    Links.watchUrl(video.id),
                    video.title,
                    video.uploader,
                    video.thumbnail,
                    video.isLive,
                ),
            ),
            index = 0,
        )
    }

    suspend fun play(link: Link.Media) {
        val name = link.url.substringBefore('?').substringAfterLast('/').ifBlank { link.url }
        start(listOf(Playable(link.url, title = name)), index = 0)
    }

    private suspend fun start(queue: List<Playable>, index: Int) {
        val controller = controllerFuture.await()
        val first = queue[index]
        val position = if (first.isLive) C.TIME_UNSET else Repo.resumePosition(first.url)
        controller.setMediaItems(queue.map { it.toMediaItem() }, index, position)
        controller.prepare()
        controller.play()
    }

    // --- Controls ---

    private inline fun control(action: Player.() -> Unit) {
        _player.value?.action()
    }

    fun togglePlay() = control {
        when {
            playbackState == Player.STATE_ENDED -> {
                seekToDefaultPosition()
                play()
            }
            playbackState == Player.STATE_IDLE -> {
                prepare()
                play()
            }
            playWhenReady -> pause()
            else -> play()
        }
    }

    fun seekTo(positionMs: Long) = control { seekTo(positionMs) }
    fun seekBack() = control { seekBack() }
    fun seekForward() = control { seekForward() }
    fun next() = control {
        seekToNextMediaItem()
        if (playbackState == Player.STATE_IDLE) prepare()
    }

    fun previous() = control {
        seekToPrevious()
        if (playbackState == Player.STATE_IDLE) prepare()
    }

    /** Clears the queue, which also removes the notification. */
    fun stop() = control {
        stop()
        clearMediaItems()
    }

    fun setSpeed(speed: Float) {
        Prefs.update { it.copy(speed = speed) }
        control { setPlaybackSpeed(speed) }
    }

    fun setAudioOnly(value: Boolean) = Prefs.update { it.copy(audioOnly = value) }
    fun setAutoNext(value: Boolean) = Prefs.update { it.copy(autoNext = value) }
    fun setMaxVideoHeight(value: Int) = Prefs.update { it.copy(maxVideoHeight = value) }

    fun setSleepTimer(minutes: Int?) {
        if (minutes == null) SleepTimer.cancel() else SleepTimer.start(minutes)
    }

    fun download(videoId: String, title: String, audioOnly: Boolean) {
        DownloadWorker.enqueue(getApplication(), videoId, title, audioOnly)
    }

    private companion object {
        // Loaded-in-full channels can hold thousands of videos; nobody queues that many.
        const val QUEUE_BEFORE = 50
        const val QUEUE_AFTER = 200
    }
}

/** A message that can be shown for any failure from the network or the extractor. */
fun Throwable.userMessage(): String = when (this) {
    is UserMessageException -> message.orEmpty()
    is IOException -> "Couldn't reach YouTube. Check your connection."
    else -> "Something went wrong."
}
