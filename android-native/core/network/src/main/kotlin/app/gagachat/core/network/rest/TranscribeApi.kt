package app.gagachat.core.network.rest

import app.gagachat.core.model.VoiceTranscript
import app.gagachat.core.network.config.SupabaseConfig
import app.gagachat.core.network.session.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Voice-message transcription client (roadmap §6).
 *
 * Only the message id crosses the wire. The `transcribe-voice` Edge Function
 * loads the message with the caller's own JWT (so RLS decides access), fetches
 * the audio from project Storage itself and forwards it to the provider. The
 * provider key never ships inside the APK.
 */
@Singleton
class TranscribeApi @Inject constructor(
    private val client: HttpClient,
    private val config: SupabaseConfig,
    private val session: SessionStore,
) {
    private fun HttpRequestBuilder.auth() {
        val token = requireNotNull(session.accessToken()) { "Please sign in again" }
        header("apikey", config.anonKey)
        header("Authorization", "Bearer $token")
        contentType(ContentType.Application.Json)
    }

    /**
     * Transcribes the audio message [messageId]. [language] is an optional
     * ISO-639-1 hint; the server ignores anything outside its allow-list.
     */
    suspend fun transcribe(messageId: String, language: String? = null): VoiceTranscript {
        val response: TranscribeResponse = client.post("${config.functionsUrl}/transcribe-voice") {
            auth()
            setBody(
                buildJsonObject {
                    put("message_id", messageId)
                    language?.let { put("language", it) }
                },
            )
        }.body()
        return VoiceTranscript(
            messageId = response.messageId.ifBlank { messageId },
            transcript = response.transcript,
            language = response.language,
            provider = response.provider,
            model = response.model,
        )
    }
}

@Serializable
private data class TranscribeResponse(
    @SerialName("message_id") val messageId: String = "",
    @SerialName("transcript") val transcript: String,
    @SerialName("language") val language: String? = null,
    @SerialName("provider") val provider: String? = null,
    @SerialName("model") val model: String? = null,
)
