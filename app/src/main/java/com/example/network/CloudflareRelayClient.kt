package com.example.network

import android.util.Log
import com.example.config.RuntimeEndpointConfig
import com.example.data.model.ActiveCallSession
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.RelayPurgeDirective
import com.google.firebase.Timestamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface CloudflareRelayEvent {
    data class IncomingMessage(
        val conversationId: String,
        val packetId: String,
        val message: ChatMessage
    ) : CloudflareRelayEvent

    data class IncomingPurge(
        val conversationId: String,
        val packetId: String,
        val directive: RelayPurgeDirective
    ) : CloudflareRelayEvent

    data class IncomingReaction(
        val conversationId: String,
        val packetId: String,
        val messageId: String,
        val reactorUid: String,
        val emoji: String
    ) : CloudflareRelayEvent

    data class CallStateUpdated(
        val conversationId: String,
        val session: ActiveCallSession?
    ) : CloudflareRelayEvent

    data class MessageSentOk(
        val conversationId: String,
        val packetId: String
    ) : CloudflareRelayEvent

    data class MessageClearedFromServer(
        val conversationId: String,
        val packetId: String
    ) : CloudflareRelayEvent
}

class CloudflareRelayClient {

    private data class RoomSocketEntry(
        val conversationId: String,
        var webSocket: WebSocket? = null,
        @Volatile var isOpen: Boolean = false,
        var reconnectJob: Job? = null,
        val pendingFrames: ArrayDeque<String> = ArrayDeque()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val wsHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val probeHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val rooms = ConcurrentHashMap<String, RoomSocketEntry>()

    private val _incomingEvents = MutableSharedFlow<CloudflareRelayEvent>(extraBufferCapacity = 128)
    val incomingEvents: SharedFlow<CloudflareRelayEvent> = _incomingEvents.asSharedFlow()

    private val _connectedRoomsCount = MutableStateFlow(0)
    val connectedRoomsCount: StateFlow<Int> = _connectedRoomsCount.asStateFlow()

    @Volatile
    private var currentEndpointUrl: String = ""

    @Volatile
    private var currentUid: String = ""

    @Volatile
    private var currentDisplayName: String = ""

    fun syncRoomSockets(
        endpointUrl: String,
        uid: String,
        displayName: String,
        conversationIds: List<String>
    ) {
        val cleanUrl = endpointUrl.trim()
        val cleanUid = uid.trim()
        val cleanName = displayName.trim().ifBlank { "User" }

        if (!RuntimeEndpointConfig.isValidCloudflareUrl(cleanUrl) || cleanUid.isBlank()) {
            closeAll()
            currentEndpointUrl = ""
            currentUid = ""
            return
        }

        val endpointChanged = currentEndpointUrl != cleanUrl || currentUid != cleanUid
        currentEndpointUrl = cleanUrl
        currentUid = cleanUid
        currentDisplayName = cleanName

        if (endpointChanged) {
            closeAllInternal(resetMetadata = false)
        }

        val desiredSet = conversationIds.filter { it.isNotBlank() && !it.startsWith("bt_") }.toSet()

        val staleIds = rooms.keys.filter { it !in desiredSet }
        staleIds.forEach { id -> closeRoom(id) }

        desiredSet.forEach { convId ->
            val existing = rooms[convId]
            if (existing == null || (!existing.isOpen && existing.webSocket == null)) {
                openRoomSocket(convId)
            }
        }
    }

    fun closeAll() {
        currentEndpointUrl = ""
        currentUid = ""
        closeAllInternal(resetMetadata = true)
    }

    fun release() {
        closeAll()
        scope.cancel()
        wsHttpClient.dispatcher.executorService.shutdown()
        probeHttpClient.dispatcher.executorService.shutdown()
    }

    fun ackPacket(conversationId: String, packetId: String) {
        if (conversationId.isBlank() || packetId.isBlank()) return
        val json = JSONObject().apply {
            put("action", "ACK_PACKET")
            put("packetId", packetId)
        }.toString()
        sendOrQueueFrame(conversationId, json)
    }

    fun sendMessage(
        conversationId: String,
        memberCount: Int,
        message: ChatMessage
    ): Boolean {
        val payload = JSONObject().apply {
            put("id", message.id)
            put("conversationId", conversationId)
            put("senderId", message.senderId)
            put("senderName", message.senderName)
            put("type", message.type)
            put("text", message.text)
            message.imageData?.let { put("imageData", it) }
            put("imageWidth", message.imageWidth)
            put("imageHeight", message.imageHeight)
            put("originalBytes", message.originalBytes)
            put("compressedBytes", message.compressedBytes)
            message.replyToId?.let { put("replyToId", it) }
            message.replyToSender?.let { put("replyToSender", it) }
            message.replyToText?.let { put("replyToText", it) }
            put("createdAtMillis", message.createdAt?.toDate()?.time ?: System.currentTimeMillis())
        }
        val frame = JSONObject().apply {
            put("action", "SEND_MESSAGE")
            put("packetId", message.id)
            put("roomId", conversationId)
            put("memberCount", memberCount.coerceAtLeast(2))
            put("payload", payload)
        }.toString()
        return sendOrQueueFrame(conversationId, frame)
    }

    fun sendPurge(
        conversationId: String,
        memberCount: Int,
        directive: RelayPurgeDirective
    ): Boolean {
        val packetId = directive.id.ifBlank { UUID.randomUUID().toString() }
        val payload = JSONObject().apply {
            put("id", packetId)
            put("conversationId", conversationId)
            put("action", directive.action)
            put("actorId", directive.actorId)
            directive.targetMessageId?.let { put("targetMessageId", it) }
            directive.targetSenderId?.let { put("targetSenderId", it) }
            put("createdAtMillis", directive.createdAt?.toDate()?.time ?: System.currentTimeMillis())
        }
        val frame = JSONObject().apply {
            put("action", "PURGE")
            put("packetId", packetId)
            put("roomId", conversationId)
            put("memberCount", memberCount.coerceAtLeast(2))
            put("payload", payload)
        }.toString()
        return sendOrQueueFrame(conversationId, frame)
    }

    fun sendReaction(
        conversationId: String,
        memberCount: Int,
        messageId: String,
        reactorUid: String,
        emoji: String
    ): Boolean {
        val packetId = "react_${messageId}_${reactorUid}_${System.currentTimeMillis()}"
        val payload = JSONObject().apply {
            put("messageId", messageId)
            put("reactorUid", reactorUid)
            put("emoji", emoji)
        }
        val frame = JSONObject().apply {
            put("action", "REACTION")
            put("packetId", packetId)
            put("roomId", conversationId)
            put("memberCount", memberCount.coerceAtLeast(2))
            put("payload", payload)
        }.toString()
        return sendOrQueueFrame(conversationId, frame)
    }

    fun sendCallStartOrJoin(
        conversation: Conversation,
        withVideo: Boolean,
        uid: String,
        roomName: String
    ): Boolean {
        val callObj = JSONObject().apply {
            put("conversationId", conversation.id)
            put("conversationTitle", conversation.displayTitle(uid).ifBlank { "Panggilan" })
            put("conversationType", if (conversation.type == "GROUP") "GROUP" else "DIRECT")
            put("roomName", roomName)
            put("callType", if (withVideo) "VIDEO" else "VOICE")
        }
        val frame = JSONObject().apply {
            put("action", "CALL_START_OR_JOIN")
            put("call", callObj)
        }.toString()
        return sendOrQueueFrame(conversation.id, frame)
    }

    fun sendCallDecline(conversationId: String): Boolean {
        val frame = JSONObject().apply {
            put("action", "CALL_DECLINE")
        }.toString()
        return sendOrQueueFrame(conversationId, frame)
    }

    fun sendCallLeave(conversationId: String): Boolean {
        val frame = JSONObject().apply {
            put("action", "CALL_LEAVE")
        }.toString()
        return sendOrQueueFrame(conversationId, frame)
    }

    suspend fun checkHealth(rawUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = rawUrl.trim()
        if (!RuntimeEndpointConfig.isValidCloudflareUrl(clean)) {
            return@withContext Result.failure(
                IllegalArgumentException("Format URL tidak valid. Gunakan https://... atau wss://...")
            )
        }
        val httpBase = RuntimeEndpointConfig.toHttpBaseUrl(clean)
        val healthUrl = "$httpBase/health"
        val startMs = System.currentTimeMillis()
        try {
            val request = Request.Builder().url(healthUrl).get().build()
            probeHttpClient.newCall(request).execute().use { response ->
                val elapsedMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: ${bodyStr.take(120)}")
                    )
                }
                val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                val ok = json?.optBoolean("ok", false) ?: false
                val service = json?.optString("service").orEmpty().ifBlank { "cloudflare-relay" }
                val livekitReady = json?.optBoolean("livekitServerConfigured", false) ?: false
                if (!ok) {
                    return@withContext Result.failure(
                        IllegalStateException("Respon /health tidak sesuai: ${bodyStr.take(120)}")
                    )
                }
                val lkText = if (livekitReady) "LiveKit token server siap" else "LiveKit pakai config aplikasi"
                Result.success("Terhubung ke $service (${elapsedMs}ms) • $lkText")
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sendOrQueueFrame(conversationId: String, frameJson: String): Boolean {
        if (!RuntimeEndpointConfig.isValidCloudflareUrl(currentEndpointUrl) || currentUid.isBlank()) {
            return false
        }
        val entry = rooms[conversationId] ?: openRoomSocket(conversationId) ?: return false
        synchronized(entry.pendingFrames) {
            val ws = entry.webSocket
            if (entry.isOpen && ws != null) {
                val sent = ws.send(frameJson)
                if (!sent) {
                    entry.pendingFrames.addLast(frameJson)
                    if (entry.pendingFrames.size > 40) entry.pendingFrames.removeFirst()
                }
                return true
            }
            entry.pendingFrames.addLast(frameJson)
            if (entry.pendingFrames.size > 40) entry.pendingFrames.removeFirst()
        }
        if (entry.webSocket == null) {
            openRoomSocket(conversationId)
        }
        return true
    }

    private fun openRoomSocket(conversationId: String): RoomSocketEntry? {
        val endpoint = currentEndpointUrl
        val uid = currentUid
        if (!RuntimeEndpointConfig.isValidCloudflareUrl(endpoint) || uid.isBlank()) return null

        val entry = rooms.getOrPut(conversationId) { RoomSocketEntry(conversationId) }
        entry.reconnectJob?.cancel()

        val wsUrl = RuntimeEndpointConfig.toWebSocketRoomUrl(
            rawUrl = endpoint,
            conversationId = conversationId,
            uid = uid,
            displayName = currentDisplayName
        )
        val request = Request.Builder().url(wsUrl).build()

        val socket = wsHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                entry.webSocket = webSocket
                entry.isOpen = true
                updateConnectedCount()
                flushPendingFrames(entry, webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerFrame(conversationId, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                entry.isOpen = false
                updateConnectedCount()
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (entry.webSocket === webSocket) {
                    entry.webSocket = null
                    entry.isOpen = false
                    updateConnectedCount()
                }
                scheduleReconnectIfStillDesired(conversationId)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "WS failure for room $conversationId: ${t.message}")
                if (entry.webSocket === webSocket) {
                    entry.webSocket = null
                    entry.isOpen = false
                    updateConnectedCount()
                }
                scheduleReconnectIfStillDesired(conversationId)
            }
        })
        entry.webSocket = socket
        return entry
    }

