package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChittiDao {
    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(msg: ChatMessageEntity): Long

    @Query("DELETE FROM chat_messages")
    suspend fun clearMessages()

    @Query("SELECT * FROM facts ORDER BY createdAt DESC")
    fun observeFacts(): Flow<List<FactEntity>>

    @Query("SELECT text FROM facts ORDER BY createdAt DESC LIMIT 25")
    suspend fun getRecentFactTexts(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFact(fact: FactEntity)

    @Query("DELETE FROM facts WHERE id = :id")
    suspend fun deleteFact(id: Long)

    @Query("DELETE FROM facts")
    suspend fun clearFacts()

    @Query("SELECT * FROM reminders ORDER BY triggered ASC, dueAtMillis ASC")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE triggered = 0 AND dueAtMillis <= :now ORDER BY dueAtMillis ASC")
    suspend fun getDueReminders(now: Long): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReminder(reminder: ReminderEntity)

    @Query("UPDATE reminders SET triggered = 1 WHERE id = :id")
    suspend fun markReminderTriggered(id: Long)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminder(id: Long)

    @Query("DELETE FROM reminders")
    suspend fun clearReminders()
}
