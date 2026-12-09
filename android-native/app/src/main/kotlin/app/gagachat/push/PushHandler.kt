package app.gagachat.push

import android.content.Context
import app.gagachat.core.data.preferences.ConversationNotificationPreferences
import app.gagachat.core.data.preferences.FavoritePeoplePreferences
import app.gagachat.core.data.preferences.NotificationPreview
import app.gagachat.core.data.preferences.QuietHoursPreferences
import app.gagachat.core.data.preferences.SettingsPreferences
import app.gagachat.core.data.updates.AppUpdateRepository
import app.gagachat.core.data.updates.UpdatePreferences
import app.gagachat.core.model.NotificationAccountPolicy
import app.gagachat.core.model.NotificationDelivery
import app.gagachat.core.model.NotificationDeliveryPolicy
import app.gagachat.core.model.NotificationPreviewLevel
import app.gagachat.core.model.NotificationVibration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns an inbound FCM `data` payload into the right notification (PDF §8 /
 * Master Spec §C — notifications).
 *
 * This is the single place that decides *what* a push looks like; the transport
 * that delivered it ([GagaFirebaseMessagingService]) stays deliberately thin.
 * Keeping the routing here also means the logic is unit-testable without an
 * Android service, and that a future transport (e.g. a WorkManager-driven
 * fallback) can reuse it unchanged.
 *
 * ## Why the decision lives in a pure policy
 *
 * Delivery is not one boolean. It is the product of five independent sources:
 * the account switch, the per-chat override, a timed mute, the quiet-hours
 * schedule and Android's own DND. Those are resolved by
 * [NotificationDeliveryPolicy] — a pure function with no Android or I/O — and
 * this class only gathers the inputs and hands the answer to
 * [NotificationHelper]. That keeps the rules testable and makes it impossible
 * for the notification builder to "helpfully" re-enable a sound the policy
 * turned off.
 *
 * ## Call pushes and LiveKit
 *
 * LiveKit is a pure media transport and has no concept of "ring this phone", so
 * the incoming-call push is what wakes a backgrounded or killed app. It is sent
 * by `create-call` / `send-fcm-push` as a *data-only* message, which is why
 * the payload (not the notification block) is authoritative here. The tap
 * deep-links into the incoming-call surface, which then asks the server for its
 * own LiveKit access token — no credential ever travels in the push.
 */
