package app.gagachat.core.data.repository

import app.gagachat.core.data.mapper.toDomain
import app.gagachat.core.database.mapper.toDomain
import app.gagachat.core.database.mapper.toEntity
import app.gagachat.core.model.sharedContactAccountId
import app.gagachat.core.network.dto.MessageRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ContactCardRoundTripTest {
    @Test fun receivedAccountSurvivesOfflineCacheWithoutAPhoneNumber() {
        val id = "f034c8df-1234-4321-a123-123456789abc"
        val row = MessageRow("server", conversationId = "chat", senderId = "sender", type = "contact",
            metadata = Json.parseToJsonElement("""{"thumbnail":"https://example.com/profile.jpg","contact_name":"Shared person","contact_user_id":"$id"}""").jsonObject)
        val restored = row.toDomain().toEntity().toDomain()
        assertEquals(id, restored.sharedContactAccountId)
        assertEquals("Shared person", restored.contactName)
        assertNull(restored.contactPhone)
        assertEquals("https://example.com/profile.jpg", restored.thumbnailUrl)
    }
}
