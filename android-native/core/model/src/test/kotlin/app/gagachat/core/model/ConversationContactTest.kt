package app.gagachat.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationContactTest {
    private val chat = Conversation("chat", members = listOf(
        ConversationMember("chat", "me"), ConversationMember("chat", "peer"),
    ))

    @Test fun directChatResolvesItsOtherParticipant() {
        assertEquals("peer", chat.directPeerId("me"))
    }
    @Test fun groupAndChannelDoNotResolveAContact() {
        assertNull(chat.copy(type = ConversationType.GROUP).directPeerId("me"))
        assertNull(chat.copy(type = ConversationType.CHANNEL).directPeerId("me"))
    }
    @Test fun signedOutAndUnrelatedAccountsHaveNoContactActions() {
        assertNull(chat.directPeerId(""))
        assertNull(chat.directPeerId("outsider"))
    }
    @Test fun missingOtherParticipantHasNoContactActions() {
        assertNull(chat.copy(members = listOf(ConversationMember("chat", "me"))).directPeerId("me"))
    }
}
