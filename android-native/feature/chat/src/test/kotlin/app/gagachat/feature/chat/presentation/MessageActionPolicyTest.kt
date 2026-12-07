package app.gagachat.feature.chat.presentation

import app.gagachat.core.model.Message
import org.junit.Assert.*
import org.junit.Test

class MessageActionPolicyTest {
    private val message = Message("m", "m", conversationId = "chat", senderId = "author", text = "Hello")

    @Test fun anotherParticipantCannotEditOrDeleteForEveryone() {
        val actions = message.actionCapabilities("reader")
        assertTrue(actions.canExport && actions.canCopy)
        assertFalse(actions.canEdit || actions.canDeleteForEveryone)
    }
    @Test fun authorCanEditAndDeleteTheirMessage() {
        val actions = message.actionCapabilities("author")
        assertTrue(actions.canEdit && actions.canDeleteForEveryone)
    }
    @Test fun viewOnceCannotBeCopiedForwardedOrSaved() {
        val actions = message.copy(mediaUrl = "gaga-view-once:private-marker").actionCapabilities("reader")
        assertFalse(actions.canExport || actions.canCopy)
        assertFalse(actions.canStar || actions.canTranslate)
        assertFalse(message.copy(mediaUrl = "gaga-view-once:private-marker").actionCapabilities("author").canEdit)
    }
    @Test fun deletedMessagesHaveNoContentActions() {
        val actions = message.copy(deletedAt = 1L).actionCapabilities("author")
        assertFalse(actions.canExport || actions.canCopy || actions.canEdit || actions.canDeleteForEveryone)
        assertFalse(actions.canStar || actions.canTranslate)
    }
    @Test fun missingIdentityNeverGrantsOwnership() {
        val actions = message.copy(senderId = "").actionCapabilities("")
        assertFalse(actions.canEdit || actions.canDeleteForEveryone)
    }

    @Test fun translateIsOfferedForTextButNotForMediaOnlyMessages() {
        assertTrue(message.actionCapabilities("reader").canTranslate)
        val photo = message.copy(type = app.gagachat.core.model.MessageType.IMAGE, text = null, mediaUrl = "https://x/y.jpg")
        assertFalse(photo.actionCapabilities("reader").canTranslate)
        assertTrue(photo.actionCapabilities("reader").canStar)
    }
}
