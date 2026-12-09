package app.gagachat.push

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import app.gagachat.MainActivity
import app.gagachat.R
import app.gagachat.core.model.NotificationDelivery
import app.gagachat.core.model.NotificationPreviewLevel
import app.gagachat.feature.calls.navigation.CallRoutes

/**
 * Builds and posts message/call notifications (PDF §8 / Master Spec §C).
 *
 * Every post is gated on the user's notification preference and the message
 * sound preference, so the in-app switches are real (not decorative). Tapping a
 * notification opens [MainActivity] with a deep link so the nav host routes to
 * the exact conversation, call or profile surface.
 *
 * Message notifications use [NotificationCompat.MessagingStyle] with a
 * per-conversation group so a thread stacks correctly, and carry inline reply
 * and mark-read actions backed by [NotificationReplyReceiver].
 */
object NotificationHelper {

    /**
     * Direct or group message notification.
     *
     * @param delivery the resolved decision from
     *   [app.gagachat.core.model.NotificationDeliveryPolicy]. It carries whether
     *   the notification may make a sound, how it vibrates and how much of the
     *   message may be shown. Passing the decision in (rather than a bare
     *   `soundEnabled` boolean) is what keeps the account setting, the per-chat
     *   override, quiet hours and system DND from disagreeing with each other.
     * @param channelId the channel that already carries the right tone and
     *   vibration; see [NotificationChannels.messageChannelFor].
     * @param messageId the server message id, used to key the notification when
     *   available so a later update replaces the same entry.
     * @param senderName/senderAvatar identify the sender inside MessagingStyle.
     * @param canReply when true an inline reply action is attached.
     */
    fun showMessage(
        context: Context,
        conversationId: String,
        title: String,
        body: String,
        delivery: NotificationDelivery,
        isGroup: Boolean = false,
        notificationsEnabled: Boolean = true,
        notificationId: Int = conversationId.hashCode(),
        messageId: String? = null,
        senderName: String? = null,
        senderAvatar: String? = null,
        canReply: Boolean = true,
        channelId: String? = null,
    ) {
        if (!notificationsEnabled || !delivery.post) return
        val channel = channelId
            ?: if (isGroup) NotificationChannels.GROUP_MESSAGES else NotificationChannels.MESSAGES
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = android.net.Uri.parse("gagachat://chat/$conversationId")
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // The preview level decides what the shade and lock screen may reveal.
        // Hiding content is not cosmetic: a "Hide everything" chat must not leak
        // its text through the notification body.
        val previewTitle = when (delivery.preview) {
            NotificationPreviewLevel.NONE -> "GaGa Chat"
            else -> title
        }
        val previewBody = when (delivery.preview) {
            NotificationPreviewLevel.FULL -> body
            NotificationPreviewLevel.SENDER_ONLY -> if (isGroup) "New messages" else "New message"
            NotificationPreviewLevel.NONE -> "Open GaGa to view"
        }

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview(context, channel))
            .setContentTitle(previewTitle)
            .setContentText(previewBody)
            .setAutoCancel(true)
            .setCategory(if (isGroup) NotificationCompat.CATEGORY_SOCIAL else NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                if (delivery.sound) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT,
            )
            .setContentIntent(pending)
            // Per-conversation group: each thread collapses into its own stack
            // instead of every chat sharing one app-wide pile.
            .setGroup(groupKey(conversationId))
            // Android 11+ conversation-aware bundling.
            .setShortcutId(conversationId)

        if (delivery.preview == NotificationPreviewLevel.FULL) {
            val sender = Person.Builder()
                .setName(senderName?.takeIf { it.isNotBlank() } ?: title)
                .setKey(conversationId)
                .build()
            val me = Person.Builder().setName("You").build()
            builder.setStyle(
                NotificationCompat.MessagingStyle(me)
                    .setConversationTitle(if (isGroup) title else null)
                    .addMessage(body, System.currentTimeMillis(), sender),
            )
        }

        // The channel already has the right tone in the common case, but quiet
        // hours and system DND are resolved per message and must silence a
        // channel that would otherwise ring.
        if (!delivery.sound) builder.setSilent(true)

        if (canReply) {
            builder.addAction(replyAction(context, conversationId, notificationId))
            builder.addAction(markReadAction(context, conversationId, notificationId))
        }

