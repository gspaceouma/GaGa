package app.gagachat.core.data.repository

import app.gagachat.core.common.di.DispatcherProvider
import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.common.util.IdGenerator
import app.gagachat.core.common.util.TimeProvider
import app.gagachat.core.data.mapper.toDomain
import app.gagachat.core.model.CircleType
import app.gagachat.core.model.EventRsvp
import app.gagachat.core.model.Group
import app.gagachat.core.model.GroupEvent
import app.gagachat.core.model.GroupMember
import app.gagachat.core.model.GroupRole
import app.gagachat.core.network.dto.GroupEventRow
import app.gagachat.core.network.dto.GroupMemberRow
import app.gagachat.core.network.dto.GroupRow
import app.gagachat.core.network.error.ErrorMapper
import app.gagachat.core.network.rest.SupabaseRestApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Groups (LIVE tables `groups` + `group_members`). A group is also mirrored as
 * a conversation row (type = `group`) so it appears in the chat list and can
 * carry messages through the existing message pipeline.
 */
interface GroupRepository {
    val groups: StateFlow<List<Group>>

    suspend fun refresh(): AppResult<Unit>
    suspend fun getGroup(groupId: String): AppResult<Group>
    suspend fun createGroup(
        name: String,
        description: String?,
        memberIds: List<String>,
        circleType: CircleType = CircleType.GENERAL,
    ): AppResult<Group>
    suspend fun updateGroup(
        groupId: String,
        name: String?,
        description: String?,
        avatar: String?,
        circleType: CircleType? = null,
    ): AppResult<Unit>
    suspend fun addMembers(groupId: String, userIds: List<String>): AppResult<Unit>
    suspend fun removeMember(groupId: String, userId: String): AppResult<Unit>
    suspend fun leaveGroup(groupId: String): AppResult<Unit>
    suspend fun deleteGroup(groupId: String): AppResult<Unit>

    /**
     * Turns announcements-only mode on or off. Only owners and admins are
     * authorized; the server rejects anyone else regardless of what the UI
     * offered. Returns the effective value so the caller can reconcile.
     */
    suspend fun setAnnouncements(groupId: String, enabled: Boolean): AppResult<Boolean>

    // ---- Group events -------------------------------------------------------

    /** Events for a group, soonest first. */
    suspend fun getEvents(groupId: String): AppResult<List<GroupEvent>>

    /** Creates an event. [startsAt] / [endsAt] are epoch millis. */
    suspend fun createEvent(
        groupId: String,
        title: String,
        startsAt: Long,
        endsAt: Long? = null,
        description: String? = null,
        location: String? = null,
    ): AppResult<GroupEvent>

    /** Sets the caller's RSVP and returns the authoritative map. */
    suspend fun rsvpEvent(eventId: String, rsvp: EventRsvp): AppResult<Map<String, EventRsvp>>

    /** Deletes an event; only the creator or a group admin may do this. */
    suspend fun deleteEvent(eventId: String): AppResult<Boolean>
}

