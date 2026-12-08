package com.example.calls

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CallConnectionStatus {
    IDLE,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

data class CallParticipantUi(
    val identity: String,
    val displayName: String,
    val isLocal: Boolean,
    val isMicMuted: Boolean,
    val isCameraEnabled: Boolean,
    val isSpeaking: Boolean,
    val videoTrack: VideoTrack?
)

data class CallSessionUiState(
    val conversationId: String = "",
    val conversationTitle: String = "",
    val conversationType: String = "DIRECT",
    val roomName: String = "",
    val status: CallConnectionStatus = CallConnectionStatus.IDLE,
    val isMinimized: Boolean = false,
    val isMicMuted: Boolean = false,
    val isCameraEnabled: Boolean = false,
    val isUsingFrontCamera: Boolean = true,
    val isSpeakerOn: Boolean = false,
    val isSetupMissing: Boolean = false,
    val startedAtMillis: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val participants: List<CallParticipantUi> = emptyList(),
    val errorMessage: String? = null
) {
    val isInCall: Boolean
        get() = status != CallConnectionStatus.IDLE && conversationId.isNotBlank()
}

class LiveKitCallController(
    private val appContext: Context,
    private val currentUserId: String
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _uiState = MutableStateFlow(CallSessionUiState())
    val uiState: StateFlow<CallSessionUiState> = _uiState.asStateFlow()

    private val _activeRoom = MutableStateFlow<Room?>(null)
    val activeRoom: StateFlow<Room?> = _activeRoom.asStateFlow()

    private var eventJob: Job? = null
    private var tickerJob: Job? = null

    suspend fun joinRoom(
        conversationId: String,
        conversationTitle: String,
        conversationType: String,
        roomName: String,
        displayName: String,
        startWithVideo: Boolean,
        hasMicPermission: Boolean,
        hasCameraPermission: Boolean
    ): Result<Unit> {
        disconnectInternal()

        val initialSpeaker = startWithVideo || conversationType == "GROUP"
        val startMs = System.currentTimeMillis()
        _uiState.value = CallSessionUiState(
            conversationId = conversationId,
            conversationTitle = conversationTitle.ifBlank { "Panggilan" },
            conversationType = conversationType,
            roomName = roomName,
            status = CallConnectionStatus.CONNECTING,
            isMinimized = false,
            isMicMuted = !hasMicPermission,
            isCameraEnabled = startWithVideo && hasCameraPermission,
            isUsingFrontCamera = true,
            isSpeakerOn = initialSpeaker,
            isSetupMissing = !LiveKitConfig.isConfigured(),
            startedAtMillis = startMs,
            elapsedSeconds = 0L,
            participants = listOf(
                CallParticipantUi(
                    identity = currentUserId,
                    displayName = displayName.ifBlank { "Saya" },
                    isLocal = true,
                    isMicMuted = !hasMicPermission,
                    isCameraEnabled = false,
                    isSpeaking = false,
                    videoTrack = null
                )
            ),
            errorMessage = null
        )

        if (!LiveKitConfig.isConfigured()) {
            _uiState.update {
                it.copy(
                    status = CallConnectionStatus.ERROR,
                    isSetupMissing = true,
                    errorMessage = "Konfigurasi LiveKit belum diisi di panel Secrets (LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET)."
                )
            }
            return Result.failure(IllegalStateException("LiveKit belum dikonfigurasi"))
        }

        return try {
            val token = LiveKitTokenGenerator.createRoomToken(
                roomName = roomName,
                identity = currentUserId,
                participantName = displayName.ifBlank { "Pengguna Exynos" }
            )

            val room = LiveKit.create(
                appContext = appContext,
                options = RoomOptions(
                    adaptiveStream = true,
                    dynacast = true
                )
            )
            _activeRoom.value = room

            eventJob = scope.launch {
                room.events.collect { event ->
                    when (event) {
                        is RoomEvent.Connected -> {
                            _uiState.update { it.copy(status = CallConnectionStatus.CONNECTED, errorMessage = null) }
                            refreshParticipants()
                        }
                        is RoomEvent.Reconnecting -> {
                            _uiState.update { it.copy(status = CallConnectionStatus.RECONNECTING) }
                        }
                        is RoomEvent.Reconnected -> {
                            _uiState.update { it.copy(status = CallConnectionStatus.CONNECTED, errorMessage = null) }
                            refreshParticipants()
                        }
                        is RoomEvent.Disconnected -> {
                            refreshParticipants()
                        }
                        is RoomEvent.ParticipantConnected,
                        is RoomEvent.ParticipantDisconnected,
                        is RoomEvent.TrackSubscribed,
                        is RoomEvent.TrackUnsubscribed,
                        is RoomEvent.TrackPublished,
                        is RoomEvent.TrackUnpublished,
                        is RoomEvent.TrackMuted,
                        is RoomEvent.TrackUnmuted,
                        is RoomEvent.ActiveSpeakersChanged -> {
                            refreshParticipants()
                        }
                        is RoomEvent.FailedToConnect -> {
                            _uiState.update {
                                it.copy(
                                    status = CallConnectionStatus.ERROR,
                                    errorMessage = event.error.localizedMessage ?: "Gagal terhubung ke server LiveKit"
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }

            room.connect(LiveKitConfig.url, token)

            // Apply initial audio routing & local tracks
            applySpeakerRouting(initialSpeaker)
            if (hasMicPermission) {
                runCatching { room.localParticipant.setMicrophoneEnabled(true) }
            }
            if (startWithVideo && hasCameraPermission) {
                runCatching { room.localParticipant.setCameraEnabled(true) }
            }

            _uiState.update {
                it.copy(
                    status = CallConnectionStatus.CONNECTED,
                    isMicMuted = !hasMicPermission,
                    isCameraEnabled = startWithVideo && hasCameraPermission,
                    isSpeakerOn = initialSpeaker,
                    errorMessage = null
                )
            }
            refreshParticipants()
            startDurationTicker()
            ActiveCallService.start(
                context = appContext,
                title = conversationTitle.ifBlank { "Panggilan ExynosGram" },
                withCamera = startWithVideo && hasCameraPermission
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "LiveKit joinRoom failed", e)
            _uiState.update {
                it.copy(
                    status = CallConnectionStatus.ERROR,
                    errorMessage = e.localizedMessage ?: "Gagal terhubung ke panggilan LiveKit"
                )
            }
            Result.failure(e)
        }
    }

    suspend fun toggleMicrophone(hasMicPermission: Boolean): Boolean {
        val room = _activeRoom.value ?: return false
        val currentMuted = _uiState.value.isMicMuted
        val targetEnabled = currentMuted // if currently muted -> enable
        if (targetEnabled && !hasMicPermission) return false

        val ok = runCatching {
            room.localParticipant.setMicrophoneEnabled(targetEnabled)
        }.isSuccess
        if (ok) {
            _uiState.update { it.copy(isMicMuted = !targetEnabled) }
            refreshParticipants()
        }
        return ok
    }

    suspend fun setCameraEnabled(enabled: Boolean, hasCameraPermission: Boolean): Boolean {
        if (enabled && !hasCameraPermission) return false
        val room = _activeRoom.value ?: run {
            _uiState.update { it.copy(isCameraEnabled = false) }
            return false
        }

        val ok = runCatching {
            room.localParticipant.setCameraEnabled(enabled)
        }.isSuccess
        if (ok) {
            _uiState.update { it.copy(isCameraEnabled = enabled) }
            ActiveCallService.start(
                context = appContext,
                title = _uiState.value.conversationTitle,
                withCamera = enabled
            )
            refreshParticipants()
        }
        return ok
    }

    suspend fun toggleCamera(hasCameraPermission: Boolean): Boolean {
        return setCameraEnabled(
            enabled = !_uiState.value.isCameraEnabled,
            hasCameraPermission = hasCameraPermission
        )
    }

    fun switchCamera() {
        val room = _activeRoom.value ?: return
        val localTrack = room.localParticipant
            .getTrackPublication(Track.Source.CAMERA)
            ?.track as? LocalVideoTrack ?: return

        runCatching {
            localTrack.switchCamera()
            _uiState.update { it.copy(isUsingFrontCamera = !it.isUsingFrontCamera) }
        }
    }

    fun toggleSpeaker() {
        val next = !_uiState.value.isSpeakerOn
        applySpeakerRouting(next)
        _uiState.update { it.copy(isSpeakerOn = next) }
    }

    fun setMinimized(minimized: Boolean) {
        _uiState.update { it.copy(isMinimized = minimized) }
    }

    fun disconnect() {
        disconnectInternal()
        _uiState.value = CallSessionUiState()
    }

    private fun disconnectInternal() {
        eventJob?.cancel()
        eventJob = null
        tickerJob?.cancel()
        tickerJob = null

        val room = _activeRoom.value
        _activeRoom.value = null
        if (room != null) {
            runCatching { room.disconnect() }
            runCatching { room.release() }
        }
        resetAudioRouting()
        ActiveCallService.stop(appContext)
    }

    private fun startDurationTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val started = _uiState.value.startedAtMillis
                if (started > 0L) {
                    val secs = ((System.currentTimeMillis() - started) / 1000L).coerceAtLeast(0L)
                    _uiState.update { it.copy(elapsedSeconds = secs) }
                }
                delay(1000L)
            }
        }
    }

    private fun refreshParticipants() {
        val room = _activeRoom.value ?: return
        val local = room.localParticipant
        val state = _uiState.value

        val localItem = buildParticipantUi(
            participant = local,
            isLocal = true,
            fallbackName = local.name?.takeIf { it.isNotBlank() } ?: "Saya",
            overrideMicMuted = state.isMicMuted,
            overrideCameraEnabled = state.isCameraEnabled
        )

        val remotes = room.remoteParticipants.values.map { remote ->
            buildParticipantUi(
                participant = remote,
                isLocal = false,
                fallbackName = remote.name?.takeIf { it.isNotBlank() } ?: "Peserta",
                overrideMicMuted = null,
                overrideCameraEnabled = null
            )
        }

        _uiState.update { it.copy(participants = listOf(localItem) + remotes) }
    }

    private fun buildParticipantUi(
        participant: Participant,
        isLocal: Boolean,
        fallbackName: String,
        overrideMicMuted: Boolean?,
        overrideCameraEnabled: Boolean?
    ): CallParticipantUi {
        val micPub = participant.getTrackPublication(Track.Source.MICROPHONE)
        val micMuted = overrideMicMuted ?: (micPub == null || micPub.muted)

        val camPub = participant.getTrackPublication(Track.Source.CAMERA)
        val rawTrack = camPub?.track as? VideoTrack
        val camOn = if (overrideCameraEnabled != null) {
            overrideCameraEnabled && rawTrack != null
        } else {
            camPub != null && !camPub.muted && rawTrack != null
        }

        return CallParticipantUi(
            identity = participant.identity?.value ?: if (isLocal) currentUserId else fallbackName,
            displayName = participant.name?.takeIf { it.isNotBlank() } ?: fallbackName,
            isLocal = isLocal,
            isMicMuted = micMuted,
            isCameraEnabled = camOn,
            isSpeaking = participant.isSpeaking,
            videoTrack = if (camOn) rawTrack else null
        )
    }

    private fun applySpeakerRouting(speakerOn: Boolean) {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (speakerOn) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val targetDevice = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == targetType
                }
                if (targetDevice != null) {
                    audioManager.setCommunicationDevice(targetDevice)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = speakerOn
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = speakerOn
            }
        }
    }

    private fun resetAudioRouting() {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }

    fun release() {
        disconnect()
        scope.cancel()
    }

    private companion object {
        const val TAG = "LiveKitCallCtrl"
    }
}
