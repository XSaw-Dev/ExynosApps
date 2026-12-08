package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

@Entity(tableName = "local_conversations")
data class LocalConversationEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val type: String,
    val title: String,
    val description: String? = null,
    val creatorId: String = "",
    val memberUidsJson: String = "[]",
    val memberNamesJson: String = "{}",
    val adminUidsJson: String = "[]",
    val mutedUidsJson: String = "[]",
    val bannedUidsJson: String = "[]",
    val onlyAdminsCanPost: Boolean = false,
    val inviteCode: String? = null,
    val bluetoothAddress: String? = null,
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageType: String = "TEXT",
    val lastMessageAtMillis: Long = 0L,
    val unreadCount: Int = 0,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
) {
    fun toConversation(): Conversation {
        val uids = parseStringList(memberUidsJson)
        val admins = parseStringList(adminUidsJson)
        val muted = parseStringList(mutedUidsJson)
        val banned = parseStringList(bannedUidsJson)
        val names = linkedMapOf<String, String>()
        runCatching {
            val obj = JSONObject(memberNamesJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                names[k] = obj.optString(k)
            }
        }
        return Conversation(
            id = id,
            type = type,
            title = title,
            description = description,
            creatorId = creatorId,
            memberUids = uids,
            memberNames = names,
            adminUids = admins,
            mutedUids = muted,
            bannedUids = banned,
            onlyAdminsCanPost = onlyAdminsCanPost,
            inviteCode = inviteCode,
            lastMessageText = lastMessageText,
            lastMessageSenderId = lastMessageSenderId,
            lastMessageType = lastMessageType,
            unreadCount = unreadCount,
            bluetoothAddress = bluetoothAddress,
            lastMessageAt = lastMessageAtMillis.takeIf { it > 0L }?.let { Timestamp(Date(it)) },
            createdAt = createdAtMillis.takeIf { it > 0L }?.let { Timestamp(Date(it)) },
            updatedAt = updatedAtMillis.takeIf { it > 0L }?.let { Timestamp(Date(it)) }
        )
    }

    companion object {
        private fun parseStringList(rawJson: String): List<String> {
            val out = mutableListOf<String>()
            runCatching {
                val arr = JSONArray(rawJson)
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i)
                    if (v.isNotBlank()) out.add(v)
                }
            }
            return out
        }

        private fun encodeStringList(items: List<String>): String =
            JSONArray().apply { items.forEach { put(it) } }.toString()

        fun fromConversation(
            ownerUid: String,
            conv: Conversation,
            unreadCount: Int = 0,
            bluetoothAddress: String? = null
        ): LocalConversationEntity {
            val namesObj = JSONObject().apply {
                conv.memberNames.forEach { (k, v) -> put(k, v) }
            }
            val nowMs = System.currentTimeMillis()
            return LocalConversationEntity(
                id = conv.id,
                ownerUid = ownerUid,
                type = conv.type,
                title = conv.title,
                description = conv.description,
                creatorId = conv.creatorId,
                memberUidsJson = encodeStringList(conv.memberUids),
                memberNamesJson = namesObj.toString(),
                adminUidsJson = encodeStringList(conv.adminUids),
                mutedUidsJson = encodeStringList(conv.mutedUids),
                bannedUidsJson = encodeStringList(conv.bannedUids),
                onlyAdminsCanPost = conv.onlyAdminsCanPost,
                inviteCode = conv.inviteCode,
                bluetoothAddress = bluetoothAddress,
                lastMessageText = conv.lastMessageText,
                lastMessageSenderId = conv.lastMessageSenderId,
                lastMessageType = conv.lastMessageType,
                lastMessageAtMillis = conv.lastMessageAt?.toDate()?.time ?: nowMs,
                unreadCount = unreadCount,
                createdAtMillis = conv.createdAt?.toDate()?.time ?: nowMs,
                updatedAtMillis = conv.updatedAt?.toDate()?.time ?: nowMs
            )
        }
    }
}

@Entity(tableName = "local_messages")
data class LocalMessageEntity(
    @PrimaryKey val id: String,
    val ownerUid: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val type: String,
    val text: String,
    val imageData: String? = null,
    val imageWidth: Long = 0L,
    val imageHeight: Long = 0L,
    val originalBytes: Long = 0L,
    val compressedBytes: Long = 0L,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val reactionsJson: String = "{}",
    val downloadedByJson: String = "[]",
    val transport: String = "RELAY",
    val serverCleared: Boolean = false,
    val pinnedLocally: Boolean = false,
    val createdAtMillis: Long
) {
    fun toChatMessage(): ChatMessage {
        val reactions = linkedMapOf<String, String>()
        runCatching {
            val obj = JSONObject(reactionsJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (v.isNotBlank()) reactions[k] = v
            }
        }
        val downloaded = mutableListOf<String>()
        runCatching {
            val arr = JSONArray(downloadedByJson)
            for (i in 0 until arr.length()) {
                val v = arr.optString(i)
                if (v.isNotBlank()) downloaded.add(v)
            }
        }
        return ChatMessage(
            id = id,
            conversationId = conversationId,
            senderId = senderId,
            senderName = senderName,
            type = type,
            text = text,
            imageData = imageData,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            originalBytes = originalBytes,
            compressedBytes = compressedBytes,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToText = replyToText,
            reactions = reactions,
            downloadedBy = downloaded,
            transport = transport,
            serverCleared = serverCleared,
            pinnedLocally = pinnedLocally,
            createdAt = Timestamp(Date(createdAtMillis))
        )
    }

    companion object {
        fun fromChatMessage(
            ownerUid: String,
            msg: ChatMessage,
            transport: String = msg.transport,
            serverCleared: Boolean = msg.serverCleared,
            pinnedLocally: Boolean = msg.pinnedLocally
        ): LocalMessageEntity {
            val reactObj = JSONObject().apply {
                msg.reactions.forEach { (k, v) -> put(k, v) }
            }
            val downloadedArr = JSONArray().apply {
                msg.downloadedBy.forEach { put(it) }
            }
            return LocalMessageEntity(
                id = msg.id,
                ownerUid = ownerUid,
                conversationId = msg.conversationId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                type = msg.type,
                text = msg.text,
                imageData = msg.imageData,
                imageWidth = msg.imageWidth,
                imageHeight = msg.imageHeight,
                originalBytes = msg.originalBytes,
                compressedBytes = msg.compressedBytes,
                replyToId = msg.replyToId,
                replyToSender = msg.replyToSender,
                replyToText = msg.replyToText,
                reactionsJson = reactObj.toString(),
                downloadedByJson = downloadedArr.toString(),
                transport = transport,
                serverCleared = serverCleared,
                pinnedLocally = pinnedLocally,
                createdAtMillis = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            )
        }
    }
}

