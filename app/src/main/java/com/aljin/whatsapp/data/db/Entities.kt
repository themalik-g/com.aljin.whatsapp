package com.aljin.whatsapp.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val jid: String,
    val name: String,
    val isGroup: Boolean,
    val lastMessagePreview: String = "",
    val lastMessageTime: Long = 0L,
    val unreadCount: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false
)

@Entity(
    tableName = "messages",
    indices = [Index(value = ["chatJid", "timestamp"])]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val chatJid: String,
    val senderJid: String,
    val senderName: String,
    val fromMe: Boolean,
    val timestamp: Long,
    val text: String,
    val mediaType: String? = null,
    val mimetype: String? = null,
    val fileName: String? = null,
    val localMediaPath: String? = null,
    val rawMediaJson: String? = null,
    val quotedId: String? = null,
    val quotedText: String? = null,
    val status: Int = 1, // 0=pending, 1=sent, 2=delivered, 3=read
    val isDeleted: Boolean = false,
    val isRecoveredByGhost: Boolean = false,
    val isViewOnce: Boolean = false,
    val isViewOnceRevealed: Boolean = false
)

@Entity(tableName = "statuses")
data class StatusEntity(
    @PrimaryKey val id: String,
    val senderJid: String,
    val senderName: String,
    val timestamp: Long,
    val mediaType: String?,
    val caption: String,
    val localMediaPath: String? = null,
    val rawMediaJson: String? = null
)
