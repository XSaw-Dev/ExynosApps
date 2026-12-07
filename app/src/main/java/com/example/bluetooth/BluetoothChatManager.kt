package com.example.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

data class BluetoothPeer(
    val name: String,
    val address: String,
    val bonded: Boolean
)

sealed interface BluetoothConnectionState {
    data object Disconnected : BluetoothConnectionState
    data object Listening : BluetoothConnectionState
    data class Connecting(val deviceName: String, val deviceAddress: String) : BluetoothConnectionState
    data class Connected(
        val deviceName: String,
        val deviceAddress: String,
        val peerUid: String = "",
        val peerDisplayName: String = deviceName
    ) : BluetoothConnectionState
}

data class BluetoothWirePacket(
    val kind: String,
    val messageId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val handle: String = "",
    val msgType: String = "TEXT",
    val text: String = "",
    val imageData: String? = null,
    val imageWidth: Long = 0L,
    val imageHeight: Long = 0L,
    val originalBytes: Long = 0L,
    val compressedBytes: Long = 0L,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToText: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class BluetoothIncomingEvent(
    val deviceName: String,
    val deviceAddress: String,
    val packet: BluetoothWirePacket
)

object BluetoothWireCodec {
    fun encode(packet: BluetoothWirePacket): ByteArray {
        val obj = JSONObject().apply {
            put("kind", packet.kind)
            put("messageId", packet.messageId)
            put("senderId", packet.senderId)
            put("senderName", packet.senderName)
            put("handle", packet.handle)
            put("msgType", packet.msgType)
            put("text", packet.text)
            packet.imageData?.let { put("imageData", it) }
            put("imageWidth", packet.imageWidth)
            put("imageHeight", packet.imageHeight)
            put("originalBytes", packet.originalBytes)
            put("compressedBytes", packet.compressedBytes)
            packet.replyToId?.let { put("replyToId", it) }
            packet.replyToSender?.let { put("replyToSender", it) }
            packet.replyToText?.let { put("replyToText", it) }
            put("createdAtMillis", packet.createdAtMillis)
        }
        return obj.toString().toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): BluetoothWirePacket? {
        return runCatching {
            val obj = JSONObject(String(bytes, Charsets.UTF_8))
            BluetoothWirePacket(
                kind = obj.optString("kind", "CHAT"),
                messageId = obj.optString("messageId", ""),
                senderId = obj.optString("senderId", ""),
                senderName = obj.optString("senderName", ""),
                handle = obj.optString("handle", ""),
                msgType = obj.optString("msgType", "TEXT"),
                text = obj.optString("text", ""),
                imageData = obj.optString("imageData", "").takeIf { it.isNotBlank() },
                imageWidth = obj.optLong("imageWidth", 0L),
                imageHeight = obj.optLong("imageHeight", 0L),
                originalBytes = obj.optLong("originalBytes", 0L),
                compressedBytes = obj.optLong("compressedBytes", 0L),
                replyToId = obj.optString("replyToId", "").takeIf { it.isNotBlank() },
                replyToSender = obj.optString("replyToSender", "").takeIf { it.isNotBlank() },
                replyToText = obj.optString("replyToText", "").takeIf { it.isNotBlank() },
                createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis())
            )
        }.getOrNull()
    }
}

class BluetoothChatManager(context: Context) {
    private val appContext = context.applicationContext
    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private val _connectionState = MutableStateFlow<BluetoothConnectionState>(BluetoothConnectionState.Disconnected)
    val connectionState: StateFlow<BluetoothConnectionState> = _connectionState.asStateFlow()

    private val _bluetoothSupported = MutableStateFlow(adapter != null)
    val bluetoothSupported: StateFlow<Boolean> = _bluetoothSupported.asStateFlow()

    private val _bluetoothEnabled = MutableStateFlow(safeIsEnabled())
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<BluetoothPeer>>(emptyList())
    val pairedDevices: StateFlow<List<BluetoothPeer>> = _pairedDevices.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<BluetoothPeer>>(emptyList())
    val discoveredDevices: StateFlow<List<BluetoothPeer>> = _discoveredDevices.asStateFlow()

    private val _incomingEvents = MutableSharedFlow<BluetoothIncomingEvent>(extraBufferCapacity = 64)
    val incomingEvents: SharedFlow<BluetoothIncomingEvent> = _incomingEvents.asSharedFlow()

    @Volatile
    private var localUid: String = ""
    @Volatile
    private var localName: String = "Pengguna Exynos"
    @Volatile
    private var localHandle: String = ""

