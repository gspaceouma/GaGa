package app.gagachat.core.model

import java.time.ZonedDateTime

/**
 * How much of a message may appear on the lock screen, after inheritance has
 * been resolved. [NotificationPreviewOverride.INHERIT] never survives into a
 * decision — the resolver always produces a concrete level so the notification
 * builder has no branch of its own to get wrong.
 */
enum class NotificationPreviewLevel { FULL, SENDER_ONLY, NONE }

/** Why a notification was not posted at all. */
enum class NotificationSuppression {
    /** The account-wide "Notifications" switch is off. */
    ACCOUNT_DISABLED,
    /** The conversation is muted permanently (account state, synced). */
    CONVERSATION_MUTED,
    /** A temporary mute set from the chat info screen is still running. */
    TIMED_MUTE,
    /** The chat is set to mentions-and-replies only and this is neither. */
    MENTIONS_ONLY,
}

/** Why a notification was posted but kept silent. */
enum class NotificationSilence {
    /** Account-wide message sounds are off. */
    ACCOUNT_SOUNDS_OFF,
    /** This one conversation was set to Silent. */
    CONVERSATION_SILENT,
    /** The app-level quiet hours window is active. */
    QUIET_HOURS,
    /** Android's own Do Not Disturb is active. */
    SYSTEM_DND,
}

/**
 * Account-level inputs to delivery. Kept as a small value type so the resolver
 * can be unit-tested without DataStore, Android or a Context.
 */
data class NotificationAccountPolicy(
    val notificationsEnabled: Boolean = true,
    val messageSoundsEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val preview: NotificationPreviewLevel = NotificationPreviewLevel.SENDER_ONLY,
)

/**
 * The single place that decides whether a notification is posted, whether it
 * makes a sound, how it vibrates and how much it reveals.
 *
 * Before this existed the decision was spread across [PushHandler] (preview and
 * mute), [NotificationHelper] (channel importance and permission) and the
 * channel definitions (sound). Three places meant three chances to disagree —
 * for example a muted chat could still buzz because the channel had vibration
 * while the handler only checked `isMuted` for the *post*, not the *buzz*.
 *
 * The resolver is pure: the caller supplies the instant, the zone, whether the
 * sender is a favourite, whether the message mentions the user, and whether the
 * system is in DND. That makes every rule testable and keeps the notification
 * path free of hidden clock or preference reads.
 */
object NotificationDeliveryPolicy {

    /**
     * Resolve delivery for a chat message.
     *
     * @param conversation per-chat overrides from the chat info screen
     * @param isMuted the permanent mute flag stored on the conversation row
     * @param quietHours the account quiet-hours schedule
     * @param now the current instant in the user's zone
     * @param isFavorite sender (1:1) or group is in the user's favourites
     * @param isMention the message mentions the user or replies to them
     * @param systemDndActive Android's NotificationManager DND filter is active
     * @param hideContent app lock is engaged or the user hid content on the
     *        lock screen; forces [NotificationPreviewLevel.NONE]
     */
    fun resolveMessage(
        account: NotificationAccountPolicy,
        conversation: ChatNotificationSettings,
        isMuted: Boolean,
        quietHours: QuietHours,
        now: ZonedDateTime,
        isFavorite: Boolean = false,
        isMention: Boolean = false,
        systemDndActive: Boolean = false,
        hideContent: Boolean = false,
    ): NotificationDelivery {
        val settings = conversation.withoutExpiredMute(now.toInstant().toEpochMilli())

        val suppression = when {
            !account.notificationsEnabled -> NotificationSuppression.ACCOUNT_DISABLED
            isMuted -> NotificationSuppression.CONVERSATION_MUTED
            settings.isTimedMuteActive(now.toInstant().toEpochMilli()) -> NotificationSuppression.TIMED_MUTE
            settings.mentionsOnly && !isMention -> NotificationSuppression.MENTIONS_ONLY
            else -> null
        }
        if (suppression != null) {
            return NotificationDelivery(
                post = false,
                sound = false,
                soundUri = null,
                vibration = NotificationVibration.OFF,
                preview = NotificationPreviewLevel.NONE,
                suppression = suppression,
            )
        }

        val silence = when {
            systemDndActive -> NotificationSilence.SYSTEM_DND
            QuietHoursPolicy.suppressesMessage(quietHours, now, isFavorite) -> NotificationSilence.QUIET_HOURS
            settings.sound == NotificationSoundMode.SILENT -> NotificationSilence.CONVERSATION_SILENT
            !account.messageSoundsEnabled -> NotificationSilence.ACCOUNT_SOUNDS_OFF
            else -> null
        }

        val soundAllowed = silence == null
        val vibrationAllowed = silence == null && account.vibrationEnabled

        return NotificationDelivery(
            post = true,
            sound = soundAllowed && settings.sound != NotificationSoundMode.SILENT,
            soundUri = if (soundAllowed && settings.sound == NotificationSoundMode.CUSTOM) settings.soundUri else null,
            vibration = resolveVibration(settings.vibration, vibrationAllowed),
            preview = resolvePreview(account.preview, settings.preview, hideContent),
            silence = silence,
        )
    }

