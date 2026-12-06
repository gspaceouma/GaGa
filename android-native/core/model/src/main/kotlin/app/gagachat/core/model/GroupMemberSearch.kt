package app.gagachat.core.model

/** Searches loaded members without changing their identity, role or ordering. */
fun Group.searchMembers(query: String, currentUserId: String): List<GroupMember> {
    val term = query.trim()
    if (term.isEmpty()) return members
    return members.filter { member ->
        member.displayName?.contains(term, ignoreCase = true) == true ||
            (member.userId == currentUserId && "You".contains(term, ignoreCase = true))
    }
}
