package app.gagachat.core.model

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class NotificationDeliveryPolicyTest {

    private val zone = ZoneId.of("Asia/Dhaka")
    private fun at(text: String): ZonedDateTime = ZonedDateTime.of(LocalDateTime.parse(text), zone)

    private val daytime = at("2026-10-14T12:00:00")
    private val quietNow = at("2026-10-14T23:30:00")

    private val quietHours = QuietHours(
        enabled = true,
        startMinuteOfDay = 22 * 60,
        endMinuteOfDay = 7 * 60,
    )

    private val account = NotificationAccountPolicy()
    private val defaults = ChatNotificationSettings()

    private fun resolve(
        conversation: ChatNotificationSettings = defaults,
        isMuted: Boolean = false,
        quiet: QuietHours = QuietHours(enabled = false),
        now: ZonedDateTime = daytime,
        isFavorite: Boolean = false,
        isMention: Boolean = false,
        systemDnd: Boolean = false,
        hideContent: Boolean = false,
        accountPolicy: NotificationAccountPolicy = account,
    ) = NotificationDeliveryPolicy.resolveMessage(
        account = accountPolicy,
        conversation = conversation,
        isMuted = isMuted,
        quietHours = quiet,
        now = now,
        isFavorite = isFavorite,
        isMention = isMention,
        systemDndActive = systemDnd,
        hideContent = hideContent,
    )

    @Test
    fun ordinaryMessagePostsWithSoundAndSenderOnlyPreview() {
        val decision = resolve()
        assertTrue(decision.post)
        assertTrue(decision.sound)
        assertEquals(NotificationPreviewLevel.SENDER_ONLY, decision.preview)
        assertNull(decision.suppression)
        assertNull(decision.silence)
    }

    @Test
    fun accountSwitchOffSuppressesEverything() {
        val decision = resolve(accountPolicy = account.copy(notificationsEnabled = false))
        assertFalse(decision.post)
        assertEquals(NotificationSuppression.ACCOUNT_DISABLED, decision.suppression)
        assertEquals(NotificationVibration.OFF, decision.vibration)
        assertEquals(NotificationPreviewLevel.NONE, decision.preview)
    }

    @Test
    fun permanentMuteSuppressesEvenWithMentions() {
        val decision = resolve(isMuted = true, isMention = true)
        assertFalse(decision.post)
        assertEquals(NotificationSuppression.CONVERSATION_MUTED, decision.suppression)
    }

    @Test
    fun timedMuteExpiresOnItsOwn() {
        val until = quietNow.plusHours(1).toInstant().toEpochMilli()
        val muted = defaults.copy(mutedUntilEpochMs = until)
        assertFalse(resolve(conversation = muted, now = quietNow).post)
        assertEquals(
            NotificationSuppression.TIMED_MUTE,
            resolve(conversation = muted, now = quietNow).suppression,
        )
        // One minute after the deadline the chat notifies again without the user
        // having to reopen the screen.
        val after = quietNow.plusHours(1).plusMinutes(1)
        assertTrue(resolve(conversation = muted, now = after).post)
    }

    @Test
    fun mentionsOnlySuppressesPlainMessagesButNotMentions() {
        val mentionsOnly = defaults.copy(mentionsOnly = true)
        assertEquals(
            NotificationSuppression.MENTIONS_ONLY,
            resolve(conversation = mentionsOnly).suppression,
        )
        assertTrue(resolve(conversation = mentionsOnly, isMention = true).post)
    }

    @Test
    fun quietHoursSilencesInsteadOfHiding() {
        val decision = resolve(quiet = quietHours, now = quietNow)
        assertTrue(decision.post)
        assertFalse(decision.sound)
        assertEquals(NotificationSilence.QUIET_HOURS, decision.silence)
        assertEquals(NotificationVibration.OFF, decision.vibration)
        assertTrue(decision.isSilent)
    }

    @Test
    fun favouritesPierceQuietHours() {
        val decision = resolve(quiet = quietHours, now = quietNow, isFavorite = true)
        assertTrue(decision.post)
        assertTrue(decision.sound)
        assertNull(decision.silence)
    }

    @Test
    fun systemDndWinsOverQuietHours() {
        val decision = resolve(quiet = quietHours, now = quietNow, systemDnd = true)
        assertEquals(NotificationSilence.SYSTEM_DND, decision.silence)
    }

    @Test
    fun perChatSilentKeepsTheNotificationButDropsTheTone() {
        val decision = resolve(conversation = defaults.copy(sound = NotificationSoundMode.SILENT))
        assertTrue(decision.post)
        assertFalse(decision.sound)
        assertEquals(NotificationSilence.CONVERSATION_SILENT, decision.silence)
    }

    @Test
    fun customToneIsOnlyCarriedWhenSoundIsAllowed() {
        val custom = defaults.copy(sound = NotificationSoundMode.CUSTOM, soundUri = "content://media/7")
        assertEquals("content://media/7", resolve(conversation = custom).soundUri)
        // During quiet hours the URI must not leak into the builder, otherwise the
        // channel would still play it.
        assertNull(resolve(conversation = custom, quiet = quietHours, now = quietNow).soundUri)
    }

    @Test
    fun accountSoundsOffSilencesButStillShows() {
        val decision = resolve(accountPolicy = account.copy(messageSoundsEnabled = false))
        assertTrue(decision.post)
        assertFalse(decision.sound)
        assertEquals(NotificationSilence.ACCOUNT_SOUNDS_OFF, decision.silence)
    }

    @Test
    fun vibrationOverrideIsHonoured() {
        assertEquals(NotificationVibration.LONG, resolve(conversation = defaults.copy(vibration = NotificationVibration.LONG)).vibration)
        assertEquals(NotificationVibration.OFF, resolve(conversation = defaults.copy(vibration = NotificationVibration.OFF)).vibration)
        assertEquals(NotificationVibration.SHORT, resolve(conversation = defaults.copy(vibration = NotificationVibration.DEFAULT)).vibration)
        assertEquals(
            NotificationVibration.OFF,
            resolve(accountPolicy = account.copy(vibrationEnabled = false)).vibration,
        )
    }

    @Test
    fun previewOverrideBeatsAccountSettingAndLockForcesNone() {
        assertEquals(
            NotificationPreviewLevel.FULL,
            resolve(conversation = defaults.copy(preview = NotificationPreviewOverride.FULL)).preview,
        )
        assertEquals(
            NotificationPreviewLevel.NONE,
            resolve(conversation = defaults.copy(preview = NotificationPreviewOverride.NONE)).preview,
        )
        assertEquals(
            NotificationPreviewLevel.NONE,
            resolve(conversation = defaults.copy(preview = NotificationPreviewOverride.FULL), hideContent = true).preview,
        )
        assertEquals(
            NotificationPreviewLevel.FULL,
            resolve(
                conversation = defaults.copy(preview = NotificationPreviewOverride.INHERIT),
                accountPolicy = account.copy(preview = NotificationPreviewLevel.FULL),
            ).preview,
        )
    }

    @Test
    fun callsIgnoreConversationMuteAndMentionsOnly() {
        val decision = NotificationDeliveryPolicy.resolveCall(
            account = account,
            conversation = defaults.copy(mentionsOnly = true, mutedUntilEpochMs = quietNow.toInstant().toEpochMilli()),
            quietHours = QuietHours(enabled = false),
            now = daytime,
        )
        assertTrue(decision.post)
        assertTrue(decision.sound)
        assertEquals(NotificationPreviewLevel.FULL, decision.preview)
    }

    @Test
    fun callsAreSilencedByQuietHoursOnlyWhenCallsStillRingIsOff() {
        val ringing = NotificationDeliveryPolicy.resolveCall(account, defaults, quietHours, quietNow)
        assertTrue(ringing.sound)

        val silent = NotificationDeliveryPolicy.resolveCall(
            account,
            defaults,
            quietHours.copy(callsStillRing = false),
            quietNow,
        )
        assertTrue(silent.post)
        assertFalse(silent.sound)
        assertEquals(NotificationSilence.QUIET_HOURS, silent.silence)
    }

    @Test
    fun callsAreSuppressedOnlyWhenNotificationsAreOff() {
        val decision = NotificationDeliveryPolicy.resolveCall(
            account = account.copy(notificationsEnabled = false),
            conversation = defaults,
            quietHours = QuietHours(enabled = false),
            now = daytime,
        )
        assertFalse(decision.post)
        assertEquals(NotificationSuppression.ACCOUNT_DISABLED, decision.suppression)
    }
}
