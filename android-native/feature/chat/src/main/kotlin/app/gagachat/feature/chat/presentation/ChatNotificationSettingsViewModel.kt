package app.gagachat.feature.chat.presentation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gagachat.core.data.preferences.ConversationNotificationPreferences
import app.gagachat.core.data.preferences.QuietHoursPreferences
import app.gagachat.core.data.repository.ConversationRepository
import app.gagachat.core.model.ChatNotificationSettings
import app.gagachat.core.model.ConversationType
import app.gagachat.core.model.NotificationPreviewOverride
import app.gagachat.core.model.NotificationSoundMode
import app.gagachat.core.model.NotificationVibration
import app.gagachat.core.model.QuietHours
import app.gagachat.core.network.session.SessionStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One screen's worth of per-conversation notification state. */
data class ChatNotificationSettingsUiState(
    val title: String = "",
    val isGroup: Boolean = false,
    val settings: ChatNotificationSettings = ChatNotificationSettings(),
    val quietHours: QuietHours = QuietHours(),
    /** False until the stored values have been read, so the UI never flashes defaults. */
    val loaded: Boolean = false,
)

/**
 * Per-conversation notification preferences.
 *
 * The screen only edits local, account-scoped preferences: the server stores a
 * single `is_muted` flag per conversation, and everything finer grained (sound,
 * vibration, preview, timed mute, mentions-only) is device state that the push
 * handler resolves at delivery time. Keeping it local means a muted chat can
 * never be un-muted by a stale server row, and it works offline.
 */
@HiltViewModel
class ChatNotificationSettingsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val conversationNotifications: ConversationNotificationPreferences,
    private val quietHoursPreferences: QuietHoursPreferences,
    private val conversations: ConversationRepository,
    private val sessionStore: SessionStore,
) : ViewModel() {

    val conversationId: String = savedStateHandle.get<String>(ARG_CONVERSATION_ID).orEmpty()

    private val _state = MutableStateFlow(ChatNotificationSettingsUiState())
    val state: StateFlow<ChatNotificationSettingsUiState> = _state.asStateFlow()

    init {
        // A mute that expired while the app was closed must not keep suppressing
        // notifications, so drop stale windows as soon as the screen opens.
        viewModelScope.launch {
            conversationNotifications.pruneExpiredMutes(System.currentTimeMillis())
        }
        viewModelScope.launch {
            combine(
                conversationNotifications.observe(conversationId),
                quietHoursPreferences.observe(),
                conversations.observeConversation(conversationId),
            ) { settings, quietHours, conversation ->
                val owner = sessionStore.userId().orEmpty()
                ChatNotificationSettingsUiState(
                    title = conversation?.displayTitle(owner)?.takeIf { it.isNotBlank() } ?: "This chat",
                    isGroup = conversation?.type == ConversationType.GROUP ||
                        conversation?.type == ConversationType.CHANNEL,
                    settings = settings,
                    quietHours = quietHours,
                    loaded = true,
                )
            }.collect { _state.value = it }
        }
    }

    fun setSoundMode(mode: NotificationSoundMode, soundUri: String? = null) {
        update { current ->
            when (mode) {
                NotificationSoundMode.CUSTOM ->
                    current.copy(sound = mode, soundUri = soundUri ?: current.soundUri)
                else -> current.copy(sound = mode, soundUri = null)
            }
        }
    }

    fun setVibration(vibration: NotificationVibration) = update { it.copy(vibration = vibration) }

    fun setPreview(preview: NotificationPreviewOverride) = update { it.copy(preview = preview) }

    fun setMentionsOnly(enabled: Boolean) = update { it.copy(mentionsOnly = enabled) }

    /** `null` clears the timed mute; a future epoch timestamp starts one. */
    fun setMutedUntil(epochMs: Long?) = update { it.copy(mutedUntilEpochMs = epochMs) }

    fun muteFor(durationMs: Long) =
        setMutedUntil(System.currentTimeMillis() + durationMs)

    fun reset() {
        viewModelScope.launch { conversationNotifications.clear(conversationId) }
    }

    private fun update(transform: (ChatNotificationSettings) -> ChatNotificationSettings) {
        viewModelScope.launch {
            conversationNotifications.update(conversationId, transform)
        }
    }

    private companion object {
        /** Matches the `conversationId` nav argument declared in ChatRoutes. */
        const val ARG_CONVERSATION_ID = "conversationId"
    }
}
