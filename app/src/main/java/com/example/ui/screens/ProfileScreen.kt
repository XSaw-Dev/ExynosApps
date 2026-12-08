package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.config.EffectiveEndpointConfig
import com.example.data.model.UserProfile
import com.example.data.model.maskEmailAddress
import com.example.data.preferences.DataSaverSettings
import com.example.ui.components.FounderChip
import com.example.ui.components.VerifiedBadge
import com.example.util.formatBytes

@Composable
fun ProfileScreen(
    userProfile: UserProfile?,
    fallbackHandle: String,
    fallbackEmail: String?,
    fallbackName: String?,
    settings: DataSaverSettings,
    effectiveConfig: EffectiveEndpointConfig = EffectiveEndpointConfig(),
    conversationCount: Int,
    isSavingProfile: Boolean,
    isFounder: Boolean = userProfile?.isFounder == true,
    onToggleShowEmail: (Boolean) -> Unit,
    onSaveProfile: (displayName: String, username: String?, bio: String?, showEmail: Boolean, onSuccess: () -> Unit) -> Unit,
    onOpenAdminPanel: () -> Unit = {},
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showEditDialog by remember { mutableStateOf(false) }

    val displayName = userProfile?.displayName?.takeIf { it.isNotBlank() }
        ?: fallbackName?.takeIf { it.isNotBlank() }
        ?: "Pengguna Exynos"
    val username = userProfile?.username?.takeIf { it.isNotBlank() }
    val bio = userProfile?.bio?.takeIf { it.isNotBlank() }
    val handleToShow = userProfile?.handle?.takeIf { it.isNotBlank() } ?: fallbackHandle
    val rawEmail = userProfile?.email?.takeIf { it.isNotBlank() } ?: fallbackEmail
    val showEmail = userProfile?.showEmail ?: false

    val initials = remember(displayName) {
        displayName
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .mapNotNull { it.firstOrNull()?.uppercaseChar() }
            .joinToString("")
            .ifBlank { "EX" }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Telegram-style Hero Profile Header (Monogram Initials, No Profile Photo)
            Card(
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Monogram Avatar Circle with Online Ring
                        Box(contentAlignment = Alignment.BottomEnd) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(88.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.secondary
                                            )
                                        )
                                    )
                                    .border(
                                        width = 2.5.dp,
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = CircleShape
                                    )
                            ) {
                                Text(
                                    text = initials,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface)
                                    .padding(3.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isFounder) {
                                Spacer(modifier = Modifier.width(6.dp))
                                VerifiedBadge(size = 22.dp)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable {
                                    if (username != null) {
                                        copyProfileValue(context, "Username", "@$username")
                                    } else {
                                        showEditDialog = true
                                    }
                                }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (username != null) "@$username" else if (isFounder) "@gwceonih" else "Atur @username",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (isFounder) {
                                        Spacer(modifier = Modifier.width(4.dp))
                                        VerifiedBadge(size = 14.dp)
                                    }
                                }
                            }

                            if (isFounder) {
                                FounderChip(label = "Founder & CEO")
                            } else {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Online",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        if (!bio.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = bio,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedButton(
                            onClick = { showEditDialog = true },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("edit_profile_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit Profil & Username")
                        }
                    }
                }
            }

            // Compact Activity Stats Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ProfileStatCard(
                    icon = Icons.Filled.Forum,
                    title = conversationCount.toString(),
                    subtitle = "Obrolan & Grup",
                    modifier = Modifier.weight(1f)
                )
                ProfileStatCard(
                    icon = Icons.Filled.DataSaverOn,
                    title = formatBytes(settings.savedBytes),
                    subtitle = "Kuota Dihemat",
                    modifier = Modifier.weight(1f)
                )
            }

            // Telegram-style "Info" Section Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                ),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    Text(
                        text = "Info Akun",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )

                    // Founder & CEO Verified Badge Row (if founder)
                    if (isFounder) {
                        ProfileInfoRow(
                            icon = Icons.Filled.CheckCircle,
                            primaryText = "Founder & CEO (Centang Biru)",
                            secondaryText = "Akun resmi pengembang utama • Terverifikasi permanen",
                            trailingContent = {
                                VerifiedBadge(size = 20.dp)
                            },
                            onClick = {}
                        )

                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                    }

                    // Username Row
                    ProfileInfoRow(
                        icon = Icons.Filled.AlternateEmail,
                        primaryText = if (username != null) "@$username" else "Belum diatur",
                        secondaryText = "Username (bagikan agar teman bisa chat Anda)",
                        trailingContent = {
                            if (username != null) {
                                IconButton(
                                    onClick = { copyProfileValue(context, "Username", "@$username") },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("copy_username_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Salin username",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = { showEditDialog = true },
                                    modifier = Modifier.testTag("setup_username_button")
                                ) {
                                    Text("Buat")
                                }
                            }
                        },
                        onClick = {
                            if (username != null) {
                                copyProfileValue(context, "Username", "@$username")
                            } else {
                                showEditDialog = true
                            }
                        }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    // Gmail Row with Show/Hide Toggle
                    val emailDisplayText = when {
                        rawEmail.isNullOrBlank() -> "Tidak tersedia"
                        showEmail -> rawEmail
                        else -> maskEmailAddress(rawEmail)
                    }
                    ProfileInfoRow(
                        icon = Icons.Filled.Email,
                        primaryText = emailDisplayText,
                        secondaryText = if (showEmail) "Gmail terlihat di profil" else "Gmail disembunyikan (Mode Privasi)",
                        trailingContent = {
                            IconButton(
                                onClick = { onToggleShowEmail(!showEmail) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("toggle_email_visibility_button")
                            ) {
                                Icon(
                                    imageVector = if (showEmail) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                    contentDescription = if (showEmail) "Sembunyikan Gmail" else "Tampilkan Gmail",
                                    tint = if (showEmail) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = { onToggleShowEmail(!showEmail) }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    // Bio Row
                    ProfileInfoRow(
                        icon = Icons.AutoMirrored.Filled.Notes,
                        primaryText = bio ?: "Belum ada bio",
                        secondaryText = "Bio singkat",
                        trailingContent = {
                            IconButton(
                                onClick = { showEditDialog = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Ubah bio",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = { showEditDialog = true }
                    )

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )

                    // Exynos ID Row
                    ProfileInfoRow(
                        icon = Icons.Filled.Badge,
                        primaryText = handleToShow,
                        secondaryText = "Exynos ID permanen",
                        trailingContent = {
                            IconButton(
                                onClick = { copyProfileValue(context, "Exynos ID", handleToShow) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("copy_profile_exynos_id_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = "Salin Exynos ID",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        onClick = { copyProfileValue(context, "Exynos ID", handleToShow) }
                    )
                }
            }

            // Dedicated Privacy Control Card for Gmail
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Sembunyikan Alamat Gmail",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Saat aktif, alamat Gmail Anda disamarkan dan tidak ditampilkan terbuka di profil.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = !showEmail,
                        onCheckedChange = { hideEmail -> onToggleShowEmail(!hideEmail) },
                        modifier = Modifier.testTag("hide_gmail_switch")
                    )
                }
            }

            // Quick entry to Admin Endpoint & LiveKit Config (Only for Founder: gwceonih@gmail.com)
            if (isFounder) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    ),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onOpenAdminPanel)
                        .testTag("open_admin_panel_profile")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Panel Admin Relay & LiveKit",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (effectiveConfig.isCloudflareConfigured) {
                                    "Relay Cloudflare aktif • Ketuk untuk edit LiveKit / Endpoint"
                                } else {
                                    "Atur URL Worker Cloudflare, LiveKit URL, API Key & Secret"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onOpenAdminPanel) {
                            Text("Buka")
                        }
                    }
                }
            }

            Button(
                onClick = onSignOut,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                    contentColor = MaterialTheme.colorScheme.error
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("profile_sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Keluar dari Akun")
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showEditDialog) {
        EditTelegramProfileDialog(
            initialDisplayName = displayName,
            initialUsername = username.orEmpty(),
            initialBio = bio.orEmpty(),
            initialShowEmail = showEmail,
            isSaving = isSavingProfile,
            onDismiss = { if (!isSavingProfile) showEditDialog = false },
            onSave = { newName, newUsername, newBio, newShowEmail ->
                onSaveProfile(newName, newUsername, newBio, newShowEmail) {
                    showEditDialog = false
                }
            }
        )
    }
}

@Composable
private fun ProfileStatCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ProfileInfoRow(
    icon: ImageVector,
    primaryText: String,
    secondaryText: String,
    trailingContent: @Composable (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = primaryText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = secondaryText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingContent != null) {
            trailingContent()
        }
    }
}

