package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ChatMessage
import com.example.data.model.CompressionPreset
import com.example.data.model.Conversation
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.preferences.DataSaverPreferences
import com.example.data.preferences.DataSaverSettings
import com.example.data.repository.ChatRepository
import com.example.data.repository.ServerLoadMetrics
import com.example.notifications.NotificationHelper
import com.example.util.CompressedImageResult
import com.example.util.ImageCompressor
import com.example.util.WriteRateLimiter
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.ceil

@OptIn(ExperimentalCoroutinesApi::class)
class ExynosViewModel(
    private val repository: ChatRepository,
    private val preferences: DataSaverPreferences,
    private val appContext: Context,
    val currentUserId: String
) : ViewModel() {

    private val rateLimiter = WriteRateLimiter()

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _pendingCompressedImage = MutableStateFlow<CompressedImageResult?>(null)
    val pendingCompressedImage: StateFlow<CompressedImageResult?> = _pendingCompressedImage.asStateFlow()

    private val _isCompressingImage = MutableStateFlow(false)
    val isCompressingImage: StateFlow<Boolean> = _isCompressingImage.asStateFlow()

    private val _isSendingMessage = MutableStateFlow(false)
    val isSendingMessage: StateFlow<Boolean> = _isSendingMessage.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _olderMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    private val _olderCursor = MutableStateFlow<DocumentSnapshot?>(null)
    private val _hasMoreOlderMessages = MutableStateFlow(false)
    val hasMoreOlderMessages: StateFlow<Boolean> = _hasMoreOlderMessages.asStateFlow()

    private val _isLoadingOlderMessages = MutableStateFlow(false)
    val isLoadingOlderMessages: StateFlow<Boolean> = _isLoadingOlderMessages.asStateFlow()

    val serverLoadMetrics: StateFlow<ServerLoadMetrics> = repository.serverLoadMetrics

    val settingsState: StateFlow<DataSaverSettings> = preferences.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = DataSaverSettings()
        )

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing user profile", firestoreError ?: error)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null
        )

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        settingsState
            .map { if (it.lowServerLoadMode) 20L else 30L }
            .distinctUntilChanged()
            .flatMapLatest { maxConvs ->
                repository.observeConversations(currentUserId, maxItems = maxConvs)
                    .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing conversations", rootError)
                        emit(UiState.Error(rootError.message ?: "Gagal memuat obrolan"))
                    }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val liveMessagesFlow = combine(
        _activeConversationId,
        settingsState.map { if (it.lowServerLoadMode) 15L else 25L }.distinctUntilChanged()
    ) { convId, pageSize -> convId to pageSize }
        .flatMapLatest { (convId, pageSize) ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(convId, pageSize = pageSize)
                    .map<_, UiState<List<ChatMessage>>> { page ->
                        if (_olderMessages.value.isEmpty()) {
                            _olderCursor.value = page.oldestSnapshot
                            _hasMoreOlderMessages.value = page.hasMore
                        }
                        UiState.Success(page.messages)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Gagal memuat pesan"))
                    }
            }
        }

    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> =
        combine(liveMessagesFlow, _olderMessages) { liveState, older ->
            when (liveState) {
                is UiState.Success -> {
                    if (older.isEmpty()) {
                        liveState
                    } else {
                        val liveIds = liveState.data.mapTo(HashSet()) { it.id }
                        val merged = liveState.data + older.filter { it.id !in liveIds }
                        UiState.Success(merged)
                    }
                }
                else -> liveState
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    private val seenConversationTimestamps = mutableMapOf<String, Long>()
    private var initialSnapshotProcessed = false

    init {
        bootstrapUserSession()
        observeIncomingMessageAlerts()
    }

    private fun bootstrapUserSession() {
        viewModelScope.launch {
            val user = Firebase.auth.currentUser ?: return@launch
            val savedSettings = preferences.settingsFlow.first()
            val token = try {
                FirebaseMessaging.getInstance().token.await()
            } catch (e: Exception) {
                Log.w(TAG, "FCM token unavailable in current environment: ${e.message}")
                null
            }
            if (!token.isNullOrBlank()) {
                preferences.saveFcmToken(token)
            }
            repository.ensureUserSignedInProfile(
                user = user,
                fcmToken = token,
                lastSyncedProfileKey = savedSettings.lastSyncedProfileKey,
                onSyncedKey = { key -> preferences.saveLastSyncedProfileKey(key) }
            ).onFailure { e ->
                _statusBanner.value = e.localizedMessage ?: "Gagal menyinkronkan profil"
            }
        }
    }

    private fun observeIncomingMessageAlerts() {
        viewModelScope.launch {
            conversationsState.collect { state ->
                if (state !is UiState.Success) return@collect
                val list = state.data
                if (!initialSnapshotProcessed) {
                    list.forEach { conv ->
                        val ts = conv.lastMessageAt?.toDate()?.time ?: 0L
                        seenConversationTimestamps[conv.id] = ts
                    }
                    initialSnapshotProcessed = true
                    return@collect
                }
                val notifEnabled = settingsState.value.notificationsEnabled
                list.forEach { conv ->
                    val ts = conv.lastMessageAt?.toDate()?.time ?: 0L
                    val prev = seenConversationTimestamps[conv.id] ?: 0L
                    seenConversationTimestamps[conv.id] = ts
                    val isNewIncoming = ts > prev &&
                        conv.lastMessageSenderId.isNotBlank() &&
                        conv.lastMessageSenderId != currentUserId &&
                        _activeConversationId.value != conv.id

                    if (isNewIncoming && notifEnabled) {
                        val senderLabel = conv.memberNames[conv.lastMessageSenderId] ?: ""
                        val title = conv.displayTitle(currentUserId)
                        val body = if (conv.type == "GROUP" && senderLabel.isNotBlank()) {
                            "$senderLabel: ${conv.lastMessageText}"
                        } else {
                            conv.lastMessageText
                        }
                        NotificationHelper.showChatNotification(
                            context = appContext,
                            conversationId = conv.id,
                            title = title,
                            body = body
                        )
                    }
                }
            }
        }
    }

    fun selectConversation(conversationId: String?) {
        if (_activeConversationId.value != conversationId) {
            _olderMessages.value = emptyList()
            _olderCursor.value = null
            _hasMoreOlderMessages.value = false
            _isLoadingOlderMessages.value = false
        }
        _activeConversationId.value = conversationId
        if (conversationId == null) {
            _pendingCompressedImage.value = null
        }
    }

    fun loadOlderMessages() {
        val convId = _activeConversationId.value ?: return
        val cursor = _olderCursor.value ?: return
        if (_isLoadingOlderMessages.value) return

        viewModelScope.launch {
            _isLoadingOlderMessages.value = true
            repository.loadOlderMessages(convId, cursor)
                .onSuccess { page ->
                    val existingIds = _olderMessages.value.mapTo(HashSet()) { it.id }
                    val appended = page.messages.filter { it.id !in existingIds }
                    _olderMessages.value = _olderMessages.value + appended
                    _olderCursor.value = page.oldestSnapshot
                    _hasMoreOlderMessages.value = page.hasMore
                }
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal memuat riwayat pesan"
                }
            _isLoadingOlderMessages.value = false
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun setCompressionPreset(preset: CompressionPreset) {
        viewModelScope.launch {
            preferences.setCompressionPreset(preset)
        }
    }

    fun setTapToLoadImages(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setTapToLoadImages(enabled)
        }
    }

    fun setLowServerLoadMode(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setLowServerLoadMode(enabled)
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setNotificationsEnabled(enabled)
            repository.updateNotificationsEnabled(enabled)
                .onFailure { _statusBanner.value = it.localizedMessage }
        }
    }

    fun setShowEmail(showEmail: Boolean) {
        viewModelScope.launch {
            repository.updateShowEmail(showEmail)
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal mengubah privasi Gmail" }
        }
    }

    fun saveTelegramProfile(
        displayName: String,
        username: String?,
        bio: String?,
        showEmail: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        if (_isSavingProfile.value) return
        viewModelScope.launch {
            _isSavingProfile.value = true
            repository.updateTelegramProfile(
                displayName = displayName,
                rawUsername = username,
                rawBio = bio,
                showEmail = showEmail,
                currentProfile = userProfile.value
            ).onSuccess {
                _statusBanner.value = "Profil berhasil diperbarui"
                onSuccess()
            }.onFailure { e ->
                _statusBanner.value = e.localizedMessage ?: "Gagal memperbarui profil"
            }
            _isSavingProfile.value = false
        }
    }

    fun refreshFcmToken() {
        viewModelScope.launch {
            try {
                val token = FirebaseMessaging.getInstance().token.await()
                preferences.saveFcmToken(token)
                repository.syncFcmToken(token)
                    .onSuccess { _statusBanner.value = "Token FCM berhasil disinkronkan" }
                    .onFailure { _statusBanner.value = it.localizedMessage }
            } catch (e: Exception) {
                _statusBanner.value = "FCM belum tersedia di perangkat ini: ${e.localizedMessage ?: "periksa Google Play Services"}"
            }
        }
    }

    fun prepareCompressedImage(uri: Uri) {
        viewModelScope.launch {
            _isCompressingImage.value = true
            val preset = settingsState.value.compressionPreset
            ImageCompressor.compressForLowData(appContext, uri, preset)
                .onSuccess { result ->
                    _pendingCompressedImage.value = result
                }
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal mengompresi gambar"
                }
            _isCompressingImage.value = false
        }
    }

    fun clearPendingImage() {
        _pendingCompressedImage.value = null
    }

    fun sendMessage(conversationId: String, text: String) {
        if (_isSendingMessage.value) return
        val pendingImg = _pendingCompressedImage.value
        val senderName = currentDisplayName()
        if (pendingImg == null && text.isBlank()) return

        when (val decision = rateLimiter.tryAcquire(System.currentTimeMillis())) {
            is WriteRateLimiter.Decision.Throttled -> {
                repository.recordBlockedBurstWrite()
                val waitSec = ceil(decision.waitMillis / 1000.0).toInt().coerceAtLeast(1)
                _statusBanner.value = "Proteksi server aktif: tunggu ${waitSec}d sebelum mengirim lagi."
                return
            }
            is WriteRateLimiter.Decision.Allowed -> Unit
        }

        viewModelScope.launch {
            _isSendingMessage.value = true
            val result = if (pendingImg != null) {
                repository.sendImageMessage(conversationId, senderName, text, pendingImg).also { res ->
                    if (res.isSuccess) {
                        preferences.recordImageSavings(
                            originalBytes = pendingImg.originalBytes,
                            compressedBytes = pendingImg.compressedBytes.toLong()
                        )
                        _pendingCompressedImage.value = null
                    }
                }
            } else {
                repository.sendTextMessage(conversationId, senderName, text)
            }
            result.onFailure { e ->
                _statusBanner.value = e.localizedMessage ?: "Gagal mengirim pesan"
            }
            _isSendingMessage.value = false
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(conversationId, messageId)
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal menghapus pesan"
                }
        }
    }

    fun startDirectChat(handle: String, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            repository.createDirectChatByHandle(handle, currentDisplayName())
                .onSuccess { convId ->
                    onOpened(convId)
                }
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal memulai obrolan"
                }
        }
    }

    fun createGroup(
        title: String,
        description: String?,
        memberHandles: List<String>,
        preResolvedMembers: Map<String, String>,
        onOpened: (String) -> Unit
    ) {
        viewModelScope.launch {
            repository.createGroup(
                title = title,
                description = description,
                memberHandles = memberHandles,
                preResolvedMembers = preResolvedMembers,
                creatorName = currentDisplayName()
            ).onSuccess { groupId ->
                onOpened(groupId)
            }.onFailure { e ->
                _statusBanner.value = e.localizedMessage ?: "Gagal membuat grup"
            }
        }
    }

    fun joinGroupByInviteCode(code: String, onOpened: (String) -> Unit) {
        viewModelScope.launch {
            repository.joinGroupByInviteCode(code, currentDisplayName())
                .onSuccess { groupId ->
                    onOpened(groupId)
                }
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal bergabung ke grup"
                }
        }
    }

    fun addMemberToGroup(conversationId: String, handle: String) {
        viewModelScope.launch {
            repository.addMemberToGroupByHandle(conversationId, handle)
                .onSuccess { _statusBanner.value = "Anggota berhasil ditambahkan ke grup" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal menambahkan anggota" }
        }
    }

    fun leaveGroup(conversationId: String, onLeft: () -> Unit) {
        viewModelScope.launch {
            repository.leaveGroup(conversationId)
                .onSuccess {
                    _statusBanner.value = "Anda telah keluar dari grup"
                    onLeft()
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal keluar dari grup" }
        }
    }

    private fun currentDisplayName(): String {
        return userProfile.value?.displayName?.takeIf { it.isNotBlank() }
            ?: Firebase.auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: "Pengguna Exynos"
    }

    private companion object {
        const val TAG = "ExynosVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
