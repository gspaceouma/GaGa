package app.gagachat.core.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SharedContactTest {
    private val id = "f034c8df-1234-4321-a123-123456789abc"
    private fun card() = Message(localId = "1", clientMessageId = "1", conversationId = "chat", senderId = "sender",
        type = MessageType.CONTACT, contactName = "Shared person", contactUserId = id)
    @Test fun profileIdentitySurvivesSerializationWithoutExposingPhone() {
        val restored = Json.decodeFromString<Message>(Json.encodeToString(card()))
        assertEquals(id, restored.sharedContactAccountId)
        assertNull(restored.contactPhone)
    }
    @Test fun invalidDeletedOrNonContactPayloadCannotOpenAProfile() {
        for (value in listOf("", "https://example.com", "../../profile", id + "?x=1"))
            assertNull(card().copy(contactUserId = value).sharedContactAccountId)
        assertNull(card().copy(type = MessageType.TEXT).sharedContactAccountId)
        assertNull(card().copy(deletedAt = 1).sharedContactAccountId)
    }
    @Test fun legacyPhoneOnlyCardRemainsValidWithoutAGaGaIdentity() {
        val old = card().copy(contactUserId = null, contactPhone = "+8801700000000")
        assertNull(old.sharedContactAccountId)
        assertEquals("+8801700000000", old.contactPhone)
    }
}
