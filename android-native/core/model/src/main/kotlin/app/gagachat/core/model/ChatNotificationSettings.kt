package app.gagachat.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Per-conversation notification overrides (Master Spec §C — notifications).
 *
 * The account-wide switches in Settings decide the default for every chat. This
 * type is the *exception* layer a user sets from a single chat's info screen:
 * a different tone for one person, a longer vibration for a group, a preview
 * that stays hidden even when previews are on globally, or a temporary mute
 * that expires on its own.
 *
 * Every field is deliberately tri-state ([INHERIT]-style) so "I did not choose"
 * can never be confused with "I chose the default value". That distinction is
 * what makes the settings honest: clearing an override restores the account
 * setting instead of freezing whatever the account setting happened to be at
 * the moment the row was first rendered.
 *
 * Persistence is local (DataStore, account-scoped). A per-device tone choice is
 * not account data — a tablet without a speaker should not inherit a phone's
 * custom ringtone — so nothing here is written to the backend.
 */
@Serializable
data class ChatNotificationSettings(
    /** Where the notification tone comes from. */
    val sound: NotificationSoundMode = NotificationSoundMode.DEFAULT,
    /**
     * Android `content://` or `file://` URI for [NotificationSoundMode.CUSTOM].
     * Stored as text because it is handed straight to the platform; it is never
     * resolved or fetched by GaGa.
     */
    @SerialName("sound_uri") val soundUri: String? = null,
    val vibration: NotificationVibration = NotificationVibration.DEFAULT,
    /** Preview override for this chat only. */
    val preview: NotificationPreviewOverride = NotificationPreviewOverride.INHERIT,
    /**
     * Temporary mute. Wall-clock epoch milliseconds after which notifications
     * resume, or null for "not muted". A permanent mute stays on the
     * conversation row (`isMuted`) because that is account state the other
     * device must observe; a timed mute is a local convenience.
     */
    @SerialName("muted_until") val mutedUntilEpochMs: Long? = null,
    /**
     * Only notify for @mentions and replies in this conversation. Useful for
     * large groups where every message would otherwise buzz.
     */
    @SerialName("mentions_only") val mentionsOnly: Boolean = false,
) {
    /** True when every field is at its inherit/default value. */
    val isDefault: Boolean
        get() = this == ChatNotificationSettings()

    /** True when a timed mute is still in the future at [nowEpochMs]. */
    fun isTimedMuteActive(nowEpochMs: Long): Boolean =
        mutedUntilEpochMs != null && mutedUntilEpochMs > nowEpochMs

    /**
     * Returns this settings object with an expired timed mute removed, so a
     * stale "muted until yesterday" value cannot keep suppressing notifications
     * if the user never reopens the screen.
     */
    fun withoutExpiredMute(nowEpochMs: Long): ChatNotificationSettings =
        if (mutedUntilEpochMs != null && mutedUntilEpochMs <= nowEpochMs) copy(mutedUntilEpochMs = null)
        else this
}

/** Tone source for one conversation. */
@Serializable
enum class NotificationSoundMode(val label: String) {
    /** Use the account-wide "Message sounds" setting and channel tone. */
    DEFAULT("Default"),
    /** Never play a tone for this chat. */
    SILENT("Silent"),
    /** Play [ChatNotificationSettings.soundUri]. */
    CUSTOM("Custom tone"),
}

/** Vibration behaviour for one conversation. */
@Serializable
enum class NotificationVibration(val label: String) {
    /** Follow the account-wide vibration setting. */
    DEFAULT("Default"),
    OFF("Off"),
    SHORT("Short"),
    LONG("Long"),
}

/** How much of a message this conversation may show on the lock screen. */
@Serializable
enum class NotificationPreviewOverride(val label: String) {
    /** Follow the account-wide preview setting. */
    INHERIT("Use account setting"),
    FULL("Show sender and message"),
    SENDER_ONLY("Show sender only"),
    NONE("Hide everything"),
}
