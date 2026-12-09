package app.gagachat.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import app.gagachat.core.data.preferences.CallToneStyle
import app.gagachat.core.model.ChatNotificationSettings
import app.gagachat.core.model.NotificationSoundMode
import app.gagachat.core.model.NotificationVibration
import app.gagachat.feature.calls.call.CallToneAssets

/**
 * Notification channels (PDF §8 / Master Spec §C — notifications).
 *
 * Each event family gets its own channel so users can mute one without the
 * others, matching the final product structure:
 *
 *   GaGa Notifications
 *   ├── Messages
 *   ├── Group Messages
 *   ├── Incoming Calls
 *   ├── Missed Calls
 *   └── Important / Security
 *
 * Incoming calls use a high-importance channel with the **same bundled GaGa
 * ringtone the in-app call screen plays** (see [CallToneAssets]), so a call
 * sounds identical whether GaGa is foregrounded, backgrounded or the screen is
 * locked. The channel ids are stable — changing them would orphan a user's
 * existing notification preferences. Because Android freezes a channel's sound
 * after creation, [applyCallToneStyle] recreates only the call channels when the
 * selected tone changes, copying the user's importance and vibration settings
 * across so a muted channel stays muted.
 */
object NotificationChannels {
    const val MESSAGES = "gaga_messages"
    const val FRIEND_REQUESTS = "gaga_friend_requests"
    const val GROUP_MESSAGES = "gaga_group_messages"
    const val CALLS = "gaga_calls"
    const val CALLS_NO_VIBRATION = "gaga_calls_sound_only"
    const val CALLS_VIBRATION_ONLY = "gaga_calls_vibration_only"
    const val CALLS_QUIET = "gaga_calls_quiet"
    const val MISSED_CALLS = "gaga_missed_calls"
    const val SECURITY = "gaga_security"
    const val UPDATES = "gaga_updates"

    /**
     * Message-channel variants for per-chat overrides.
     *
     * Android freezes a channel's sound and vibration once it is created, so a
     * per-chat tone cannot be applied by changing a notification's extras — the
     * notification must be posted on a channel that already has the right
     * sound. Rather than create one channel per chat (which would put hundreds
     * of entries in the system settings list), GaGa uses a small fixed matrix of
     * combinations, plus one channel per distinct custom tone URI.
     */
    const val MESSAGES_SILENT = "gaga_messages_silent"
    const val MESSAGES_VIBRATE_ONLY = "gaga_messages_vibrate_only"
    const val MESSAGES_SOUND_ONLY = "gaga_messages_sound_only"
    const val MESSAGES_SHORT_VIBRATE = "gaga_messages_short_vibrate"
    const val MESSAGES_LONG_VIBRATE = "gaga_messages_long_vibrate"

    /** Prefix for the one-channel-per-custom-tone family. */
    const val MESSAGES_CUSTOM_PREFIX = "gaga_messages_custom_"

    /** Retained for backwards compatibility with older installs. */
    const val GENERAL = "gaga_general"

    private val SHORT_VIBRATION = longArrayOf(0L, 120L)
    private val LONG_VIBRATION = longArrayOf(0L, 400L, 180L, 400L)

    private data class CallChannelSpec(
        val id: String,
        val name: String,
        val sound: Boolean,
        val vibration: Boolean,
    )

    private fun callChannelSpecs() = listOf(
        CallChannelSpec(CALLS, "Incoming Calls", sound = true, vibration = true),
        CallChannelSpec(CALLS_NO_VIBRATION, "Incoming calls • sound only", sound = true, vibration = false),
        CallChannelSpec(CALLS_VIBRATION_ONLY, "Incoming calls • vibration only", sound = false, vibration = true),
        CallChannelSpec(CALLS_QUIET, "Incoming calls • silent", sound = false, vibration = false),
    )

