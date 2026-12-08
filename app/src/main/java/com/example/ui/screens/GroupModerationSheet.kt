package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Conversation
import com.example.data.model.FounderRegistry
import com.example.ui.components.FounderChip
import com.example.ui.components.VerifiedBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupModerationSheet(
    conversation: Conversation,
    currentUserId: String,
    onCopyCode: (String) -> Unit,
    onRegenerateCode: () -> Unit,
    onUpdateGroupInfo: (title: String, description: String?) -> Unit,
    onSetOnlyAdminsCanPost: (Boolean) -> Unit,
    onAddMember: (String) -> Unit,
    onToggleAdmin: (targetUid: String, makeAdmin: Boolean) -> Unit,
    onToggleMute: (targetUid: String, mute: Boolean) -> Unit,
    onKickMember: (targetUid: String, wipeMessages: Boolean) -> Unit,
    onBanMember: (targetUid: String) -> Unit,
    onUnbanMember: (targetUid: String) -> Unit,
    onClearGroupChatForAll: () -> Unit,
    onLeaveGroup: (wipeMyMessages: Boolean) -> Unit,
    onDeleteGroupCompletely: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isOwner = conversation.isOwner(currentUserId)
    val isAdmin = conversation.isAdmin(currentUserId)
    val isMuted = conversation.isMuted(currentUserId)

    var showEditInfo by remember { mutableStateOf(false) }
    var titleDraft by remember(conversation.title) { mutableStateOf(conversation.title) }
    var descDraft by remember(conversation.description) { mutableStateOf(conversation.description.orEmpty()) }
    var memberHandle by remember { mutableStateOf("") }

    var showClearGroupConfirm by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var wipeMyMessagesOnLeave by remember { mutableStateOf(true) }
    var showDeleteGroupConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Group,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = conversation.title.ifBlank { "Grup ExynosGram" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val roleLabel = when {
                        isOwner -> "Pemilik Grup"
                        isAdmin -> "Admin Grup"
                        isMuted -> "Anggota (Dibisukan)"
                        else -> "Anggota"
                    }
                    Text(
                        text = "${conversation.memberUids.size} anggota • Peran: $roleLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (isAdmin) {
                    IconButton(
                        onClick = { showEditInfo = !showEditInfo },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("toggle_edit_group_info")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit info grup",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (!conversation.description.isNullOrBlank()) {
                Text(
                    text = conversation.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Edit Group Info Panel
            AnimatedVisibility(visible = isAdmin && showEditInfo) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Ubah Info Grup",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = titleDraft,
                            onValueChange = { titleDraft = it },
                            label = { Text("Nama Grup") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_group_title_input")
                        )
                        OutlinedTextField(
                            value = descDraft,
                            onValueChange = { descDraft = it },
                            label = { Text("Deskripsi Grup (opsional)") },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_group_desc_input")
                        )
                        Button(
                            onClick = {
                                onUpdateGroupInfo(titleDraft, descDraft)
                                showEditInfo = false
                            },
                            enabled = titleDraft.trim().isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_group_info_button")
                        ) {
                            Text("Simpan Perubahan")
                        }
                    }
                }
            }

            // Invite Code Card
            conversation.inviteCode?.let { code ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Kode Undangan Grup",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = code,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { onCopyCode(code) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("copy_group_code_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = "Salin kode undangan"
                            )
                        }
                        if (isOwner) {
                            IconButton(
                                onClick = onRegenerateCode,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("regenerate_group_code_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Buat ulang kode undangan"
                                )
                            }
                        }
                    }
                }
            }

            // Admin Moderation Controls
            if (isAdmin) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Moderasi & Keamanan Grup",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "Mode Pengumuman",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Hanya Pemilik & Admin yang bisa kirim pesan",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = conversation.onlyAdminsCanPost,
                                onCheckedChange = onSetOnlyAdminsCanPost,
                                modifier = Modifier.testTag("only_admins_post_switch")
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                        OutlinedTextField(
                            value = memberHandle,
                            onValueChange = { memberHandle = it },
                            label = { Text("Undang / Tambah anggota via @username atau ID") },
                            placeholder = { Text("@username atau exy_xxxxxxxx") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_member_handle_input")
                        )
                        Button(
                            onClick = {
                                onAddMember(memberHandle)
                                memberHandle = ""
                            },
                            enabled = memberHandle.trim().length >= 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_member_confirm_button")
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Tambahkan Anggota")
                        }
                    }
                }
            }

            // Member Roster with Per-Member Moderation Menu
            Text(
                text = "Daftar Anggota (${conversation.memberUids.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                conversation.memberUids.forEach { memberUid ->
                    val name = conversation.memberNames[memberUid] ?: memberUid.take(10)
                    val isFounderMember = FounderRegistry.isVerified(
                        uid = memberUid,
                        handle = name,
                        name = name
                    ) || (memberUid == FounderRegistry.founderUid) || name.contains("gwceonih", ignoreCase = true)
                    val memberIsOwner = conversation.isOwner(memberUid)
                    val memberIsAdmin = conversation.isAdmin(memberUid)
                    val memberIsMuted = conversation.isMuted(memberUid)
                    val isSelf = memberUid == currentUserId
                    val canModerateTarget = !isSelf && !memberIsOwner && !isFounderMember && (isOwner || (isAdmin && !memberIsAdmin))

                    var menuExpanded by remember(memberUid) { mutableStateOf(false) }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isFounderMember || memberIsOwner || memberIsAdmin) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        }
                                    )
                            ) {
                                Text(
                                    text = name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (isSelf) "$name (Anda)" else name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isFounderMember) {
                                        VerifiedBadge(size = 14.dp)
                                        FounderChip(label = "Founder")
                                    }
                                    if (memberIsOwner) {
                                        RoleChip(label = "Pemilik", highlight = true)
                                    } else if (memberIsAdmin) {
                                        RoleChip(label = "Admin", highlight = true)
                                    }
                                    if (memberIsMuted) {
                                        RoleChip(label = "Dibisukan", isError = true)
                                    }
                                }
                                Text(
                                    text = "ID: ${memberUid.take(10)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (canModerateTarget) {
                                Box {
                                    IconButton(
                                        onClick = { menuExpanded = true },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("member_moderate_${memberUid.take(8)}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.MoreVert,
                                            contentDescription = "Moderasi $name"
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false }
                                    ) {
                                        if (isOwner) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(if (memberIsAdmin) "Copot Jabatan Admin" else "Jadikan Co-Admin")
                                                },
                                                leadingIcon = {
                                                    Icon(Icons.Filled.AdminPanelSettings, contentDescription = null)
                                                },
                                                onClick = {
                                                    menuExpanded = false
                                                    onToggleAdmin(memberUid, !memberIsAdmin)
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(if (memberIsMuted) "Izinkan Bicara (Unmute)" else "Bisukan di Grup (Mute)")
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (memberIsMuted) {
                                                        Icons.AutoMirrored.Filled.VolumeUp
                                                    } else {
                                                        Icons.AutoMirrored.Filled.VolumeOff
                                                    },
                                                    contentDescription = null
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onToggleMute(memberUid, !memberIsMuted)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Keluarkan & Hapus Pesannya") },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Filled.PersonRemove,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onKickMember(memberUid, true)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Blokir Permanen (Ban)",
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Filled.Block,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onBanMember(memberUid)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Banned Users Section
            if (isAdmin && conversation.bannedUids.isNotEmpty()) {
                Text(
                    text = "Daftar Diblokir (${conversation.bannedUids.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    conversation.bannedUids.forEach { bannedUid ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Block,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Pengguna ${bannedUid.take(10)}...",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                TextButton(onClick = { onUnbanMember(bannedUid) }) {
                                    Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Buka Blokir")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            // Zero-Trace Security & Destructive Actions
            if (isAdmin) {
                OutlinedButton(
                    onClick = { showClearGroupConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clear_group_all_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Bersihkan Semua Chat Grup (Semua HP)")
                }
            }

            if (!isOwner) {
                OutlinedButton(
                    onClick = { showLeaveConfirm = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("leave_group_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Keluar Grup & Bersihkan Data")
                }
            } else {
                Button(
                    onClick = { showDeleteGroupConfirm = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("delete_group_forever_button")
                ) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Hapus Grup Permanen Tanpa Sisa")
                }
            }
        }
    }

    if (showClearGroupConfirm) {
        AlertDialog(
            onDismissRequest = { showClearGroupConfirm = false },
            title = { Text("Bersihkan Semua Chat Grup?") },
            text = {
                Text(
                    "Semua pesan & foto yang sudah terunduh di HP Anda dan seluruh anggota grup akan otomatis terhapus (termasuk anggota yang sedang offline saat mereka kembali online)."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearGroupConfirm = false
                        onClearGroupChatForAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus Tanpa Sisa")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearGroupConfirm = false }) { Text("Batal") }
            }
        )
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("Keluar dari Grup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Seluruh pesan & foto grup yang terunduh di HP Anda akan langsung dihapus.")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Hapus semua pesan saya di HP anggota lain",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = wipeMyMessagesOnLeave,
                            onCheckedChange = { wipeMyMessagesOnLeave = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveConfirm = false
                        onLeaveGroup(wipeMyMessagesOnLeave)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Keluar Grup")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) { Text("Batal") }
            }
        )
    }

    if (showDeleteGroupConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteGroupConfirm = false },
            title = { Text("Hapus Grup Permanen?") },
            text = {
                Text(
                    "Grup akan dibubarkan tanpa sisa. Semua pesan & gambar yang sudah diunduh di HP Anda dan di HP anggota (saat online nanti) akan ikut terhapus otomatis agar penyimpanan tidak penuh."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteGroupConfirm = false
                        onDeleteGroupCompletely()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Hapus Permanen")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteGroupConfirm = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun RoleChip(
    label: String,
    highlight: Boolean = false,
    isError: Boolean = false
) {
    val bg = when {
        isError -> MaterialTheme.colorScheme.errorContainer
        highlight -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        highlight -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}
