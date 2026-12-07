package app.gagachat.core.network.rest

/**
 * The server rejected a `gaga_call_add_participant` invite.
 *
 * The RPC returns `{"error": "<CODE>"}` instead of raising, so a rejection is a
 * normal response body rather than an HTTP failure. Carrying the code as a typed
 * value lets the repository turn it into a specific
 * [app.gagachat.core.common.result.AppError] (and therefore a specific sentence
 * in the UI) without string matching.
 */
class CallParticipantException(
    val code: Code,
    val rawCode: String,
) : Exception("Call invite rejected: $rawCode") {

    enum class Code {
        /** The call already ended or is in a terminal state. */
        CALL_NOT_LIVE,

        /** The caller is not on the participant list (anymore). */
        NOT_A_PARTICIPANT,

        /** The invitee is already in the call. */
        ALREADY_PARTICIPANT,

        /** The invitee is not a member of the call's chat. */
        NOT_CHAT_MEMBER,

        /** Either side has blocked the other. */
        BLOCKED,

        /** The session is gone; the user has to sign in again. */
        SESSION_INACTIVE,

        /** Bad request, unknown call/chat/user, or anything unrecognised. */
        OTHER,
    }

    companion object {
        fun fromWire(raw: String?): CallParticipantException {
            val code = when (raw) {
                "CALL_NOT_LIVE" -> Code.CALL_NOT_LIVE
                "NOT_A_PARTICIPANT" -> Code.NOT_A_PARTICIPANT
                "ALREADY_PARTICIPANT" -> Code.ALREADY_PARTICIPANT
                "NOT_CHAT_MEMBER" -> Code.NOT_CHAT_MEMBER
                "BLOCKED" -> Code.BLOCKED
                "UNAUTHENTICATED", "SESSION_INACTIVE" -> Code.SESSION_INACTIVE
                else -> Code.OTHER
            }
            return CallParticipantException(code, raw ?: "UNKNOWN")
        }
    }
}