    private var serverSocket: BluetoothServerSocket? = null
    private var activeSocket: BluetoothSocket? = null
    private var outputStream: DataOutputStream? = null
    private var acceptJob: Job? = null
    private var readerJob: Job? = null
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    val enabled = state == BluetoothAdapter.STATE_ON
                    _bluetoothEnabled.value = enabled
                    if (enabled) {
                        refreshPairedDevices()
                        startServerIfPermitted()
                    } else {
                        _isScanning.value = false
                        closeActiveConnection(BluetoothConnectionState.Disconnected)
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _isScanning.value = true
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    _isScanning.value = false
                }
                BluetoothDevice.ACTION_FOUND -> {
                    if (!hasConnectPermission()) return
                    val device: BluetoothDevice? = extractBluetoothDevice(intent)
                    if (device != null) {
                        val address = safeAddress(device) ?: return
                        val name = safeName(device) ?: "Perangkat ($address)"
                        val bonded = safeBonded(device)
                        val peer = BluetoothPeer(name = name, address = address, bonded = bonded)
                        val current = _discoveredDevices.value.toMutableList()
                        val idx = current.indexOfFirst { it.address == address }
                        if (idx >= 0) current[idx] = peer else current.add(peer)
                        _discoveredDevices.value = current
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    if (!hasConnectPermission()) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val addr = safeAddress(device) ?: return
                    val state = _connectionState.value
                    if (state !is BluetoothConnectionState.Connected &&
                        state !is BluetoothConnectionState.Connecting
                    ) {
                        // Two phones connected over Bluetooth ACL: auto-negotiate RFCOMM chat channel
                        scope.launch {
                            delay(550L)
                            val latestState = _connectionState.value
                            if (latestState !is BluetoothConnectionState.Connected &&
                                latestState !is BluetoothConnectionState.Connecting
                            ) {
                                connectToAddress(addr)
                            }
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    if (!hasConnectPermission()) return
                    val device = extractBluetoothDevice(intent) ?: return
                    val addr = safeAddress(device) ?: return
                    val current = _connectionState.value
                    if (current is BluetoothConnectionState.Connected && current.deviceAddress == addr) {
                        closeActiveConnection(BluetoothConnectionState.Listening)
                        startServerIfPermitted()
                    }
                }
            }
        }
    }

    init {
        registerReceiverIfNeeded()
        if (hasConnectPermission()) {
            refreshPairedDevices()
            startServerIfPermitted()
        }
    }

