package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ChatMessage
import com.example.data.model.Conversation
import com.example.data.model.UiState
import com.example.util.CompressedImageResult
import com.example.util.ImageMemoryCache
import com.example.util.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onBack: () -> Unit,
    onPickImageUri: (android.net.Uri) -> Unit,
    onClearPendingImage: () -> Unit,
    onSendMessage: (String) -> Unit,
    onDeleteMessage: (String) -> Unit,
    onAddMemberByHandle: (String) -> Unit,
    onLeaveGroup: () -> Unit,
    hasMoreOlderMessages: Boolean = false,
    isLoadingOlderMessages: Boolean = false,
    onLoadOlderMessages: () -> Unit = {},
    statusBanner: String? = null,
    onClearBanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var messageInput by remember { mutableStateOf("") }
    var showGroupInfoDialog by remember { mutableStateOf(false) }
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
        BackHandler(onBack = onBack)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                onPickImageUri(uri)
            }
        }
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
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
                    Column {
                        Text(
                            text = conversation.displayTitle(currentUserId),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = if (conversation.type == "GROUP") {
                            val codeSuffix = conversation.inviteCode?.let { " • Kode: $it" } ?: ""
                            "${conversation.memberUids.size} anggota$codeSuffix"
                        } else {
                            "Obrolan Langsung • Hemat Data"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (conversation.type == "GROUP") {
                        IconButton(
                            onClick = { showGroupInfoDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("group_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = "Info Grup"
                            )
                        }
                    }
                }
            )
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
                        val messages = messagesState.data
                        if (messages.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Group,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Belum ada pesan. Kirim pesan teks atau foto terkompresi!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                reverseLayout = true,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(messages, key = { it.id }) { msg ->
                                    MessageBubble(
                                        message = msg,
                                        isOwn = msg.senderId == currentUserId,
                                        showSenderName = conversation.type == "GROUP" && msg.senderId != currentUserId,
                                        tapToLoadImages = tapToLoadImages,
                                        onDelete = { onDeleteMessage(msg.id) },
                                        onOpenImage = { bmp ->
                                            fullscreenViewerData = bmp to msg
                                        }
                                    )
                                }
                                if (hasMoreOlderMessages || isLoadingOlderMessages) {
                                    item(key = "load_older_footer") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 6.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            OutlinedButton(
                                                onClick = onLoadOlderMessages,
                                                enabled = !isLoadingOlderMessages,
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .testTag("load_older_messages_button")
                                            ) {
                                                if (isLoadingOlderMessages) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text("Memuat riwayat...")
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.History,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Muat pesan lebih lama")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Pending Compressed Image Preview Banner
            if (isCompressingImage || pendingCompressedImage != null) {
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

            // Message Composer Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isCompressingImage && !isSendingMessage,
                        modifier = Modifier
                            .size(48.dp)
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
                        onValueChange = { messageInput = it },
                        placeholder = {
                            Text(
                                text = if (pendingCompressedImage != null) "Tambah keterangan foto..." else "Tulis pesan hemat kuota...",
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

                    IconButton(
                        onClick = {
                            val toSend = messageInput
                            messageInput = ""
                            onSendMessage(toSend)
                        },
                        enabled = canSend,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (canSend) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .testTag("send_message_button")
                    ) {
                        if (isSendingMessage) {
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

    if (showGroupInfoDialog) {
        GroupInfoDialog(
            conversation = conversation,
            currentUserId = currentUserId,
            onCopyCode = { code ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Kode Grup", code))
                Toast.makeText(context, "Kode undangan disalin", Toast.LENGTH_SHORT).show()
            },
            onAddMember = onAddMemberByHandle,
            onLeaveGroup = {
                showGroupInfoDialog = false
                onLeaveGroup()
            },
            onDismiss = { showGroupInfoDialog = false }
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
private fun MessageBubble(
    message: ChatMessage,
    isOwn: Boolean,
    showSenderName: Boolean,
    tapToLoadImages: Boolean,
    onDelete: () -> Unit,
    onOpenImage: (Bitmap) -> Unit
) {
    val alignment = if (isOwn) Alignment.CenterEnd else Alignment.CenterStart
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

    var showDeleteConfirm by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Surface(
            color = bubbleColor,
            shape = bubbleShape,
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clickable(enabled = isOwn) { showDeleteConfirm = true }
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (showSenderName) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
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

                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isOwn) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Ketuk gelembung untuk menghapus",
                            tint = textColor.copy(alpha = 0.55f),
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = formatTimeShort(message.createdAt?.toDate()),
                        style = MaterialTheme.typography.labelSmall,
                        color = textColor.copy(alpha = 0.68f)
                    )
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Hapus Pesan?") },
            text = { Text("Pesan ini akan dihapus dari obrolan.") },
            confirmButton = {
                Button(onClick = {
                    showDeleteConfirm = false
                    onDelete()
                }) {
                    Text("Hapus")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Batal")
                }
            }
        )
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
                    .height(175.dp)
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

@Composable
private fun GroupInfoDialog(
    conversation: Conversation,
    currentUserId: String,
    onCopyCode: (String) -> Unit,
    onAddMember: (String) -> Unit,
    onLeaveGroup: () -> Unit,
    onDismiss: () -> Unit
) {
    var memberHandle by remember { mutableStateOf("") }
    val isCreator = conversation.creatorId == currentUserId

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(conversation.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!conversation.description.isNullOrBlank()) {
                    Text(
                        text = conversation.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                conversation.inviteCode?.let { code ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Kode Undangan Grup",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text(
                                    text = code,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onCopyCode(code) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = "Salin kode undangan"
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Anggota (${conversation.memberUids.size}):",
                    style = MaterialTheme.typography.titleSmall
                )
                conversation.memberUids.take(8).forEach { uid ->
                    val name = conversation.memberNames[uid] ?: uid.take(8)
                    val roleSuffix = if (uid == conversation.creatorId) " (Admin)" else ""
                    Text(
                        text = "• $name$roleSuffix",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                if (isCreator) {
                    OutlinedTextField(
                        value = memberHandle,
                        onValueChange = { memberHandle = it },
                        label = { Text("Tambah anggota via Exynos ID") },
                        placeholder = { Text("exy_xxxxxxxx") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onAddMember(memberHandle)
                            memberHandle = ""
                        },
                        enabled = memberHandle.trim().length >= 4,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tambah ke Grup")
                    }
                } else {
                    OutlinedButton(
                        onClick = onLeaveGroup,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Keluar dari Grup")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        }
    )
}

private fun formatTimeShort(date: Date?): String {
    if (date == null) return "Mengirim..."
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}
