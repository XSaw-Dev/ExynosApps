package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluetooth.BluetoothChatManager
import com.example.bluetooth.BluetoothConnectionState
import com.example.bluetooth.BluetoothPeer
import com.example.bluetooth.BluetoothWirePacket
import com.example.data.model.ChatMessage
import com.example.data.model.CompressionPreset
import com.example.data.model.Conversation
import com.example.data.model.TransportMode
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.preferences.DataSaverPreferences
import com.example.data.preferences.DataSaverSettings
import com.example.data.repository.ChatRepository
import com.example.data.repository.ServerLoadMetrics
import com.example.notifications.NotificationHelper
import com.example.util.CompressedImageResult
import com.example.util.ImageCompressor
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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
import java.util.Date
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class ExynosViewModel(
    private val repository: ChatRepository,
    private val preferences: DataSaverPreferences,
    val bluetoothManager: BluetoothChatManager,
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

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _transportMode = MutableStateFlow(TransportMode.SERVER_RELAY)
    val transportMode: StateFlow<TransportMode> = _transportMode.asStateFlow()

    private val _replyingTo = MutableStateFlow<ChatMessage?>(null)
    val replyingTo: StateFlow<ChatMessage?> = _replyingTo.asStateFlow()

    private val _chatSearchQuery = MutableStateFlow("")
    val chatSearchQuery: StateFlow<String> = _chatSearchQuery.asStateFlow()

    private val _inChatSearchQuery = MutableStateFlow("")
    val inChatSearchQuery: StateFlow<String> = _inChatSearchQuery.asStateFlow()

    private val _bluetoothPeerTyping = MutableStateFlow(false)
    val bluetoothPeerTyping: StateFlow<Boolean> = _bluetoothPeerTyping.asStateFlow()

    val bluetoothConnectionState: StateFlow<BluetoothConnectionState> = bluetoothManager.connectionState
    val bluetoothSupported: StateFlow<Boolean> = bluetoothManager.bluetoothSupported
    val bluetoothEnabled: StateFlow<Boolean> = bluetoothManager.bluetoothEnabled
    val isBluetoothScanning: StateFlow<Boolean> = bluetoothManager.isScanning
    val pairedBluetoothDevices: StateFlow<List<BluetoothPeer>> = bluetoothManager.pairedDevices
    val discoveredBluetoothDevices: StateFlow<List<BluetoothPeer>> = bluetoothManager.discoveredDevices

    val serverLoadMetrics: StateFlow<ServerLoadMetrics> = repository.serverLoadMetrics
    val relayClearedLocalCount: StateFlow<Int> = repository.observeRelayClearedLocalCount(currentUserId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = 0
        )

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

    /**
     * Unlimited Local Vault conversations (merges Firestore Relay chats + Offline Bluetooth P2P chats).
     */
    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeLocalConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.message ?: "Gagal memuat obrolan lokal"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    /**
     * Unlimited Local Vault messages for the active conversation (instant offline load, no 15-msg cap).
     */
    val activeMessagesState: StateFlow<UiState<List<ChatMessage>>> =
        _activeConversationId
            .flatMapLatest { convId ->
                if (convId.isNullOrBlank()) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeLocalMessages(currentUserId, convId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            if (error is CancellationException) throw error
                            emit(UiState.Error(error.message ?: "Gagal memuat pesan lokal"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val seenConversationTimestamps = mutableMapOf<String, Long>()
    private var initialSnapshotProcessed = false
    private val activeRelayJobs = mutableMapOf<String, Job>()
    private var lastBtConnectedAddress: String? = null

    init {
        bootstrapUserSession()
        startRemoteRelayConversationSync()
        observeRelayConsumers()
        observeBluetoothAutoModeAndPackets()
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
                Log.w(TAG, "Profile sync deferred (offline or unavailable): ${e.message}")
            }

            val handle = userProfile.value?.handle
                ?: repository.generateHandleForUid(currentUserId)
            bluetoothManager.updateLocalIdentity(
                uid = currentUserId,
                displayName = currentDisplayName(),
                handle = handle
            )
        }

        viewModelScope.launch {
            userProfile.collect { profile ->
                if (profile != null) {
                    bluetoothManager.updateLocalIdentity(
                        uid = currentUserId,
                        displayName = profile.displayName,
                        handle = profile.atUsername ?: profile.handle
                    )
                }
            }
        }
    }

    private fun startRemoteRelayConversationSync() {
        viewModelScope.launch {
            repository.observeConversations(
                userId = currentUserId,
                maxItems = 100L,
                activeConversationIdProvider = { _activeConversationId.value }
            )
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Relay conversation sync offline/paused: ${error.message}")
                }
                .collect { /* synced straight into Room vault */ }
        }
    }

    /**
     * Store-and-Forward Relay workers: listens to non-Bluetooth conversations so incoming messages
     * are downloaded locally into Room and automatically cleared from Firestore server relay.
     */
    private fun observeRelayConsumers() {
        viewModelScope.launch {
            combine(conversationsState, _activeConversationId) { convState, activeId ->
                val list = (convState as? UiState.Success)?.data.orEmpty()
                    .filter { it.type != "BLUETOOTH" && !it.id.startsWith("bt_") }
                val active = list.firstOrNull { it.id == activeId }
                val others = list.filter { it.id != activeId }.take(8)
                listOfNotNull(active) + others
            }
                .distinctUntilChanged { a, b ->
                    a.map { it.id to it.memberUids.size } == b.map { it.id to it.memberUids.size }
                }
                .collect { targets ->
                    val targetMap = targets.associateBy { it.id }
                    val toCancel = activeRelayJobs.keys.filter { it !in targetMap }
                    toCancel.forEach { id ->
                        activeRelayJobs.remove(id)?.cancel()
                    }
                    targets.forEach { conv ->
                        if (activeRelayJobs[conv.id]?.isActive != true) {
                            activeRelayJobs[conv.id] = viewModelScope.launch {
                                repository.syncAndConsumeRelayMessages(
                                    userId = currentUserId,
                                    conversationId = conv.id,
                                    memberUids = conv.memberUids
                                )
                                    .catch { err ->
                                        if (err is CancellationException) throw err
                                        Log.w(TAG, "Relay stream paused for ${conv.id}: ${err.message}")
                                    }
                                    .collect { /* consumed to Room + deleted from Firestore */ }
                            }
                        }
                    }
                }
        }
    }

    private fun observeBluetoothAutoModeAndPackets() {
        // Automatically enter Bluetooth mode whenever 2 phones connect over Bluetooth
        viewModelScope.launch {
            bluetoothManager.connectionState.collect { btState ->
                when (btState) {
                    is BluetoothConnectionState.Connected -> {
                        val isNewConnection = lastBtConnectedAddress != btState.deviceAddress
                        lastBtConnectedAddress = btState.deviceAddress
                        _transportMode.value = TransportMode.BLUETOOTH_P2P

                        val btConvId = repository.ensureBluetoothConversation(
                            userId = currentUserId,
                            peerUid = btState.peerUid.ifBlank { btState.deviceAddress },
                            peerName = btState.peerDisplayName,
                            deviceAddress = btState.deviceAddress
                        )

                        if (isNewConnection) {
                            _statusBanner.value = "Bluetooth terhubung ke ${btState.peerDisplayName} • Mode Bluetooth aktif otomatis!"
                            if (_activeConversationId.value == null || _activeConversationId.value?.startsWith("bt_") == true) {
                                selectConversation(btConvId)
                            }
                        }
                    }
                    is BluetoothConnectionState.Listening,
                    is BluetoothConnectionState.Disconnected -> {
                        if (lastBtConnectedAddress != null) {
                            lastBtConnectedAddress = null
                            _bluetoothPeerTyping.value = false
                            if (_transportMode.value == TransportMode.BLUETOOTH_P2P) {
                                _transportMode.value = TransportMode.SERVER_RELAY
                                _statusBanner.value = "Koneksi Bluetooth terputus • Kembali ke Mode Relay Server"
                            }
                        }
                    }
                    is BluetoothConnectionState.Connecting -> Unit
                }
            }
        }

        // Handle incoming P2P Bluetooth frames (CHAT, REACTION, TYPING, DELETE)
        viewModelScope.launch {
            bluetoothManager.incomingEvents.collect { event ->
                val pkt = event.packet
                val btConvId = ChatRepository.btConversationId(event.deviceAddress)
                val peerName = pkt.senderName.ifBlank { event.deviceName }
                val peerUid = pkt.senderId.ifBlank { event.deviceAddress }

                when (pkt.kind) {
                    "CHAT" -> {
                        _bluetoothPeerTyping.value = false
                        val msg = ChatMessage(
                            id = pkt.messageId.ifBlank { UUID.randomUUID().toString() },
                            conversationId = btConvId,
                            senderId = peerUid,
                            senderName = peerName,
                            type = pkt.msgType.ifBlank { "TEXT" },
                            text = pkt.text,
                            imageData = pkt.imageData,
                            imageWidth = pkt.imageWidth,
                            imageHeight = pkt.imageHeight,
                            originalBytes = pkt.originalBytes,
                            compressedBytes = pkt.compressedBytes,
                            replyToId = pkt.replyToId,
                            replyToSender = pkt.replyToSender,
                            replyToText = pkt.replyToText,
                            transport = "BLUETOOTH",
                            serverCleared = true,
                            createdAt = Timestamp(Date(pkt.createdAtMillis))
                        )
                        val isOpenHere = _activeConversationId.value == btConvId
                        repository.saveBluetoothConversationAndMessage(
                            userId = currentUserId,
                            peerUid = peerUid,
                            peerName = peerName,
                            deviceAddress = event.deviceAddress,
                            message = msg,
                            isIncoming = true,
                            isActiveChat = isOpenHere
                        )
                        if (!isOpenHere && settingsState.value.notificationsEnabled) {
                            val body = if (msg.type == "IMAGE") {
                                if (msg.text.isNotBlank()) "📷 ${msg.text}" else "📷 Foto Bluetooth"
                            } else msg.text
                            NotificationHelper.showChatNotification(
                                context = appContext,
                                conversationId = btConvId,
                                title = "$peerName (Bluetooth)",
                                body = body
                            )
                        }
                    }
                    "REACTION" -> {
                        if (pkt.messageId.isNotBlank()) {
                            repository.applyRemoteReaction(
                                ownerUid = currentUserId,
                                messageId = pkt.messageId,
                                reactorUid = peerUid,
                                emoji = pkt.text
                            )
                        }
                    }
                    "TYPING" -> {
                        _bluetoothPeerTyping.value = pkt.text == "1"
                    }
                    "DELETE" -> {
                        if (pkt.messageId.isNotBlank()) {
                            repository.deleteMessage(btConvId, pkt.messageId)
                        }
                    }
                }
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
                    if (conv.type == "BLUETOOTH") return@forEach // Handled cleanly in BT packet collector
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
            _replyingTo.value = null
            _inChatSearchQuery.value = ""
        }
        _activeConversationId.value = conversationId
        if (conversationId == null) {
            _pendingCompressedImage.value = null
        } else {
            viewModelScope.launch {
                repository.markConversationRead(currentUserId, conversationId)
            }
        }
    }

    fun setReplyTarget(message: ChatMessage?) {
        _replyingTo.value = message
    }

    fun clearReplyTarget() {
        _replyingTo.value = null
    }

    fun setChatSearchQuery(query: String) {
        _chatSearchQuery.value = query
    }

    fun setInChatSearchQuery(query: String) {
        _inChatSearchQuery.value = query
    }

    fun setTransportMode(mode: TransportMode) {
        if (mode == TransportMode.BLUETOOTH_P2P &&
            bluetoothConnectionState.value !is BluetoothConnectionState.Connected
        ) {
            _statusBanner.value = "Hubungkan perangkat Bluetooth terlebih dahulu untuk Mode Bluetooth."
            return
        }
        _transportMode.value = mode
    }

    fun onBluetoothPermissionsGranted() {
        bluetoothManager.refreshPairedDevices()
        bluetoothManager.startServerIfPermitted()
    }

    fun refreshBluetoothDevices() {
        bluetoothManager.refreshPairedDevices()
    }

    fun startBluetoothDiscovery() {
        val started = bluetoothManager.startDiscovery()
        if (!started) {
            _statusBanner.value = "Pastikan Bluetooth aktif dan izin Bluetooth sudah diberikan."
        }
    }

    fun stopBluetoothDiscovery() {
        bluetoothManager.stopDiscovery()
    }

    fun connectBluetoothDevice(address: String) {
        bluetoothManager.connectToAddress(address)
    }

    fun disconnectBluetooth() {
        bluetoothManager.disconnect()
    }

    fun sendBluetoothTyping(isTyping: Boolean) {
        val btState = bluetoothConnectionState.value
        if (btState is BluetoothConnectionState.Connected &&
            _activeConversationId.value == ChatRepository.btConversationId(btState.deviceAddress)
        ) {
            viewModelScope.launch {
                bluetoothManager.sendPacket(
                    BluetoothWirePacket(
                        kind = "TYPING",
                        senderId = currentUserId,
                        text = if (isTyping) "1" else "0"
                    )
                )
            }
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

    /**
     * Unlimited sending (no cooldown/burst caps): routes through Bluetooth P2P if in Bluetooth mode
     * or inside a Bluetooth conversation, otherwise routes via Store-and-Forward Server Relay.
     */
    fun sendMessage(conversationId: String, text: String) {
        val pendingImg = _pendingCompressedImage.value
        val replyTarget = _replyingTo.value
        val senderName = currentDisplayName()
        if (pendingImg == null && text.isBlank()) return

        val btState = bluetoothConnectionState.value
        val isBtConversation = conversationId.startsWith("bt_")
        val useBluetooth = isBtConversation ||
            (_transportMode.value == TransportMode.BLUETOOTH_P2P && btState is BluetoothConnectionState.Connected)

        viewModelScope.launch {
            _isSendingMessage.value = true
            if (useBluetooth) {
                if (btState !is BluetoothConnectionState.Connected) {
                    _statusBanner.value = "Perangkat Bluetooth sedang tidak terhubung."
                    _isSendingMessage.value = false
                    return@launch
                }
                val msgId = UUID.randomUUID().toString()
                val nowMs = System.currentTimeMillis()
                val replyPreview = replyTarget?.let {
                    if (it.type == "IMAGE" && it.text.isBlank()) "📷 Foto" else it.text
                }?.take(120)

                val packet = if (pendingImg != null) {
                    BluetoothWirePacket(
                        kind = "CHAT",
                        messageId = msgId,
                        senderId = currentUserId,
                        senderName = senderName,
                        msgType = "IMAGE",
                        text = text.trim(),
                        imageData = pendingImg.base64Data,
                        imageWidth = pendingImg.width.toLong(),
                        imageHeight = pendingImg.height.toLong(),
                        originalBytes = pendingImg.originalBytes,
                        compressedBytes = pendingImg.compressedBytes.toLong(),
                        replyToId = replyTarget?.id,
                        replyToSender = replyTarget?.senderName,
                        replyToText = replyPreview,
                        createdAtMillis = nowMs
                    )
                } else {
                    BluetoothWirePacket(
                        kind = "CHAT",
                        messageId = msgId,
                        senderId = currentUserId,
                        senderName = senderName,
                        msgType = "TEXT",
                        text = text.trim(),
                        replyToId = replyTarget?.id,
                        replyToSender = replyTarget?.senderName,
                        replyToText = replyPreview,
                        createdAtMillis = nowMs
                    )
                }

                bluetoothManager.sendPacket(packet)
                    .onSuccess {
                        val localMsg = ChatMessage(
                            id = msgId,
                            conversationId = ChatRepository.btConversationId(btState.deviceAddress),
                            senderId = currentUserId,
                            senderName = senderName,
                            type = packet.msgType,
                            text = packet.text,
                            imageData = packet.imageData,
                            imageWidth = packet.imageWidth,
                            imageHeight = packet.imageHeight,
                            originalBytes = packet.originalBytes,
                            compressedBytes = packet.compressedBytes,
                            replyToId = packet.replyToId,
                            replyToSender = packet.replyToSender,
                            replyToText = packet.replyToText,
                            transport = "BLUETOOTH",
                            serverCleared = true,
                            createdAt = Timestamp(Date(nowMs))
                        )
                        repository.saveBluetoothConversationAndMessage(
                            userId = currentUserId,
                            peerUid = btState.peerUid.ifBlank { btState.deviceAddress },
                            peerName = btState.peerDisplayName,
                            deviceAddress = btState.deviceAddress,
                            message = localMsg,
                            isIncoming = false,
                            isActiveChat = true
                        )
                        if (pendingImg != null) {
                            preferences.recordImageSavings(
                                originalBytes = pendingImg.originalBytes,
                                compressedBytes = pendingImg.compressedBytes.toLong()
                            )
                            _pendingCompressedImage.value = null
                        }
                        _replyingTo.value = null
                    }
                    .onFailure { e ->
                        _statusBanner.value = e.localizedMessage ?: "Gagal mengirim via Bluetooth"
                    }
            } else {
                val result = if (pendingImg != null) {
                    repository.sendImageMessage(conversationId, senderName, text, pendingImg, replyTarget).also { res ->
                        if (res.isSuccess) {
                            preferences.recordImageSavings(
                                originalBytes = pendingImg.originalBytes,
                                compressedBytes = pendingImg.compressedBytes.toLong()
                            )
                            _pendingCompressedImage.value = null
                            _replyingTo.value = null
                        }
                    }
                } else {
                    repository.sendTextMessage(conversationId, senderName, text, replyTarget).also { res ->
                        if (res.isSuccess) {
                            _replyingTo.value = null
                        }
                    }
                }
                result.onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal mengirim pesan"
                }
            }
            _isSendingMessage.value = false
        }
    }

    fun toggleReaction(conversationId: String, message: ChatMessage, emoji: String) {
        viewModelScope.launch {
            repository.toggleReaction(
                userId = currentUserId,
                conversationId = conversationId,
                messageId = message.id,
                emoji = emoji,
                transport = message.transport
            ).onSuccess { updatedMap ->
                if (message.transport == "BLUETOOTH" &&
                    bluetoothConnectionState.value is BluetoothConnectionState.Connected
                ) {
                    val newEmoji = updatedMap[currentUserId].orEmpty()
                    bluetoothManager.sendPacket(
                        BluetoothWirePacket(
                            kind = "REACTION",
                            messageId = message.id,
                            senderId = currentUserId,
                            text = newEmoji
                        )
                    )
                }
            }
        }
    }

    fun togglePinMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            repository.togglePinMessage(currentUserId, conversationId, messageId)
        }
    }

    fun clearLocalChatHistory(conversationId: String) {
        viewModelScope.launch {
            repository.clearLocalChatHistory(currentUserId, conversationId)
            _statusBanner.value = "Riwayat pesan lokal dibersihkan"
        }
    }

    fun deleteMessage(conversationId: String, messageId: String) {
        viewModelScope.launch {
            repository.deleteMessage(conversationId, messageId)
                .onSuccess {
                    if (conversationId.startsWith("bt_") &&
                        bluetoothConnectionState.value is BluetoothConnectionState.Connected
                    ) {
                        bluetoothManager.sendPacket(
                            BluetoothWirePacket(
                                kind = "DELETE",
                                messageId = messageId,
                                senderId = currentUserId
                            )
                        )
                    }
                }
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

    override fun onCleared() {
        bluetoothManager.close()
        super.onCleared()
    }

    private companion object {
        const val TAG = "ExynosVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
