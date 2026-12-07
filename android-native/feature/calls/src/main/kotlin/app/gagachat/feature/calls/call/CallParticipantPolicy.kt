package app.gagachat.feature.calls.call

/**
 * Client-side mirror of the `gaga_call_add_participant` rules.
 *
 * The server is the authority — this exists so the UI can avoid an obviously
 * doomed round trip and so the ordering of the checks is pinned by a unit test.
 * The order here matches the migration exactly: a finished call is reported
 * before "you are not a participant", and "already in the call" before any
 * chat/block checks.
 */
enum class AddParticipantBlock {
    CALL_NOT_LIVE,
    NOT_A_PARTICIPANT,
    ALREADY_IN_CALL,
    NOT_IN_CHAT,
    BLOCKED,
}

object CallParticipantPolicy {

    /**
     * Returns the first reason the invite would be rejected, or `null` when the
     * invite is allowed.
     */
    fun check(
        callLive: Boolean,
        callerIsParticipant: Boolean,
        inviteeInCall: Boolean,
        inviteeInChat: Boolean,
        blocked: Boolean,
    ): AddParticipantBlock? = when {
        !callLive -> AddParticipantBlock.CALL_NOT_LIVE
        !callerIsParticipant -> AddParticipantBlock.NOT_A_PARTICIPANT
        inviteeInCall -> AddParticipantBlock.ALREADY_IN_CALL
        !inviteeInChat -> AddParticipantBlock.NOT_IN_CHAT
        blocked -> AddParticipantBlock.BLOCKED
        else -> null
    }

    fun isAllowed(
        callLive: Boolean,
        callerIsParticipant: Boolean,
        inviteeInCall: Boolean,
        inviteeInChat: Boolean,
        blocked: Boolean,
    ): Boolean = check(callLive, callerIsParticipant, inviteeInCall, inviteeInChat, blocked) == null
}