@Composable
private fun EditTelegramProfileDialog(
    initialDisplayName: String,
    initialUsername: String,
    initialBio: String,
    initialShowEmail: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (displayName: String, username: String?, bio: String?, showEmail: Boolean) -> Unit
) {
    var displayName by remember { mutableStateOf(initialDisplayName) }
    var username by remember { mutableStateOf(initialUsername) }
    var bio by remember { mutableStateOf(initialBio) }
    var showEmail by remember { mutableStateOf(initialShowEmail) }

    val cleanedUsername = username.trim().removePrefix("@").lowercase()
    val usernameValid = cleanedUsername.isEmpty() ||
        (cleanedUsername.length in 4..24 && cleanedUsername.matches(Regex("^[a-z0-9_]+$")))
    val canSave = !isSaving && displayName.trim().isNotEmpty() && usernameValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Profil Telegram") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { if (it.length <= 60) displayName = it },
                    label = { Text("Nama Tampilan") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_display_name_input")
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { input ->
                        val filtered = input.removePrefix("@").lowercase().filter { it.isLetterOrDigit() || it == '_' }
                        if (filtered.length <= 24) {
                            username = filtered
                        }
                    },
                    label = { Text("Username (opsional)") },
                    prefix = { Text("@") },
                    placeholder = { Text("kevin_dev") },
                    isError = !usernameValid,
                    supportingText = {
                        Text(
                            text = if (usernameValid) {
                                "4-24 huruf kecil, angka, atau garis bawah (_)"
                            } else {
                                "Username minimal 4 karakter (a-z, 0-9, _)"
                            }
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_username_input")
                )

                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 140) bio = it },
                    label = { Text("Bio") },
                    placeholder = { Text("Tulis beberapa kata tentang Anda...") },
                    supportingText = { Text("${bio.length}/140") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_bio_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tampilkan Gmail di Profil",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (showEmail) "Alamat Gmail terlihat" else "Alamat Gmail disembunyikan",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = showEmail,
                        onCheckedChange = { showEmail = it },
                        modifier = Modifier.testTag("edit_show_email_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        displayName,
                        cleanedUsername.takeIf { it.isNotEmpty() },
                        bio.trim().takeIf { it.isNotEmpty() },
                        showEmail
                    )
                },
                enabled = canSave,
                modifier = Modifier.testTag("save_profile_button")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text("Batal")
            }
        }
    )
}

private fun copyProfileValue(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label disalin", Toast.LENGTH_SHORT).show()
}
