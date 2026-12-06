package app.gagachat.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupMemberSearchTest {
    private val members = listOf(
        GroupMember("1", "g", "owner", GroupRole.OWNER, displayName = "Ouma GaGa"),
        GroupMember("2", "g", "bangla", displayName = "সাকিব"),
        GroupMember("3", "g", "chinese", displayName = "罗皓"),
        GroupMember("4", "g", "me", displayName = null),
    )
    private val group = Group("g", "Friends", members = members)

    @Test fun blankSearchPreservesAllMembersAndOrder() {
        assertEquals(members, group.searchMembers("  ", "me"))
    }
    @Test fun searchTrimsAndIgnoresEnglishCase() {
        assertEquals(listOf(members[0]), group.searchMembers("  GAGA ", "me"))
    }
    @Test fun searchSupportsBanglaAndChineseNames() {
        assertEquals(listOf(members[1]), group.searchMembers("সাকিব", "me"))
        assertEquals(listOf(members[2]), group.searchMembers("罗", "me"))
    }
    @Test fun youResolvesOnlyCurrentMembership() {
        assertEquals(listOf(members[3]), group.searchMembers("You", "me"))
        assertEquals(emptyList<GroupMember>(), group.searchMembers("You", "outsider"))
    }
    @Test fun unknownSearchDoesNotShowUnrelatedMembers() {
        assertEquals(emptyList<GroupMember>(), group.searchMembers("missing", "me"))
    }
}
