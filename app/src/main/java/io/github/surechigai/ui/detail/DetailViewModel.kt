package io.github.surechigai.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.surechigai.AppContainer
import io.github.surechigai.data.MeshRepository
import io.github.surechigai.data.db.AckStats
import io.github.surechigai.data.db.MessageRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface DetailState {
    data object Loading : DetailState
    data object NotFound : DetailState
    data class Loaded(val row: MessageRow, val blocked: Boolean) : DetailState
}

@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModel(container: AppContainer, private val messageId: String) : ViewModel() {

    private val repository = container.repository

    private val messageFlow = repository.observeMessage(messageId)

    val state: StateFlow<DetailState> = messageFlow
        .flatMapLatest { row ->
            if (row == null) {
                flowOf(DetailState.NotFound)
            } else {
                repository.observeIsBlocked(row.message.authorId).map { DetailState.Loaded(row, it) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState.Loading)

    val replies: StateFlow<List<MessageRow>> = repository.observeReplies(messageId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val ackStats: StateFlow<AckStats?> = messageFlow
        .filterNotNull()
        .flatMapLatest { if (it.message.isMine) repository.observeAckStats(messageId) else flowOf(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun reply(body: String): Boolean =
        repository.reply(messageId, body) is MeshRepository.PostResult.Posted

    suspend fun repost(): Boolean = repository.repost(messageId) is MeshRepository.PostResult.Posted

    suspend fun block(authorId: String, nick: String) = repository.block(authorId, nick)
}