    private fun flushPendingFrames(entry: RoomSocketEntry, webSocket: WebSocket) {
        synchronized(entry.pendingFrames) {
            while (entry.pendingFrames.isNotEmpty()) {
                val frame = entry.pendingFrames.removeFirst()
                if (!webSocket.send(frame)) {
                    entry.pendingFrames.addFirst(frame)
                    break
                }
            }
        }
    }

    private fun scheduleReconnectIfStillDesired(conversationId: String) {
        if (!rooms.containsKey(conversationId)) return
        if (!RuntimeEndpointConfig.isValidCloudflareUrl(currentEndpointUrl) || currentUid.isBlank()) return
        val entry = rooms[conversationId] ?: return
        entry.reconnectJob?.cancel()
        entry.reconnectJob = scope.launch {
            delay(3_000L)
            if (rooms.containsKey(conversationId) && entry.webSocket == null) {
                openRoomSocket(conversationId)
            }
        }
    }

    private fun handleServerFrame(fallbackRoomId: String, rawJson: String) {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val event = root.optString("event").uppercase()
        val roomId = root.optString("roomId").ifBlank { fallbackRoomId }
        val packetId = root.optString("packetId")

        when (event) {
            "MESSAGE" -> {
                val payload = root.optJSONObject("payload") ?: return
                val createdMs = payload.optLong("createdAtMillis", root.optLong("createdAt", System.currentTimeMillis()))
                val msgId = payload.optString("id").ifBlank { packetId }
                if (msgId.isBlank()) return
                val msg = ChatMessage(
                    id = msgId,
                    conversationId = payload.optString("conversationId").ifBlank { roomId },
                    senderId = payload.optString("senderId"),
                    senderName = payload.optString("senderName").ifBlank { "Pengguna" },
                    type = payload.optString("type").ifBlank { "TEXT" },
                    text = payload.optString("text"),
                    imageData = payload.optString("imageData").takeIf { it.isNotBlank() && it != "null" },
                    imageWidth = payload.optLong("imageWidth", 0L),
                    imageHeight = payload.optLong("imageHeight", 0L),
                    originalBytes = payload.optLong("originalBytes", 0L),
                    compressedBytes = payload.optLong("compressedBytes", 0L),
                    replyToId = payload.optString("replyToId").takeIf { it.isNotBlank() && it != "null" },
                    replyToSender = payload.optString("replyToSender").takeIf { it.isNotBlank() && it != "null" },
                    replyToText = payload.optString("replyToText").takeIf { it.isNotBlank() && it != "null" },
                    transport = "RELAY",
                    serverCleared = false,
                    createdAt = Timestamp(Date(createdMs))
                )
                _incomingEvents.tryEmit(CloudflareRelayEvent.IncomingMessage(roomId, packetId.ifBlank { msgId }, msg))
            }

            "PURGE" -> {
                val payload = root.optJSONObject("payload") ?: return
                val createdMs = payload.optLong("createdAtMillis", System.currentTimeMillis())
                val directive = RelayPurgeDirective(
                    id = payload.optString("id").ifBlank { packetId },
                    conversationId = payload.optString("conversationId").ifBlank { roomId },
                    action = payload.optString("action").ifBlank { "DELETE_MSG" },
                    actorId = payload.optString("actorId"),
                    targetMessageId = payload.optString("targetMessageId").takeIf { it.isNotBlank() && it != "null" },
                    targetSenderId = payload.optString("targetSenderId").takeIf { it.isNotBlank() && it != "null" },
                    createdAt = Timestamp(Date(createdMs))
                )
                _incomingEvents.tryEmit(CloudflareRelayEvent.IncomingPurge(roomId, packetId, directive))
            }

            "REACTION" -> {
                val payload = root.optJSONObject("payload") ?: return
                val messageId = payload.optString("messageId")
                val reactorUid = payload.optString("reactorUid")
                val emoji = payload.optString("emoji")
                if (messageId.isNotBlank() && reactorUid.isNotBlank()) {
                    _incomingEvents.tryEmit(
                        CloudflareRelayEvent.IncomingReaction(
                            conversationId = roomId,
                            packetId = packetId,
                            messageId = messageId,
                            reactorUid = reactorUid,
                            emoji = emoji
                        )
                    )
                }
            }

            "SENT_OK" -> {
                if (packetId.isNotBlank()) {
                    _incomingEvents.tryEmit(CloudflareRelayEvent.MessageSentOk(roomId, packetId))
                }
            }

            "RELAY_CLEARED" -> {
                if (packetId.isNotBlank()) {
                    _incomingEvents.tryEmit(CloudflareRelayEvent.MessageClearedFromServer(roomId, packetId))
                }
            }

            "CALL_STATE" -> {
                val sessionObj = root.optJSONObject("session")
                val parsed = sessionObj?.let { parseCallSession(roomId, it) }
                _incomingEvents.tryEmit(CloudflareRelayEvent.CallStateUpdated(roomId, parsed))
            }
        }
    }

