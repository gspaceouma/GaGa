package app.gagachat.core.network.rest

import app.gagachat.core.network.config.SupabaseConfig
import app.gagachat.core.network.session.AuthSession
import app.gagachat.core.network.session.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMessagePinsContractTest {
    private fun session() = object : SessionStore {
        override fun save(session: AuthSession) = Unit
        override fun load(): AuthSession? = null
        override fun updateTokens(accessToken: String, refreshToken: String, expiresAtMillis: Long) = Unit
        override fun clear() = Unit
        override fun accessToken() = "session-token"
        override fun userId() = "participant"
    }

    @Test fun pinAndUnpinUseAuthenticatedNarrowRpcContracts() = runBlocking {
        var calls = 0
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("Bearer session-token", request.headers["Authorization"])
            calls++
            respond("", HttpStatusCode.NoContent)
        }
        val client = HttpClient(engine) { install(ContentNegotiation) { json() } }
        try {
            val api = SupabaseRestApi(client, SupabaseConfig("https://example.test", "public-key", "media"), session())
            api.pinChatMessage("chat-1", "00000000-0000-0000-0000-000000000001")
            api.unpinChatMessage("chat-1", "00000000-0000-0000-0000-000000000001")
            assertEquals(2, calls)
        } finally { client.close() }
    }

    @Test fun pinnedListParsesServerIdsAndTimestamps() = runBlocking {
        val engine = MockEngine { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("Bearer session-token", request.headers["Authorization"])
            respond(
                """[{"message_id":"00000000-0000-0000-0000-000000000001","pinned_by":"participant","pinned_at":"2026-12-05T20:00:00Z"}]""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val client = HttpClient(engine) { install(ContentNegotiation) { json() } }
        try {
            val rows = SupabaseRestApi(client, SupabaseConfig("https://example.test", "public-key", "media"), session())
                .getChatPinnedMessages("chat-1")
            assertEquals(1, rows.size)
            assertEquals("participant", rows.single().pinnedBy)
            assertEquals("00000000-0000-0000-0000-000000000001", rows.single().messageId)
        } finally { client.close() }
    }
}
