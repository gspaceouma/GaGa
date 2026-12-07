package app.gagachat.feature.calls.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallParticipantPolicyTest {

    private fun check(
        callLive: Boolean = true,
        callerIsParticipant: Boolean = true,
        inviteeInCall: Boolean = false,
        inviteeInChat: Boolean = true,
        blocked: Boolean = false,
    ) = CallParticipantPolicy.check(callLive, callerIsParticipant, inviteeInCall, inviteeInChat, blocked)

    @Test
    fun `happy path is allowed`() {
        assertNull(check())
        assertTrue(
            CallParticipantPolicy.isAllowed(
                callLive = true,
                callerIsParticipant = true,
                inviteeInCall = false,
                inviteeInChat = true,
                blocked = false,
            ),
        )
    }

    @Test
    fun `finished call is rejected first`() {
        assertEquals(
            AddParticipantBlock.CALL_NOT_LIVE,
            check(callLive = false, callerIsParticipant = false, inviteeInCall = true),
        )
    }

    @Test
    fun `non participant cannot invite`() {
        assertEquals(AddParticipantBlock.NOT_A_PARTICIPANT, check(callerIsParticipant = false))
    }

    @Test
    fun `already in the call is a no-op rejection`() {
        assertEquals(AddParticipantBlock.ALREADY_IN_CALL, check(inviteeInCall = true))
    }

    @Test
    fun `invitee must belong to the chat`() {
        assertEquals(AddParticipantBlock.NOT_IN_CHAT, check(inviteeInChat = false))
    }

    @Test
    fun `blocked either way is rejected`() {
        assertEquals(AddParticipantBlock.BLOCKED, check(blocked = true))
    }

    @Test
    fun `blocked is only considered after membership`() {
        assertEquals(
            AddParticipantBlock.NOT_IN_CHAT,
            check(inviteeInChat = false, blocked = true),
        )
    }
}
