package io.github.hamidbahreini.remember.data.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import io.github.hamidbahreini.remember.data.entities.ChatMessageEntity
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.data.entities.PromptOverrideEntity
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface ChatDao {
    @Insert suspend fun insertThread(thread: ChatThreadEntity): Long
    @Update suspend fun updateThread(thread: ChatThreadEntity)

    /** Deletes a thread with its messages. Its usage records stay. */
    @Query("DELETE FROM chat_thread WHERE id = :id") suspend fun deleteThread(id: Long): Int

    @Query("SELECT * FROM chat_thread WHERE id = :id") suspend fun threadById(id: Long): ChatThreadEntity?
    @Query("SELECT * FROM chat_thread WHERE id = :id") fun observeThread(id: Long): Flow<ChatThreadEntity?>
    @Query("SELECT * FROM chat_thread ORDER BY updatedAt DESC, id DESC") fun observeThreads(): Flow<List<ChatThreadEntity>>
    @Query("SELECT * FROM chat_thread WHERE noteId = :noteId ORDER BY updatedAt DESC, id DESC") suspend fun threadsOfNote(noteId: Long): List<ChatThreadEntity>
    @Query("UPDATE chat_thread SET updatedAt = :at WHERE id = :id") suspend fun touch(id: Long, at: Instant)

    @Insert suspend fun insertMessage(message: ChatMessageEntity): Long
    @Update suspend fun updateMessage(message: ChatMessageEntity)
    @Query("SELECT * FROM chat_message WHERE id = :id") suspend fun messageById(id: Long): ChatMessageEntity?
    @Query("SELECT * FROM chat_message WHERE threadId = :threadId ORDER BY id") suspend fun messagesOf(threadId: Long): List<ChatMessageEntity>
    @Query("SELECT * FROM chat_message WHERE threadId = :threadId ORDER BY id") fun observeMessages(threadId: Long): Flow<List<ChatMessageEntity>>

    /** The messages of a thread with the estimated cost of each answer (from its usage record), oldest first. */
    @Query(
        "SELECT chat_message.*, usage_record.estCostMicroUsd AS costMicroUsd, usage_record.paidTier AS paidTier FROM chat_message " +
            "LEFT JOIN usage_record ON usage_record.id = chat_message.usageId WHERE chat_message.threadId = :threadId ORDER BY chat_message.id",
    )
    fun observeMessagesWithCost(threadId: Long): Flow<List<ChatMessageWithCost>>
}

@Dao
interface UsageDao {
    @Insert suspend fun insert(record: UsageRecordEntity): Long
    @Query("SELECT * FROM usage_record WHERE id = :id") suspend fun byId(id: Long): UsageRecordEntity?
    @Query("SELECT * FROM usage_record WHERE at >= :since ORDER BY at, id") suspend fun since(since: Instant): List<UsageRecordEntity>
    @Query("SELECT * FROM usage_record WHERE at >= :since ORDER BY at, id") fun observeSince(since: Instant): Flow<List<UsageRecordEntity>>
}

@Dao
interface PromptOverrideDao {
    @Upsert suspend fun upsert(override: PromptOverrideEntity)
    @Query("SELECT * FROM prompt_override WHERE name = :name") suspend fun byName(name: String): PromptOverrideEntity?
    @Query("SELECT * FROM prompt_override ORDER BY name") fun observeAll(): Flow<List<PromptOverrideEntity>>
    @Query("DELETE FROM prompt_override WHERE name = :name") suspend fun delete(name: String): Int
}

/** A chat message, and for an answer with a usage record its estimated cost and whether the key was marked as paid. */
data class ChatMessageWithCost(
    @Embedded val message: ChatMessageEntity,
    val costMicroUsd: Long?,
    val paidTier: Boolean?,
)
