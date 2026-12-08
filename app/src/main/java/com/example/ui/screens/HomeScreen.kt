package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DataSaverOff
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.PendingCallAction
import com.example.R
import com.example.bluetooth.BluetoothConnectionState
import com.example.data.model.Conversation
import com.example.data.model.FounderRegistry
import com.example.data.model.TransportMode
import com.example.data.model.UiState
import com.example.data.model.isFounderEmail
import com.example.data.repository.ChatRepository
import com.example.ui.auth.signOut
import com.example.ui.components.VerifiedBadge
import com.example.ui.viewmodel.ExynosViewModel
import com.example.util.formatBytes
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ChatFilter(val label: String) {
    ALL("Semua"),
    DIRECT("Pribadi"),
    GROUP("Grup"),
    BLUETOOTH("Bluetooth")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExynosHomeScreen(
    viewModel: ExynosViewModel,
    initialConversationId: String?,
    pendingCallAction: PendingCallAction? = null,
    onConsumeCallAction: () -> Unit = {},
    appScope: CoroutineScope
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isFounder = remember(userProfile?.email) {
        userProfile?.isFounder == true || isFounderEmail(Firebase.auth.currentUser?.email)
    }
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val pendingCompressedImage by viewModel.pendingCompressedImage.collectAsStateWithLifecycle()
    val isCompressingImage by viewModel.isCompressingImage.collectAsStateWithLifecycle()
    val isSendingMessage by viewModel.isSendingMessage.collectAsStateWithLifecycle()
    val serverLoadMetrics by viewModel.serverLoadMetrics.collectAsStateWithLifecycle()
    val relayClearedLocalCount by viewModel.relayClearedLocalCount.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val effectiveEndpointConfig by viewModel.effectiveEndpointConfig.collectAsStateWithLifecycle()
    val cloudflareConnectedRooms by viewModel.cloudflareConnectedRooms.collectAsStateWithLifecycle()
    val adminHealthTestStatus by viewModel.adminHealthTestStatus.collectAsStateWithLifecycle()
    val isTestingAdminEndpoint by viewModel.isTestingAdminEndpoint.collectAsStateWithLifecycle()

    val transportMode by viewModel.transportMode.collectAsStateWithLifecycle()
    val replyingTo by viewModel.replyingTo.collectAsStateWithLifecycle()
    val chatSearchQuery by viewModel.chatSearchQuery.collectAsStateWithLifecycle()
    val inChatSearchQuery by viewModel.inChatSearchQuery.collectAsStateWithLifecycle()
    val bluetoothPeerTyping by viewModel.bluetoothPeerTyping.collectAsStateWithLifecycle()

    val btConnectionState by viewModel.bluetoothConnectionState.collectAsStateWithLifecycle()
    val btSupported by viewModel.bluetoothSupported.collectAsStateWithLifecycle()
    val btEnabled by viewModel.bluetoothEnabled.collectAsStateWithLifecycle()
    val isBtScanning by viewModel.isBluetoothScanning.collectAsStateWithLifecycle()
    val pairedBtDevices by viewModel.pairedBluetoothDevices.collectAsStateWithLifecycle()
    val discoveredBtDevices by viewModel.discoveredBluetoothDevices.collectAsStateWithLifecycle()

    val callUiState by viewModel.callUiState.collectAsStateWithLifecycle()
    val liveKitRoom by viewModel.liveKitRoom.collectAsStateWithLifecycle()
    val activeCallsByConvId by viewModel.activeCallsByConvId.collectAsStateWithLifecycle()
    val incomingRingingCall by viewModel.incomingRingingCall.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var chatFilter by rememberSaveable { mutableStateOf(ChatFilter.ALL) }
    var showFabMenu by remember { mutableStateOf(false) }
    var showDirectChatDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var showJoinGroupDialog by remember { mutableStateOf(false) }
    var showBluetoothSheet by remember { mutableStateOf(false) }
    var showAdminConfigSheet by remember { mutableStateOf(false) }

    LaunchedEffect(initialConversationId) {
        if (!initialConversationId.isNullOrBlank()) {
            viewModel.selectConversation(initialConversationId)
        }
    }

    LaunchedEffect(pendingCallAction) {
        val action = pendingCallAction ?: return@LaunchedEffect
        viewModel.answerIncomingCallById(action.conversationId, action.withVideo)
        onConsumeCallAction()
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val conversationsList = (conversationsState as? UiState.Success)?.data.orEmpty()
    val activeConversation = conversationsList.firstOrNull { it.id == activeConversationId }

    val knownContacts = remember(conversationsList, viewModel.currentUserId) {
        buildMap {
            conversationsList.forEach { conv ->
                if (conv.type != "BLUETOOTH") {
                    conv.memberNames.forEach { (uid, name) ->
                        if (uid != viewModel.currentUserId && name.isNotBlank()) {
                            put(uid, name)
                        }
                    }
                }
            }
        }
    }

    val filteredConversations = remember(conversationsList, chatFilter, chatSearchQuery, viewModel.currentUserId) {
        val byType = when (chatFilter) {
            ChatFilter.ALL -> conversationsList
            ChatFilter.GROUP -> conversationsList.filter { it.type == "GROUP" }
            ChatFilter.DIRECT -> conversationsList.filter { it.type == "DIRECT" }
            ChatFilter.BLUETOOTH -> conversationsList.filter { it.type == "BLUETOOTH" }
        }
        val q = chatSearchQuery.trim().lowercase()
        if (q.isEmpty()) byType
        else byType.filter { conv ->
            conv.displayTitle(viewModel.currentUserId).lowercase().contains(q) ||
                conv.lastMessageText.lowercase().contains(q)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpandedLayout = maxWidth >= 600.dp

            if (!isExpandedLayout && activeConversation != null) {
                ChatRoomScreen(
                    conversation = activeConversation,
                    currentUserId = viewModel.currentUserId,
                    messagesState = activeMessagesState,
                    pendingCompressedImage = pendingCompressedImage,
                    isCompressingImage = isCompressingImage,
                    isSendingMessage = isSendingMessage,
                    tapToLoadImages = settings.tapToLoadImages,
                    showBackButton = true,
                    transportMode = transportMode,
                    replyingTo = replyingTo,
                    inChatSearchQuery = inChatSearchQuery,
                    bluetoothPeerTyping = bluetoothPeerTyping,
                    onBack = { viewModel.selectConversation(null) },
                    onPickImageUri = { uri -> viewModel.prepareCompressedImage(uri) },
                    onClearPendingImage = { viewModel.clearPendingImage() },
                    onSendMessage = { text -> viewModel.sendMessage(activeConversation.id, text) },
                    onReplyMessage = viewModel::setReplyTarget,
                    onClearReply = viewModel::clearReplyTarget,
                    onToggleReaction = { msg, emoji ->
                        viewModel.toggleReaction(activeConversation.id, msg, emoji)
                    },
                    onTogglePinMessage = { msgId ->
                        viewModel.togglePinMessage(activeConversation.id, msgId)
                    },
                    onDeleteMessage = { msgId, forEveryone ->
                        viewModel.deleteMessage(activeConversation.id, msgId, forEveryone)
                    },
                    onClearChatHistory = { forEveryone ->
                        viewModel.clearChatHistory(activeConversation.id, forEveryone)
                    },
                    onDeleteConversation = {
                        viewModel.deleteConversationCompletely(activeConversation.id) {
                            viewModel.selectConversation(null)
                        }
                    },
                    onInChatSearchChanged = viewModel::setInChatSearchQuery,
                    onTypingChanged = viewModel::sendBluetoothTyping,
                    onOpenBluetoothSheet = { showBluetoothSheet = true },
                    onAddMemberByHandle = { handle -> viewModel.addMemberToGroup(activeConversation.id, handle) },
                    onUpdateGroupInfo = { title, desc ->
                        viewModel.updateGroupInfo(activeConversation.id, title, desc)
                    },
                    onRegenerateGroupInviteCode = {
                        viewModel.regenerateGroupInviteCode(activeConversation.id)
                    },
                    onSetOnlyAdminsCanPost = { enabled ->
                        viewModel.setOnlyAdminsCanPost(activeConversation.id, enabled)
                    },
                    onToggleGroupAdmin = { targetUid, makeAdmin ->
                        viewModel.toggleGroupAdmin(activeConversation.id, targetUid, makeAdmin)
                    },
                    onToggleMuteMember = { targetUid, mute ->
                        viewModel.toggleMuteMember(activeConversation.id, targetUid, mute)
                    },
                    onKickMember = { targetUid, wipeMessages ->
                        viewModel.kickMember(activeConversation.id, targetUid, wipeMessages)
                    },
                    onBanMember = { targetUid ->
                        viewModel.banMember(activeConversation.id, targetUid)
                    },
                    onUnbanMember = { targetUid ->
                        viewModel.unbanMember(activeConversation.id, targetUid)
                    },
                    onLeaveGroup = { wipeMyMessages ->
                        viewModel.leaveGroup(activeConversation.id, wipeMyMessages) {
                            viewModel.selectConversation(null)
                        }
                    },
                    activeCall = activeCallsByConvId[activeConversation.id],
                    isCurrentUserInThisCall = callUiState.isInCall && callUiState.conversationId == activeConversation.id,
                    onStartCall = { withVideo ->
                        viewModel.startOrJoinCall(activeConversation, withVideo)
                    },
                    onOpenOngoingCall = { viewModel.setCallMinimized(false) },
                    statusBanner = statusBanner,
                    onClearBanner = viewModel::clearBanner
                )
            } else {
            Row(modifier = Modifier.fillMaxSize()) {
                if (isExpandedLayout) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        NavigationRailItem(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 0) Icons.AutoMirrored.Filled.Chat else Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = stringResource(R.string.tab_chats)
                                )
                            },
                            label = { Text(stringResource(R.string.tab_chats)) },
                            modifier = Modifier.testTag("nav_rail_chats")
                        )
                        NavigationRailItem(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 1) Icons.Filled.DataSaverOn else Icons.Outlined.DataSaverOff,
                                    contentDescription = stringResource(R.string.tab_data_saver)
                                )
                            },
                            label = { Text(stringResource(R.string.tab_data_saver)) },
                            modifier = Modifier.testTag("nav_rail_data_saver")
                        )
                        NavigationRailItem(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            icon = {
                                Icon(
                                    imageVector = if (selectedTab == 2) Icons.Filled.Person else Icons.Outlined.PersonOutline,
                                    contentDescription = stringResource(R.string.tab_profile)
                                )
                            },
                            label = { Text(stringResource(R.string.tab_profile)) },
                            modifier = Modifier.testTag("nav_rail_profile")
                        )
                    }
                    VerticalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                }

                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.Bolt,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = when (selectedTab) {
                                                    0 -> stringResource(R.string.app_name)
                                                    1 -> stringResource(R.string.tab_data_saver)
                                                    else -> stringResource(R.string.tab_profile)
                                                },
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            if (isFounder) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                VerifiedBadge(size = 18.dp)
                                            }
                                        }
                                        Text(
                                            text = when {
                                                selectedTab == 2 && isFounder -> "Founder & CEO (@gwceonih) • Centang Biru Aktif"
                                                selectedTab == 2 -> userProfile?.atUsername ?: "Profil Telegram • Tanpa Foto"
                                                transportMode == TransportMode.BLUETOOTH_P2P -> "Mode Bluetooth P2P Aktif"
                                                effectiveEndpointConfig.isCloudflareConfigured -> "Cloudflare Relay • $cloudflareConnectedRooms Room"
                                                else -> "Relay Penengah • Tanpa Batas"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (transportMode == TransportMode.BLUETOOTH_P2P) {
                                                MaterialTheme.colorScheme.secondary
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            }
                                        )
                                    }
                                }
                            },
                            actions = {
                                BluetoothStatusPill(
                                    connectionState = btConnectionState,
                                    transportMode = transportMode,
                                    onClick = { showBluetoothSheet = true }
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .padding(end = 10.dp)
                                        .clip(RoundedCornerShape(50))
                                        .clickable { selectedTab = 1 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DataSaverOn,
                                            contentDescription = "Kuota dihemat",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = formatBytes(settings.savedBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!isExpandedLayout) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = {
                                        Icon(
                                            imageVector = if (selectedTab == 0) Icons.AutoMirrored.Filled.Chat else Icons.Outlined.ChatBubbleOutline,
                                            contentDescription = stringResource(R.string.tab_chats)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_chats)) },
                                    modifier = Modifier.testTag("nav_bar_chats")
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = {
                                        Icon(
                                            imageVector = if (selectedTab == 1) Icons.Filled.DataSaverOn else Icons.Outlined.DataSaverOff,
                                            contentDescription = stringResource(R.string.tab_data_saver)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_data_saver)) },
                                    modifier = Modifier.testTag("nav_bar_data_saver")
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = {
                                        Icon(
                                            imageVector = if (selectedTab == 2) Icons.Filled.Person else Icons.Outlined.PersonOutline,
                                            contentDescription = stringResource(R.string.tab_profile)
                                        )
                                    },
                                    label = { Text(stringResource(R.string.tab_profile)) },
                                    modifier = Modifier.testTag("nav_bar_profile")
                                )
                            }
                        }
                    },
                    floatingActionButton = {
                        if (selectedTab == 0) {
                            Box {
                                FloatingActionButton(
                                    onClick = { showFabMenu = true },
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.testTag("new_chat_fab")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Buat obrolan atau grup"
                                    )
                                }
                                DropdownMenu(
                                    expanded = showFabMenu,
                                    onDismissRequest = { showFabMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Mode Bluetooth P2P (Offline)") },
                                        leadingIcon = { Icon(Icons.Filled.BluetoothConnected, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showBluetoothSheet = true
                                        },
                                        modifier = Modifier.testTag("menu_bluetooth_p2p")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Chat Baru (@username / ID)") },
                                        leadingIcon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showDirectChatDialog = true
                                        },
                                        modifier = Modifier.testTag("menu_direct_chat")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Buat Grup Baru") },
                                        leadingIcon = { Icon(Icons.Filled.GroupAdd, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showCreateGroupDialog = true
                                        },
                                        modifier = Modifier.testTag("menu_create_group")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Gabung Grup via Kode") },
                                        leadingIcon = { Icon(Icons.Filled.VpnKey, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showJoinGroupDialog = true
                                        },
                                        modifier = Modifier.testTag("menu_join_group")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        label = "tabTransition"
                    ) { tab ->
                        when (tab) {
                            1 -> {
                                DataSaverSettingsScreen(
                                    userProfile = userProfile,
                                    isFounder = isFounder,
                                    fallbackHandle = "exy_${viewModel.currentUserId.filter { it.isLetterOrDigit() }.lowercase().take(8)}",
                                    settings = settings,
                                    serverLoadMetrics = serverLoadMetrics.copy(
                                        relayClearedCount = maxOf(
                                            serverLoadMetrics.relayClearedCount,
                                            relayClearedLocalCount.toLong()
                                        )
                                    ),
                                    effectiveConfig = effectiveEndpointConfig,
                                    connectedRoomsCount = cloudflareConnectedRooms,
                                    onOpenAdminPanel = {
                                        viewModel.clearAdminTestStatus()
                                        showAdminConfigSheet = true
                                    },
                                    onPresetSelected = viewModel::setCompressionPreset,
                                    onTapToLoadChanged = viewModel::setTapToLoadImages,
                                    onLowServerLoadChanged = viewModel::setLowServerLoadMode,
                                    onNotificationsChanged = viewModel::setNotificationsEnabled,
                                    onRefreshFcmToken = viewModel::refreshFcmToken,
                                    onSignOut = {
                                        viewModel.selectConversation(null)
                                        signOut(credentialManager, appScope)
                                    }
                                )
                            }
                            2 -> {
                                val firebaseUser = remember { Firebase.auth.currentUser }
                                ProfileScreen(
                                    userProfile = userProfile,
                                    isFounder = isFounder,
                                    fallbackHandle = "exy_${viewModel.currentUserId.filter { it.isLetterOrDigit() }.lowercase().take(8)}",
                                    fallbackEmail = firebaseUser?.email,
                                    fallbackName = firebaseUser?.displayName,
                                    settings = settings,
                                    effectiveConfig = effectiveEndpointConfig,
                                    conversationCount = conversationsList.size,
                                    isSavingProfile = isSavingProfile,
                                    onToggleShowEmail = viewModel::setShowEmail,
                                    onSaveProfile = { displayName, username, bio, showEmail, onDone ->
                                        viewModel.saveTelegramProfile(
                                            displayName = displayName,
                                            username = username,
                                            bio = bio,
                                            showEmail = showEmail,
                                            onSuccess = onDone
                                        )
                                    },
                                    onOpenAdminPanel = {
                                        viewModel.clearAdminTestStatus()
                                        showAdminConfigSheet = true
                                    },
                                    onSignOut = {
                                        viewModel.selectConversation(null)
                                        signOut(credentialManager, appScope)
                                    }
                                )
                            }
                            else -> {
                                Row(modifier = Modifier.fillMaxSize()) {
                                    ConversationListPane(
                                        conversationsState = conversationsState,
                                        filteredConversations = filteredConversations,
                                        currentUserId = viewModel.currentUserId,
                                        selectedConversationId = activeConversationId,
                                        chatFilter = chatFilter,
                                        searchQuery = chatSearchQuery,
                                        bluetoothConnectionState = btConnectionState,
                                        onSearchQueryChanged = viewModel::setChatSearchQuery,
                                        onFilterChanged = { chatFilter = it },
                                        onOpenBluetoothSheet = { showBluetoothSheet = true },
                                        onConversationClicked = { conv -> viewModel.selectConversation(conv.id) },
                                        modifier = Modifier
                                            .weight(if (isExpandedLayout) 0.42f else 1f)
                                            .fillMaxHeight()
                                    )

                                    if (isExpandedLayout) {
                                        VerticalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                                        Box(
                                            modifier = Modifier
                                                .weight(0.58f)
                                                .fillMaxHeight()
                                        ) {
                                            if (activeConversation != null) {
                                                ChatRoomScreen(
                                                    conversation = activeConversation,
                                                    currentUserId = viewModel.currentUserId,
                                                    messagesState = activeMessagesState,
                                                    pendingCompressedImage = pendingCompressedImage,
                                                    isCompressingImage = isCompressingImage,
                                                    isSendingMessage = isSendingMessage,
                                                    tapToLoadImages = settings.tapToLoadImages,
                                                    showBackButton = false,
                                                    transportMode = transportMode,
                                                    replyingTo = replyingTo,
                                                    inChatSearchQuery = inChatSearchQuery,
                                                    bluetoothPeerTyping = bluetoothPeerTyping,
                                                    onBack = { viewModel.selectConversation(null) },
                                                    onPickImageUri = { uri -> viewModel.prepareCompressedImage(uri) },
                                                    onClearPendingImage = { viewModel.clearPendingImage() },
                                                    onSendMessage = { text -> viewModel.sendMessage(activeConversation.id, text) },
                                                    onReplyMessage = viewModel::setReplyTarget,
                                                    onClearReply = viewModel::clearReplyTarget,
                                                    onToggleReaction = { msg, emoji ->
                                                        viewModel.toggleReaction(activeConversation.id, msg, emoji)
                                                    },
                                                    onTogglePinMessage = { msgId ->
                                                        viewModel.togglePinMessage(activeConversation.id, msgId)
                                                    },
                                                    onDeleteMessage = { msgId, forEveryone ->
                                                        viewModel.deleteMessage(activeConversation.id, msgId, forEveryone)
                                                    },
                                                    onClearChatHistory = { forEveryone ->
                                                        viewModel.clearChatHistory(activeConversation.id, forEveryone)
                                                    },
                                                    onDeleteConversation = {
                                                        viewModel.deleteConversationCompletely(activeConversation.id) {
                                                            viewModel.selectConversation(null)
                                                        }
                                                    },
                                                    onInChatSearchChanged = viewModel::setInChatSearchQuery,
                                                    onTypingChanged = viewModel::sendBluetoothTyping,
                                                    onOpenBluetoothSheet = { showBluetoothSheet = true },
                                                    onAddMemberByHandle = { handle -> viewModel.addMemberToGroup(activeConversation.id, handle) },
                                                    onUpdateGroupInfo = { title, desc ->
                                                        viewModel.updateGroupInfo(activeConversation.id, title, desc)
                                                    },
                                                    onRegenerateGroupInviteCode = {
                                                        viewModel.regenerateGroupInviteCode(activeConversation.id)
                                                    },
                                                    onSetOnlyAdminsCanPost = { enabled ->
                                                        viewModel.setOnlyAdminsCanPost(activeConversation.id, enabled)
                                                    },
                                                    onToggleGroupAdmin = { targetUid, makeAdmin ->
                                                        viewModel.toggleGroupAdmin(activeConversation.id, targetUid, makeAdmin)
                                                    },
                                                    onToggleMuteMember = { targetUid, mute ->
                                                        viewModel.toggleMuteMember(activeConversation.id, targetUid, mute)
                                                    },
                                                    onKickMember = { targetUid, wipeMessages ->
                                                        viewModel.kickMember(activeConversation.id, targetUid, wipeMessages)
                                                    },
                                                    onBanMember = { targetUid ->
                                                        viewModel.banMember(activeConversation.id, targetUid)
                                                    },
                                                    onUnbanMember = { targetUid ->
                                                        viewModel.unbanMember(activeConversation.id, targetUid)
                                                    },
                                                    onLeaveGroup = { wipeMyMessages ->
                                                        viewModel.leaveGroup(activeConversation.id, wipeMyMessages) {
                                                            viewModel.selectConversation(null)
                                                        }
                                                    },
                                                    activeCall = activeCallsByConvId[activeConversation.id],
                                                    isCurrentUserInThisCall = callUiState.isInCall && callUiState.conversationId == activeConversation.id,
                                                    onStartCall = { withVideo ->
                                                        viewModel.startOrJoinCall(activeConversation, withVideo)
                                                    },
                                                    onOpenOngoingCall = { viewModel.setCallMinimized(false) }
                                                )
                                            } else {
                                                Column(
                                                    modifier = Modifier
                                                        .align(Alignment.Center)
                                                        .padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                                        modifier = Modifier.size(56.dp)
                                                    )
                                                    Spacer(modifier = Modifier.height(10.dp))
                                                    Text(
                                                        text = "Pilih obrolan, grup, atau sambungkan Bluetooth",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
            }
        }

        // Persistent Minimized Call Banner
        MinimizedCallBanner(
            callState = callUiState,
            onExpand = { viewModel.setCallMinimized(false) },
            onToggleMic = viewModel::toggleCallMicrophone,
            onHangUp = viewModel::leaveActiveCall,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Incoming Call / Group Meet Ring Overlay
        IncomingCallOverlay(
            incomingCall = incomingRingingCall,
            onAcceptVoice = { session -> viewModel.answerIncomingCall(session, withVideo = false) },
            onAcceptVideo = { session -> viewModel.answerIncomingCall(session, withVideo = true) },
            onDecline = { session -> viewModel.declineIncomingCall(session.conversationId) },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // Fullscreen LiveKit Call Stage
        LiveKitCallScreen(
            callState = callUiState,
            room = liveKitRoom,
            onMinimize = { viewModel.setCallMinimized(true) },
            onToggleMic = viewModel::toggleCallMicrophone,
            onToggleCamera = viewModel::toggleCallCamera,
            onSwitchCamera = viewModel::switchCallCamera,
            onToggleSpeaker = viewModel::toggleCallSpeaker,
            onHangUp = viewModel::leaveActiveCall
        )
    }
    }

    if (showBluetoothSheet) {
        BluetoothSheet(
            bluetoothManager = viewModel.bluetoothManager,
            connectionState = btConnectionState,
            bluetoothSupported = btSupported,
            bluetoothEnabled = btEnabled,
            isScanning = isBtScanning,
            pairedDevices = pairedBtDevices,
            discoveredDevices = discoveredBtDevices,
            transportMode = transportMode,
            onSelectTransportMode = viewModel::setTransportMode,
            onPermissionsGranted = viewModel::onBluetoothPermissionsGranted,
            onStartScan = viewModel::startBluetoothDiscovery,
            onStopScan = viewModel::stopBluetoothDiscovery,
            onRefreshPaired = viewModel::refreshBluetoothDevices,
            onConnectDevice = viewModel::connectBluetoothDevice,
            onOpenBluetoothChat = { addr ->
                showBluetoothSheet = false
                viewModel.selectConversation(ChatRepository.btConversationId(addr))
            },
            onDisconnect = viewModel::disconnectBluetooth,
            onDismiss = { showBluetoothSheet = false }
        )
    }

    if (showDirectChatDialog) {
        NewDirectChatDialog(
            onDismiss = { showDirectChatDialog = false },
            onConfirm = { handle ->
                showDirectChatDialog = false
                viewModel.startDirectChat(handle) { convId ->
                    viewModel.selectConversation(convId)
                }
            }
        )
    }

    if (showCreateGroupDialog) {
        CreateGroupDialog(
            knownContacts = knownContacts,
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { title, desc, handles, picked ->
                showCreateGroupDialog = false
                viewModel.createGroup(title, desc, handles, picked) { groupId ->
                    viewModel.selectConversation(groupId)
                }
            }
        )
    }

    if (showJoinGroupDialog) {
        JoinGroupDialog(
            onDismiss = { showJoinGroupDialog = false },
            onConfirm = { code ->
                showJoinGroupDialog = false
                viewModel.joinGroupByInviteCode(code) { groupId ->
                    viewModel.selectConversation(groupId)
                }
            }
        )
    }

    if (showAdminConfigSheet) {
        AdminConfigSheet(
            settings = settings,
            effectiveConfig = effectiveEndpointConfig,
            connectedRoomsCount = cloudflareConnectedRooms,
            healthTestStatus = adminHealthTestStatus,
            isTestingEndpoint = isTestingAdminEndpoint,
            isFounder = isFounder,
            userEmail = userProfile?.email ?: Firebase.auth.currentUser?.email,
            onTestCloudflareHealth = viewModel::testCloudflareHealth,
            onSaveConfig = viewModel::saveAdminEndpointConfig,
            onResetToEnv = viewModel::resetAdminEndpointConfig,
            onDismiss = {
                viewModel.clearAdminTestStatus()
                showAdminConfigSheet = false
            }
        )
    }
}

@Composable
private fun BluetoothStatusPill(
    connectionState: BluetoothConnectionState,
    transportMode: TransportMode,
    onClick: () -> Unit
) {
    val isConnected = connectionState is BluetoothConnectionState.Connected
    val pulseTransition = rememberInfiniteTransition(label = "bt_pill_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isConnected) 1.06f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val pillColor by animateColorAsState(
        targetValue = if (isConnected || transportMode == TransportMode.BLUETOOTH_P2P) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        label = "pillColor"
    )

    Surface(
        color = pillColor,
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
            }
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag("bluetooth_status_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isConnected) Icons.Filled.BluetoothConnected else Icons.Filled.Bluetooth,
                contentDescription = "Mode Bluetooth",
                tint = if (isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = if (isConnected) "BT P2P" else "BT",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ConversationListPane(
    conversationsState: UiState<List<Conversation>>,
    filteredConversations: List<Conversation>,
    currentUserId: String,
    selectedConversationId: String?,
    chatFilter: ChatFilter,
    searchQuery: String,
    bluetoothConnectionState: BluetoothConnectionState,
    onSearchQueryChanged: (String) -> Unit,
    onFilterChanged: (ChatFilter) -> Unit,
    onOpenBluetoothSheet: () -> Unit,
    onConversationClicked: (Conversation) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        // Connected Bluetooth Quick Banner
        AnimatedVisibility(
            visible = bluetoothConnectionState is BluetoothConnectionState.Connected,
            enter = expandVertically(spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            val btConnected = bluetoothConnectionState as? BluetoothConnectionState.Connected
            if (btConnected != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenBluetoothSheet() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BluetoothConnected,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mode Bluetooth Otomatis Aktif",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Tersambung ke ${btConnected.peerDisplayName} • Ketuk untuk atur",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        }

        // Conversation Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChanged,
            placeholder = { Text("Cari chat, grup, atau pesan...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChanged("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Bersihkan pencarian")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag("conversation_search_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChatFilter.entries.forEach { filter ->
                FilterChip(
                    selected = chatFilter == filter,
                    onClick = { onFilterChanged(filter) },
                    label = { Text(filter.label) },
                    modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when (conversationsState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                is UiState.Error -> {
                    Text(
                        text = conversationsState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                    )
                }
                is UiState.Success -> {
                    if (filteredConversations.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_auth_hero_1796440937913),
                                contentDescription = "Belum ada obrolan",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = if (searchQuery.isNotBlank()) "Tidak ada obrolan cocok" else "Belum ada obrolan",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Ketuk + untuk chat teman via @username, buat grup, atau ketuk BT di atas untuk ngobrol offline via Bluetooth.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(filteredConversations, key = { it.id }) { conv ->
                                ConversationCard(
                                    conversation = conv,
                                    currentUserId = currentUserId,
                                    isSelected = conv.id == selectedConversationId,
                                    onClick = { onConversationClicked(conv) },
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
        }
    }
}

@Composable
private fun ConversationCard(
    conversation: Conversation,
    currentUserId: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGroup = conversation.type == "GROUP"
    val isBluetooth = conversation.type == "BLUETOOTH"
    val isPartnerVerified = remember(conversation, currentUserId) {
        val partnerUid = conversation.memberUids.firstOrNull { it != currentUserId }
        val partnerName = conversation.memberNames[partnerUid] ?: conversation.title
        FounderRegistry.isVerified(
            uid = partnerUid,
            handle = partnerName,
            name = partnerName
        ) || (partnerUid != null && partnerUid == FounderRegistry.founderUid) ||
        conversation.memberNames.values.any { it.contains("gwceonih", ignoreCase = true) }
    }
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("conversation_card_${conversation.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = when {
                    isBluetooth -> MaterialTheme.colorScheme.secondaryContainer
                    isGroup -> MaterialTheme.colorScheme.secondaryContainer
                    else -> MaterialTheme.colorScheme.primaryContainer
                },
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when {
                            isBluetooth -> Icons.Filled.BluetoothConnected
                            isGroup -> Icons.Filled.Group
                            else -> Icons.Filled.Person
                        },
                        contentDescription = when {
                            isBluetooth -> "Obrolan Bluetooth"
                            isGroup -> "Grup"
                            else -> "Obrolan langsung"
                        },
                        tint = when {
                            isBluetooth || isGroup -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = conversation.displayTitle(currentUserId),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isPartnerVerified) {
                            Spacer(modifier = Modifier.width(4.dp))
                            VerifiedBadge(size = 15.dp)
                        }
                        if (isBluetooth) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(
                                    text = "BT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatConversationTime(conversation.lastMessageAt?.toDate()),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (conversation.unreadCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = conversation.lastMessageText.ifBlank { "Ketuk untuk mulai mengobrol" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (conversation.unreadCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = CircleShape
                        ) {
                            Text(
                                text = if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatConversationTime(date: Date?): String {
    if (date == null) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}
