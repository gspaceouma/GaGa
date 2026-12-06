package app.gagachat.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import app.gagachat.core.database.entity.ChatPinnedMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatPinnedMessageDao {
    @Upsert
    suspend fun upsertAll(rows: List<ChatPinnedMessageEntity>)

    @Query("SELECT * FROM chat_pinned_messages WHERE conversationId = :conversationId ORDER BY pinnedAt DESC")
    fun observeForConversation(conversationId: String): Flow<List<ChatPinnedMessageEntity>>

    @Query("DELETE FROM chat_pinned_messages WHERE conversationId = :conversationId")
    suspend fun clearConversation(conversationId: String)

    @Query("DELETE FROM chat_pinned_messages WHERE conversationId = :conversationId AND messageId = :messageId")
    suspend fun remove(conversationId: String, messageId: String)
}
