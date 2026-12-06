package app.gagachat.core.model

/** UI permissions only; the server must independently authorize every mutation. */
data class GroupAccess(
    val isOwner: Boolean,
    val isMember: Boolean,
    val canManageMembers: Boolean,
) {
    val canEdit: Boolean get() = canManageMembers
    val canDelete: Boolean get() = isOwner
    val canLeave: Boolean get() = isMember && !isOwner
}

fun Group.accessFor(userId: String): GroupAccess {
    val owner = userId.isNotBlank() && createdBy == userId
    val member = members.firstOrNull { userId.isNotBlank() && it.userId == userId }
    return GroupAccess(owner, owner || member != null, owner || member?.role == GroupRole.ADMIN)
}

fun Group.canRemoveMember(actorId: String, targetId: String): Boolean =
    accessFor(actorId).canManageMembers && actorId != targetId && targetId != createdBy &&
        members.any { it.userId == targetId && it.role != GroupRole.OWNER }
