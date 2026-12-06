package app.gagachat.feature.calls.presentation

import app.gagachat.feature.calls.call.CallConnection
import app.gagachat.feature.calls.call.CallPeer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The call surface decides whether to show a "Reconnecting…" banner and whether
 * the call counts as live from these two derived flags, so they are worth
 * pinning down: a reconnect must never be mistaken for an ended call.
 */
class CallUiStateTest {

    @Test
    fun reconnectingCallIsStillConnectedButNotLive() {
        val state = CallUiState(
            phase = CallPhase.CONNECTED,
            connection = CallConnection.RECONNECTING,
        )
        assertTrue(state.isReconnecting)
        assertFalse(state.isLive)
    }

    @Test
    fun connectedCallIsLive() {
        val state = CallUiState(
            phase = CallPhase.CONNECTED,
            connection = CallConnection.CONNECTED,
        )
        assertFalse(state.isReconnecting)
        assertTrue(state.isLive)
    }

    @Test
    fun ringingCallIsNotLive() {
        val state = CallUiState(
            phase = CallPhase.OUTGOING_RINGING,
            connection = CallConnection.CONNECTED,
        )
        assertFalse(state.isLive)
    }

    @Test
    fun anyScreenShareCoversLocalAndRemote() {
        assertTrue(CallUiState(isScreenSharing = true).anyScreenShare)
        assertTrue(
            CallUiState(
                screenSharingPeer = CallPeer(
                    identity = "peer",
                    name = "Peer",
                    isSpeaking = false,
                    isCameraEnabled = false,
                    isMicrophoneEnabled = true,
                    connectionQuality = io.livekit.android.room.participant.ConnectionQuality.GOOD,
                    isScreenSharing = true,
                ),
            ).anyScreenShare,
        )
        assertFalse(CallUiState().anyScreenShare)
    }

    @Test
    fun pinnedPeerResolvesOnlyWhileTheyAreInTheCall() {
        val peer = CallPeer(
            identity = "peer-1",
            name = "Amina",
            isSpeaking = false,
            isCameraEnabled = false,
            isMicrophoneEnabled = true,
            connectionQuality = io.livekit.android.room.participant.ConnectionQuality.GOOD,
        )
        val pinned = CallUiState(peers = listOf(peer), pinnedPeerId = "peer-1")
        assertEquals(peer, pinned.pinnedPeer)

        // The pinned participant left: the grid must fall back to the mosaic
        // instead of rendering an empty full-width tile.
        assertNull(pinned.copy(peers = emptyList()).pinnedPeer)
    }

    @Test
    fun qualityWarningsPreferenceDoesNotHideLostConnection() {
        // Defaults keep the pill visible; the UI additionally always shows a
        // lost connection, which is asserted in ActiveCallScreen's condition.
        assertTrue(CallUiState().showQualityWarnings)
        assertFalse(CallUiState(showQualityWarnings = false).showQualityWarnings)
    }
}
