package app.gagachat.feature.chat.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTranscriptStateTest {

    @Test
    fun `a message with no transcript can be requested`() {
        assertTrue(ChatUiState().canRequestTranscript("msg-1"))
    }

    @Test
    fun `a blank id is never requested`() {
        assertFalse(ChatUiState().canRequestTranscript(""))
        assertFalse(ChatUiState().canRequestTranscript("   "))
    }

    @Test
    fun `a cached transcript suppresses a second request`() {
        val state = ChatUiState(transcripts = mapOf("msg-1" to "Hello"))
        assertFalse(state.canRequestTranscript("msg-1"))
        assertEquals("Hello", state.transcriptFor("msg-1"))
    }

    @Test
    fun `an in-flight request suppresses a duplicate`() {
        val state = ChatUiState(transcribingMessageIds = setOf("msg-1"))
        assertFalse(state.canRequestTranscript("msg-1"))
        assertTrue(state.isTranscribing("msg-1"))
    }

    @Test
    fun `an error does not block a retry`() {
        val state = ChatUiState(transcriptErrors = mapOf("msg-1" to "Network error"))
        assertTrue(state.canRequestTranscript("msg-1"))
        assertEquals("Network error", state.transcriptErrorFor("msg-1"))
    }

    @Test
    fun `state is per message`() {
        val state = ChatUiState(
            transcripts = mapOf("msg-1" to "First"),
            transcribingMessageIds = setOf("msg-2"),
        )
        assertEquals("First", state.transcriptFor("msg-1"))
        assertNull(state.transcriptFor("msg-2"))
        assertTrue(state.isTranscribing("msg-2"))
        assertFalse(state.isTranscribing("msg-1"))
        assertTrue(state.canRequestTranscript("msg-3"))
    }
}
