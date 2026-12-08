package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ActiveCallSession
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.FounderRegistry
import com.example.data.model.TransportMode
import com.example.data.model.UiState
import com.example.ui.components.VerifiedBadge
import com.example.util.CompressedImageResult
import com.example.util.ImageMemoryCache
import com.example.util.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val QUICK_REACTIONS = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")
private val QUICK_EMOJI_TRAY = listOf(
    "😀", "😂", "🥹", "😍", "🥳", "😎", "🤔", "🙏",
    "🔥", "❤️", "👍", "👏", "🎉", "⚡", "📷", "✅"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomScreen(
    conversation: Conversation,
    currentUserId: String,
    messagesState: UiState<List<ChatMessage>>,
    pendingCompressedImage: CompressedImageResult?,
    isCompressingImage: Boolean,
    isSendingMessage: Boolean,
    tapToLoadImages: Boolean,
    showBackButton: Boolean,
    transportMode: TransportMode = TransportMode.SERVER_RELAY,
    replyingTo: ChatMessage? = null,
    inChatSearchQuery: String = "",
    bluetoothPeerTyping: Boolean = false,
    onBack: () -> Unit,
    onPickImageUri: (android.net.Uri) -> Unit,
    onClearPendingImage: () -> Unit,
    onSendMessage: (String) -> Unit,
    onReplyMessage: (ChatMessage) -> Unit = {},
    onClearReply: () -> Unit = {},
    onToggleReaction: (ChatMessage, String) -> Unit = { _, _ -> },
    onTogglePinMessage: (String) -> Unit = {},
    onDeleteMessage: (messageId: String, forEveryone: Boolean) -> Unit,
    onClearChatHistory: (forEveryone: Boolean) -> Unit = {},
    onDeleteConversation: () -> Unit = {},
    onInChatSearchChanged: (String) -> Unit = {},
    onTypingChanged: (Boolean) -> Unit = {},
    onOpenBluetoothSheet: () -> Unit = {},
    onAddMemberByHandle: (String) -> Unit,
    onUpdateGroupInfo: (title: String, description: String?) -> Unit = { _, _ -> },
    onRegenerateGroupInviteCode: () -> Unit = {},
    onSetOnlyAdminsCanPost: (Boolean) -> Unit = {},
    onToggleGroupAdmin: (targetUid: String, makeAdmin: Boolean) -> Unit = { _, _ -> },
    onToggleMuteMember: (targetUid: String, mute: Boolean) -> Unit = { _, _ -> },
    onKickMember: (targetUid: String, wipeMessages: Boolean) -> Unit = { _, _ -> },
    onBanMember: (targetUid: String) -> Unit = {},
    onUnbanMember: (targetUid: String) -> Unit = {},
    onLeaveGroup: (wipeMyMessages: Boolean) -> Unit,
    activeCall: ActiveCallSession? = null,
    isCurrentUserInThisCall: Boolean = false,
    onStartCall: (withVideo: Boolean) -> Unit = {},
    onOpenOngoingCall: () -> Unit = {},
    statusBanner: String? = null,
    onClearBanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var messageInput by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var showEmojiTray by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showGroupModerationSheet by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var clearConfirmForEveryone by remember { mutableStateOf(true) }
    var showDeleteConversationConfirm by remember { mutableStateOf(false) }
    var selectedActionMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var fullscreenViewerData by remember { mutableStateOf<Pair<Bitmap, ChatMessage>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearBanner()
        }
    }

    if (showBackButton) {
        BackHandler {
            if (showSearchBar) {
                showSearchBar = false
                onInChatSearchChanged("")
            } else {
                onBack()
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onPickImageUri(uri)
            }
        }
    )

    var pendingStartWithVideo by remember { mutableStateOf<Boolean?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val withVideo = pendingStartWithVideo
        pendingStartWithVideo = null
        if (withVideo != null) {
            val micOk = results[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (micOk) {
                onStartCall(withVideo)
            } else {
                Toast.makeText(context, "Izin mikrofon diperlukan untuk melakukan panggilan.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun triggerCallWithPermissions(withVideo: Boolean) {
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val hasCam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val needed = buildList {
            if (!hasMic) add(Manifest.permission.RECORD_AUDIO)
            if (withVideo && !hasCam) add(Manifest.permission.CAMERA)
        }
        if (needed.isEmpty()) {
            onStartCall(withVideo)
        } else {
            pendingStartWithVideo = withVideo
            callPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    val isBluetoothChat = conversation.type == "BLUETOOTH" ||
        (transportMode == TransportMode.BLUETOOTH_P2P && conversation.id.startsWith("bt_"))

    val allMessages = (messagesState as? UiState.Success)?.data.orEmpty()
    val pinnedMessage = remember(allMessages) {
        allMessages.firstOrNull { it.pinnedLocally }
    }
    val displayedMessages = remember(allMessages, inChatSearchQuery) {
        val q = inChatSearchQuery.trim().lowercase()
        if (q.isEmpty()) allMessages
        else allMessages.filter {
            it.text.lowercase().contains(q) || it.senderName.lowercase().contains(q)
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 2 }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Kembali ke daftar obrolan"
                                )
                            }
                        }
                    },
                    title = {
                        Column(
                            modifier = if (conversation.type == "GROUP") {
                                Modifier.clickable { showGroupModerationSheet = true }
                            } else Modifier
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val isChatWithFounder = remember(conversation, currentUserId) {
                                    val partnerUid = conversation.memberUids.firstOrNull { it != currentUserId }
                                    val partnerName = conversation.memberNames[partnerUid] ?: conversation.title
                                    FounderRegistry.isVerified(
                                        uid = partnerUid,
                                        handle = partnerName,
                                        name = partnerName
                                    ) || (partnerUid != null && partnerUid == FounderRegistry.founderUid) ||
                                    conversation.memberNames.values.any { it.contains("gwceonih", ignoreCase = true) }
                                }
                                Text(
                                    text = conversation.displayTitle(currentUserId),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isChatWithFounder) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    VerifiedBadge(size = 18.dp)
                                }
                                if (isBluetoothChat) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.BluetoothConnected,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = "P2P",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }
                            }
                            val subtitle = when {
                                isBluetoothChat && bluetoothPeerTyping -> "sedang mengetik via Bluetooth..."
                                isBluetoothChat -> "Mode Bluetooth • Tanpa Internet / Server"
                                conversation.type == "GROUP" -> {
                                    val lockSuffix = if (conversation.onlyAdminsCanPost) " • Hanya Admin" else ""
                                    "${conversation.memberUids.size} anggota$lockSuffix • Ketuk info grup"
                                }
                                else -> "Relay Penengah • Hapus Tanpa Jejak"
                            }
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isBluetoothChat) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        if (!isBluetoothChat) {
                            IconButton(
                                onClick = {
                                    if (isCurrentUserInThisCall) onOpenOngoingCall()
                                    else triggerCallWithPermissions(withVideo = false)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_voice_call_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = if (conversation.type == "GROUP") "Voice Call Grup" else "Telepon Suara",
                                    tint = if (activeCall != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (isCurrentUserInThisCall) onOpenOngoingCall()
                                    else triggerCallWithPermissions(withVideo = true)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_video_call_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = if (conversation.type == "GROUP") "Video Call Grup" else "Video Call",
                                    tint = if (activeCall != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                showSearchBar = !showSearchBar
                                if (!showSearchBar) onInChatSearchChanged("")
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_search_toggle")
                        ) {
                            Icon(
                                imageVector = if (showSearchBar) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = "Cari dalam obrolan"
                            )
                        }
                        if (conversation.type == "GROUP") {
                            IconButton(
                                onClick = { showGroupModerationSheet = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("group_info_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = "Kelola & Moderasi Grup"
                                )
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("chat_overflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "Opsi Obrolan"
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                if (conversation.type == "GROUP") {
                                    DropdownMenuItem(
                                        text = { Text("Kelola & Moderasi Grup") },
                                        leadingIcon = { Icon(Icons.Filled.Group, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            showGroupModerationSheet = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Mode Bluetooth P2P") },
                                    leadingIcon = { Icon(Icons.Filled.BluetoothConnected, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onOpenBluetoothSheet()
                                    }
                                )
                                val canClearForAll = conversation.type != "GROUP" || conversation.isAdmin(currentUserId)
                                if (canClearForAll) {
                                    DropdownMenuItem(
                                        text = { Text("Bersihkan Chat (Untuk Semua)") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.DeleteSweep,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            clearConfirmForEveryone = true
                                            showClearConfirm = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Bersihkan Riwayat di HP Saya") },
                                    leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        clearConfirmForEveryone = false
                                        showClearConfirm = true
                                    }
                                )
                                val canDeleteWholeChat = conversation.type != "GROUP" || conversation.isOwner(currentUserId)
                                if (canDeleteWholeChat) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (conversation.type == "GROUP") "Hapus Grup Permanen" else "Hapus Obrolan Tanpa Sisa",
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.DeleteForever,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showDeleteConversationConfirm = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                )

                // Active Call / Group Meet Join Banner (WhatsApp / Telegram style)
                AnimatedVisibility(
                    visible = !isBluetoothChat && activeCall != null,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    activeCall?.let { call ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isCurrentUserInThisCall) onOpenOngoingCall()
                                    else triggerCallWithPermissions(withVideo = call.isVideoCall)
                                }
                                .testTag("chat_active_call_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (call.isVideoCall) Icons.Filled.Videocam else Icons.Filled.Call,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isCurrentUserInThisCall) {
                                            "Anda berada dalam panggilan"
                                        } else if (call.conversationType == "GROUP") {
                                            "Meet Grup Berlangsung (${call.participantUids.size} peserta)"
                                        } else {
                                            "Panggilan Berlangsung"
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val namesPreview = call.participantNames.values
                                        .filter { it.isNotBlank() }
                                        .take(3)
                                        .joinToString(", ")
                                    Text(
                                        text = if (namesPreview.isNotBlank()) "Peserta: $namesPreview" else "Ketuk untuk bergabung",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.secondary,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = if (isCurrentUserInThisCall) "Buka" else "Gabung",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Animated In-Chat Search Field
                AnimatedVisibility(
                    visible = showSearchBar,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = inChatSearchQuery,
                            onValueChange = onInChatSearchChanged,
                            placeholder = { Text("Cari pesan di obrolan ini...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (inChatSearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { onInChatSearchChanged("") }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Hapus pencarian")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .testTag("in_chat_search_input")
                        )
                    }
                }

                // Telegram-style Pinned Message Banner
                AnimatedVisibility(
                    visible = pinnedMessage != null,
                    enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    pinnedMessage?.let { pinned ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val idx = displayedMessages.indexOfFirst { it.id == pinned.id }
                                    if (idx >= 0) {
                                        scope.launch { listState.animateScrollToItem(idx) }
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Pesan disematkan",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val isPinnedSenderVerified = remember(pinned.senderId, pinned.senderName) {
                                        FounderRegistry.isVerified(
                                            uid = pinned.senderId,
                                            handle = pinned.senderName,
                                            name = pinned.senderName
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Pesan Disematkan • ${pinned.senderName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (isPinnedSenderVerified) {
                                            VerifiedBadge(size = 13.dp)
                                        }
                                    }
                                    Text(
                                        text = if (pinned.type == "IMAGE" && pinned.text.isBlank()) "📷 Foto WebP" else pinned.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onTogglePinMessage(pinned.id) },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Lepas sematan",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .navigationBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (messagesState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                    is UiState.Error -> {
                        Text(
                            text = messagesState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                        )
                    }
                    is UiState.Success -> {
                        if (displayedMessages.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = if (isBluetoothChat) Icons.Filled.BluetoothConnected else Icons.Filled.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = when {
                                        inChatSearchQuery.isNotBlank() -> "Tidak ada pesan yang cocok."
                                        isBluetoothChat -> "Terhubung langsung via Bluetooth! Kirim pesan atau foto WebP tanpa internet & tanpa batas."
                                        else -> "Obrolan siap! Pesan & foto dikirim lewat relay server, disimpan di HP Anda lalu otomatis dihapus dari server."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                reverseLayout = true,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(displayedMessages, key = { it.id }) { msg ->
                                    SwipeableMessageRow(
                                        message = msg,
                                        isOwn = msg.senderId == currentUserId,
                                        currentUserId = currentUserId,
                                        showSenderName = conversation.type == "GROUP" && msg.senderId != currentUserId,
                                        tapToLoadImages = tapToLoadImages,
                                        onSwipeReply = { onReplyMessage(msg) },
                                        onLongPress = { selectedActionMessage = msg },
                                        onReactionChipClick = { emoji -> onToggleReaction(msg, emoji) },
                                        onJumpToReply = { replyId ->
                                            val targetIdx = displayedMessages.indexOfFirst { it.id == replyId }
                                            if (targetIdx >= 0) {
                                                scope.launch { listState.animateScrollToItem(targetIdx) }
                                            }
                                        },
                                        onOpenImage = { bmp -> fullscreenViewerData = bmp to msg },
                                        modifier = Modifier.animateItem(
                                            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            placementSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Floating Scroll-to-Bottom Button with Spring Pop
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                    exit = scaleOut() + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(14.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = { scope.launch { listState.animateScrollToItem(0) } },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("scroll_to_bottom_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Ke pesan terbaru"
                        )
                    }
                }
            }

            // Reply Quote Preview Strip above Composer
            AnimatedVisibility(
                visible = replyingTo != null,
                enter = expandVertically(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                replyingTo?.let { target ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Membalas ${target.senderName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (target.type == "IMAGE" && target.text.isBlank()) "📷 Foto WebP" else target.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = onClearReply,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("clear_reply_button")
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Batalkan balasan")
                            }
                        }
                    }
                }
            }

            // Pending Compressed Image Preview Banner
            AnimatedVisibility(
                visible = isCompressingImage || pendingCompressedImage != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isCompressingImage) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Mengompresi gambar ke WebP hemat kuota...",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else if (pendingCompressedImage != null) {
                        val previewBitmap = remember(pendingCompressedImage.base64Data) {
                            ImageMemoryCache.decodeAndCache(
                                "pending_${pendingCompressedImage.base64Data.hashCode()}",
                                pendingCompressedImage.base64Data
                            )
                        }
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (previewBitmap != null) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = "Pratinjau gambar siap kirim",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Siap kirim • ${pendingCompressedImage.width}×${pendingCompressedImage.height} WebP",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${formatBytes(pendingCompressedImage.originalBytes)} → ${pendingCompressedImage.compressedKbLabel} (Hemat ${pendingCompressedImage.savingsPercent}%)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            IconButton(
                                onClick = onClearPendingImage,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("clear_pending_image_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Batalkan gambar"
                                )
                            }
                        }
                    }
                }
            }

            // Quick Emoji Tray & Unlimited Message Composer Bar (or Mute / Announcement Guard)
            val canPost = conversation.canPost(currentUserId)
            val isMuted = conversation.isMuted(currentUserId)

            if (!canPost) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_composer_locked_banner")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isMuted) {
                                "Anda sedang dibisukan oleh Admin di grup ini."
                            } else {
                                "Mode Pengumuman aktif • Hanya Pemilik & Admin yang dapat mengirim pesan."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // Quick Emoji Tray
                AnimatedVisibility(
                    visible = showEmojiTray,
                    enter = expandVertically(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QUICK_EMOJI_TRAY.forEach { emoji ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .clickable { messageInput += emoji }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(text = emoji, fontSize = 20.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Unlimited Message Composer Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { showEmojiTray = !showEmojiTray },
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("emoji_tray_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEmotions,
                                contentDescription = "Buka emoji cepat",
                                tint = if (showEmojiTray) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isCompressingImage && !isSendingMessage,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("pick_image_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddPhotoAlternate,
                                contentDescription = "Pilih gambar untuk dikompresi",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        OutlinedTextField(
                            value = messageInput,
                            onValueChange = { next ->
                                val wasBlank = messageInput.isBlank()
                                messageInput = next
                                val nowBlank = next.isBlank()
                                if (wasBlank != nowBlank) {
                                    onTypingChanged(!nowBlank)
                                }
                            },
                            placeholder = {
                                Text(
                                    text = when {
                                        pendingCompressedImage != null -> "Tambah keterangan foto..."
                                        isBluetoothChat -> "Kirim pesan Bluetooth..."
                                        else -> "Tulis pesan tanpa batas..."
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            shape = RoundedCornerShape(24.dp),
                            maxLines = 4,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("message_input")
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        val canSend = !isSendingMessage && !isCompressingImage &&
                            (messageInput.isNotBlank() || pendingCompressedImage != null)

                        val sendBg by animateColorAsState(
                            targetValue = if (canSend) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                            label = "sendBg"
                        )
                        val sendScale by animateFloatAsState(
                            targetValue = if (canSend) 1f else 0.92f,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "sendScale"
                        )

                        IconButton(
                            onClick = {
                                val toSend = messageInput
                                messageInput = ""
                                onTypingChanged(false)
                                onSendMessage(toSend)
                            },
                            enabled = canSend,
                            modifier = Modifier
                                .size(48.dp)
                                .graphicsLayer {
                                    scaleX = sendScale
                                    scaleY = sendScale
                                }
                                .clip(CircleShape)
                                .background(sendBg)
                                .testTag("send_message_button")
                        ) {
                            AnimatedContent(
                                targetState = isSendingMessage,
                                transitionSpec = {
                                    (scaleIn(spring()) + fadeIn()) togetherWith (scaleOut() + fadeOut())
                                },
                                label = "sendContent"
                            ) { sending ->
                                if (sending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Kirim pesan",
                                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Long-Press Reaction & Action Bottom Sheet (WhatsApp + Telegram Style)
    selectedActionMessage?.let { actionMsg ->
        ModalBottomSheet(
            onDismissRequest = { selectedActionMessage = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Quick Emoji Reaction Strip
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        QUICK_REACTIONS.forEach { emoji ->
                            val isSelected = actionMsg.reactions[currentUserId] == emoji
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        onToggleReaction(actionMsg, emoji)
                                        selectedActionMessage = null
                                    }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(text = emoji, fontSize = 22.sp)
                                }
                            }
                        }
                    }
                }

                // Actions List
                ActionSheetRow(
                    icon = Icons.AutoMirrored.Filled.Reply,
                    label = "Balas Pesan",
                    onClick = {
                        onReplyMessage(actionMsg)
                        selectedActionMessage = null
                    }
                )
                ActionSheetRow(
                    icon = Icons.Filled.PushPin,
                    label = if (actionMsg.pinnedLocally) "Lepas Sematan Pesan" else "Sematkan di Atas Obrolan",
                    onClick = {
                        onTogglePinMessage(actionMsg.id)
                        selectedActionMessage = null
                    }
                )
                if (actionMsg.text.isNotBlank()) {
                    ActionSheetRow(
                        icon = Icons.Filled.ContentCopy,
                        label = "Salin Teks",
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Pesan ExynosGram", actionMsg.text))
                            Toast.makeText(context, "Teks disalin", Toast.LENGTH_SHORT).show()
                            selectedActionMessage = null
                        }
                    )
                }
                val canDeleteForEveryone = conversation.type != "GROUP" ||
                    actionMsg.senderId == currentUserId ||
                    conversation.isAdmin(currentUserId)
                if (canDeleteForEveryone) {
                    ActionSheetRow(
                        icon = Icons.Filled.DeleteForever,
                        label = "Hapus Untuk Semua (Tanpa Sisa)",
                        isDestructive = true,
                        onClick = {
                            onDeleteMessage(actionMsg.id, true)
                            selectedActionMessage = null
                        }
                    )
                }
                ActionSheetRow(
                    icon = Icons.Filled.DeleteOutline,
                    label = "Hapus di HP Saya Saja",
                    isDestructive = !canDeleteForEveryone,
                    onClick = {
                        onDeleteMessage(actionMsg.id, false)
                        selectedActionMessage = null
                    }
                )
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = {
                Text(
                    if (clearConfirmForEveryone) "Hapus Chat Tanpa Sisa?"
                    else "Bersihkan Riwayat Lokal?"
                )
            },
            text = {
                Text(
                    if (clearConfirmForEveryone) {
                        "Semua pesan & gambar terunduh di HP Anda dan lawan bicara (termasuk yang sedang offline saat mereka online nanti) akan otomatis terhapus tanpa persetujuan."
                    } else {
                        "Pesan yang sudah diunduh di HP ini untuk obrolan ini akan dihapus."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearChatHistory(clearConfirmForEveryone)
                    },
                    colors = if (clearConfirmForEveryone) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors()
                    }
                ) {
                    Text(if (clearConfirmForEveryone) "Hapus Tanpa Sisa" else "Bersihkan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Batal")
                }
            }
        )
    }

    if (showDeleteConversationConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConversationConfirm = false },
            title = {
                Text(
                    if (conversation.type == "GROUP") "Hapus Grup Permanen?"
                    else "Hapus Obrolan Tanpa Sisa?"
                )
            },
            text = {
                Text(
                    "Obrolan beserta seluruh pesan dan gambar yang sudah terunduh akan dihapus dari HP Anda dan HP lawan bicara/anggota (auto-wipe saat online)."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConversationConfirm = false
                        onDeleteConversation()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus Permanen")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConversationConfirm = false }) {
                    Text("Batal")
                }
            }
        )
    }

    if (showGroupModerationSheet) {
        GroupModerationSheet(
            conversation = conversation,
            currentUserId = currentUserId,
            onCopyCode = { code ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Kode Grup", code))
                Toast.makeText(context, "Kode undangan disalin", Toast.LENGTH_SHORT).show()
            },
            onRegenerateCode = onRegenerateGroupInviteCode,
            onUpdateGroupInfo = onUpdateGroupInfo,
            onSetOnlyAdminsCanPost = onSetOnlyAdminsCanPost,
            onAddMember = onAddMemberByHandle,
            onToggleAdmin = onToggleGroupAdmin,
            onToggleMute = onToggleMuteMember,
            onKickMember = onKickMember,
            onBanMember = onBanMember,
            onUnbanMember = onUnbanMember,
            onClearGroupChatForAll = { onClearChatHistory(true) },
            onLeaveGroup = { wipeMyMessages ->
                showGroupModerationSheet = false
                onLeaveGroup(wipeMyMessages)
            },
            onDeleteGroupCompletely = {
                showGroupModerationSheet = false
                onDeleteConversation()
            },
            onDismiss = { showGroupModerationSheet = false }
        )
    }

    fullscreenViewerData?.let { (bmp, msg) ->
        FullscreenImageDialog(
            bitmap = bmp,
            originalBytes = msg.originalBytes,
            compressedBytes = msg.compressedBytes,
            caption = msg.text,
            onDismiss = { fullscreenViewerData = null }
        )
    }
}

@Composable
private fun ActionSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(text = label, style = MaterialTheme.typography.bodyLarge, color = tint)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun SwipeableMessageRow(
    message: ChatMessage,
    isOwn: Boolean,
    currentUserId: String,
    showSenderName: Boolean,
    tapToLoadImages: Boolean,
    onSwipeReply: () -> Unit,
    onLongPress: () -> Unit,
    onReactionChipClick: (String) -> Unit,
    onJumpToReply: (String) -> Unit,
    onOpenImage: (Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val maxDragPx = with(density) { 74.dp.toPx() }
    val triggerThresholdPx = with(density) { 48.dp.toPx() }
    val dragOffset = remember(message.id) { Animatable(0f) }
    var hapticTriggered by remember(message.id) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(message.id) {
                detectHorizontalDragGestures(
                    onDragStart = { hapticTriggered = false },
                    onHorizontalDrag = { change, dragAmount ->
                        if (dragAmount > 0f || dragOffset.value > 0f) {
                            change.consume()
                            val next = (dragOffset.value + dragAmount).coerceIn(0f, maxDragPx)
                            if (next >= triggerThresholdPx && !hapticTriggered) {
                                hapticTriggered = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            scope.launch { dragOffset.snapTo(next) }
                        }
                    },
                    onDragEnd = {
                        val shouldReply = dragOffset.value >= triggerThresholdPx
                        scope.launch {
                            dragOffset.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                )
                            )
                        }
                        if (shouldReply) {
                            onSwipeReply()
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            dragOffset.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
                        }
                    }
                )
            }
    ) {
        // Reply Hint Badge Revealed Behind Bubble on Swipe
        val progress = (dragOffset.value / triggerThresholdPx).coerceIn(0f, 1f)
        if (progress > 0.05f) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 6.dp)
                    .size(34.dp)
                    .graphicsLayer {
                        alpha = progress
                        scaleX = 0.65f + (0.35f * progress)
                        scaleY = 0.65f + (0.35f * progress)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Reply,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(dragOffset.value.roundToInt(), 0) },
            horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start
        ) {
            val bubbleColor = if (isOwn) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
            val textColor = if (isOwn) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val bubbleShape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isOwn) 18.dp else 4.dp,
                bottomEnd = if (isOwn) 4.dp else 18.dp
            )

            Surface(
                color = bubbleColor,
                shape = bubbleShape,
                modifier = Modifier
                    .widthIn(max = 308.dp)
                    .clip(bubbleShape)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongPress()
                        }
                    )
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    if (showSenderName) {
                        val isSenderVerified = remember(message.senderId, message.senderName) {
                            FounderRegistry.isVerified(
                                uid = message.senderId,
                                handle = message.senderName,
                                name = message.senderName
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = message.senderName,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isSenderVerified) {
                                VerifiedBadge(size = 14.dp)
                            }
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                    }

                    // Quoted Reply Block
                    if (!message.replyToId.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onJumpToReply(message.replyToId) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = message.replyToSender ?: "Pesan",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = message.replyToText.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textColor.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (message.type == "IMAGE" && !message.imageData.isNullOrBlank()) {
                        CompressedImageBubbleContent(
                            messageId = message.id,
                            base64Data = message.imageData,
                            originalBytes = message.originalBytes,
                            compressedBytes = message.compressedBytes,
                            tapToLoadImages = tapToLoadImages,
                            onOpenImage = onOpenImage
                        )
                        if (message.text.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }

                    if (message.text.isNotBlank()) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = textColor
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (message.pinnedLocally) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Disematkan",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        if (message.transport == "BLUETOOTH") {
                            Icon(
                                imageVector = Icons.Filled.BluetoothConnected,
                                contentDescription = "Terkirim via Bluetooth P2P",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = formatTimeShort(message.createdAt?.toDate()),
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.68f)
                        )
                        if (isOwn) {
                            Icon(
                                imageVector = if (message.serverCleared) Icons.Filled.DoneAll else Icons.Filled.Done,
                                contentDescription = if (message.serverCleared) {
                                    "Tersimpan di penerima & dihapus dari server"
                                } else {
                                    "Sedang melewati relay server"
                                },
                                tint = if (message.serverCleared) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    textColor.copy(alpha = 0.65f)
                                },
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            // Emoji Reaction Pills
            if (message.reactions.isNotEmpty()) {
                val grouped = remember(message.reactions) {
                    message.reactions.values.groupingBy { it }.eachCount()
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    grouped.forEach { (emoji, count) ->
                        val reactedByMe = message.reactions[currentUserId] == emoji
                        Surface(
                            color = if (reactedByMe) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onReactionChipClick(emoji) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(text = emoji, fontSize = 13.sp)
                                if (count > 1) {
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = count.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompressedImageBubbleContent(
    messageId: String,
    base64Data: String,
    originalBytes: Long,
    compressedBytes: Long,
    tapToLoadImages: Boolean,
    onOpenImage: (Bitmap) -> Unit
) {
    val cacheKey = remember(messageId, base64Data) {
        if (messageId.isNotBlank()) messageId else base64Data.hashCode().toString()
    }
    var userRequestedLoad by remember(cacheKey) { mutableStateOf(!tapToLoadImages) }
    var bitmap by remember(cacheKey) { mutableStateOf(ImageMemoryCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, userRequestedLoad) {
        if (userRequestedLoad && bitmap == null) {
            bitmap = withContext(Dispatchers.Default) {
                ImageMemoryCache.decodeAndCache(cacheKey, base64Data)
            }
        }
    }

    val savedPct = if (originalBytes > 0L) {
        (((originalBytes - compressedBytes).coerceAtLeast(0L) * 100.0) / originalBytes).toInt()
    } else 0

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = "Gambar terkompresi WebP",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpenImage(loaded) }
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clickable { userRequestedLoad = true }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = "Muat gambar",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (userRequestedLoad) "Memuat gambar..." else "Tap untuk buka gambar",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "WebP ${formatBytes(compressedBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        Text(
            text = "WebP ${formatBytes(compressedBytes)} • Hemat $savedPct%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}



private fun formatTimeShort(date: Date?): String {
    if (date == null) return "Mengirim..."
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}
