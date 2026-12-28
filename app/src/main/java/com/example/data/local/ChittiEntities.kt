package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isUser: Boolean,
    val teluguText: String,
    val englishSubtitle: String = "",
    val moodKey: String = "neutral",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "facts")
data class FactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val teluguMessage: String,
    val englishLabel: String,
    val dueAtMillis: Long,
    val triggered: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)