@Singleton
class DefaultGroupRepository @Inject constructor(
    private val restApi: SupabaseRestApi,
    private val authRepository: AuthRepository,
    private val userRepository: UserRepository,
    private val idGenerator: IdGenerator,
    private val timeProvider: TimeProvider,
    private val dispatchers: DispatcherProvider,
) : GroupRepository {

    private val _groups = MutableStateFlow<List<Group>>(emptyList())
    override val groups: StateFlow<List<Group>> = _groups.asStateFlow()

    private val currentUserId: String
        get() = authRepository.sessionFlow.value?.userId.orEmpty()

    override suspend fun refresh(): AppResult<Unit> = withContext(dispatchers.io) {
        val me = currentUserId
        if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized("Not signed in"))
        try {
            val rows = restApi.getGroupsForUser(me)
            _groups.value = rows.map { row ->
                val members = loadMembers(row.id)
                row.toDomain(members)
            }
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun getGroup(groupId: String): AppResult<Group> = withContext(dispatchers.io) {
        try {
            val row = restApi.getGroup(groupId)
                ?: return@withContext AppResult.Failure(AppError.Database("Group not found"))
            AppResult.Success(row.toDomain(loadMembers(groupId)))
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun createGroup(
        name: String,
        description: String?,
        memberIds: List<String>,
        circleType: CircleType,
    ): AppResult<Group> = withContext(dispatchers.io) {
        val me = currentUserId
        if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized())
        if (name.isBlank()) return@withContext AppResult.Failure(AppError.Validation("Group name is required"))
        try {
            val groupId = idGenerator.newConversationId()
            val others = memberIds.distinct().filter { it.isNotBlank() && it != me }
            restApi.createGroupAtomic(
                id = groupId,
                name = name.trim(),
                description = description?.trim()?.ifBlank { null },
                memberIds = others,
                circleType = circleType,
            )
            val row = restApi.getGroup(groupId)
                ?: return@withContext AppResult.Failure(AppError.Database("Group was created but could not be loaded"))
            val group = row.toDomain(loadMembers(groupId))
            refresh()
            AppResult.Success(group)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun updateGroup(
        groupId: String,
        name: String?,
        description: String?,
        avatar: String?,
        circleType: CircleType?,
    ): AppResult<Unit> = withContext(dispatchers.io) {
        try {
            restApi.updateGroupAtomic(groupId, name, description, avatar, circleType)
            refresh()
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun setAnnouncements(groupId: String, enabled: Boolean): AppResult<Boolean> =
        withContext(dispatchers.io) {
            try {
                val effective = restApi.setGroupAnnouncements(groupId, enabled)
                refresh()
                AppResult.Success(effective)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    // ---- Group events -------------------------------------------------------

    override suspend fun getEvents(groupId: String): AppResult<List<GroupEvent>> =
        withContext(dispatchers.io) {
            try {
                AppResult.Success(restApi.getGroupEvents(groupId).map { it.toDomain() })
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    override suspend fun createEvent(
        groupId: String,
        title: String,
        startsAt: Long,
        endsAt: Long?,
        description: String?,
        location: String?,
    ): AppResult<GroupEvent> = withContext(dispatchers.io) {
        try {
            AppResult.Success(
                restApi.createGroupEvent(
                    groupId = groupId,
                    title = title.trim(),
                    startsAtMillis = startsAt,
                    endsAtMillis = endsAt,
                    description = description?.trim()?.takeIf { it.isNotBlank() },
                    location = location?.trim()?.takeIf { it.isNotBlank() },
                ).toDomain(),
            )
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun rsvpEvent(eventId: String, rsvp: EventRsvp): AppResult<Map<String, EventRsvp>> =
        withContext(dispatchers.io) {
            try {
                val wire = when (rsvp) {
                    EventRsvp.GOING -> "going"
                    EventRsvp.MAYBE -> "maybe"
                    EventRsvp.DECLINED -> "declined"
                }
                val updated = restApi.rsvpGroupEvent(eventId, wire)
                AppResult.Success(updated.mapNotNull { (user, status) ->
                    EventRsvp.fromWire(status)?.let { user to it }
                }.toMap())
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    override suspend fun deleteEvent(eventId: String): AppResult<Boolean> =
        withContext(dispatchers.io) {
            try {
                AppResult.Success(restApi.deleteGroupEvent(eventId))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    override suspend fun addMembers(groupId: String, userIds: List<String>): AppResult<Unit> =
        withContext(dispatchers.io) {
            try {
                userIds.distinct().filter { it.isNotBlank() }.forEach { uid ->
                    restApi.addGroupMemberAtomic(groupId, uid)
                }
                refresh()
                AppResult.Success(Unit)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    override suspend fun removeMember(groupId: String, userId: String): AppResult<Unit> =
        withContext(dispatchers.io) {
            try {
                restApi.removeGroupMemberAtomic(groupId, userId)
                refresh()
                AppResult.Success(Unit)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            }
        }

    override suspend fun leaveGroup(groupId: String): AppResult<Unit> = withContext(dispatchers.io) {
        val me = currentUserId
        if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized())
        try {
            restApi.removeGroupMemberAtomic(groupId, me)
            _groups.value = _groups.value.filterNot { it.id == groupId }
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    override suspend fun deleteGroup(groupId: String): AppResult<Unit> = withContext(dispatchers.io) {
        try {
            restApi.deleteGroupAtomic(groupId)
            _groups.value = _groups.value.filterNot { it.id == groupId }
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        }
    }

    private suspend fun loadMembers(groupId: String): List<GroupMember> {
        val rows = restApi.getGroupMembers(groupId)
        if (rows.isEmpty()) return emptyList()
        val userIds = rows.map { it.userId }.distinct()
        val users = runCatching { restApi.getUsers(userIds) }.getOrDefault(emptyList())
        val byId = users.associateBy { it.id }
        userRepository.cacheUsers(users.map { it.toDomain() })
        return rows.map { row -> row.toDomain(byId[row.userId]?.displayName ?: byId[row.userId]?.name, byId[row.userId]?.avatar) }
    }
}


private fun GroupEventRow.toDomain(): GroupEvent = GroupEvent(
    id = id,
    groupId = groupId,
    createdBy = createdBy,
    title = title,
    description = description,
    startsAt = startsAt ?: 0L,
    endsAt = endsAt,
    location = location,
    rsvps = rsvps.orEmpty().mapNotNull { (user, status) ->
        EventRsvp.fromWire(status)?.let { user to it }
    }.toMap(),
    createdAt = createdAt ?: 0L,
    updatedAt = updatedAt ?: 0L,
)

private fun GroupRow.toDomain(members: List<GroupMember>): Group = Group(
    id = id,
    name = name,
    description = description,
    avatar = avatar,
    createdBy = createdBy,
    createdAt = createdAt ?: 0L,
    updatedAt = updatedAt ?: 0L,
    circleType = CircleType.fromWire(circleType),
    announcementsOnly = announcementsOnly ?: false,
    members = members,
)

private fun GroupMemberRow.toDomain(displayName: String?, avatar: String?): GroupMember = GroupMember(
    id = id,
    groupId = groupId,
    userId = userId,
    role = role.toGroupRole(),
    joinedAt = joinedAt ?: 0L,
    displayName = displayName,
    avatar = avatar,
)

private fun String?.toGroupRole(): GroupRole = when (this?.lowercase()) {
    "owner" -> GroupRole.OWNER
    "admin" -> GroupRole.ADMIN
    else -> GroupRole.MEMBER
}
