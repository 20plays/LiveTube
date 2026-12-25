package com.livetube.player.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetube.player.data.CachedStreamEntity
import com.livetube.player.data.LibraryItemEntity
import com.livetube.player.data.Repo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailState(
    val item: LibraryItemEntity? = null,
    val streams: List<CachedStreamEntity> = emptyList(),
    /** Watched fraction by video. */
    val progress: Map<String, Float> = emptyMap(),
    val work: Work? = null,
    val loadMoreFailed: Boolean = false,
) {
    enum class Work { REFRESHING, LOADING_MORE, LOADING_ALL }

    val hasMore: Boolean get() = item?.pageBlob != null
}

class DetailViewModel(private val itemId: String) : ViewModel() {

    private val work = MutableStateFlow<DetailState.Work?>(null)
    private val loadMoreFailed = MutableStateFlow(false)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val state = combine(
        Repo.observeItem(itemId),
        Repo.observeStreams(itemId),
        Repo.observeProgress(),
        work,
        loadMoreFailed,
        ::DetailState,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    fun refresh() = run(DetailState.Work.REFRESHING) { Repo.refresh(itemId) }

    fun loadMore() {
        loadMoreFailed.value = false
        run(DetailState.Work.LOADING_MORE, onError = { loadMoreFailed.value = true }) {
            Repo.loadMore(itemId)
        }
    }

    fun loadAll() {
        loadMoreFailed.value = false
        run(DetailState.Work.LOADING_ALL) { Repo.loadAll(itemId) }
    }

    private fun run(
        kind: DetailState.Work,
        onError: suspend (Exception) -> Unit = { _messages.send(it.userMessage()) },
        block: suspend () -> Unit,
    ) {
        if (work.value != null) return
        work.value = kind
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
            } finally {
                work.value = null
            }
        }
    }
}
