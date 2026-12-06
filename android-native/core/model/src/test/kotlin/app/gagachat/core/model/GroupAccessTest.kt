package app.gagachat.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupAccessTest {
    private val group = Group(
        id = "group", name = "Family", createdBy = "owner",
        members = listOf(
            GroupMember("1", "group", "owner", GroupRole.OWNER),
            GroupMember("2", "group", "admin", GroupRole.ADMIN),
            GroupMember("3", "group", "member", GroupRole.MEMBER),
            GroupMember("4", "group", "stale-owner", GroupRole.OWNER),
        ),
    )

    @Test fun ownerCanManageButCannotLeave() {
        val access = group.accessFor("owner")
        assertTrue(access.canEdit && access.canDelete && access.canManageMembers)
        assertFalse(access.canLeave)
    }

    @Test fun adminCanManageButCannotDelete() {
        val access = group.accessFor("admin")
        assertTrue(access.canEdit && access.canManageMembers && access.canLeave)
        assertFalse(access.canDelete)
    }

    @Test fun memberCanOnlyLeave() {
        val access = group.accessFor("member")
        assertTrue(access.canLeave)
        assertFalse(access.canEdit || access.canDelete || access.canManageMembers)
    }

    @Test fun outsiderHasNoPermissions() {
        val access = group.accessFor("outsider")
        assertFalse(access.isMember || access.canEdit || access.canDelete || access.canLeave)
    }

    @Test fun blankIdentityCannotBecomeOwner() {
        assertFalse(group.copy(createdBy = "").accessFor("").isOwner)
    }

    @Test fun creatorDoesNotDependOnMembershipListBeingLoaded() {
        assertTrue(group.copy(members = emptyList()).accessFor("owner").canDelete)
    }

    @Test fun staleOwnerRoleDoesNotGrantOwnership() {
        assertFalse(group.accessFor("stale-owner").canDelete)
        assertFalse(group.accessFor("stale-owner").canManageMembers)
    }

    @Test fun removingOwnerSelfOrMissingMemberIsRejected() {
        assertFalse(group.canRemoveMember("admin", "owner"))
        assertFalse(group.canRemoveMember("owner", "owner"))
        assertFalse(group.canRemoveMember("admin", "admin"))
        assertFalse(group.canRemoveMember("admin", "missing"))
        assertFalse(group.canRemoveMember("owner", "stale-owner"))
    }

    @Test fun onlyManagersCanRemoveOrdinaryMembers() {
        assertTrue(group.canRemoveMember("owner", "member"))
        assertTrue(group.canRemoveMember("admin", "member"))
        assertFalse(group.canRemoveMember("member", "admin"))
        assertFalse(group.canRemoveMember("outsider", "member"))
    }
}
