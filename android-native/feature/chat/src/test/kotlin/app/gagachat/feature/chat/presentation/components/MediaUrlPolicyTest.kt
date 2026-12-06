package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The media render path used to decide what to do *after* calling remember, and
 * to call remember inside a map lambda. Both are slot-table violations, so the
 * decision was extracted into [mediaUrlAction] and these tests pin the rules it
 * encodes.
 */
class MediaUrlPolicyTest {

    private val privateBuckets = setOf("chat-media", "voice-messages")

    /** Mirrors MediaUrlResolver.isPrivateStorageUrl closely enough to test the policy. */
    private fun isPrivate(url: String): Boolean {
        val marker = "/object/public/"
        val index = url.indexOf(marker)
        if (index < 0) return false
        val bucket = url.substring(index + marker.length).substringBefore('/')
        return bucket in privateBuckets
    }

    private fun action(url: String?, autoDownload: Boolean = true) =
        mediaUrlAction(url, autoDownload, ::isPrivate)

    @Test
    fun blankReferencesAreWithheld() {
        assertEquals(MediaUrlAction.WITHHOLD, action(null))
        assertEquals(MediaUrlAction.WITHHOLD, action(""))
        assertEquals(MediaUrlAction.WITHHOLD, action("   "))
    }

    @Test
    fun localReferencesPassThroughEvenWhenAutoDownloadIsOff() {
        // The sender's own optimistic bubble must render with no network at all,
        // so the auto-download policy must not suppress it.
        for (local in listOf(
            "content://media/external/images/media/42",
            "file:///data/user/0/gagachat.app/cache/photo.jpg",
            "/data/user/0/gagachat.app/cache/photo.jpg",
            "cache/photo.jpg",
        )) {
            assertEquals(local, MediaUrlAction.PASS_THROUGH, action(local, autoDownload = true))
            assertEquals(local, MediaUrlAction.PASS_THROUGH, action(local, autoDownload = false))
        }
    }

    @Test
    fun remoteReferencesAreWithheldWhenAutoDownloadIsOff() {
        // Minting a signed URL is itself the network request, so withholding is
        // what actually honours "never auto-download".
        assertEquals(
            MediaUrlAction.WITHHOLD,
            action("https://example.supabase.co/storage/v1/object/public/chat-media/a.jpg", autoDownload = false),
        )
        assertEquals(
            MediaUrlAction.WITHHOLD,
            action("https://example.supabase.co/storage/v1/object/public/avatars/a.jpg", autoDownload = false),
        )
    }

    @Test
    fun privateBucketReferencesNeedSigning() {
        assertEquals(
            MediaUrlAction.SIGN,
            action("https://example.supabase.co/storage/v1/object/public/chat-media/a.jpg"),
        )
        assertEquals(
            MediaUrlAction.SIGN,
            action("https://example.supabase.co/storage/v1/object/public/voice-messages/a.m4a"),
        )
    }

    @Test
    fun publicBucketReferencesPassThroughWithoutASigningRoundTrip() {
        assertEquals(
            MediaUrlAction.PASS_THROUGH,
            action("https://example.supabase.co/storage/v1/object/public/avatars/a.png"),
        )
        assertEquals(MediaUrlAction.PASS_THROUGH, action("https://cdn.example.com/photo.jpg"))
    }

    @Test
    fun localReferenceDetectionMatchesTheRendererContract() {
        assertTrue(isLocalMediaReference("content://x/y"))
        assertTrue(isLocalMediaReference("file:///tmp/a"))
        assertTrue(isLocalMediaReference("/tmp/a"))
        assertTrue(isLocalMediaReference("relative/a.jpg"))
        assertFalse(isLocalMediaReference("https://example.com/a.jpg"))
        assertFalse(isLocalMediaReference("http://example.com/a.jpg"))
    }

    @Test
    fun togglingAutoDownloadChangesTheActionForRemoteButNotLocalReferences() {
        // This is the transition that used to skip remember slots.
        val remote = "https://example.supabase.co/storage/v1/object/public/chat-media/a.jpg"
        assertEquals(MediaUrlAction.SIGN, action(remote, autoDownload = true))
        assertEquals(MediaUrlAction.WITHHOLD, action(remote, autoDownload = false))

        val local = "content://media/external/images/media/42"
        assertEquals(MediaUrlAction.PASS_THROUGH, action(local, autoDownload = true))
        assertEquals(MediaUrlAction.PASS_THROUGH, action(local, autoDownload = false))
    }
}
