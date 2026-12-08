package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val FOUNDER_EMAIL = "gwceonih@gmail.com"

fun isFounderEmail(email: String?): Boolean {
    val clean = email?.trim() ?: return false
    return clean.equals(FOUNDER_EMAIL, ignoreCase = true)
}

object FounderRegistry {
    const val FOUNDER_EMAIL = "gwceonih@gmail.com"
    const val FOUNDER_HANDLE = "gwceonih"

    @Volatile
    var founderUid: String? = null

    fun isFounder(email: String?): Boolean = isFounderEmail(email)

    fun isVerified(
        uid: String? = null,
        email: String? = null,
        handle: String? = null,
        name: String? = null
    ): Boolean {
        if (isFounder(email)) return true
        if (!uid.isNullOrBlank() && uid == founderUid) return true
        val cleanHandle = handle?.trim()?.removePrefix("@")?.lowercase()
        if (cleanHandle == FOUNDER_HANDLE || cleanHandle == "exy_gwceonih") return true
        val cleanName = name?.trim()?.lowercase().orEmpty()
        if (cleanName.contains("gwceonih", ignoreCase = true)) return true
        return false
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val handle: String = "",
    val username: String? = null,
    val displayName: String = "",
    val bio: String? = null,
    val email: String? = null,
    val showEmail: Boolean = false,
    val fcmToken: String? = null,
    val notificationsEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val atUsername: String?
        get() = username?.takeIf { it.isNotBlank() }?.let { "@$it" }

    val isFounder: Boolean
        get() = FounderRegistry.isFounder(email)

    val isVerified: Boolean
        get() = isFounder
}

fun maskEmailAddress(email: String?): String {
    val clean = email?.trim().orEmpty()
    if (clean.isBlank() || "@" !in clean) return "Disembunyikan"
    val local = clean.substringBefore("@")
    val domain = clean.substringAfter("@")
    val visiblePrefix = local.take(2)
    return "$visiblePrefix•••••@$domain"
}

@Keep
@IgnoreExtraProperties
data class UserHandle(
    @DocumentId val id: String = "",
    val userId: String = "",
    val handle: String = "",
    val displayName: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GroupInvite(
    @DocumentId val id: String = "",
    val inviteCode: String = "",
    val conversationId: String = "",
    val groupName: String = "",
    val creatorId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val type: String = "DIRECT",
    val title: String = "",
    val description: String? = null,
    val creatorId: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val adminUids: List<String> = emptyList(),
    val mutedUids: List<String> = emptyList(),
    val bannedUids: List<String> = emptyList(),
    val onlyAdminsCanPost: Boolean = false,
    val inviteCode: String? = null,
    val lastJoinCode: String? = null,
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageType: String = "TEXT",
    val unreadCount: Int = 0,
    val bluetoothAddress: String? = null,
    @ServerTimestamp val lastMessageAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun displayTitle(currentUserId: String): String {
        if (type == "GROUP") return title.ifBlank { "Grup" }
        if (type == "BLUETOOTH") return title.ifBlank { "Perangkat Bluetooth" }
        val otherEntry = memberNames.entries.firstOrNull { it.key != currentUserId }
        return otherEntry?.value?.ifBlank { title } ?: title.ifBlank { "Obrolan" }
    }

    fun isOwner(uid: String): Boolean = creatorId == uid

    fun isAdmin(uid: String): Boolean = creatorId == uid || uid in adminUids

    fun isMuted(uid: String): Boolean = uid in mutedUids

    fun canPost(uid: String): Boolean {
        if (type != "GROUP") return true
        return !isMuted(uid) && (!onlyAdminsCanPost || isAdmin(uid))
    }
}

enum class TransportMode {
    SERVER_RELAY,
    BLUETOOTH_P2P
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val type: String = "TEXT",
    val text: String = "",
    val imageData: String? = null,
    val imageWidth: Long = 0L,
    val imageHeight: Long = 0L,
    val originalBytes: Long = 0L,
    val compressedBytes: Long = 0L,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val reactions: Map<String, String> = emptyMap(),
    val downloadedBy: List<String> = emptyList(),
    val transport: String = "RELAY",
    val serverCleared: Boolean = false,
    val pinnedLocally: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RelayPurgeDirective(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val action: String = "DELETE_MSG",
    val actorId: String = "",
    val targetMessageId: String? = null,
    val targetSenderId: String? = null,
    val ackBy: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

enum class CompressionPreset(
    val title: String,
    val subtitle: String,
    val maxDimension: Int,
    val webpQuality: Int,
    val targetMaxBytes: Int
) {
    ECO(
        title = "Ultra Hemat",
        subtitle = "Maks 480px • WebP 42% (~18-40 KB)",
        maxDimension = 480,
        webpQuality = 42,
        targetMaxBytes = 85_000
    ),
    BALANCED(
        title = "Seimbang",
        subtitle = "Maks 720px • WebP 62% (~45-95 KB)",
        maxDimension = 720,
        webpQuality = 62,
        targetMaxBytes = 150_000
    ),
    CLEAR(
        title = "Jernih",
        subtitle = "Maks 1024px • WebP 76% (~95-210 KB)",
        maxDimension = 1024,
        webpQuality = 76,
        targetMaxBytes = 230_000
    );

    companion object {
        fun fromRaw(raw: String?): CompressionPreset =
            entries.firstOrNull { it.name == raw } ?: ECO
    }
}

@Keep
@IgnoreExtraProperties
data class ActiveCallSession(
    @DocumentId val id: String = "current",
    val conversationId: String = "",
    val conversationTitle: String = "",
    val conversationType: String = "DIRECT",
    val roomName: String = "",
    val initiatorId: String = "",
    val initiatorName: String = "",
    val callType: String = "VOICE",
    val status: String = "ACTIVE",
    val participantUids: List<String> = emptyList(),
    val participantNames: Map<String, String> = emptyMap(),
    val declinedUids: List<String> = emptyList(),
    @ServerTimestamp val startedAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isVideoCall: Boolean
        get() = callType == "VIDEO"
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
