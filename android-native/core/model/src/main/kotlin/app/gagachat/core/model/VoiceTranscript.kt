package app.gagachat.core.model

/**
 * The result of transcribing a voice message.
 *
 * [provider] and [model] are disclosed so the UI can tell the user that the
 * audio was processed in the cloud rather than on the device.
 */
data class VoiceTranscript(
    val messageId: String,
    val transcript: String,
    val language: String? = null,
    val provider: String? = null,
    val model: String? = null,
)