@Dao
interface LocalChatDao {
    @Query("SELECT * FROM local_conversations WHERE ownerUid = :ownerUid ORDER BY lastMessageAtMillis DESC")
    fun observeConversations(ownerUid: String): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM local_conversations WHERE ownerUid = :ownerUid AND id = :conversationId LIMIT 1")
    suspend fun getConversation(ownerUid: String, conversationId: String): LocalConversationEntity?

    @Query("SELECT * FROM local_conversations WHERE ownerUid = :ownerUid")
    suspend fun getConversationsSnapshot(ownerUid: String): List<LocalConversationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(item: LocalConversationEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversations(items: List<LocalConversationEntity>)

    @Query("DELETE FROM local_conversations WHERE ownerUid = :ownerUid AND id = :conversationId")
    suspend fun deleteConversation(ownerUid: String, conversationId: String)

    @Query("UPDATE local_conversations SET unreadCount = 0 WHERE ownerUid = :ownerUid AND id = :conversationId")
    suspend fun resetUnread(ownerUid: String, conversationId: String)

    @Query("SELECT * FROM local_messages WHERE ownerUid = :ownerUid AND conversationId = :conversationId ORDER BY createdAtMillis DESC")
    fun observeMessages(ownerUid: String, conversationId: String): Flow<List<LocalMessageEntity>>

    @Query("SELECT * FROM local_messages WHERE ownerUid = :ownerUid AND id = :messageId LIMIT 1")
    suspend fun getMessage(ownerUid: String, messageId: String): LocalMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(item: LocalMessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(items: List<LocalMessageEntity>)

    @Query("SELECT * FROM local_messages WHERE ownerUid = :ownerUid AND conversationId = :conversationId")
    suspend fun getMessagesSnapshot(ownerUid: String, conversationId: String): List<LocalMessageEntity>

    @Query("UPDATE local_messages SET serverCleared = 1 WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun markServerCleared(ownerUid: String, messageId: String)

    @Query("UPDATE local_messages SET reactionsJson = :reactionsJson WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun updateReactionsJson(ownerUid: String, messageId: String, reactionsJson: String)

    @Query("UPDATE local_messages SET pinnedLocally = 0 WHERE ownerUid = :ownerUid AND conversationId = :conversationId")
    suspend fun clearPinnedInConversation(ownerUid: String, conversationId: String)

    @Query("UPDATE local_messages SET pinnedLocally = :pinned WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun setPinned(ownerUid: String, messageId: String, pinned: Boolean)

    @Query("DELETE FROM local_messages WHERE ownerUid = :ownerUid AND id = :messageId")
    suspend fun deleteMessage(ownerUid: String, messageId: String)

    @Query("DELETE FROM local_messages WHERE ownerUid = :ownerUid AND conversationId = :conversationId")
    suspend fun clearConversationMessages(ownerUid: String, conversationId: String)

    @Query("DELETE FROM local_messages WHERE ownerUid = :ownerUid AND conversationId = :conversationId AND createdAtMillis <= :cutoffMillis")
    suspend fun deleteMessagesUpTo(ownerUid: String, conversationId: String, cutoffMillis: Long)

    @Query("DELETE FROM local_messages WHERE ownerUid = :ownerUid AND conversationId = :conversationId AND senderId = :senderId")
    suspend fun deleteMessagesBySender(ownerUid: String, conversationId: String, senderId: String)

    @Query("SELECT COUNT(*) FROM local_messages WHERE ownerUid = :ownerUid AND serverCleared = 1")
    fun observeServerClearedCount(ownerUid: String): Flow<Int>
}

@Database(
    entities = [LocalConversationEntity::class, LocalMessageEntity::class],
    version = 2,
    exportSchema = false
)
abstract class ExynosLocalDatabase : RoomDatabase() {
    abstract fun localChatDao(): LocalChatDao

    companion object {
        @Volatile
        private var instance: ExynosLocalDatabase? = null

        fun getInstance(context: Context): ExynosLocalDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExynosLocalDatabase::class.java,
                    "exynosgram_vault.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
