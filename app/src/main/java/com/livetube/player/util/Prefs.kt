package com.livetube.player.util

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val audioOnly: Boolean = true,
    val autoNext: Boolean = false,
    val maxVideoHeight: Int = 720,
    val speed: Float = 1f,
)

object Prefs {

    private lateinit var prefs: SharedPreferences

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("livetube", Context.MODE_PRIVATE)
        val defaults = Settings()
        _settings.value = Settings(
            audioOnly = prefs.getBoolean("audio_only", defaults.audioOnly),
            autoNext = prefs.getBoolean("auto_next", defaults.autoNext),
            maxVideoHeight = prefs.getInt("max_video_height", defaults.maxVideoHeight),
            speed = prefs.getFloat("speed", defaults.speed),
        )
    }

    fun update(change: (Settings) -> Settings) {
        val new = change(_settings.value)
        prefs.edit {
            putBoolean("audio_only", new.audioOnly)
            putBoolean("auto_next", new.autoNext)
            putInt("max_video_height", new.maxVideoHeight)
            putFloat("speed", new.speed)
        }
        _settings.value = new
    }
}
