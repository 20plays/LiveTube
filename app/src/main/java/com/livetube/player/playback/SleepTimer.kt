package com.livetube.player.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** When playback should pause itself, in [SystemClock.elapsedRealtime] time. */
object SleepTimer {
    private val _endsAt = MutableStateFlow<Long?>(null)
    val endsAt: StateFlow<Long?> = _endsAt.asStateFlow()

    fun start(minutes: Int) {
        _endsAt.value = SystemClock.elapsedRealtime() + minutes * 60_000L
    }

    fun cancel() {
        _endsAt.value = null
    }
}
