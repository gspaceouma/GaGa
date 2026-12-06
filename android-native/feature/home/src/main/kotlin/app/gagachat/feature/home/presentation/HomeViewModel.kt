package app.gagachat.feature.home.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.AuthRepository
import app.gagachat.core.data.repository.ConversationRepository
import app.gagachat.core.data.repository.NotificationRepository
import app.gagachat.core.model.Conversation
import app.gagachat.core.ui.util.toUserMessageOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

data class HomeUiState(
    val conversations: List<Conversation> = emptyList(),
    val query: String = "",
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    /** True while the device has a usable connection; drives the offline state. */
    val isOnline: Boolean = true,
    /** True when the last sync failed, so an empty inbox can explain itself. */
    val hasSyncError: Boolean = false,
    val currentUserId: String = "",
    /** Unread chat count from the whole inbox, independent of the search query. */
    val unreadConversationCount: Int = 0,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val conversationRepository: ConversationRepository,
    private val authRepository: AuthRepository,
    private val notificationRepository: NotificationRepository,
    private val networkMonitor: NetworkMonitor,
) : ViewModel() {

    /** Unread in-app notification count, surfaced as a bell badge on Home. */
    val unreadNotifications: StateFlow<Int> = notificationRepository.unreadCount

    private val query = MutableStateFlow("")
    private val loading = MutableStateFlow(true)
    private val refreshing = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    private val allInboxConversations = conversationRepository.observeInboxConversations()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Fold the session into the query stream so we stay within the 5-arg
    // combine overload while still reacting to sign-in / sign-out.
    private val queryWithSession = combine(query, authRepository.sessionFlow) { q, session ->
        q to session?.userId.orEmpty()
    }

    // Pair the last error with live connectivity so the inbox can distinguish
    // "you're offline" from "the server rejected us" without a second collector.
    private val errorWithConnectivity = combine(error, networkMonitor.isOnline) { message, online ->
        message to online
    }

    val state: StateFlow<HomeUiState> = combine(
        allInboxConversations,
        queryWithSession,
        loading,
        refreshing,
        errorWithConnectivity,
    ) { conversations, (q, me), isLoading, isRefreshing, (errorMessage, online) ->
        val filtered = if (q.isBlank()) {
            conversations
        } else {
            conversations.filter {
                it.displayTitle(me).contains(q, ignoreCase = true) ||
                    it.lastMessagePreview.orEmpty().contains(q, ignoreCase = true)
            }
        }
        HomeUiState(
            conversations = filtered.sortedWith(
                compareByDescending<Conversation> { it.isPinned }
                    .thenByDescending { it.lastMessageAt ?: it.updatedAt },
            ),
            query = q,
            isLoading = isLoading,
            isRefreshing = isRefreshing,
            errorMessage = errorMessage,
            isOnline = online,
            hasSyncError = errorMessage != null,
            currentUserId = me,
            unreadConversationCount = conversations.count { !it.isArchived && it.unreadCount > 0 },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        // Local-first: cached rows render immediately; sync runs in background.
        viewModelScope.launch {
            sync(forceFull = true)
        }
        // Populate the notification bell badge without blocking the chat list.
        viewModelScope.launch { runCatching { notificationRepository.refresh() } }
    }

    fun onQueryChange(value: String) {
        query.value = value.take(160)
    }

    fun refresh() {
        viewModelScope.launch { sync(isPullToRefresh = true, forceFull = true) }
    }

    fun consumeError() = error.update { null }

    /** Mark all visible, non-archived inbox threads as read, preserving archived history. */
    fun markAllRead() {
        viewModelScope.launch {
            val unread = allInboxConversations.value.filter { !it.isArchived && it.unreadCount > 0 }
            try {
                unread.forEach { conversation ->
                    conversationRepository.markRead(conversation.id, conversation.lastMessageId.orEmpty())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Couldn't mark every chat as read. Please try again."
            }
        }
    }

    /** Pin/unpin a conversation (also mirrored to the server). */
    fun onTogglePin(conversation: Conversation) {
        viewModelScope.launch {
            try {
            conversationRepository.setPinned(conversation.id, !conversation.isPinned)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Couldn't save chat settings. Check your connection and retry."
            }
        }
    }

    /** Mute/unmute a conversation. */
    fun onToggleMute(conversation: Conversation) {
        viewModelScope.launch {
            try {
            conversationRepository.setMuted(conversation.id, !conversation.isMuted)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Couldn't save chat settings. Check your connection and retry."
            }
        }
    }

    /** Archive/unarchive only for this account; failures remain visible. */
    fun onToggleArchive(conversation: Conversation, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                conversationRepository.setArchived(conversation.id, !conversation.isArchived)
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Couldn't change archive status. Check your connection and retry."
            }
        }
    }

    /** Clear the unread badge for a conversation. */
    fun onMarkRead(conversation: Conversation) {
        viewModelScope.launch {
            conversationRepository.markRead(conversation.id, conversation.lastMessageId.orEmpty())
        }
    }

    /** Delete a conversation locally and on the server. */
    fun onDelete(conversation: Conversation, onDeleted: () -> Unit) {
        viewModelScope.launch {
            try {
                conversationRepository.deleteConversation(conversation.id)
                onDeleted()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error.value = "Couldn't delete this conversation. Check your connection and permissions." }
        }
    }

    /** Restores a chat from the Undo snackbar without requiring the peer lookup. */
    fun onRestore(conversationId: String) {
        viewModelScope.launch {
            try {
                conversationRepository.restoreConversation(conversationId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error.value = "Couldn't restore the chat. Open the contact or refresh to retry."
            }
        }
    }

    private suspend fun sync(isPullToRefresh: Boolean = false, forceFull: Boolean = false) {
        if (isPullToRefresh) refreshing.value = true
        try {
            when (val result = conversationRepository.syncConversations(forceFull = forceFull)) {
                is AppResult.Failure ->
                    error.value = result.error.toUserMessageOrNull(networkMonitor.isCurrentlyOnline())
                is AppResult.Success -> error.value = null
                else -> Unit
            }
            // The notification bell must also update when the user refreshes.
            if (isPullToRefresh) runCatching { notificationRepository.refresh() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error.value = "Couldn't refresh chats. Check your connection and try again."
        } finally {
            refreshing.value = false
            loading.value = false
        }
    }
}
