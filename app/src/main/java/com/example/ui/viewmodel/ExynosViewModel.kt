package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.bluetooth.BluetoothChatManager
import com.example.bluetooth.BluetoothConnectionState
import com.example.bluetooth.BluetoothPeer
import com.example.bluetooth.BluetoothWirePacket
import com.example.calls.CallConnectionStatus
import com.example.calls.CallSessionUiState
import com.example.calls.LiveKitCallController
import com.example.config.EffectiveEndpointConfig
import com.example.config.RuntimeEndpointConfig
import com.example.data.model.ActiveCallSession
import com.example.data.model.ChatMessage
import com.example.data.model.CompressionPreset
import com.example.data.model.Conversation
import com.example.data.model.RelayPurgeDirective
import com.example.data.model.TransportMode
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.preferences.DataSaverPreferences
import com.example.data.preferences.DataSaverSettings
import com.example.data.repository.ChatRepository
import com.example.data.repository.ServerLoadMetrics
import com.example.network.CloudflareRelayClient
import com.example.network.CloudflareRelayEvent
import com.example.notifications.NotificationHelper
import io.livekit.android.room.Room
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

    val cloudflareClient = CloudflareRelayClient()
    val cloudflareConnectedRooms: StateFlow<Int> = cloudflareClient.connectedRoomsCount

    private val _effectiveEndpointConfig = MutableStateFlow(RuntimeEndpointConfig.snapshot())
    val effectiveEndpointConfig: StateFlow<EffectiveEndpointConfig> = _effectiveEndpointConfig.asStateFlow()

    private val _adminHealthTestStatus = MutableStateFlow<String?>(null)
    val adminHealthTestStatus: StateFlow<String?> = _adminHealthTestStatus.asStateFlow()

    private val _isTestingAdminEndpoint = MutableStateFlow(false)
    val isTestingAdminEndpoint: StateFlow<Boolean> = _isTestingAdminEndpoint.asStateFlow()

    val callController = LiveKitCallController(appContext, currentUserId)
    val callUiState: StateFlow<CallSessionUiState> = callController.uiState
    val liveKitRoom: StateFlow<Room?> = callController.activeRoom

    private val _activeCallsByConvId = MutableStateFlow<Map<String, ActiveCallSession>>(emptyMap())
    val activeCallsByConvId: StateFlow<Map<String, ActiveCallSession>> = _activeCallsByConvId.asStateFlow()

    private val _locallyIgnoredCallIds = MutableStateFlow<Set<String>>(emptySet())

    val incomingRingingCall: StateFlow<ActiveCallSession?> = combine(
        _activeCallsByConvId,
        callUiState,
        _locallyIgnoredCallIds
    ) { callsMap, currentCall, ignoredIds ->
        callsMap.values
            .filter { call ->
                val isSelfJoined = currentUserId in call.participantUids ||
                    (currentCall.isInCall && currentCall.conversationId == call.conversationId)
                val isDeclined = currentUserId in call.declinedUids ||
                    call.conversationId in ignoredIds
                call.participantUids.isNotEmpty() && !isSelfJoined && !isDeclined
            }
            .maxByOrNull { it.startedAt?.toDate()?.time ?: 0L }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    private val seenConversationTimestamps = mutableMapOf<String, Long>()
    private var initialSnapshotProcessed = false
    private val activeRelayJobs = mutableMapOf<String, Job>()
    private val activePurgeJobs = mutableMapOf<String, Job>()
    private val activeCallJobs = mutableMapOf<String, Job>()
    private var lastNotifiedCallKey: String? = null
    private var lastBtConnectedAddress: String? = null

    init {
        observeRuntimeEndpointConfig()
        bootstrapUserSession()
        startRemoteRelayConversationSync()
        observeCloudflareEvents()
        observeRelayConsumers()
        observeCallSignalingWorkers()
        observeIncomingCallAlerts()
        observeBluetoothAutoModeAndPackets()
        observeIncomingMessageAlerts()
    }

    private fun observeRuntimeEndpointConfig() {
        viewModelScope.launch {
            preferences.settingsFlow.collect { settings ->
                RuntimeEndpointConfig.applySettings(settings)
                _effectiveEndpointConfig.value = RuntimeEndpointConfig.snapshot()
            }
        }
    }

    private fun bootstrapUserSession() {
        viewModelScope.launch {
            val user = Firebase.auth.currentUser ?: return@launch
            val savedSettings = preferences.settingsFlow.first()
            RuntimeEndpointConfig.applySettings(savedSettings)
            _effectiveEndpointConfig.value = RuntimeEndpointConfig.snapshot()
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

    private fun observeCloudflareEvents() {
        viewModelScope.launch {
            cloudflareClient.incomingEvents.collect { event ->
                when (event) {
                    is CloudflareRelayEvent.IncomingMessage -> {
                        if (event.message.senderId != currentUserId) {
                            repository.saveCloudflareIncomingMessage(
                                userId = currentUserId,
                                message = event.message,
                                isActiveChat = _activeConversationId.value == event.conversationId
                            )
                            cloudflareClient.ackPacket(event.conversationId, event.packetId)
                        }
                    }

                    is CloudflareRelayEvent.IncomingPurge -> {
                        if (event.directive.actorId != currentUserId) {
                            repository.applyCloudflarePurgeDirective(
                                userId = currentUserId,
                                directive = event.directive
                            )
                            cloudflareClient.ackPacket(event.conversationId, event.packetId)
                        }
                    }

                    is CloudflareRelayEvent.IncomingReaction -> {
                        if (event.reactorUid != currentUserId) {
                            repository.applyRemoteReaction(
                                ownerUid = currentUserId,
                                messageId = event.messageId,
                                reactorUid = event.reactorUid,
                                emoji = event.emoji
                            )
                            cloudflareClient.ackPacket(event.conversationId, event.packetId)
                        }
                    }

                    is CloudflareRelayEvent.MessageSentOk -> Unit

                    is CloudflareRelayEvent.MessageClearedFromServer -> {
                        repository.markLocalMessageServerCleared(
                            userId = currentUserId,
                            messageId = event.packetId
                        )
                    }

                    is CloudflareRelayEvent.CallStateUpdated -> {
                        val current = _activeCallsByConvId.value.toMutableMap()
                        val session = event.session
                        if (session == null || session.participantUids.isEmpty()) {
                            current.remove(event.conversationId)
                            _locallyIgnoredCallIds.value = _locallyIgnoredCallIds.value - event.conversationId
                            NotificationHelper.cancelIncomingCallNotification(appContext, event.conversationId)
                        } else {
                            current[event.conversationId] = session
                        }
                        _activeCallsByConvId.value = current
                    }
                }
            }
        }
    }

    /**
     * Store-and-Forward Relay & Zero-Trace Purge workers:
     * - When Cloudflare Workers Durable Objects endpoint is configured, routes via WebSocket Hibernation
     *   so Firestore stays completely idle (0 reads/writes during chat & purges).
     * - Automatically falls back to Firestore relay when Cloudflare endpoint is unconfigured.
     */
    private fun observeRelayConsumers() {
        viewModelScope.launch {
            combine(
                conversationsState,
                _activeConversationId,
                effectiveEndpointConfig
            ) { convState, activeId, config ->
                val list = (convState as? UiState.Success)?.data.orEmpty()
                    .filter { it.type != "BLUETOOTH" && !it.id.startsWith("bt_") }
                val active = list.firstOrNull { it.id == activeId }
                val others = list.filter { it.id != activeId }.take(8)
                Triple(listOfNotNull(active) + others, config.isCloudflareConfigured, config.cloudflareRelayUrl)
            }
                .distinctUntilChanged { a, b ->
                    a.first.map { it.id to it.memberUids.size } == b.first.map { it.id to it.memberUids.size } &&
                        a.second == b.second &&
                        a.third == b.third
                }
                .collect { (targets, useCloudflare, cfUrl) ->
                    if (useCloudflare) {
                        // Cancel Firestore transit listeners so Firestore stays idle
                        activeRelayJobs.values.forEach { it.cancel() }
                        activeRelayJobs.clear()
                        activePurgeJobs.values.forEach { it.cancel() }
                        activePurgeJobs.clear()

                        cloudflareClient.syncRoomSockets(
                            endpointUrl = cfUrl,
                            uid = currentUserId,
                            displayName = currentDisplayName(),
                            conversationIds = targets.map { it.id }
                        )
                    } else {
                        cloudflareClient.closeAll()
                        val targetMap = targets.associateBy { it.id }
                        val toCancel = activeRelayJobs.keys.filter { it !in targetMap }
                        toCancel.forEach { id ->
                            activeRelayJobs.remove(id)?.cancel()
                            activePurgeJobs.remove(id)?.cancel()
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
                            if (activePurgeJobs[conv.id]?.isActive != true) {
                                activePurgeJobs[conv.id] = viewModelScope.launch {
                                    repository.syncAndConsumePurgeDirectives(
                                        userId = currentUserId,
                                        conversationId = conv.id,
                                        memberUids = conv.memberUids
                                    )
                                        .catch { err ->
                                            if (err is CancellationException) throw err
                                            Log.w(TAG, "Purge stream paused for ${conv.id}: ${err.message}")
                                        }
                                        .collect { /* auto-wiped local vault */ }
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun observeCallSignalingWorkers() {
        viewModelScope.launch {
            combine(
                conversationsState,
                _activeConversationId,
                effectiveEndpointConfig
            ) { convState, activeId, config ->
                val list = (convState as? UiState.Success)?.data.orEmpty()
                    .filter { it.type != "BLUETOOTH" && !it.id.startsWith("bt_") }
                val active = list.firstOrNull { it.id == activeId }
                val others = list.filter { it.id != activeId }.take(10)
                (listOfNotNull(active) + others) to config.isCloudflareConfigured
            }
                .distinctUntilChanged { a, b ->
                    a.first.map { it.id } == b.first.map { it.id } && a.second == b.second
                }
                .collect { (targets, useCloudflare) ->
                    if (useCloudflare) {
                        // Call signaling uses Cloudflare Durable Object room WebSocket
                        activeCallJobs.values.forEach { it.cancel() }
                        activeCallJobs.clear()
                    } else {
                        val targetIds = targets.map { it.id }.toSet()
                        val toCancel = activeCallJobs.keys.filter { it !in targetIds }
                        toCancel.forEach { id ->
                            activeCallJobs.remove(id)?.cancel()
                            _activeCallsByConvId.value = _activeCallsByConvId.value - id
                        }
                        targets.forEach { conv ->
                            if (activeCallJobs[conv.id]?.isActive != true) {
                                activeCallJobs[conv.id] = viewModelScope.launch {
                                    repository.observeActiveCall(conv.id)
                                        .catch { err ->
                                            if (err is CancellationException) throw err
                                        }
                                        .collect { session ->
                                            val current = _activeCallsByConvId.value.toMutableMap()
                                            if (session == null) {
                                                current.remove(conv.id)
                                                _locallyIgnoredCallIds.value = _locallyIgnoredCallIds.value - conv.id
                                                NotificationHelper.cancelIncomingCallNotification(appContext, conv.id)
                                            } else {
                                                current[conv.id] = session
                                            }
                                            _activeCallsByConvId.value = current
                                        }
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun observeIncomingCallAlerts() {
        viewModelScope.launch {
            incomingRingingCall.collect { incoming ->
                if (incoming == null) {
                    lastNotifiedCallKey = null
                    return@collect
                }
                if (!settingsState.value.notificationsEnabled) return@collect
                val key = "${incoming.conversationId}:${incoming.startedAt?.seconds ?: 0L}:${incoming.initiatorId}"
                if (key == lastNotifiedCallKey) return@collect
                lastNotifiedCallKey = key

                val title = if (incoming.conversationType == "GROUP") {
                    incoming.conversationTitle.ifBlank { "Grup Meet" }
                } else {
                    incoming.initiatorName.ifBlank { incoming.conversationTitle }
                }
                val subtitle = if (incoming.conversationType == "GROUP") {
                    if (incoming.isVideoCall) {
                        "${incoming.initiatorName} memulai Video Call Grup (${incoming.participantUids.size} peserta)"
                    } else {
                        "${incoming.initiatorName} memulai Voice Call Grup (${incoming.participantUids.size} peserta)"
                    }
                } else {
                    if (incoming.isVideoCall) "Panggilan Video Masuk • ExynosGram" else "Panggilan Suara Masuk • ExynosGram"
                }

                NotificationHelper.showIncomingCallNotification(
                    context = appContext,
                    conversationId = incoming.conversationId,
                    callerTitle = title,
                    subtitle = subtitle,
                    isVideoCall = incoming.isVideoCall
                )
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
                            repository.deleteMessage(btConvId, pkt.messageId, forEveryone = false)
                        }
                    }
                    "CLEAR_ALL" -> {
                        repository.clearLocalChatHistory(currentUserId, btConvId)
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
            } else if (RuntimeEndpointConfig.isCloudflareConfigured() && !isBtConversation) {
                val msgId = UUID.randomUUID().toString()
                val nowMs = System.currentTimeMillis()
                val replyPreview = replyTarget?.let {
                    if (it.type == "IMAGE" && it.text.isBlank()) "📷 Foto" else it.text
                }?.take(120)
                val memberCount = currentConversationMemberCount(conversationId)

                val localMsg = if (pendingImg != null) {
                    val cleanCaption = text.trim().take(2000)
                    ChatMessage(
                        id = msgId,
                        conversationId = conversationId,
                        senderId = currentUserId,
                        senderName = senderName,
                        type = "IMAGE",
                        text = cleanCaption,
                        imageData = pendingImg.base64Data,
                        imageWidth = pendingImg.width.toLong(),
                        imageHeight = pendingImg.height.toLong(),
                        originalBytes = pendingImg.originalBytes,
                        compressedBytes = pendingImg.compressedBytes.toLong(),
                        replyToId = replyTarget?.id,
                        replyToSender = replyTarget?.senderName,
                        replyToText = replyPreview,
                        downloadedBy = listOf(currentUserId),
                        transport = "RELAY",
                        serverCleared = false,
                        createdAt = Timestamp(Date(nowMs))
                    )
                } else {
                    val cleanText = text.trim().take(4000)
                    ChatMessage(
                        id = msgId,
                        conversationId = conversationId,
                        senderId = currentUserId,
                        senderName = senderName,
                        type = "TEXT",
                        text = cleanText,
                        replyToId = replyTarget?.id,
                        replyToSender = replyTarget?.senderName,
                        replyToText = replyPreview,
                        downloadedBy = listOf(currentUserId),
                        transport = "RELAY",
                        serverCleared = false,
                        createdAt = Timestamp(Date(nowMs))
                    )
                }

                val previewText = if (localMsg.type == "IMAGE") {
                    if (localMsg.text.isNotBlank()) "📷 ${localMsg.text}" else "📷 Foto (${pendingImg?.compressedKbLabel ?: "WebP"})"
                } else {
                    localMsg.text
                }

                repository.saveLocalRelayOutgoingMessage(currentUserId, localMsg, previewText)
                val dispatched = cloudflareClient.sendMessage(
                    conversationId = conversationId,
                    memberCount = memberCount,
                    message = localMsg
                )
                if (dispatched) {
                    if (pendingImg != null) {
                        preferences.recordImageSavings(
                            originalBytes = pendingImg.originalBytes,
                            compressedBytes = pendingImg.compressedBytes.toLong()
                        )
                        _pendingCompressedImage.value = null
                    }
                    _replyingTo.value = null
                } else {
                    _statusBanner.value = "Gagal mengirim lewat relay Cloudflare. Periksa URL Worker."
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
        val useCloudflare = RuntimeEndpointConfig.isCloudflareConfigured() && !conversationId.startsWith("bt_")
        viewModelScope.launch {
            repository.toggleReaction(
                userId = currentUserId,
                conversationId = conversationId,
                messageId = message.id,
                emoji = emoji,
                transport = if (useCloudflare) "CLOUDFLARE" else message.transport
            ).onSuccess { updatedMap ->
                val newEmoji = updatedMap[currentUserId].orEmpty()
                if (message.transport == "BLUETOOTH" &&
                    bluetoothConnectionState.value is BluetoothConnectionState.Connected
                ) {
                    bluetoothManager.sendPacket(
                        BluetoothWirePacket(
                            kind = "REACTION",
                            messageId = message.id,
                            senderId = currentUserId,
                            text = newEmoji
                        )
                    )
                } else if (useCloudflare) {
                    cloudflareClient.sendReaction(
                        conversationId = conversationId,
                        memberCount = currentConversationMemberCount(conversationId),
                        messageId = message.id,
                        reactorUid = currentUserId,
                        emoji = newEmoji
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

    fun clearChatHistory(conversationId: String, forEveryone: Boolean = true) {
        viewModelScope.launch {
            if (forEveryone) {
                if (conversationId.startsWith("bt_") &&
                    bluetoothConnectionState.value is BluetoothConnectionState.Connected
                ) {
                    bluetoothManager.sendPacket(
                        BluetoothWirePacket(
                            kind = "CLEAR_ALL",
                            senderId = currentUserId
                        )
                    )
                }
                if (RuntimeEndpointConfig.isCloudflareConfigured() && !conversationId.startsWith("bt_")) {
                    repository.clearLocalChatHistory(currentUserId, conversationId)
                    cloudflareClient.sendPurge(
                        conversationId = conversationId,
                        memberCount = currentConversationMemberCount(conversationId),
                        directive = RelayPurgeDirective(
                            id = UUID.randomUUID().toString(),
                            conversationId = conversationId,
                            action = "CLEAR_ALL",
                            actorId = currentUserId,
                            createdAt = Timestamp.now()
                        )
                    )
                    _statusBanner.value = "Semua riwayat chat dihapus tanpa sisa via relay Cloudflare"
                } else {
                    repository.clearChatForEveryone(conversationId)
                        .onSuccess {
                            _statusBanner.value = "Semua riwayat chat dihapus tanpa sisa untuk semua pihak"
                        }
                        .onFailure { e ->
                            _statusBanner.value = e.localizedMessage ?: "Gagal membersihkan riwayat chat"
                        }
                }
            } else {
                repository.clearLocalChatHistory(currentUserId, conversationId)
                _statusBanner.value = "Riwayat pesan di HP Anda dibersihkan"
            }
        }
    }

    fun deleteMessage(conversationId: String, messageId: String, forEveryone: Boolean = true) {
        viewModelScope.launch {
            if (RuntimeEndpointConfig.isCloudflareConfigured() && !conversationId.startsWith("bt_")) {
                repository.deleteLocalMessageAndCache(currentUserId, messageId)
                if (forEveryone) {
                    cloudflareClient.sendPurge(
                        conversationId = conversationId,
                        memberCount = currentConversationMemberCount(conversationId),
                        directive = RelayPurgeDirective(
                            id = UUID.randomUUID().toString(),
                            conversationId = conversationId,
                            action = "DELETE_MSG",
                            actorId = currentUserId,
                            targetMessageId = messageId,
                            createdAt = Timestamp.now()
                        )
                    )
                }
            } else {
                repository.deleteMessage(conversationId, messageId, forEveryone = forEveryone)
                    .onSuccess {
                        if (forEveryone &&
                            conversationId.startsWith("bt_") &&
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
    }

    fun deleteConversationCompletely(conversationId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            activeRelayJobs.remove(conversationId)?.cancel()
            activePurgeJobs.remove(conversationId)?.cancel()
            if (RuntimeEndpointConfig.isCloudflareConfigured() && !conversationId.startsWith("bt_")) {
                cloudflareClient.sendPurge(
                    conversationId = conversationId,
                    memberCount = currentConversationMemberCount(conversationId),
                    directive = RelayPurgeDirective(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        action = "CLEAR_ALL",
                        actorId = currentUserId,
                        createdAt = Timestamp.now()
                    )
                )
            }
            repository.deleteConversationCompletely(conversationId)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        selectConversation(null)
                    }
                    _statusBanner.value = "Obrolan & seluruh data terunduh dihapus permanen"
                    onDeleted()
                }
                .onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal menghapus obrolan"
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

    fun updateGroupInfo(conversationId: String, title: String, description: String?) {
        viewModelScope.launch {
            repository.updateGroupInfo(conversationId, title, description)
                .onSuccess { _statusBanner.value = "Info grup diperbarui" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal memperbarui info grup" }
        }
    }

    fun regenerateGroupInviteCode(conversationId: String) {
        viewModelScope.launch {
            repository.regenerateGroupInviteCode(conversationId)
                .onSuccess { newCode -> _statusBanner.value = "Kode undangan baru: $newCode (kode lama hangus)" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal memperbarui kode undangan" }
        }
    }

    fun toggleGroupAdmin(conversationId: String, targetUid: String, makeAdmin: Boolean) {
        viewModelScope.launch {
            repository.toggleGroupAdmin(conversationId, targetUid, makeAdmin)
                .onSuccess {
                    _statusBanner.value = if (makeAdmin) "Anggota dipromosikan menjadi Admin" else "Jabatan Admin dicabut"
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal mengubah status Admin" }
        }
    }

    fun toggleMuteMember(conversationId: String, targetUid: String, mute: Boolean) {
        viewModelScope.launch {
            repository.toggleMuteMember(conversationId, targetUid, mute)
                .onSuccess {
                    _statusBanner.value = if (mute) "Anggota dibisukan (tidak bisa kirim pesan)" else "Anggota diizinkan mengirim pesan kembali"
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal mengubah status bisu" }
        }
    }

    fun setOnlyAdminsCanPost(conversationId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setOnlyAdminsCanPost(conversationId, enabled)
                .onSuccess {
                    _statusBanner.value = if (enabled) "Mode Pengumuman aktif: Hanya Admin bisa mengirim pesan" else "Semua anggota diizinkan mengirim pesan"
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal mengubah mode grup" }
        }
    }

    fun kickMember(conversationId: String, targetUid: String, wipeTheirMessages: Boolean = true) {
        viewModelScope.launch {
            if (wipeTheirMessages && RuntimeEndpointConfig.isCloudflareConfigured()) {
                cloudflareClient.sendPurge(
                    conversationId = conversationId,
                    memberCount = currentConversationMemberCount(conversationId),
                    directive = RelayPurgeDirective(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        action = "DELETE_BY_SENDER",
                        actorId = currentUserId,
                        targetSenderId = targetUid,
                        createdAt = Timestamp.now()
                    )
                )
            }
            repository.kickMember(conversationId, targetUid, wipeTheirMessages)
                .onSuccess {
                    _statusBanner.value = if (wipeTheirMessages) {
                        "Anggota dikeluarkan & seluruh pesannya dihapus dari semua HP"
                    } else {
                        "Anggota dikeluarkan dari grup"
                    }
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal mengeluarkan anggota" }
        }
    }

    fun banMember(conversationId: String, targetUid: String) {
        viewModelScope.launch {
            if (RuntimeEndpointConfig.isCloudflareConfigured()) {
                cloudflareClient.sendPurge(
                    conversationId = conversationId,
                    memberCount = currentConversationMemberCount(conversationId),
                    directive = RelayPurgeDirective(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        action = "DELETE_BY_SENDER",
                        actorId = currentUserId,
                        targetSenderId = targetUid,
                        createdAt = Timestamp.now()
                    )
                )
            }
            repository.banMember(conversationId, targetUid)
                .onSuccess {
                    _statusBanner.value = "Anggota diblokir permanen & datanya dibersihkan"
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal memblokir anggota" }
        }
    }

    fun unbanMember(conversationId: String, targetUid: String) {
        viewModelScope.launch {
            repository.unbanMember(conversationId, targetUid)
                .onSuccess { _statusBanner.value = "Blokir dibuka (pengguna dapat diundang kembali)" }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal membuka blokir" }
        }
    }

    fun leaveGroup(conversationId: String, wipeMyMessages: Boolean = true, onLeft: () -> Unit) {
        viewModelScope.launch {
            activeRelayJobs.remove(conversationId)?.cancel()
            activePurgeJobs.remove(conversationId)?.cancel()
            if (wipeMyMessages && RuntimeEndpointConfig.isCloudflareConfigured()) {
                cloudflareClient.sendPurge(
                    conversationId = conversationId,
                    memberCount = currentConversationMemberCount(conversationId),
                    directive = RelayPurgeDirective(
                        id = UUID.randomUUID().toString(),
                        conversationId = conversationId,
                        action = "DELETE_BY_SENDER",
                        actorId = currentUserId,
                        targetSenderId = currentUserId,
                        createdAt = Timestamp.now()
                    )
                )
            }
            repository.leaveGroup(conversationId, wipeMyMessages)
                .onSuccess {
                    if (_activeConversationId.value == conversationId) {
                        selectConversation(null)
                    }
                    _statusBanner.value = if (wipeMyMessages) {
                        "Keluar grup & semua pesan Anda dihapus dari grup"
                    } else {
                        "Anda telah keluar dari grup"
                    }
                    onLeft()
                }
                .onFailure { _statusBanner.value = it.localizedMessage ?: "Gagal keluar dari grup" }
        }
    }

    fun startOrJoinCall(conversation: Conversation, withVideo: Boolean) {
        if (conversation.type == "BLUETOOTH" || conversation.id.startsWith("bt_")) {
            _statusBanner.value = "Panggilan LiveKit memerlukan koneksi internet (tidak tersedia di chat Bluetooth offline)."
            return
        }
        NotificationHelper.cancelIncomingCallNotification(appContext, conversation.id)
        _locallyIgnoredCallIds.value = _locallyIgnoredCallIds.value - conversation.id

        viewModelScope.launch {
            val hasMic = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val hasCamera = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            val safeName = currentDisplayName()
            val safeTitle = conversation.displayTitle(currentUserId).trim().ifBlank { "Panggilan" }.take(80)
            val convType = if (conversation.type == "GROUP") "GROUP" else "DIRECT"
            val roomName = ChatRepository.buildLiveKitRoomName(conversation.id)

            if (RuntimeEndpointConfig.isCloudflareConfigured()) {
                cloudflareClient.sendCallStartOrJoin(
                    conversation = conversation,
                    withVideo = withVideo,
                    uid = currentUserId,
                    roomName = roomName
                )
                callController.joinRoom(
                    conversationId = conversation.id,
                    conversationTitle = safeTitle,
                    conversationType = convType,
                    roomName = roomName,
                    displayName = safeName,
                    startWithVideo = withVideo,
                    hasMicPermission = hasMic,
                    hasCameraPermission = hasCamera
                )
            } else {
                repository.startOrJoinCallSession(
                    conversation = conversation,
                    withVideo = withVideo,
                    displayName = safeName
                ).onSuccess { session ->
                    callController.joinRoom(
                        conversationId = session.conversationId,
                        conversationTitle = session.conversationTitle,
                        conversationType = session.conversationType,
                        roomName = session.roomName,
                        displayName = safeName,
                        startWithVideo = withVideo,
                        hasMicPermission = hasMic,
                        hasCameraPermission = hasCamera
                    )
                }.onFailure { e ->
                    _statusBanner.value = e.localizedMessage ?: "Gagal memulai panggilan"
                }
            }
        }
    }

    fun answerIncomingCallById(conversationId: String, withVideo: Boolean) {
        NotificationHelper.cancelIncomingCallNotification(appContext, conversationId)
        val convList = (conversationsState.value as? UiState.Success)?.data.orEmpty()
        val conv = convList.firstOrNull { it.id == conversationId }
        if (conv != null) {
            startOrJoinCall(conv, withVideo)
            return
        }
        val session = _activeCallsByConvId.value[conversationId] ?: return
        answerIncomingCall(session, withVideo)
    }

    fun answerIncomingCall(session: ActiveCallSession, withVideo: Boolean) {
        val conv = Conversation(
            id = session.conversationId,
            type = session.conversationType,
            title = session.conversationTitle,
            memberUids = session.participantUids,
            memberNames = session.participantNames
        )
        startOrJoinCall(conv, withVideo)
    }

    fun declineIncomingCall(conversationId: String) {
        NotificationHelper.cancelIncomingCallNotification(appContext, conversationId)
        _locallyIgnoredCallIds.value = _locallyIgnoredCallIds.value + conversationId
        viewModelScope.launch {
            if (RuntimeEndpointConfig.isCloudflareConfigured()) {
                cloudflareClient.sendCallDecline(conversationId)
            } else {
                repository.declineCallSession(conversationId)
            }
        }
    }

    fun leaveActiveCall() {
        val convId = callUiState.value.conversationId
        callController.disconnect()
        if (convId.isNotBlank()) {
            NotificationHelper.cancelIncomingCallNotification(appContext, convId)
            viewModelScope.launch {
                if (RuntimeEndpointConfig.isCloudflareConfigured()) {
                    cloudflareClient.sendCallLeave(convId)
                } else {
                    repository.leaveCallSession(convId)
                }
            }
        }
    }

    fun setCallMinimized(minimized: Boolean) {
        callController.setMinimized(minimized)
    }

    fun toggleCallMicrophone() {
        viewModelScope.launch {
            val hasMic = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val ok = callController.toggleMicrophone(hasMic)
            if (!ok && !hasMic) {
                _statusBanner.value = "Izin mikrofon diperlukan untuk mengaktifkan suara."
            }
        }
    }

    fun toggleCallCamera() {
        viewModelScope.launch {
            val hasCamera = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            val ok = callController.toggleCamera(hasCamera)
            if (!ok && !hasCamera) {
                _statusBanner.value = "Izin kamera diperlukan untuk menyalakan video."
            }
        }
    }

    fun switchCallCamera() {
        callController.switchCamera()
    }

    fun toggleCallSpeaker() {
        callController.toggleSpeaker()
    }

    fun saveAdminEndpointConfig(
        cloudflareUrl: String,
        livekitUrl: String,
        livekitApiKey: String,
        livekitApiSecret: String
    ) {
        viewModelScope.launch {
            preferences.saveAdminConfig(
                cloudflareRelayUrl = cloudflareUrl,
                livekitUrl = livekitUrl,
                livekitApiKey = livekitApiKey,
                livekitApiSecret = livekitApiSecret
            )
            val updatedSettings = preferences.settingsFlow.first()
            RuntimeEndpointConfig.applySettings(updatedSettings)
            _effectiveEndpointConfig.value = RuntimeEndpointConfig.snapshot()
            _adminHealthTestStatus.value = null
            _statusBanner.value = if (RuntimeEndpointConfig.isCloudflareConfigured()) {
                "Panel Admin disimpan • Relay Cloudflare aktif (Firestore diam)"
            } else {
                "Panel Admin disimpan • Menggunakan mode Relay Firestore"
            }
        }
    }

    fun resetAdminEndpointConfig() {
        viewModelScope.launch {
            preferences.clearAdminConfig()
            val updatedSettings = preferences.settingsFlow.first()
            RuntimeEndpointConfig.applySettings(updatedSettings)
            _effectiveEndpointConfig.value = RuntimeEndpointConfig.snapshot()
            _adminHealthTestStatus.value = null
            _statusBanner.value = "Konfigurasi Admin direset ke nilai .env / BuildConfig"
        }
    }

    fun testCloudflareHealth(rawUrl: String) {
        if (_isTestingAdminEndpoint.value) return
        viewModelScope.launch {
            _isTestingAdminEndpoint.value = true
            _adminHealthTestStatus.value = "Menguji endpoint Cloudflare..."
            cloudflareClient.checkHealth(rawUrl)
                .onSuccess { msg -> _adminHealthTestStatus.value = "OK: $msg" }
                .onFailure { err -> _adminHealthTestStatus.value = "Gagal: ${err.localizedMessage ?: "Tidak terjangkau"}" }
            _isTestingAdminEndpoint.value = false
        }
    }

    fun clearAdminTestStatus() {
        _adminHealthTestStatus.value = null
    }

    private fun currentConversationMemberCount(conversationId: String): Int {
        val list = (conversationsState.value as? UiState.Success)?.data.orEmpty()
        return list.firstOrNull { it.id == conversationId }?.memberUids?.size?.coerceAtLeast(2) ?: 2
    }

    private fun currentDisplayName(): String {
        return userProfile.value?.displayName?.takeIf { it.isNotBlank() }
            ?: Firebase.auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: "Pengguna Exynos"
    }

    override fun onCleared() {
        val activeConv = callUiState.value.conversationId
        callController.release()
        cloudflareClient.release()
        if (activeConv.isNotBlank()) {
            NotificationHelper.cancelIncomingCallNotification(appContext, activeConv)
        }
        bluetoothManager.close()
        super.onCleared()
    }

    private companion object {
        const val TAG = "ExynosVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
