package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import com.example.R
import com.example.data.model.Conversation
import com.example.data.model.UiState
import com.example.ui.auth.signOut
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
    GROUP("Grup"),
    DIRECT("Pribadi")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExynosHomeScreen(
    viewModel: ExynosViewModel,
    initialConversationId: String?,
    appScope: CoroutineScope
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val conversationsState by viewModel.conversationsState.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val activeMessagesState by viewModel.activeMessagesState.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val pendingCompressedImage by viewModel.pendingCompressedImage.collectAsStateWithLifecycle()
    val isCompressingImage by viewModel.isCompressingImage.collectAsStateWithLifecycle()
    val isSendingMessage by viewModel.isSendingMessage.collectAsStateWithLifecycle()
    val hasMoreOlderMessages by viewModel.hasMoreOlderMessages.collectAsStateWithLifecycle()
    val isLoadingOlderMessages by viewModel.isLoadingOlderMessages.collectAsStateWithLifecycle()
    val serverLoadMetrics by viewModel.serverLoadMetrics.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var chatFilter by rememberSaveable { mutableStateOf(ChatFilter.ALL) }
    var showFabMenu by remember { mutableStateOf(false) }
    var showDirectChatDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var showJoinGroupDialog by remember { mutableStateOf(false) }

    LaunchedEffect(initialConversationId) {
        if (!initialConversationId.isNullOrBlank()) {
            viewModel.selectConversation(initialConversationId)
        }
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
                conv.memberNames.forEach { (uid, name) ->
                    if (uid != viewModel.currentUserId && name.isNotBlank()) {
                        put(uid, name)
                    }
                }
            }
        }
    }

    val filteredConversations = remember(conversationsList, chatFilter) {
        when (chatFilter) {
            ChatFilter.ALL -> conversationsList
            ChatFilter.GROUP -> conversationsList.filter { it.type == "GROUP" }
            ChatFilter.DIRECT -> conversationsList.filter { it.type == "DIRECT" }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= 600.dp

        // On compact screens, opening a chat room displays ChatRoomScreen full-screen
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
                onBack = { viewModel.selectConversation(null) },
                onPickImageUri = { uri -> viewModel.prepareCompressedImage(uri) },
                onClearPendingImage = { viewModel.clearPendingImage() },
                onSendMessage = { text -> viewModel.sendMessage(activeConversation.id, text) },
                onDeleteMessage = { msgId -> viewModel.deleteMessage(activeConversation.id, msgId) },
                onAddMemberByHandle = { handle -> viewModel.addMemberToGroup(activeConversation.id, handle) },
                onLeaveGroup = {
                    viewModel.leaveGroup(activeConversation.id) {
                        viewModel.selectConversation(null)
                    }
                },
                hasMoreOlderMessages = hasMoreOlderMessages,
                isLoadingOlderMessages = isLoadingOlderMessages,
                onLoadOlderMessages = viewModel::loadOlderMessages,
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
                                        Text(
                                            text = when (selectedTab) {
                                                0 -> stringResource(R.string.app_name)
                                                1 -> stringResource(R.string.tab_data_saver)
                                                else -> stringResource(R.string.tab_profile)
                                            },
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                        Text(
                                            text = if (selectedTab == 2) {
                                                userProfile?.atUsername ?: "Profil Telegram • Tanpa Foto"
                                            } else {
                                                settings.compressionPreset.title
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                }
                            },
                            actions = {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .padding(end = 12.dp)
                                        .clickable { selectedTab = 1 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DataSaverOn,
                                            contentDescription = "Kuota dihemat",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Hemat ${formatBytes(settings.savedBytes)}",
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
                                        text = { Text("Buat Grup Baru") },
                                        leadingIcon = { Icon(Icons.Filled.GroupAdd, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showCreateGroupDialog = true
                                        },
                                        modifier = Modifier.testTag("menu_create_group")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Chat Baru (Exynos ID)") },
                                        leadingIcon = { Icon(Icons.Filled.PersonAdd, contentDescription = null) },
                                        onClick = {
                                            showFabMenu = false
                                            showDirectChatDialog = true
                                        },
                                        modifier = Modifier.testTag("menu_direct_chat")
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
                    if (selectedTab == 1) {
                        DataSaverSettingsScreen(
                            userProfile = userProfile,
                            fallbackHandle = "exy_${viewModel.currentUserId.filter { it.isLetterOrDigit() }.lowercase().take(8)}",
                            settings = settings,
                            serverLoadMetrics = serverLoadMetrics,
                            onPresetSelected = viewModel::setCompressionPreset,
                            onTapToLoadChanged = viewModel::setTapToLoadImages,
                            onLowServerLoadChanged = viewModel::setLowServerLoadMode,
                            onNotificationsChanged = viewModel::setNotificationsEnabled,
                            onRefreshFcmToken = viewModel::refreshFcmToken,
                            onSignOut = {
                                viewModel.selectConversation(null)
                                signOut(credentialManager, appScope)
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else if (selectedTab == 2) {
                        val firebaseUser = remember { Firebase.auth.currentUser }
                        ProfileScreen(
                            userProfile = userProfile,
                            fallbackHandle = "exy_${viewModel.currentUserId.filter { it.isLetterOrDigit() }.lowercase().take(8)}",
                            fallbackEmail = firebaseUser?.email,
                            fallbackName = firebaseUser?.displayName,
                            settings = settings,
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
                            onSignOut = {
                                viewModel.selectConversation(null)
                                signOut(credentialManager, appScope)
                            },
                            modifier = Modifier.padding(innerPadding)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            ConversationListPane(
                                conversationsState = conversationsState,
                                filteredConversations = filteredConversations,
                                currentUserId = viewModel.currentUserId,
                                selectedConversationId = activeConversationId,
                                chatFilter = chatFilter,
                                onFilterChanged = { chatFilter = it },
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
                                            onBack = { viewModel.selectConversation(null) },
                                            onPickImageUri = { uri -> viewModel.prepareCompressedImage(uri) },
                                            onClearPendingImage = { viewModel.clearPendingImage() },
                                            onSendMessage = { text -> viewModel.sendMessage(activeConversation.id, text) },
                                            onDeleteMessage = { msgId -> viewModel.deleteMessage(activeConversation.id, msgId) },
                                            onAddMemberByHandle = { handle -> viewModel.addMemberToGroup(activeConversation.id, handle) },
                                            onLeaveGroup = {
                                                viewModel.leaveGroup(activeConversation.id) {
                                                    viewModel.selectConversation(null)
                                                }
                                            },
                                            hasMoreOlderMessages = hasMoreOlderMessages,
                                            isLoadingOlderMessages = isLoadingOlderMessages,
                                            onLoadOlderMessages = viewModel::loadOlderMessages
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
                                                text = "Pilih obrolan atau buat grup baru",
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
}

@Composable
private fun ConversationListPane(
    conversationsState: UiState<List<Conversation>>,
    filteredConversations: List<Conversation>,
    currentUserId: String,
    selectedConversationId: String?,
    chatFilter: ChatFilter,
    onFilterChanged: (ChatFilter) -> Unit,
    onConversationClicked: (Conversation) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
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
                                text = "Belum ada obrolan",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Ketuk tombol + di kanan bawah untuk membuat grup, gabung kode undangan, atau chat teman via Exynos ID.",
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
                                    onClick = { onConversationClicked(conv) }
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
    onClick: () -> Unit
) {
    val isGroup = conversation.type == "GROUP"
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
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
                color = if (isGroup) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isGroup) Icons.Filled.Group else Icons.Filled.Person,
                        contentDescription = if (isGroup) "Grup" else "Obrolan langsung",
                        tint = if (isGroup) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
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
                    Text(
                        text = conversation.displayTitle(currentUserId),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatConversationTime(conversation.lastMessageAt?.toDate()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = conversation.lastMessageText.ifBlank { "Ketuk untuk mulai mengobrol" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatConversationTime(date: Date?): String {
    if (date == null) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(date)
}
