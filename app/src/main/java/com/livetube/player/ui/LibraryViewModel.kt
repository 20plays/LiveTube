package com.livetube.player.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.livetube.player.R
import com.livetube.player.data.LibraryItemEntity
import com.livetube.player.data.Repo
import com.livetube.player.extractor.Link
import com.livetube.player.extractor.Yt
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    /** Null until the database has been read, so the empty message doesn't flash up. */
    val items = Repo.observeLibrary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun refreshAll() {
        if (_refreshing.value) return
        _refreshing.value = true
        viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                val failed = Repo.refreshAll()
                _messages.send(
                    if (failed.isEmpty()) {
                        app.getString(R.string.refresh_done)
                    } else {
                        app.getString(R.string.refresh_failed, failed.joinToString())
                    },
                )
            } finally {
                _refreshing.value = false
            }
        }
    }

    /** Here rather than in the detail screen's model, which is cleared as that screen closes. */
    fun remove(itemId: String) {
        viewModelScope.launch { Repo.delete(itemId) }
    }

    suspend fun add(link: Link.Channel): LibraryItemEntity = Repo.add(Yt.KIND_CHANNEL, link.url)

    suspend fun add(link: Link.Playlist): LibraryItemEntity = Repo.add(Yt.KIND_PLAYLIST, link.url)
}