    private fun parseCallSession(fallbackRoomId: String, obj: JSONObject): ActiveCallSession? {
        val participantUids = parseJsonStringList(obj.optJSONArray("participantUids"))
        if (participantUids.isEmpty()) return null
        val declinedUids = parseJsonStringList(obj.optJSONArray("declinedUids"))
        val namesMap = linkedMapOf<String, String>()
        obj.optJSONObject("participantNames")?.let { namesObj ->
            val keys = namesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                namesMap[k] = namesObj.optString(k)
            }
        }
        val startedMs = obj.optLong("startedAtMillis", 0L)
        val updatedMs = obj.optLong("updatedAtMillis", 0L)
        return ActiveCallSession(
            id = "current",
            conversationId = obj.optString("conversationId").ifBlank { fallbackRoomId },
            conversationTitle = obj.optString("conversationTitle").ifBlank { "Panggilan" },
            conversationType = obj.optString("conversationType").ifBlank { "DIRECT" },
            roomName = obj.optString("roomName").ifBlank { "exynos_$fallbackRoomId" },
            initiatorId = obj.optString("initiatorId"),
            initiatorName = obj.optString("initiatorName").ifBlank { "Pengguna" },
            callType = obj.optString("callType").ifBlank { "VOICE" },
            status = obj.optString("status").ifBlank { "ACTIVE" },
            participantUids = participantUids,
            participantNames = namesMap,
            declinedUids = declinedUids,
            startedAt = startedMs.takeIf { it > 0L }?.let { Timestamp(Date(it)) },
            updatedAt = updatedMs.takeIf { it > 0L }?.let { Timestamp(Date(it)) }
        )
    }

    private fun parseJsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val value = arr.optString(i)
            if (value.isNotBlank()) list.add(value)
        }
        return list
    }

    private fun closeRoom(conversationId: String) {
        val removed = rooms.remove(conversationId) ?: return
        removed.reconnectJob?.cancel()
        removed.isOpen = false
        runCatching { removed.webSocket?.close(1000, "Unsubscribed") }
        removed.webSocket = null
        updateConnectedCount()
    }

    private fun closeAllInternal(resetMetadata: Boolean) {
        rooms.values.forEach { entry ->
            entry.reconnectJob?.cancel()
            entry.isOpen = false
            runCatching { entry.webSocket?.close(1000, "Closed") }
            entry.webSocket = null
        }
        rooms.clear()
        updateConnectedCount()
        if (resetMetadata) {
            currentEndpointUrl = ""
            currentUid = ""
        }
    }

    private fun updateConnectedCount() {
        _connectedRoomsCount.value = rooms.values.count { it.isOpen }
    }

    private companion object {
        const val TAG = "CloudflareRelay"
    }
}
