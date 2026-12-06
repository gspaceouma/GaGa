package app.gagachat.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import app.gagachat.core.data.preferences.CallToneStyle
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

    /** Retained for backwards compatibility with older installs. */
    const val GENERAL = "gaga_general"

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
}