        val posted = post(context, notificationId, builder.build())
        if (posted) postGroupSummary(context, channel, conversationId, notificationId)
    }

    /** Inline reply action backed by [NotificationReplyReceiver]. */
    private fun replyAction(context: Context, conversationId: String, requestCode: Int): NotificationCompat.Action {
        val remoteInput = RemoteInput.Builder(NotificationReplyReceiver.EXTRA_REPLY)
            .setLabel("Reply")
            .build()
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = NotificationReplyReceiver.ACTION_REPLY
            putExtra(NotificationReplyReceiver.EXTRA_CONVERSATION_ID, conversationId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return NotificationCompat.Action.Builder(R.drawable.ic_notification, "Reply", pending)
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()
    }

    /** Mark-read action backed by [NotificationReplyReceiver]. */
    private fun markReadAction(context: Context, conversationId: String, requestCode: Int): NotificationCompat.Action {
        val intent = Intent(context, NotificationReplyReceiver::class.java).apply {
            action = NotificationReplyReceiver.ACTION_MARK_READ
            putExtra(NotificationReplyReceiver.EXTRA_CONVERSATION_ID, conversationId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode + 100_000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Action.Builder(0, "Mark read", pending).build()
    }

    /**
     * Incoming call — respects sound/vibration preferences and system DND.
     *
     * [callId] is the server-side call row id. It is what lets a tap land on the
     * *incoming* call surface with enough information to actually accept the
     * call: the screen then asks the `livekit-token` Edge Function for its own
     * LiveKit access token. No credential is ever carried in the notification.
     */
    fun showIncomingCall(
        context: Context,
        conversationId: String,
        callerName: String,
        isVideo: Boolean,
        callId: String? = null,
        soundEnabled: Boolean = true,
        vibrationEnabled: Boolean = true,
        notificationsEnabled: Boolean = true,
        notificationId: Int = conversationId.hashCode() + 1,
    ) {
        if (!notificationsEnabled) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = android.net.Uri.parse(incomingCallUri(conversationId, callId, isVideo))
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val kind = if (isVideo) "Video call" else "Voice call"
        val channel = when {
            soundEnabled && vibrationEnabled -> NotificationChannels.CALLS
            soundEnabled -> NotificationChannels.CALLS_NO_VIBRATION
            vibrationEnabled -> NotificationChannels.CALLS_VIBRATION_ONLY
            else -> NotificationChannels.CALLS_QUIET
        }
        // Accept/Decline actions deep-link into the incoming-call route carrying
        // an `action` parameter. They are only offered when the server issued a
        // callId, so a stale invite can never be answered blindly.
        val actions = if (!callId.isNullOrBlank()) {
            val accept = PendingIntent.getActivity(
                context,
                notificationId + 200_000,
                callActionIntent(context, conversationId, callId, isVideo, CallRoutes.ACTION_ACCEPT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val decline = PendingIntent.getActivity(
                context,
                notificationId + 300_000,
                callActionIntent(context, conversationId, callId, isVideo, CallRoutes.ACTION_DECLINE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            accept to decline
        } else {
            null
        }

        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(callerName)
            .setContentText("Incoming $kind")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview(context, channel))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setTimeoutAfter(45_000L)
            .setAutoCancel(true)
            .setFullScreenIntent(pending, true)
            .setContentIntent(pending)
            .apply {
                if (actions != null) {
                    addAction(R.drawable.ic_notification, "Decline", actions.second)
                    addAction(R.drawable.ic_notification, "Accept", actions.first)
                }
            }
            .build()

        post(context, notificationId, notification)
    }

    /**
     * Deep link for an incoming call:
     * `gagachat://call/<conversationId>?callId=<id>&video=<bool>`.
     *
     * The call id and media kind travel as query parameters so the incoming-call
     * route can be rebuilt without another network round-trip. When [callId] is
     * missing the bare link is used, which the router deliberately resolves to
     * the Calls tab rather than to a call screen that could not be answered.
     */
    private fun incomingCallUri(
        conversationId: String,
        callId: String?,
        isVideo: Boolean,
        action: String? = null,
    ): String {
        val base = "gagachat://call/${android.net.Uri.encode(conversationId)}"
        if (callId.isNullOrBlank()) return base
        val actionPart = if (action.isNullOrBlank()) "" else "&action=${android.net.Uri.encode(action)}"
        return "$base?callId=${android.net.Uri.encode(callId)}&video=$isVideo$actionPart"
    }

    /**
     * Builds the tap/action intent for an incoming-call notification. The
     * [action] (accept/decline) travels on the deep link so the call screen can
     * honour it once it reaches the ringing state.
     */
    private fun callActionIntent(
        context: Context,
        conversationId: String,
        callId: String,
        isVideo: Boolean,
        action: String,
    ): Intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = android.net.Uri.parse(
            incomingCallUri(conversationId, callId, isVideo, action),
        )
    }

    /** Missed call notification; tapping opens the Calls tab, with a callback action. */
    fun showMissedCall(
        context: Context,
        conversationId: String,
        callerName: String,
        isVideo: Boolean,
        notificationsEnabled: Boolean = true,
        notificationId: Int = conversationId.hashCode() + 2,
    ) {
        if (!notificationsEnabled) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = android.net.Uri.parse("gagachat://calls")
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Callback opens the conversation's call surface so the user can start a
        // fresh outgoing call without hunting through the Calls tab.
        val callbackIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = android.net.Uri.parse("gagachat://call/${android.net.Uri.encode(conversationId)}")
        }
        val callbackPending = PendingIntent.getActivity(
            context,
            notificationId + 100_000,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val kind = if (isVideo) "video call" else "voice call"
        val notification = NotificationCompat.Builder(context, NotificationChannels.MISSED_CALLS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Missed $kind")
            .setContentText(callerName)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview(context, NotificationChannels.MISSED_CALLS))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pending)
            .addAction(0, "Call back", callbackPending)
            .build()

        post(context, notificationId, notification)
    }

    /**
     * Generic notification used for friend requests, accepted requests and
     * security alerts. [route] is an in-app route the tap should resolve to.
     */
    fun showGeneral(
        context: Context,
        id: Int,
        title: String,
        body: String,
        route: String? = null,
        security: Boolean = false,
        friendEvent: Boolean = false,
        soundEnabled: Boolean = true,
        notificationsEnabled: Boolean = true,
    ) {
        if (!notificationsEnabled) return
        val channel = when {
            security -> NotificationChannels.SECURITY
            friendEvent -> NotificationChannels.FRIEND_REQUESTS
            else -> NotificationChannels.MESSAGES
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (route != null) data = android.net.Uri.parse("gagachat://$route")
        }
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview(context, channel))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
        if (!soundEnabled) builder.setSilent(true)

        post(context, id, builder.build())
    }

    private fun privatePreview(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("GaGa Chat")
            .setContentText("Open GaGa to view")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    /**
     * Posts the summary for one conversation's group.
     *
     * Android only renders a group summary once the group has more than one
     * child, so a single message still appears as the message itself rather than
     * as a "New messages" placeholder.
     */
    private fun postGroupSummary(
        context: Context,
        channel: String,
        conversationId: String,
        notificationId: Int,
    ) {
        val summary = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("GaGa Chat")
            .setContentText("New messages")
            .setGroup(groupKey(conversationId))
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(privatePreview(context, channel))
            .build()
        post(context, notificationId + GROUP_SUMMARY_OFFSET, summary)
    }

    private fun post(context: Context, id: Int, notification: android.app.Notification): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (android.os.Build.VERSION.SDK_INT >= 26 &&
            manager.getNotificationChannel(notification.channelId)?.importance == android.app.NotificationManager.IMPORTANCE_NONE
        ) return false
        // Explicit runtime-permission gate (Android 13+). Checking here — rather
        // than relying only on catching the exception below — keeps the intent
        // clear and satisfies the platform's permission contract.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return runCatching { manager.notify(id, notification); true }.getOrDefault(false)
    }

    /** An update notice uses a fixed, trusted in-app destination, not an FCM-provided URL. */
    fun showAppUpdate(
        context: Context,
        versionName: String,
        required: Boolean,
        notificationsEnabled: Boolean,
    ): Boolean {
        if (!notificationsEnabled) return false
        val id = "gaga-update-$versionName".hashCode()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            // Opens the in-app update screen, where the user can download and
            // install the new build without ever leaving GaGa.
            data = android.net.Uri.parse("gagachat://settings/app-update")
        }
        val pending = PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (required) "GaGa update required" else "GaGa update available"
        val message = "Version $versionName is ready. Tap to review the update."
        val notification = NotificationCompat.Builder(context, NotificationChannels.UPDATES)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .addAction(0, "Update now", pending)
            .build()
        return post(context, id, notification)
    }

    /** Cancels the deterministic incoming-call notification for a conversation. */
    fun cancelIncomingCall(context: Context, conversationId: String) {
        cancel(context, conversationId.hashCode() + 1)
    }

    /**
     * Cancels every notification for one conversation: the message entry and its
     * group summary. Used by mark-as-read and by the reply receiver.
     */
    fun cancelConversation(context: Context, conversationId: String) {
        val base = conversationId.hashCode()
        cancel(context, base)
        cancel(context, base + GROUP_SUMMARY_OFFSET)
    }

    /** Cancels a previously posted notification (e.g. an incoming call that ended). */
    fun cancel(context: Context, id: Int) {
        runCatching { NotificationManagerCompat.from(context).cancel(id) }
    }

    /** Per-conversation group so threads stack independently. */
    private fun groupKey(conversationId: String) = "$GROUP_KEY_MESSAGES:$conversationId"

    private const val GROUP_KEY_MESSAGES = "gaga_messages_group"

    /** Offset that keeps a group summary from colliding with the message id. */
    private const val GROUP_SUMMARY_OFFSET = 50_000
}
