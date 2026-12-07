package com.example.data.repository

import android.content.Context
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

data class ServerLoadMetrics(
    val firestoreReads: Long = 0L,
    val cacheHits: Long = 0L,
    val firestoreWrites: Long = 0L,
    val skippedSyncOps: Long = 0L,
    val blockedBurstWrites: Long = 0L
)

data class MessagePage(
    val messages: List<ChatMessage>,
    val oldestSnapshot: DocumentSnapshot?,
    val hasMore: Boolean
)

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(FirestoreProvider.getInstance(context))

    private val _serverLoadMetrics = MutableStateFlow(ServerLoadMetrics())
    val serverLoadMetrics: StateFlow<ServerLoadMetrics> = _serverLoadMetrics.asStateFlow()

    fun recordBlockedBurstWrite() {
        _serverLoadMetrics.update { it.copy(blockedBurstWrites = it.blockedBurstWrites + 1L) }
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

            // Skip redundant startup reads/writes if profile fingerprint is unchanged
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

    fun observeConversations(userId: String, maxItems: Long = 20L): Flow<List<Conversation>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .limit(maxItems.coerceIn(5L, 30L))
                .snapshots()
                .map { snapshot ->
                    recordSnapshotRead(snapshot.metadata.isFromCache, snapshot.size())
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: Timestamp(0, 0) }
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

    fun observeMessages(conversationId: String, pageSize: Long = 15L): Flow<MessagePage> = flow {
        val uid = requireUserId()
        require(conversationId.isNotBlank()) { "Conversation ID must not be blank" }
        val safePageSize = pageSize.coerceIn(5L, 40L)
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(safePageSize)
                .snapshots()
                .map { snapshot ->
                    recordSnapshotRead(snapshot.metadata.isFromCache, snapshot.size())
                    val items = snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    MessagePage(
                        messages = items,
                        oldestSnapshot = snapshot.documents.lastOrNull(),
                        hasMore = snapshot.documents.size >= safePageSize.toInt()
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun loadOlderMessages(
        conversationId: String,
        cursor: DocumentSnapshot,
        pageSize: Long = 20L
    ): Result<MessagePage> {
        val path = "conversations/$conversationId/messages"
        return try {
            requireUserId()
            val safePageSize = pageSize.coerceIn(5L, 30L)
            val snapshot = db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .startAfter(cursor)
                .limit(safePageSize)
                .get()
                .await()
            recordSnapshotRead(snapshot.metadata.isFromCache, snapshot.size())
            val items = snapshot.toObjects(
                ChatMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(
                MessagePage(
                    messages = items,
                    oldestSnapshot = snapshot.documents.lastOrNull(),
                    hasMore = snapshot.documents.size >= safePageSize.toInt()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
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
        text: String
    ): Result<Unit> {
        val cleanText = text.trim().take(1000)
        if (cleanText.isEmpty()) return Result.failure(IllegalArgumentException("Pesan tidak boleh kosong"))
        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document()
        return try {
            val uid = requireUserId()
            val safeSender = senderName.trim().ifBlank { "Saya" }.take(60)
            val msgPayload = mapOf(
                "conversationId" to conversationId,
                "senderId" to uid,
                "senderName" to safeSender,
                "type" to "TEXT",
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp()
            )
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
        compressed: CompressedImageResult
    ): Result<Unit> {
        val convRef = db.collection("conversations").document(conversationId)
        val msgRef = convRef.collection("messages").document()
        return try {
            val uid = requireUserId()
            require(compressed.base64Data.length in 8..350_000) {
                "Ukuran gambar hasil kompresi melebihi batas kuota hemat."
            }
            val safeSender = senderName.trim().ifBlank { "Saya" }.take(60)
            val cleanCaption = caption.trim().take(1000)
            val previewText = if (cleanCaption.isNotEmpty()) {
                "📷 $cleanCaption"
            } else {
                "📷 Foto (${compressed.compressedKbLabel})"
            }.take(160)

            val msgPayload = mapOf(
                "conversationId" to conversationId,
                "senderId" to uid,
                "senderName" to safeSender,
                "type" to "IMAGE",
                "text" to cleanCaption,
                "imageData" to compressed.base64Data,
                "imageWidth" to compressed.width.toLong(),
                "imageHeight" to compressed.height.toLong(),
                "originalBytes" to compressed.originalBytes,
                "compressedBytes" to compressed.compressedBytes.toLong(),
                "createdAt" to FieldValue.serverTimestamp()
            )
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

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations")
                .document(conversationId)
                .collection("messages")
                .document(messageId)
                .delete()
                .await()
            recordWrite()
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
}