    fun updateLocalIdentity(uid: String, displayName: String, handle: String) {
        localUid = uid
        localName = displayName.ifBlank { "Pengguna Exynos" }
        localHandle = handle
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_ADMIN) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        _bluetoothEnabled.value = safeIsEnabled()
        val btAdapter = adapter
        if (btAdapter == null || !hasConnectPermission()) {
            _pairedDevices.value = emptyList()
            return
        }
        val bonded = runCatching { btAdapter.bondedDevices }.getOrNull().orEmpty()
        _pairedDevices.value = bonded.mapNotNull { dev ->
            val addr = safeAddress(dev) ?: return@mapNotNull null
            val name = safeName(dev) ?: "Perangkat Bluetooth"
            BluetoothPeer(name = name, address = addr, bonded = true)
        }.sortedBy { it.name.lowercase() }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(): Boolean {
        val btAdapter = adapter ?: return false
        if (!safeIsEnabled()) return false
        if (!hasScanPermission() || !hasConnectPermission()) return false
        return runCatching {
            _discoveredDevices.value = emptyList()
            if (btAdapter.isDiscovering) {
                btAdapter.cancelDiscovery()
            }
            btAdapter.startDiscovery()
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        val btAdapter = adapter ?: return
        if (!hasScanPermission()) return
        runCatching {
            if (btAdapter.isDiscovering) {
                btAdapter.cancelDiscovery()
            }
        }
        _isScanning.value = false
    }

    @SuppressLint("MissingPermission")
    fun startServerIfPermitted() {
        val btAdapter = adapter ?: return
        if (!safeIsEnabled() || !hasConnectPermission()) return
        if (acceptJob?.isActive == true) return

        acceptJob = scope.launch {
            while (isActive && safeIsEnabled() && hasConnectPermission()) {
                val srv = runCatching {
                    btAdapter.listenUsingInsecureRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
                }.getOrNull()

                if (srv == null) {
                    delay(2_000L)
                    continue
                }
                serverSocket = srv
                if (_connectionState.value is BluetoothConnectionState.Disconnected) {
                    _connectionState.value = BluetoothConnectionState.Listening
                }

                val accepted = runCatching { srv.accept() }.getOrNull()
                runCatching { srv.close() }
                serverSocket = null

                if (accepted != null) {
                    val dev = accepted.remoteDevice
                    val addr = safeAddress(dev) ?: "BT_PEER"
                    val name = safeName(dev) ?: "Perangkat Bluetooth"
                    attachSocket(accepted, name, addr)
                    // Wait while active socket is connected before re-opening accept loop
                    while (isActive && activeSocket != null) {
                        delay(800L)
                    }
                } else {
                    delay(1_000L)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToAddress(address: String) {
        val btAdapter = adapter ?: return
        if (!safeIsEnabled() || !hasConnectPermission()) return
        val device = runCatching { btAdapter.getRemoteDevice(address) }.getOrNull() ?: return
        val name = safeName(device) ?: "Perangkat ($address)"

        scope.launch {
            stopDiscovery()
            closeSocketOnly()
            _connectionState.value = BluetoothConnectionState.Connecting(name, address)

            val socket = runCatching {
                device.createInsecureRfcommSocketToServiceRecord(SERVICE_UUID)
            }.getOrNull()

            if (socket == null) {
                _connectionState.value = BluetoothConnectionState.Listening
                return@launch
            }

            val connected = runCatching {
                socket.connect()
                true
            }.getOrDefault(false)

            if (connected) {
                attachSocket(socket, name, address)
            } else {
                runCatching { socket.close() }
                _connectionState.value = BluetoothConnectionState.Listening
                startServerIfPermitted()
            }
        }
    }

    private fun attachSocket(socket: BluetoothSocket, deviceName: String, deviceAddress: String) {
        readerJob?.cancel()
        closeSocketOnly()

        activeSocket = socket
        outputStream = runCatching { DataOutputStream(BufferedOutputStream(socket.outputStream)) }.getOrNull()
        _connectionState.value = BluetoothConnectionState.Connected(
            deviceName = deviceName,
            deviceAddress = deviceAddress,
            peerDisplayName = deviceName
        )

        readerJob = scope.launch {
            // Send lightweight HELLO handshake frame so peer knows our display name & UID
            sendPacketInternal(
                BluetoothWirePacket(
                    kind = "HELLO",
                    senderId = localUid,
                    senderName = localName,
                    handle = localHandle
                )
            )

            val input = runCatching { DataInputStream(BufferedInputStream(socket.inputStream)) }.getOrNull()
            if (input == null) {
                closeActiveConnection(BluetoothConnectionState.Listening)
                startServerIfPermitted()
                return@launch
            }

            try {
                while (isActive) {
                    val length = input.readInt()
                    if (length <= 0 || length > MAX_FRAME_BYTES) {
                        throw IOException("Frame size out of bounds: $length")
                    }
                    val buffer = ByteArray(length)
                    input.readFully(buffer)
                    val packet = BluetoothWireCodec.decode(buffer) ?: continue

                    if (packet.kind == "HELLO") {
                        val current = _connectionState.value
                        if (current is BluetoothConnectionState.Connected && current.deviceAddress == deviceAddress) {
                            _connectionState.value = current.copy(
                                peerUid = packet.senderId,
                                peerDisplayName = packet.senderName.ifBlank { deviceName }
                            )
                        }
                    } else {
                        _incomingEvents.emit(
                            BluetoothIncomingEvent(
                                deviceName = deviceName,
                                deviceAddress = deviceAddress,
                                packet = packet
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Bluetooth socket closed: ${e.message}")
                closeActiveConnection(BluetoothConnectionState.Listening)
                startServerIfPermitted()
            }
        }
    }

    suspend fun sendPacket(packet: BluetoothWirePacket): Result<Unit> = withContext(Dispatchers.IO) {
        sendPacketInternal(packet)
    }

    private suspend fun sendPacketInternal(packet: BluetoothWirePacket): Result<Unit> {
        val out = outputStream ?: return Result.failure(IllegalStateException("Bluetooth belum terhubung."))
        return try {
            val payload = BluetoothWireCodec.encode(packet)
            writeMutex.withLock {
                out.writeInt(payload.size)
                out.write(payload)
                out.flush()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            closeActiveConnection(BluetoothConnectionState.Listening)
            startServerIfPermitted()
            Result.failure(e)
        }
    }

    fun disconnect() {
        closeActiveConnection(BluetoothConnectionState.Listening)
        startServerIfPermitted()
    }

    private fun closeSocketOnly() {
        runCatching { outputStream?.close() }
        outputStream = null
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    private fun closeActiveConnection(nextState: BluetoothConnectionState) {
        readerJob?.cancel()
        readerJob = null
        closeSocketOnly()
        _connectionState.value = nextState
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        receiverRegistered = true
    }

    fun close() {
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        stopDiscovery()
        runCatching { serverSocket?.close() }
        serverSocket = null
        closeActiveConnection(BluetoothConnectionState.Disconnected)
        scope.cancel()
    }

    @SuppressLint("MissingPermission")
    private fun safeIsEnabled(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    private fun safeName(device: BluetoothDevice): String? = runCatching { device.name }.getOrNull()

    private fun safeAddress(device: BluetoothDevice): String? = runCatching { device.address }.getOrNull()

    @SuppressLint("MissingPermission")
    private fun safeBonded(device: BluetoothDevice): Boolean =
        runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    companion object {
        private const val TAG = "ExynosBtChat"
        private const val SERVICE_NAME = "ExynosGramP2P"
        private val SERVICE_UUID: UUID = UUID.fromString("8e7c6d54-3b2a-41f0-9e8d-7c6b5a493827")
        private const val MAX_FRAME_BYTES = 1_500_000
    }
}