@Singleton
class PushHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsPreferences: SettingsPreferences,
    private val sessionStore: app.gagachat.core.network.session.SessionStore,
    private val privacyApi: app.gagachat.core.network.rest.SupabaseRestApi,
    private val updates: AppUpdateRepository,
    private val updatePreferences: UpdatePreferences,
    private val conversationDao: app.gagachat.core.database.dao.ConversationDao,
    private val conversationNotifications: ConversationNotificationPreferences,
    private val quietHoursPreferences: QuietHoursPreferences,
    private val favorites: FavoritePeoplePreferences,
) {

    /**
     * Routes one push. [notificationTitle]/[notificationBody] are the optional
     * `notification` block values, used only as a fallback when the data payload
     * does not carry its own title/body.
     */
    suspend fun handle(
        data: Map<String, String>,
        notificationTitle: String? = null,
        notificationBody: String? = null,
    ) {
        val currentUser = sessionStore.userId() ?: return
        // FCM's current data-only payload addresses recipients with
        // recipient_user_id. Old clients used user_id/callee_id/recipient_id.
        // Reject conflicting fields AND account-switch leftovers.
        if (!app.gagachat.core.model.PushRecipientPolicy.canDisplay(currentUser, data)) return

        val preview = settingsPreferences.notificationPreview.first()
        val locked = settingsPreferences.appLockEnabled.first()
        val notificationsEnabled = settingsPreferences.notificationsEnabled.first()
        val soundsEnabled = settingsPreferences.messageSoundsEnabled.first()

        val type = data["type"]
        val conversationId = data["conversationId"]
            ?: data["conversation_id"]
            ?: data["chatId"]
            ?: data["chat_id"]
        val callId = data["callId"] ?: data["call_id"]
        val callerName = data["callerName"] ?: data["caller_name"]
        val rawTitle = data["title"] ?: callerName ?: notificationTitle ?: "GaGa Chat"
        // Non-message branches (friend requests, security) have no per-chat
        // override, so they use the account preview here. The message branch
        // below recomputes its own preview through the delivery policy.
        val title = if (locked || preview == NotificationPreview.NONE) "GaGa Chat" else rawTitle
        val body = if (!locked && preview == NotificationPreview.FULL) {
            data["body"] ?: data["message_preview"] ?: notificationBody ?: "New message"
        } else {
            "Open GaGa to view"
        }
        val isVideo = data["callType"] == "video" ||
            data["call_type"] == "video" ||
            data["is_video"].equals("true", ignoreCase = true)
        val isGroup = data["isGroup"] == "true" || type == "group" || type == "group_message"

        when (type) {
            "app_update" -> {
                // FCM is only a wake-up hint. Trust the first-party registry,
                // not any version or APK URL from the incoming push. Share the
                // same dedup/dismiss preference as periodic background checks.
                if (!updatePreferences.autoCheckEnabled.first()) return
                val available = updates.availableUpdate(force = true) ?: return
                if (!updatePreferences.shouldNotify(available.versionCode)) return
                val posted = NotificationHelper.showAppUpdate(
                    context = context,
                    versionName = available.versionName,
                    required = available.required,
                    notificationsEnabled = notificationsEnabled,
                )
                if (posted) updatePreferences.markNotified(available.versionCode)
            }

            "call", "incoming_call" -> {
                if (callId == null || !privacyApi.validateIncomingCall(callId, data["caller_id"] ?: data["callerId"])) return
                if (conversationId == null) return

                // A call is the one event that may break through a muted chat, so
                // it is resolved by the call path rather than the message path.
                val callDelivery = resolveCallDelivery(
                    conversationId = conversationId,
                    owner = currentUser,
                    callerId = data["caller_id"] ?: data["callerId"],
                    notificationsEnabled = notificationsEnabled,
                )
                if (!callDelivery.post) return

                if (androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
                        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
                ) {
                    PendingDeepLink.set(
                        app.gagachat.feature.calls.navigation.CallRoutes.incomingCall(conversationId, callId, isVideo),
                    )
                    return
                }
                NotificationHelper.showIncomingCall(
                    context = context,
                    conversationId = conversationId,
                    callId = callId,
                    soundEnabled = callDelivery.sound,
                    vibrationEnabled = callDelivery.vibration != NotificationVibration.OFF,
                    callerName = title,
                    isVideo = isVideo,
                    notificationsEnabled = notificationsEnabled,
                )
            }

            "call_cancel", "call_ended" -> {
                conversationId?.let { NotificationHelper.cancelIncomingCall(context, it) }
            }

            "missed_call" -> {
                NotificationHelper.showMissedCall(
                    context = context,
                    conversationId = conversationId ?: title,
                    callerName = title,
                    isVideo = isVideo,
                    notificationsEnabled = notificationsEnabled,
                )
            }

            "friend_request", "friend_accepted", "friend" -> {
                NotificationHelper.showGeneral(
                    context = context,
                    id = (data["notification_id"] ?: data["request_id"] ?: conversationId ?: title).hashCode(),
                    title = title,
                    body = body,
                    route = if (type == "friend_accepted") "friends" else "requests",
                    friendEvent = true,
                    soundEnabled = soundsEnabled,
                    notificationsEnabled = notificationsEnabled,
                )
            }

            "security" -> {
                NotificationHelper.showGeneral(
                    context = context,
                    id = (data["id"] ?: title).hashCode(),
                    title = title,
                    body = body,
                    route = "security",
                    security = true,
                    soundEnabled = true,
                    notificationsEnabled = notificationsEnabled,
                )
            }

            else -> {
                if (conversationId == null) return
                val conversation = conversationDao.getById(conversationId)
                val overrides = conversationNotifications.observe(conversationId).first()
                val delivery = NotificationDeliveryPolicy.resolveMessage(
                    account = NotificationAccountPolicy(
                        notificationsEnabled = notificationsEnabled,
                        messageSoundsEnabled = soundsEnabled,
                        preview = preview.toLevel(),
                    ),
                    conversation = overrides,
                    // The permanent mute lives on the conversation row because it
                    // is account state other devices must observe; timed mutes are
                    // local and live in the override document.
                    isMuted = conversation?.isMuted == true,
                    quietHours = quietHoursPreferences.observe().first(),
                    now = ZonedDateTime.now(),
                    isFavorite = isFavoriteSender(currentUser, data),
                    isMention = isMention(data),
                    systemDndActive = SystemDnd.isActive(context),
                    hideContent = locked,
                )
                if (!delivery.post) return

                NotificationHelper.showMessage(
                    context = context,
                    conversationId = conversationId,
                    title = rawTitle,
                    body = data["body"] ?: data["message_preview"] ?: notificationBody ?: "New message",
                    delivery = delivery,
                    isGroup = isGroup,
                    notificationsEnabled = notificationsEnabled,
                    channelId = NotificationChannels.messageChannelFor(context, overrides, isGroup),
                    messageId = data["messageId"] ?: data["message_id"],
                    senderName = data["senderName"] ?: data["sender_name"] ?: rawTitle,
                    senderAvatar = data["senderAvatar"] ?: data["sender_avatar"],
                )
            }
        }
    }

    /**
     * Resolves an incoming call against quiet hours and system DND.
     *
     * Favourites are checked so "favourites can still call me" works even when
     * the user turned off "calls still ring" during quiet hours.
     */
    private suspend fun resolveCallDelivery(
        conversationId: String,
        owner: String,
        callerId: String?,
        notificationsEnabled: Boolean,
    ): NotificationDelivery {
        val overrides = conversationNotifications.observe(conversationId).first()
        return NotificationDeliveryPolicy.resolveCall(
            account = NotificationAccountPolicy(
                notificationsEnabled = notificationsEnabled,
                messageSoundsEnabled = settingsPreferences.callSoundsEnabled.first(),
                vibrationEnabled = settingsPreferences.callVibrationEnabled.first(),
            ),
            conversation = overrides,
            quietHours = quietHoursPreferences.observe().first(),
            now = ZonedDateTime.now(),
            isFavorite = isFavoriteUser(owner, callerId),
            systemDndActive = SystemDnd.isActive(context),
        )
    }

    /** True when the sender of this push is in the user's favourites. */
    private suspend fun isFavoriteSender(owner: String, data: Map<String, String>): Boolean =
        isFavoriteUser(owner, data["sender_id"] ?: data["senderId"])

    private suspend fun isFavoriteUser(owner: String, userId: String?): Boolean {
        if (userId.isNullOrBlank()) return false
        return runCatching { favorites.observe(owner).first().contains(userId) }.getOrDefault(false)
    }

    /** True when the message mentions the user or replies to one of their messages. */
    private fun isMention(data: Map<String, String>): Boolean =
        data["mentions_me"].equals("true", ignoreCase = true) ||
            data["is_mention"].equals("true", ignoreCase = true) ||
            data["mentions"].equals("true", ignoreCase = true) ||
            data["is_reply"].equals("true", ignoreCase = true)
}

/** Maps the account-level preview enum onto the policy's resolved level. */
private fun NotificationPreview.toLevel(): NotificationPreviewLevel = when (this) {
    NotificationPreview.FULL -> NotificationPreviewLevel.FULL
    NotificationPreview.SENDER_ONLY -> NotificationPreviewLevel.SENDER_ONLY
    NotificationPreview.NONE -> NotificationPreviewLevel.NONE
}

/**
 * Pure decision helpers for push routing, kept separate from the Android
 * dependencies so they can be unit-tested without a device.
 */
internal object PushNotificationPolicy {
    /** A message notification is posted only when enabled and not muted. */
    fun shouldPostMessage(isMuted: Boolean, notificationsEnabled: Boolean): Boolean =
        notificationsEnabled && !isMuted
}
