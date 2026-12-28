package io.github.surechigai.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.surechigai.AppContainer
import io.github.surechigai.ble.MeshState
import io.github.surechigai.data.db.MessageRow
import io.github.surechigai.service.MeshService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Timeline (spec 8.2). Posts arriving after [anchor] are not inserted into the visible list;
 * they are counted for the "N new posts" banner so the list never jumps on its own.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val container: AppContainer) : ViewModel() {

    private val repository = container.repository
    private val anchor = MutableStateFlow(repository.now())
    private val limit = MutableStateFlow(PAGE_SIZE)

    val meshState: StateFlow<MeshState> = container.meshState

    /** null while loading. */
    val timeline: StateFlow<List<MessageRow>?> =
        combine(anchor, limit) { a, l -> a to l }
            .flatMapLatest { (a, l) -> repository.timeline(a, l) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val newCount: StateFlow<Int> =
        anchor.flatMapLatest { repository.countArrivedAfter(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun showNewPosts() {
        anchor.value = repository.now()
    }

    fun loadMore() {
        val loaded = timeline.value?.size ?: return
        if (loaded >= limit.value) limit.value += PAGE_SIZE
    }

    fun onVisible() {
        viewModelScope.launch { container.notifier.onTimelineOpened() }
        MeshService.start(container.appContext)
    }

    private companion object {
        const val PAGE_SIZE = 200
    }
}