    fun createAll(context: Context, toneStyle: CallToneStyle = CallToneStyle.GTA) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val soundAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES,
                "Messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "New direct chat messages"
                enableVibration(true)
                setSound(defaultSound, soundAttrs)
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                FRIEND_REQUESTS,
                "Friend Requests",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "New friend requests and accepted invitations"
                enableVibration(true)
                setSound(defaultSound, soundAttrs)
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                GROUP_MESSAGES,
                "Group Messages",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "New group chat messages"
                enableVibration(true)
                setSound(defaultSound, soundAttrs)
            },
        )

        // Per-chat override variants. Importance stays DEFAULT so they still
        // appear in the shade and on the lock screen, but they never peek.
        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES_SILENT,
                "Messages \u2022 silent",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Chats you set to notify without a sound or vibration"
                setSound(null, null)
                enableVibration(false)
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES_VIBRATE_ONLY,
                "Messages \u2022 vibration only",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Chats you set to vibrate without a tone"
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = SHORT_VIBRATION
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES_SOUND_ONLY,
                "Messages \u2022 sound only",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Chats you set to ring without vibrating"
                setSound(defaultSound, soundAttrs)
                enableVibration(false)
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES_SHORT_VIBRATE,
                "Messages \u2022 short vibration",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Chats you set to a short vibration"
                setSound(defaultSound, soundAttrs)
                enableVibration(true)
                vibrationPattern = SHORT_VIBRATION
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGES_LONG_VIBRATE,
                "Messages \u2022 long vibration",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Chats you set to a long vibration"
                setSound(defaultSound, soundAttrs)
                enableVibration(true)
                vibrationPattern = LONG_VIBRATION
            },
        )

        // Incoming-call channels carry the bundled GaGa ringtone (GTA by default).
        createCallChannels(context, manager, toneStyle)

        manager.createNotificationChannel(
            NotificationChannel(
                MISSED_CALLS,
                "Missed Calls",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Missed voice and video calls"
                enableVibration(true)
                setSound(defaultSound, soundAttrs)
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                UPDATES,
                "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "New GaGa Chat versions and important upgrade notices"
            },
        )

        manager.createNotificationChannel(
            NotificationChannel(
                SECURITY,
                "Important / Security",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Account, login and security alerts"
                enableVibration(true)
                setSound(defaultSound, soundAttrs)
            },
        )

        // Legacy channel kept so existing preferences are not orphaned.
        manager.createNotificationChannel(
            NotificationChannel(
                GENERAL,
                "General",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Account and app updates"
            },
        )
    }

    /**
     * Re-points the incoming-call channels at [style]'s ringtone.
     *
     * Android does not let an app change a channel's sound in place, so a
     * channel whose sound differs is deleted and recreated with the same id,
     * importance and vibration setting. Called on app start and whenever the
     * user picks a different ringtone in Settings.
     */
    fun applyCallToneStyle(context: Context, style: CallToneStyle) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        createCallChannels(context, manager, style)
    }

    private fun createCallChannels(
        context: Context,
        manager: NotificationManager,
        style: CallToneStyle,
    ) {
        val ringtoneAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val ringtoneUri = CallToneAssets.incomingSoundUri(context, style)

        callChannelSpecs().forEach { spec ->
            val desiredSound = if (spec.sound) ringtoneUri else null
            val existing = manager.getNotificationChannel(spec.id)
            // Nothing to do when the channel already plays the right sound.
            if (existing != null && existing.sound == desiredSound) return@forEach

            val importance = existing?.importance
                ?.takeIf { it != NotificationManager.IMPORTANCE_UNSPECIFIED }
                ?: NotificationManager.IMPORTANCE_HIGH
            val vibration = existing?.shouldVibrate() ?: spec.vibration
            val description = when (spec.id) {
                CALLS -> "Incoming voice and video calls"
                CALLS_NO_VIBRATION -> "Incoming calls that ring without vibrating"
                CALLS_VIBRATION_ONLY -> "Incoming calls that vibrate silently"
                else -> "Incoming calls with no sound or vibration"
            }

            if (existing != null) manager.deleteNotificationChannel(spec.id)
            manager.createNotificationChannel(
                NotificationChannel(spec.id, spec.name, importance).apply {
                    this.description = description
                    enableVibration(vibration)
                    setBypassDnd(false)
                    setSound(desiredSound, ringtoneAttrs)
                },
            )
        }
    }

    /**
     * Picks the message channel that already carries the right sound and
     * vibration for [settings].
     *
     * Returns [GROUP_MESSAGES] or [MESSAGES] when the chat has no override, so
     * the default experience keeps the two channels users already know. A custom
     * tone gets its own channel, created on demand and named after the tone so
     * the system settings list stays comprehensible.
     */
    fun messageChannelFor(
        context: Context,
        settings: ChatNotificationSettings,
        isGroup: Boolean,
    ): String {
        val silentSound = settings.sound == NotificationSoundMode.SILENT
        val vibrates = settings.vibration != NotificationVibration.OFF

        if (silentSound) {
            return if (vibrates) MESSAGES_VIBRATE_ONLY else MESSAGES_SILENT
        }
        if (!vibrates) return MESSAGES_SOUND_ONLY
        // `soundUri` is a public property declared in another module, so the
        // compiler cannot smart-cast it after the null check. Read it once into
        // a local and test that instead.
        val customUri = settings.soundUri
        if (settings.sound == NotificationSoundMode.CUSTOM && !customUri.isNullOrBlank()) {
            return ensureCustomMessageChannel(context, customUri, settings.vibration)
        }
        return when (settings.vibration) {
            NotificationVibration.SHORT -> MESSAGES_SHORT_VIBRATE
            NotificationVibration.LONG -> MESSAGES_LONG_VIBRATE
            // DEFAULT and OFF-with-sound both fall back to the account channels.
            else -> if (isGroup) GROUP_MESSAGES else MESSAGES
        }
    }

    /**
     * Creates (or reuses) the channel for one custom tone URI.
     *
     * The channel id is derived from the URI so the same tone shared by several
     * chats maps to one channel. A URI that cannot be parsed as a sound still
     * gets a channel, but with no sound — failing to a silent notification is
     * better than failing to post at all.
     */
    fun ensureCustomMessageChannel(
        context: Context,
        soundUri: String,
        vibration: NotificationVibration,
    ): String {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return MESSAGES
        val id = MESSAGES_CUSTOM_PREFIX + Integer.toHexString(soundUri.hashCode())
        if (manager.getNotificationChannel(id) != null) return id

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val uri = runCatching { android.net.Uri.parse(soundUri) }.getOrNull()
        val label = uri?.lastPathSegment?.takeIf { it.isNotBlank() } ?: "Custom tone"
        manager.createNotificationChannel(
            NotificationChannel(id, "Messages \u2022 $label", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Chats you gave a custom notification tone"
                enableVibration(vibration != NotificationVibration.OFF)
                if (vibration == NotificationVibration.LONG) vibrationPattern = LONG_VIBRATION
                if (vibration == NotificationVibration.SHORT) vibrationPattern = SHORT_VIBRATION
                setSound(uri, attrs)
            },
        )
        return id
    }

    /**
     * Deletes custom-tone channels that no chat references any more.
     *
     * Without this, changing a chat's tone five times would leave five channels
     * in the system settings list forever. Called after a settings change with
     * the URIs that are still in use.
     */
    fun pruneCustomMessageChannels(context: Context, keepUris: Set<String>) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val keepIds = keepUris.mapNotNull { uri ->
            runCatching { MESSAGES_CUSTOM_PREFIX + Integer.toHexString(uri.hashCode()) }.getOrNull()
        }.toSet()
        manager.notificationChannels
            .map { it.id }
            .filter { it.startsWith(MESSAGES_CUSTOM_PREFIX) && it !in keepIds }
            .forEach { manager.deleteNotificationChannel(it) }
    }
}
