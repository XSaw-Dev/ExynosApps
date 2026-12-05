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
import com.example.notifications.NotificationHelper
import com.example.util.CompressedImageResult
import com.example.util.ImageCompressor
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@OptIn(ExperimentalCoroutinesApi::class)
class ExynosViewModel(
    private val repository: ChatRepository,
    private val preferences: DataSaverPreferences,
    private val appContext: Context,
    val currentUserId: String
) : ViewModel() {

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
        repository.observeConversations(currentUserId)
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
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> =
        _activeConversationId.flatMapLatest { convId ->
            if (convId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeMessages(convId)
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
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
            val token = try {
                FirebaseMessaging.getInstance().token.await()
            } catch (e: Exception) {
                Log.w(TAG, "FCM token unavailable in current environment: ${e.message}")
                null
            }
            if (!token.isNullOrBlank()) {
                preferences.saveFcmToken(token)
            }
            repository.ensureUserSignedInProfile(user, token)
                .onFailure { e ->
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
        _activeConversationId.value = conversationId
        if (conversationId == null) {
            _pendingCompressedImage.value = null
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

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setNotificationsEnabled(enabled)
            repository.updateNotificationsEnabled(enabled)
                .onFailure { _statusBanner.value = it.localizedMessage }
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
        val pendingImg = _pendingCompressedImage.value
        val senderName = currentDisplayName()
        if (pendingImg == null && text.isBlank()) return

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
