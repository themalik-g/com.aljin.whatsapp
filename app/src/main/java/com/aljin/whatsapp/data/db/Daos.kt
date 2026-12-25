package com.aljin.whatsapp.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY pinned DESC, lastMessageTime DESC")
    fun observeChats(): Flow<List<ChatEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chats: List<ChatEntity>)

    @Query("SELECT * FROM chats WHERE jid = :jid LIMIT 1")
    suspend fun getChat(jid: String): ChatEntity?

    @Query("UPDATE chats SET unreadCount = 0 WHERE jid = :jid")
    suspend fun clearUnread(jid: String)

    @Query("UPDATE chats SET lastMessagePreview = :preview, lastMessageTime = :ts, unreadCount = unreadCount + :unreadDelta WHERE jid = :jid")
    suspend fun updateLastMessage(jid: String, preview: String, ts: Long, unreadDelta: Int)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE chatJid = :chatJid ORDER BY timestamp ASC")
    fun observeMessages(chatJid: String): Flow<List<MessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MessageEntity?

    @Query("UPDATE messages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: Int)

    @Query("UPDATE messages SET text = :newText WHERE id = :id")
    suspend fun updateText(id: String, newText: String)

    @Query("UPDATE messages SET isDeleted = 1, isRecoveredByGhost = :recovered, text = CASE WHEN :recoveredText IS NOT NULL AND :recoveredText != '' THEN :recoveredText ELSE text END WHERE id = :id")
    suspend fun markDeleted(id: String, recovered: Boolean, recoveredText: String?)

    @Query("UPDATE messages SET localMediaPath = :path, isViewOnceRevealed = :revealed WHERE id = :id")
    suspend fun updateMediaPath(id: String, path: String, revealed: Boolean)
}

@Dao
interface StatusDao {
    @Query("SELECT * FROM statuses ORDER BY timestamp DESC")
    fun observeStatuses(): Flow<List<StatusEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(status: StatusEntity)

    @Query("UPDATE statuses SET localMediaPath = :path WHERE id = :id")
    suspend fun updateMediaPath(id: String, path: String)
}
