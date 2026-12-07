package com.example.data.repository

import android.content.Context
import com.example.data.local.ExynosLocalDatabase
import com.example.data.local.LocalChatDao
import com.example.data.local.LocalConversationEntity
import com.example.data.local.LocalMessageEntity
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.UserHandle
import com.example.data.model.UserProfile
import com.example.data.remote.FirestoreProvider
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.util.CompressedImageResult
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Date

data class ServerLoadMetrics(
    val firestoreReads: Long = 0L,
    val cacheHits: Long = 0L,
    val firestoreWrites: Long = 0L,
    val skippedSyncOps: Long = 0L,
    val blockedBurstWrites: Long = 0L,
    val relayClearedCount: Long = 0L
)

data class MessagePage(
    val messages: List<ChatMessage>,
    val oldestSnapshot: DocumentSnapshot?,
    val hasMore: Boolean
)

class ChatRepository(
    private val db: FirebaseFirestore,
    private val localDao: LocalChatDao? = null,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirestoreProvider.getInstance(context),
        localDao = ExynosLocalDatabase.getInstance(context).localChatDao()
    )

    private val _serverLoadMetrics = MutableStateFlow(ServerLoadMetrics())
    val serverLoadMetrics: StateFlow<ServerLoadMetrics> = _serverLoadMetrics.asStateFlow()

    fun recordBlockedBurstWrite() {
        _serverLoadMetrics.update { it.copy(blockedBurstWrites = it.blockedBurstWrites + 1L) }
    }

    private fun recordRelayCleared(count: Long = 1L) {
        _serverLoadMetrics.update { it.copy(relayClearedCount = it.relayClearedCount + count) }
    }

    private fun recordSnapshotRead(isFromCache: Boolean, docCount: Int) {
        val count = docCount.coerceAtLeast(1).toLong()
        _serverLoadMetrics.update {
            if (isFromCache) {
                it.copy(cacheHits = it.cacheHits + count)
            } else {
                it.copy(firestoreReads = it.firestoreReads + count)
            }
        }
    }

    private fun recordWrite(ops: Long = 1L) {
        _serverLoadMetrics.update { it.copy(firestoreWrites = it.firestoreWrites + ops) }
    }

    private fun recordRead(ops: Long = 1L) {
        _serverLoadMetrics.update { it.copy(firestoreReads = it.firestoreReads + ops) }
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")
    }

    fun generateHandleForUid(uid: String): String {
        val clean = uid.filter { it.isLetterOrDigit() }.lowercase()
        val suffix = if (clean.length >= 8) clean.take(8) else clean.padEnd(8, '0')
        return "exy_$suffix"
    }

    fun observeLocalConversations(userId: String): Flow<List<Conversation>> {
        val dao = localDao ?: return flowOf(emptyList())
        return dao.observeConversations(userId).map { list ->
            list.map { it.toConversation() }
        }
    }

    fun observeLocalMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> {
        val dao = localDao ?: return flowOf(emptyList())
        return dao.observeMessages(userId, conversationId).map { list ->
            list.map { it.toChatMessage() }
        }
    }

    fun observeRelayClearedLocalCount(userId: String): Flow<Int> {
        val dao = localDao ?: return flowOf(0)
        return dao.observeServerClearedCount(userId)
    }

    suspend fun markConversationRead(userId: String, conversationId: String) {
        localDao?.resetUnread(userId, conversationId)
    }

    suspend fun ensureBluetoothConversation(
        userId: String,
        peerUid: String,
        peerName: String,
        deviceAddress: String,
        previewText: String? = null
    ): String {
        val convId = btConversationId(deviceAddress)
        val dao = localDao ?: return convId
        val existing = dao.getConversation(userId, convId)
        val nowMs = System.currentTimeMillis()
        val safePeerName = peerName.trim().ifBlank { "Perangkat Bluetooth" }.take(60)
        val updatedMembers = linkedMapOf<String, String>().apply {
            put(userId, "Saya")
            if (peerUid.isNotBlank()) put(peerUid, safePeerName)
        }
        val uidsList = updatedMembers.keys.toList()
        val conv = Conversation(
            id = convId,
            type = "BLUETOOTH",
            title = safePeerName,
            description = "Terhubung langsung via Bluetooth P2P ($deviceAddress)",
            creatorId = userId,
            memberUids = uidsList,
            memberNames = updatedMembers,
            lastMessageText = previewText ?: existing?.lastMessageText ?: "Terhubung via Bluetooth P2P • Tanpa Server",
            lastMessageSenderId = existing?.lastMessageSenderId ?: userId,
            lastMessageType = existing?.lastMessageType ?: "SYSTEM",
            unreadCount = existing?.unreadCount ?: 0,
            bluetoothAddress = deviceAddress,
            lastMessageAt = Timestamp(Date(existing?.lastMessageAtMillis?.takeIf { it > 0L } ?: nowMs)),
            createdAt = Timestamp(Date(existing?.createdAtMillis?.takeIf { it > 0L } ?: nowMs)),
            updatedAt = Timestamp(Date(nowMs))
        )
        dao.upsertConversation(
            LocalConversationEntity.fromConversation(
                ownerUid = userId,
                conv = conv,
                unreadCount = existing?.unreadCount ?: 0,
                bluetoothAddress = deviceAddress
            )
        )
        return convId
    }

    suspend fun saveBluetoothConversationAndMessage(
        userId: String,
        peerUid: String,
        peerName: String,
        deviceAddress: String,
        message: ChatMessage,
        isIncoming: Boolean,
        isActiveChat: Boolean
    ): String {
        val convId = btConversationId(deviceAddress)
        val dao = localDao ?: return convId
        val existing = dao.getConversation(userId, convId)
        val nowMs = message.createdAt?.toDate()?.time ?: System.currentTimeMillis()
        val safePeerName = peerName.trim().ifBlank { existing?.title ?: "Perangkat Bluetooth" }.take(60)
        val unread = when {
            !isIncoming || isActiveChat -> 0
            else -> (existing?.unreadCount ?: 0) + 1
        }
        val preview = when (message.type) {
            "IMAGE" -> if (message.text.isNotBlank()) "📷 ${message.text}" else "📷 Foto Bluetooth"
            else -> message.text
        }.take(160)

        val fixedMessage = message.copy(
            conversationId = convId,
            transport = "BLUETOOTH",
            serverCleared = true
        )
        dao.upsertMessage(
            LocalMessageEntity.fromChatMessage(
                ownerUid = userId,
                msg = fixedMessage,
                transport = "BLUETOOTH",
                serverCleared = true
            )
        )

        val conv = Conversation(
            id = convId,
            type = "BLUETOOTH",
            title = safePeerName,
            description = "Bluetooth P2P • $deviceAddress",
            creatorId = userId,
            memberUids = listOfNotNull(userId, peerUid.takeIf { it.isNotBlank() }),
            memberNames = buildMap {
                put(userId, "Saya")
                if (peerUid.isNotBlank()) put(peerUid, safePeerName)
            },
            lastMessageText = preview,
            lastMessageSenderId = fixedMessage.senderId,
            lastMessageType = fixedMessage.type,
            unreadCount = unread,
            bluetoothAddress = deviceAddress,
            lastMessageAt = Timestamp(Date(nowMs)),
            createdAt = Timestamp(Date(existing?.createdAtMillis?.takeIf { it > 0L } ?: nowMs)),
            updatedAt = Timestamp(Date(nowMs))
        )
        dao.upsertConversation(
            LocalConversationEntity.fromConversation(
                ownerUid = userId,
                conv = conv,
                unreadCount = unread,
                bluetoothAddress = deviceAddress
            )
        )
        return convId
    }

    suspend fun ensureUserSignedInProfile(
        user: FirebaseUser,
        fcmToken: String?,
        lastSyncedProfileKey: String? = null,
        onSyncedKey: suspend (String) -> Unit = {}
    ): Result<UserProfile> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val handle = generateHandleForUid(uid)
            val displayName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: user.email?.substringBefore("@")
                ?: "Pengguna Exynos").take(60)
            val cleanEmail = user.email?.take(120)
            val cleanToken = fcmToken?.takeIf { it.isNotBlank() }?.take(512)

            val syncKey = "$uid|$displayName|${cleanToken.orEmpty()}"
            if (syncKey == lastSyncedProfileKey) {
                _serverLoadMetrics.update { it.copy(skippedSyncOps = it.skippedSyncOps + 4L) }
                return Result.success(
                    UserProfile(
                        id = uid,
                        userId = uid,
                        handle = handle,
                        displayName = displayName,
                        email = cleanEmail,
                        showEmail = false,
                        fcmToken = cleanToken,
                        notificationsEnabled = true
                    )
                )
            }

            val userRef = db.collection("users").document(uid)
            val existingUser = userRef.get().await()
            recordRead()
            val resolvedDisplayName: String
            if (!existingUser.exists()) {
                resolvedDisplayName = displayName
                val payload = mapOf(
                    "userId" to uid,
                    "handle" to handle,
                    "displayName" to resolvedDisplayName,
                    "email" to cleanEmail,
                    "showEmail" to false,
                    "fcmToken" to cleanToken,
                    "notificationsEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.set(payload).await()
                recordWrite()
            } else {
                val existingName = existingUser.getString("displayName")?.takeIf { it.isNotBlank() }
                resolvedDisplayName = existingName ?: displayName
                val existingToken = existingUser.getString("fcmToken")
                val needsUpdate = existingName == null || (cleanToken != null && cleanToken != existingToken)
                if (needsUpdate) {
                    val updatePayload = mapOf(
                        "displayName" to if (existingName == null) resolvedDisplayName else null,
                        "fcmToken" to cleanToken,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ).filterValues { it != null }
                    userRef.update(updatePayload).await()
                    recordWrite()
                }
            }

            val handleRef = db.collection("user_handles").document(handle)
            val existingHandle = handleRef.get().await()
            recordRead()
            if (!existingHandle.exists()) {
                handleRef.set(
                    mapOf(
                        "userId" to uid,
                        "handle" to handle,
                        "displayName" to resolvedDisplayName,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                recordWrite()
            } else if (existingHandle.getString("displayName") != resolvedDisplayName) {
                handleRef.update(
                    mapOf(
                        "displayName" to resolvedDisplayName,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                recordWrite()
            }

            onSyncedKey(syncKey)

            val refreshed = existingUser.takeIf { it.exists() }
                ?.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?.copy(
                    displayName = resolvedDisplayName,
                    fcmToken = cleanToken ?: existingUser.getString("fcmToken")
                )
                ?: UserProfile(
                    id = uid,
                    userId = uid,
                    handle = handle,
                    displayName = resolvedDisplayName,
                    email = cleanEmail,
                    showEmail = false,
                    fcmToken = cleanToken,
                    notificationsEnabled = true
                )
            Result.success(refreshed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateTelegramProfile(
        displayName: String,
        rawUsername: String?,
        rawBio: String?,
        showEmail: Boolean,
        currentProfile: UserProfile?
    ): Result<UserProfile> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"

            val cleanDisplayName = displayName.trim().take(60)
            require(cleanDisplayName.isNotEmpty()) { "Nama tampilan wajib diisi." }

            val cleanUsername = rawUsername
                ?.trim()
                ?.removePrefix("@")
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }

            if (cleanUsername != null) {
                require(cleanUsername.length in 4..24 && cleanUsername.matches(Regex("^[a-z0-9_]+$"))) {
                    "Username harus 4-24 karakter (huruf kecil, angka, atau _)."
                }
            }

            val cleanBio = rawBio?.trim()?.takeIf { it.isNotEmpty() }?.take(140)
            val immutableHandle = currentProfile?.handle?.takeIf { it.isNotBlank() } ?: generateHandleForUid(uid)
            val oldUsername = currentProfile?.username?.takeIf { it.isNotBlank() }

            var claimedAlreadyExists = false
            if (cleanUsername != null && cleanUsername != oldUsername && cleanUsername != immutableHandle) {
                val targetRef = db.collection("user_handles").document(cleanUsername)
                val targetSnap = targetRef.get().await()
                recordSnapshotRead(targetSnap.metadata.isFromCache, 1)
                if (targetSnap.exists()) {
                    val ownerUid = targetSnap.getString("userId")
                    if (ownerUid != uid) {
                        return Result.failure(IllegalArgumentException("Username @$cleanUsername sudah dipakai pengguna lain."))
                    }
                    claimedAlreadyExists = true
                }
            }

            var writeCount = 0L
            db.runBatch { batch ->
                val userRef = db.collection("users").document(uid)
                val userUpdate = linkedMapOf<String, Any>(
                    "displayName" to cleanDisplayName,
                    "showEmail" to showEmail,
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "username" to (cleanUsername ?: FieldValue.delete()),
                    "bio" to (cleanBio ?: FieldValue.delete())
                )
                batch.update(userRef, userUpdate)
                writeCount++

                val displayNameChanged = cleanDisplayName != currentProfile?.displayName
                if (displayNameChanged) {
                    batch.update(
                        db.collection("user_handles").document(immutableHandle),
                        mapOf(
                            "displayName" to cleanDisplayName,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    writeCount++
                }

                if (oldUsername != null && oldUsername != cleanUsername && oldUsername != immutableHandle) {
                    batch.delete(db.collection("user_handles").document(oldUsername))
                    writeCount++
                }

                if (cleanUsername != null && cleanUsername != immutableHandle) {
                    val usernameRef = db.collection("user_handles").document(cleanUsername)
                    if (cleanUsername != oldUsername && !claimedAlreadyExists) {
                        batch.set(
                            usernameRef,
                            mapOf(
                                "userId" to uid,
                                "handle" to cleanUsername,
                                "displayName" to cleanDisplayName,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        writeCount++
                    } else if (displayNameChanged || claimedAlreadyExists) {
                        batch.update(
                            usernameRef,
                            mapOf(
                                "displayName" to cleanDisplayName,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        writeCount++
                    }
                }
            }.await()
            recordWrite(writeCount)

            val updatedProfile = (currentProfile ?: UserProfile(id = uid, userId = uid, handle = immutableHandle)).copy(
                displayName = cleanDisplayName,
                username = cleanUsername,
                bio = cleanBio,
                showEmail = showEmail
            )
            Result.success(updatedProfile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateShowEmail(showEmail: Boolean): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "showEmail" to showEmail,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun syncFcmToken(token: String): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "fcmToken" to token.take(512),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateNotificationsEnabled(enabled: Boolean): Result<Unit> {
        var path = "users/unknown"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "notificationsEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    recordSnapshotRead(snapshot.metadata.isFromCache, 1)
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Syncs relay conversations from Firestore into Room Local Vault (never overwriting Bluetooth chats).
     */
    fun observeConversations(
        userId: String,
        maxItems: Long = 100L,
        activeConversationIdProvider: () -> String? = { null }
    ): Flow<List<Conversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .limit(maxItems.coerceIn(20L, 150L))
                .snapshots()
                .map { snapshot ->
                    recordSnapshotRead(snapshot.metadata.isFromCache, snapshot.size())
                    val remoteList = snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: Timestamp(0, 0) }

                    val dao = localDao
                    if (dao != null) {
                        val activeId = activeConversationIdProvider()
                        val entities = remoteList.map { conv ->
                            val existing = dao.getConversation(userId, conv.id)
                            val remoteMs = conv.lastMessageAt?.toDate()?.time ?: 0L
                            val prevMs = existing?.lastMessageAtMillis ?: 0L
                            val unread = when {
                                conv.id == activeId -> 0
                                existing == null -> if (conv.lastMessageSenderId != userId && conv.lastMessageSenderId.isNotBlank()) 1 else 0
                                remoteMs > prevMs && conv.lastMessageSenderId != userId -> existing.unreadCount + 1
                                else -> existing.unreadCount
                            }
                            LocalConversationEntity.fromConversation(
                                ownerUid = userId,
                                conv = conv,
                                unreadCount = unread
                            )
                        }
                        if (entities.isNotEmpty()) {
                            dao.upsertConversations(entities)
                        }
                    }
                    remoteList
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Store-and-Forward Relay consumer:
     * 1. Listens to Firestore transit messages in the conversation.
     * 2. Downloads every new message (text & compressed WebP image) into local Room vault.
     * 3. Immediately deletes the message from Firestore once downloaded by recipient (or all group members).
     * 4. Marks sender's local copies as serverCleared = true once removed from Firestore relay.
     */
    fun syncAndConsumeRelayMessages(
        userId: String,
        conversationId: String,
        memberUids: List<String>
    ): Flow<Int> = flow {
        require(conversationId.isNotBlank()) { "Conversation ID must not be blank" }
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limit(100L)
                .snapshots()
                .map { snapshot ->
                    recordSnapshotRead(snapshot.metadata.isFromCache, snapshot.size())
                    val dao = localDao
                    var processedCount = 0
                    val activeRelayIds = HashSet<String>(snapshot.documents.size)

                    for (doc in snapshot.documents) {
                        val msg = doc.toObject(
                            ChatMessage::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: continue
                        activeRelayIds.add(msg.id)

                        val existingLocal = dao?.getMessage(userId, msg.id)
                        val mergedReactions = if (msg.reactions.isNotEmpty()) {
                            msg.reactions
                        } else {
                            existingLocal?.toChatMessage()?.reactions ?: emptyMap()
                        }

                        var isClearedNow = existingLocal?.serverCleared ?: false

                        // Recipient downloads to Room and clears from server relay
                        if (msg.senderId != userId) {
                            val entity = LocalMessageEntity.fromChatMessage(
                                ownerUid = userId,
                                msg = msg.copy(reactions = mergedReactions),
                                transport = "RELAY",
                                serverCleared = isClearedNow,
                                pinnedLocally = existingLocal?.pinnedLocally ?: false
                            )
                            dao?.upsertMessage(entity)
                            processedCount++

                            val targetCount = memberUids.size.coerceAtLeast(2)
                            if (targetCount <= 2) {
                                // 1-on-1 DM: recipient got it, delete from server relay now!
                                val deleted = runCatching {
                                    doc.reference.delete().await()
                                }.isSuccess
                                if (deleted) {
                                    recordWrite()
                                    recordRelayCleared()
                                    isClearedNow = true
                                    dao?.markServerCleared(userId, msg.id)
                                }
                            } else {
                                // Group chat: record downloadedBy and delete once all members downloaded
                                val updatedDownloaded = (msg.downloadedBy + userId).distinct()
                                if (userId !in msg.downloadedBy) {
                                    runCatching {
                                        doc.reference.update(
                                            "downloadedBy",
                                            FieldValue.arrayUnion(userId)
                                        ).await()
                                        recordWrite()
                                    }
                                }
                                if (updatedDownloaded.size >= targetCount) {
                                    val deleted = runCatching {
                                        doc.reference.delete().await()
                                    }.isSuccess
                                    if (deleted) {
                                        recordWrite()
                                        recordRelayCleared()
                                        isClearedNow = true
                                        dao?.markServerCleared(userId, msg.id)
                                    }
                                }
                            }
                        } else if (dao != null) {
                            // Own message still in relay — sync reactions/downloadedBy while preserving local pin
                            val entity = LocalMessageEntity.fromChatMessage(
                                ownerUid = userId,
                                msg = msg.copy(reactions = mergedReactions),
                                transport = "RELAY",
                                serverCleared = isClearedNow,
                                pinnedLocally = existingLocal?.pinnedLocally ?: false
                            )
                            dao.upsertMessage(entity)
                        }
                    }

                    // If authoritative server snapshot no longer contains an outgoing relay message,
                    // it means the recipient downloaded & cleared it from the server relay!
                    if (!snapshot.metadata.isFromCache && dao != null) {
                        val cutoff = System.currentTimeMillis() - 4_000L
                        val locals = dao.getMessagesSnapshot(userId, conversationId)
                        locals.forEach { local ->
                            if (local.senderId == userId &&
                                local.transport == "RELAY" &&
                                !local.serverCleared &&
                                local.createdAtMillis < cutoff &&
                                local.id !in activeRelayIds
                            ) {
                                dao.markServerCleared(userId, local.id)
                                recordRelayCleared()
                            }
                        }
                    }
                    processedCount
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun lookupHandle(rawHandle: String): Result<UserHandle> {
        val cleanHandle = rawHandle.trim().removePrefix("@").lowercase()
        val path = "user_handles/$cleanHandle"
        return try {
            requireUserId()
            require(cleanHandle.length in 4..32 && cleanHandle.matches(Regex("^[a-zA-Z0-9_]+$"))) {
                "Format @username atau Exynos ID tidak valid (contoh: @kevin atau exy_ab12cd34)."
            }
            val snap = db.collection("user_handles").document(cleanHandle).get().await()
            recordSnapshotRead(snap.metadata.isFromCache, 1)
            val found = snap.toObject(
                UserHandle::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.failure(IllegalArgumentException("Pengguna '$cleanHandle' tidak ditemukan."))
            Result.success(found)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun createDirectChatByHandle(
        rawHandle: String,
        currentDisplayName: String
    ): Result<String> {
        var path = "conversations"
        return try {
            val uid = requireUserId()
            val target = lookupHandle(rawHandle).getOrElse { return Result.failure(it) }
            if (target.userId == uid) {
                return Result.failure(IllegalArgumentException("Tidak dapat membuat obrolan langsung dengan diri sendiri."))
            }

            val dmId = if (uid < target.userId) "dm_${uid}_${target.userId}" else "dm_${target.userId}_${uid}"
            path = "conversations/$dmId"
            val docRef = db.collection("conversations").document(dmId)
            val existing = docRef.get().await()
            recordSnapshotRead(existing.metadata.isFromCache, 1)
            if (existing.exists()) {
                return Result.success(dmId)
            }

            val safeCurrentName = currentDisplayName.trim().ifBlank { "Saya" }.take(60)
            val safeTargetName = target.displayName.trim().ifBlank { target.handle }.take(60)
            val title = safeTargetName.take(80)

            val payload = mapOf(
                "type" to "DIRECT",
                "title" to title,
                "creatorId" to uid,
                "memberUids" to listOf(uid, target.userId),
                "memberNames" to mapOf(
                    uid to safeCurrentName,
                    target.userId to safeTargetName
                ),
                "lastMessageText" to "Obrolan dimulai",
                "lastMessageSenderId" to uid,
                "lastMessageType" to "SYSTEM",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            recordWrite()
            Result.success(dmId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createGroup(
        title: String,
        description: String?,
        memberHandles: List<String>,
        preResolvedMembers: Map<String, String>,
        creatorName: String
    ): Result<String> {
        var path = "conversations"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(80)
            require(cleanTitle.isNotEmpty()) { "Nama grup wajib diisi." }
            val cleanDesc = description?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
            val safeCreatorName = creatorName.trim().ifBlank { "Admin" }.take(60)

            val memberMap = linkedMapOf<String, String>()
            memberMap[uid] = safeCreatorName
            preResolvedMembers.forEach { (memberUid, memberName) ->
                if (memberUid.isNotBlank() && memberMap.size < 50) {
                    memberMap[memberUid] = memberName.ifBlank { "Anggota" }.take(60)
                }
            }

            for (rawHandle in memberHandles) {
                if (memberMap.size >= 50) break
                val trimmed = rawHandle.trim().lowercase()
                if (trimmed.isEmpty()) continue
                val userHandle = lookupHandle(trimmed).getOrElse { return Result.failure(it) }
                memberMap[userHandle.userId] = userHandle.displayName.ifBlank { userHandle.handle }.take(60)
            }

            val groupRef = db.collection("conversations").document()
            path = groupRef.path
            val inviteCode = generateInviteCode()
            val inviteRef = db.collection("group_invites").document(inviteCode)

            val convPayload = mapOf(
                "type" to "GROUP",
                "title" to cleanTitle,
                "description" to cleanDesc,
                "creatorId" to uid,
                "memberUids" to memberMap.keys.toList(),
                "memberNames" to memberMap.toMap(),
                "inviteCode" to inviteCode,
                "lastMessageText" to "Grup dibuat • Kode undangan: $inviteCode",
                "lastMessageSenderId" to uid,
                "lastMessageType" to "SYSTEM",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val invitePayload = mapOf(
                "inviteCode" to inviteCode,
                "conversationId" to groupRef.id,
                "groupName" to cleanTitle,
                "creatorId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )

            db.runBatch { batch ->
                batch.set(groupRef, convPayload)
                batch.set(inviteRef, invitePayload)
            }.await()
            recordWrite(2L)

            Result.success(groupRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinGroupByInviteCode(
        rawCode: String,
        currentDisplayName: String
    ): Result<String> {
        val code = rawCode.trim().uppercase()
        var path = "group_invites/$code"
        return try {
            val uid = requireUserId()
            require(code.length in 6..16 && code.matches(Regex("^[A-Z0-9]+$"))) {
                "Kode undangan grup harus 6-16 karakter huruf/angka."
            }

            val inviteSnap = db.collection("group_invites").document(code).get().await()
            recordSnapshotRead(inviteSnap.metadata.isFromCache, 1)
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Kode undangan '$code' tidak ditemukan."))
            }
            val conversationId = inviteSnap.getString("conversationId")
                ?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Data undangan grup rusak."))

            path = "conversations/$conversationId"
            val safeName = currentDisplayName.trim().ifBlank { "Anggota" }.take(60)
            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "memberNames.$uid" to safeName,
                    "lastJoinCode" to code,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()

            Result.success(conversationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addMemberToGroupByHandle(
        conversationId: String,
        rawHandle: String
    ): Result<Unit> {
        val path = "conversations/$conversationId"
        return try {
            requireUserId()
            val target = lookupHandle(rawHandle).getOrElse { return Result.failure(it) }
            val safeName = target.displayName.ifBlank { target.handle }.take(60)
            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(target.userId),
                    "memberNames.${target.userId}" to safeName,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun leaveGroup(conversationId: String): Result<Unit> {
        val path = "conversations/$conversationId"
        return try {
            val uid = requireUserId()
            db.collection("conversations").document(conversationId).update(
                mapOf(
                    "memberUids" to FieldValue.arrayRemove(uid),
                    "memberNames.$uid" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordWrite()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendTextMessage(
        conversationId: String,
        senderName: String,
        text: String,
        replyTo: ChatMessage? = null
    ): Result<Unit> {
        val cleanText = text.trim().take(4000)
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Pesan tidak boleh kosong"))
        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document()
        return try {
            val uid = requireUserId()
            val safeSender = senderName.trim().ifBlank { "Saya" }.take(60)
            val nowMs = System.currentTimeMillis()
            val replyPreview = replyTo?.let {
                if (it.type == "IMAGE" && it.text.isBlank()) "📷 Foto" else it.text
            }?.take(120)

            val localMsg = ChatMessage(
                id = msgRef.id,
                conversationId = conversationId,
                senderId = uid,
                senderName = safeSender,
                type = "TEXT",
                text = cleanText,
                replyToId = replyTo?.id,
                replyToSender = replyTo?.senderName,
                replyToText = replyPreview,
                downloadedBy = listOf(uid),
                transport = "RELAY",
                serverCleared = false,
                createdAt = Timestamp(Date(nowMs))
            )
            localDao?.upsertMessage(
                LocalMessageEntity.fromChatMessage(
                    ownerUid = uid,
                    msg = localMsg,
                    transport = "RELAY",
                    serverCleared = false
                )
            )

            val msgPayload = buildMap<String, Any> {
                put("conversationId", conversationId)
                put("senderId", uid)
                put("senderName", safeSender)
                put("type", "TEXT")
                put("text", cleanText)
                put("downloadedBy", listOf(uid))
                put("reactions", emptyMap<String, String>())
                put("createdAt", FieldValue.serverTimestamp())
                replyTo?.id?.takeIf { it.isNotBlank() }?.let { put("replyToId", it) }
                replyTo?.senderName?.takeIf { it.isNotBlank() }?.let { put("replyToSender", it.take(60)) }
                replyPreview?.takeIf { it.isNotBlank() }?.let { put("replyToText", it) }
            }
            val convUpdate = mapOf(
                "lastMessageText" to cleanText.take(160),
                "lastMessageSenderId" to uid,
                "lastMessageType" to "TEXT",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.runBatch { batch ->
                batch.set(msgRef, msgPayload)
                batch.update(convRef, convUpdate)
            }.await()
            recordWrite(2L)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun sendImageMessage(
        conversationId: String,
        senderName: String,
        caption: String,
        compressed: CompressedImageResult,
        replyTo: ChatMessage? = null
    ): Result<Unit> {
        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document()
        return try {
            val uid = requireUserId()
            require(compressed.base64Data.length in 8..350_000) {
                "Ukuran gambar hasil kompresi melebihi batas kuota hemat."
            }
            val safeSender = senderName.trim().ifBlank { "Saya" }.take(60)
            val cleanCaption = caption.trim().take(2000)
            val previewText = if (cleanCaption.isNotEmpty()) {
                "📷 $cleanCaption"
            } else {
                "📷 Foto (${compressed.compressedKbLabel})"
            }.take(160)
            val replyPreview = replyTo?.let {
                if (it.type == "IMAGE" && it.text.isBlank()) "📷 Foto" else it.text
            }?.take(120)
            val nowMs = System.currentTimeMillis()

            val localMsg = ChatMessage(
                id = msgRef.id,
                conversationId = conversationId,
                senderId = uid,
                senderName = safeSender,
                type = "IMAGE",
                text = cleanCaption,
                imageData = compressed.base64Data,
                imageWidth = compressed.width.toLong(),
                imageHeight = compressed.height.toLong(),
                originalBytes = compressed.originalBytes,
                compressedBytes = compressed.compressedBytes.toLong(),
                replyToId = replyTo?.id,
                replyToSender = replyTo?.senderName,
                replyToText = replyPreview,
                downloadedBy = listOf(uid),
                transport = "RELAY",
                serverCleared = false,
                createdAt = Timestamp(Date(nowMs))
            )
            localDao?.upsertMessage(
                LocalMessageEntity.fromChatMessage(
                    ownerUid = uid,
                    msg = localMsg,
                    transport = "RELAY",
                    serverCleared = false
                )
            )

            val msgPayload = buildMap<String, Any> {
                put("conversationId", conversationId)
                put("senderId", uid)
                put("senderName", safeSender)
                put("type", "IMAGE")
                put("text", cleanCaption)
                put("imageData", compressed.base64Data)
                put("imageWidth", compressed.width.toLong())
                put("imageHeight", compressed.height.toLong())
                put("originalBytes", compressed.originalBytes)
                put("compressedBytes", compressed.compressedBytes.toLong())
                put("downloadedBy", listOf(uid))
                put("reactions", emptyMap<String, String>())
                put("createdAt", FieldValue.serverTimestamp())
                replyTo?.id?.takeIf { it.isNotBlank() }?.let { put("replyToId", it) }
                replyTo?.senderName?.takeIf { it.isNotBlank() }?.let { put("replyToSender", it.take(60)) }
                replyPreview?.takeIf { it.isNotBlank() }?.let { put("replyToText", it) }
            }
            val convUpdate = mapOf(
                "lastMessageText" to previewText,
                "lastMessageSenderId" to uid,
                "lastMessageType" to "IMAGE",
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.runBatch { batch ->
                batch.set(msgRef, msgPayload)
                batch.update(convRef, convUpdate)
            }.await()
            recordWrite(2L)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(
        userId: String,
        conversationId: String,
        messageId: String,
        emoji: String,
        transport: String
    ): Result<Map<String, String>> {
        return try {
            val dao = localDao
            val currentLocal = dao?.getMessage(userId, messageId)?.toChatMessage()
            val updatedMap = LinkedHashMap<String, String>(currentLocal?.reactions ?: emptyMap())
            val removing = updatedMap[userId] == emoji
            if (removing) {
                updatedMap.remove(userId)
            } else {
                updatedMap[userId] = emoji
            }

            if (dao != null) {
                val json = JSONObject().apply {
                    updatedMap.forEach { (k, v) -> put(k, v) }
                }.toString()
                dao.updateReactionsJson(userId, messageId, json)
            }

            if (transport == "RELAY" && !conversationId.startsWith("bt_")) {
                runCatching {
                    val value: Any = if (removing) FieldValue.delete() else emoji
                    db.collection("conversations")
                        .document(conversationId)
                        .collection("messages")
                        .document(messageId)
                        .update("reactions.$userId", value)
                        .await()
                    recordWrite()
                }
            }
            Result.success(updatedMap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun applyRemoteReaction(
        ownerUid: String,
        messageId: String,
        reactorUid: String,
        emoji: String
    ) {
        val dao = localDao ?: return
        val currentLocal = dao.getMessage(ownerUid, messageId)?.toChatMessage() ?: return
        val updatedMap = LinkedHashMap<String, String>(currentLocal.reactions)
        if (emoji.isBlank()) {
            updatedMap.remove(reactorUid)
        } else {
            updatedMap[reactorUid] = emoji
        }
        val json = JSONObject().apply {
            updatedMap.forEach { (k, v) -> put(k, v) }
        }.toString()
        dao.updateReactionsJson(ownerUid, messageId, json)
    }

    suspend fun togglePinMessage(
        userId: String,
        conversationId: String,
        messageId: String
    ) {
        val dao = localDao ?: return
        val existing = dao.getMessage(userId, messageId) ?: return
        val newPin = !existing.pinnedLocally
        dao.clearPinnedInConversation(userId, conversationId)
        if (newPin) {
            dao.setPinned(userId, messageId, true)
        }
    }

    suspend fun clearLocalChatHistory(userId: String, conversationId: String) {
        localDao?.clearConversationMessages(userId, conversationId)
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            val uid = requireUserId()
            localDao?.deleteMessage(uid, messageId)
            if (!conversationId.startsWith("bt_")) {
                runCatching {
                    db.collection("conversations")
                        .document(conversationId)
                        .collection("messages")
                        .document(messageId)
                        .delete()
                        .await()
                    recordWrite()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun generateInviteCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(6) {
            repeat(6) {
                append(chars[random.nextInt(chars.length)])
            }
        }
    }

    companion object {
        fun btConversationId(deviceAddress: String): String {
            val clean = deviceAddress.uppercase().replace(":", "").replace("-", "")
            return "bt_$clean"
        }
    }
}