    /**
     * Resolve delivery for an incoming call.
     *
     * Calls deliberately ignore the conversation mute: muting a chat means "stop
     * buzzing me about messages", not "let me miss your call". They also ignore
     * [ChatNotificationSettings.mentionsOnly] and the timed mute for the same
     * reason. Quiet hours only silence a call when the user explicitly turned
     * off "calls still ring".
     */
    fun resolveCall(
        account: NotificationAccountPolicy,
        conversation: ChatNotificationSettings,
        quietHours: QuietHours,
        now: ZonedDateTime,
        isFavorite: Boolean = false,
        systemDndActive: Boolean = false,
    ): NotificationDelivery {
        if (!account.notificationsEnabled) {
            return NotificationDelivery(
                post = false,
                sound = false,
                soundUri = null,
                vibration = NotificationVibration.OFF,
                preview = NotificationPreviewLevel.NONE,
                suppression = NotificationSuppression.ACCOUNT_DISABLED,
            )
        }
        val silenced = systemDndActive ||
            QuietHoursPolicy.suppressesCall(quietHours, now, isFavorite)
        return NotificationDelivery(
            post = true,
            sound = !silenced,
            soundUri = null,
            vibration = if (silenced) NotificationVibration.OFF else resolveVibration(conversation.vibration, true),
            preview = NotificationPreviewLevel.FULL,
            silence = if (silenced) {
                if (systemDndActive) NotificationSilence.SYSTEM_DND else NotificationSilence.QUIET_HOURS
            } else {
                null
            },
        )
    }

    /** Concrete preview level after inheritance and app-lock masking. */
    fun resolvePreview(
        account: NotificationPreviewLevel,
        override: NotificationPreviewOverride,
        hideContent: Boolean,
    ): NotificationPreviewLevel {
        if (hideContent) return NotificationPreviewLevel.NONE
        return when (override) {
            NotificationPreviewOverride.INHERIT -> account
            NotificationPreviewOverride.FULL -> NotificationPreviewLevel.FULL
            NotificationPreviewOverride.SENDER_ONLY -> NotificationPreviewLevel.SENDER_ONLY
            NotificationPreviewOverride.NONE -> NotificationPreviewLevel.NONE
        }
    }

    private fun resolveVibration(
        vibration: NotificationVibration,
        allowed: Boolean,
    ): NotificationVibration = when {
        !allowed -> NotificationVibration.OFF
        vibration == NotificationVibration.DEFAULT -> NotificationVibration.SHORT
        else -> vibration
    }
}

/**
 * The resolved answer. `post = false` means "do not create a notification at
 * all"; `post = true` with a non-null [silence] means "show it in the shade but
 * make no sound and no vibration".
 */
data class NotificationDelivery(
    val post: Boolean,
    val sound: Boolean,
    val soundUri: String?,
    val vibration: NotificationVibration,
    val preview: NotificationPreviewLevel,
    val suppression: NotificationSuppression? = null,
    val silence: NotificationSilence? = null,
) {
    val isSilent: Boolean get() = post && silence != null
}
