package app.gagachat.feature.chat.presentation

import app.gagachat.core.model.ConversationMember
import app.gagachat.core.model.MemberRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ChatUiState.canPost` is the client half of the announcements-only contract.
 * The database trigger `gaga_private.enforce_announcements_only()` is the
 * authority; this only decides whether the composer is shown or replaced by
 * the "Only admins can post" banner. The two must agree, so the cases here
 * mirror the trigger exactly: only owners/admins may post in an
 * announcements-only group, and ordinary groups are never restricted.
 */
class AnnouncementsPostingPolicyTest {

    private fun member(userId: String, role: MemberRole) = ConversationMember(
        conversationId = "c1",
        userId = userId,
        role = role,
    )

    private fun state(
        announcementsOnly: Boolean,
        currentUserId: String = "me",
        members: List<ConversationMember> = emptyList(),
    ) = ChatUiState(
        conversationId = "c1",
        currentUserId = currentUserId,
        announcementsOnly = announcementsOnly,
        members = members,
    )

    @Test fun ordinaryGroupAlwaysAllowsPosting() {
        assertTrue(state(announcementsOnly = false).canPost)
        assertTrue(
            state(
                announcementsOnly = false,
                members = listOf(member("me", MemberRole.MEMBER)),
            ).canPost,
        )
    }

    @Test fun announcementsOnlyBlocksPlainMember() {
        assertFalse(
            state(
                announcementsOnly = true,
                members = listOf(member("me", MemberRole.MEMBER)),
            ).canPost,
        )
    }

    @Test fun announcementsOnlyAllowsAdmin() {
        assertTrue(
            state(
                announcementsOnly = true,
                members = listOf(member("me", MemberRole.ADMIN)),
            ).canPost,
        )
    }

    @Test fun announcementsOnlyAllowsOwner() {
        assertTrue(
            state(
                announcementsOnly = true,
                members = listOf(member("me", MemberRole.OWNER)),
            ).canPost,
        )
    }

    @Test fun anotherUsersAdminRoleDoesNotGrantMePosting() {
        assertFalse(
            state(
                announcementsOnly = true,
                members = listOf(
                    member("someone-else", MemberRole.OWNER),
                    member("me", MemberRole.MEMBER),
                ),
            ).canPost,
        )
    }

    @Test fun missingMembershipFailsClosed() {
        // Before the member list loads we cannot prove the viewer is an admin,
        // so an announcements-only group must not offer a composer that the
        // server would reject.
        assertFalse(state(announcementsOnly = true).canPost)
    }
}
