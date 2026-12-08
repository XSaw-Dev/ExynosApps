package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.config.EffectiveEndpointConfig
import com.example.config.RuntimeEndpointConfig
import com.example.data.model.FOUNDER_EMAIL
import com.example.data.preferences.DataSaverSettings
import com.example.ui.components.FounderChip
import com.example.ui.components.VerifiedBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminConfigSheet(
    settings: DataSaverSettings,
    effectiveConfig: EffectiveEndpointConfig,
    connectedRoomsCount: Int,
    healthTestStatus: String?,
    isTestingEndpoint: Boolean,
    isFounder: Boolean = false,
    userEmail: String? = null,
    onTestCloudflareHealth: (String) -> Unit,
    onSaveConfig: (cfUrl: String, lkUrl: String, lkKey: String, lkSecret: String) -> Unit,
    onResetToEnv: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var cfUrl by remember(settings.adminCloudflareRelayUrl) {
        mutableStateOf(settings.adminCloudflareRelayUrl)
    }
    var lkUrl by remember(settings.adminLivekitUrl) {
        mutableStateOf(settings.adminLivekitUrl)
    }
    var lkKey by remember(settings.adminLivekitApiKey) {
        mutableStateOf(settings.adminLivekitApiKey)
    }
    var lkSecret by remember(settings.adminLivekitApiSecret) {
        mutableStateOf(settings.adminLivekitApiSecret)
    }
    var showSecret by remember { mutableStateOf(false) }

    val envCf = remember { RuntimeEndpointConfig.envCloudflareUrl() }
    val envLkUrl = remember { RuntimeEndpointConfig.envLiveKitUrl() }
    val envLkKey = remember { RuntimeEndpointConfig.envLiveKitApiKey() }
    val envLkSecret = remember { RuntimeEndpointConfig.envLiveKitApiSecret() }

    val probeUrlCandidate = cfUrl.trim().ifBlank { effectiveConfig.cloudflareRelayUrl }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        if (!isFounder) {
            // Strict security screen for non-founder
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
                    .padding(bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(64.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Akses Ditolak",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                Text(
                    text = "Akses Khusus Founder",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )

                Text(
                    text = "Panel konfigurasi endpoint Cloudflare dan LiveKit ini hanya dapat diakses oleh akun resmi Founder & CEO ($FOUNDER_EMAIL). Akun yang sedang masuk (${userEmail ?: "Tamu"}) tidak memiliki hak akses administrator.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("admin_access_denied_dismiss_button")
                ) {
                    Text("Tutup")
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Panel Admin Endpoint & LiveKit",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            VerifiedBadge(size = 18.dp)
                        }
                        Text(
                            text = if (effectiveConfig.hasAdminOverrides) {
                                "Aktif: Override Panel Admin (tersimpan lokal)"
                            } else {
                                "Aktif: Otomatis dari .env / BuildConfig"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Founder Authenticated Banner
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VerifiedBadge(size = 22.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Founder & CEO Terverifikasi",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                FounderChip(label = "CEO")
                            }
                            Text(
                                text = "Hak akses administratif penuh aktif untuk $FOUNDER_EMAIL",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

            // Live Transport & LiveKit Status Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (effectiveConfig.isCloudflareConfigured) {
                                Icons.Filled.Cloud
                            } else {
                                Icons.Filled.CloudQueue
                            },
                            contentDescription = null,
                            tint = if (effectiveConfig.isCloudflareConfigured) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (effectiveConfig.isCloudflareConfigured) {
                                "Relay Cloudflare Aktif • $connectedRoomsCount WS terhubung (Firestore diam)"
                            } else {
                                "Mode Fallback Firestore (Isi URL Cloudflare di bawah agar Firestore diam)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.VideoCall,
                            contentDescription = null,
                            tint = if (effectiveConfig.isLiveKitConfigured) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (effectiveConfig.isLiveKitConfigured) {
                                "LiveKit Voice & Video Siap (${effectiveConfig.livekitUrl})"
                            } else {
                                "LiveKit belum dikonfigurasi — isi URL, API Key, dan Secret"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Cloudflare Workers Endpoint Field
            OutlinedTextField(
                value = cfUrl,
                onValueChange = { cfUrl = it },
                label = { Text("URL Endpoint Cloudflare Workers") },
                placeholder = {
                    Text(envCf.ifBlank { "https://exynosgram-relay.subdomain.workers.dev" })
                },
                leadingIcon = { Icon(Icons.Filled.Cloud, contentDescription = null) },
                supportingText = {
                    Text(
                        if (cfUrl.isBlank() && envCf.isNotBlank()) {
                            "Kosong = otomatis pakai .env ($envCf)"
                        } else {
                            "Kosongkan untuk kembali ke .env atau gunakan URL Worker Anda"
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_cloudflare_url_input")
            )

            // Test Health Row
            OutlinedButton(
                onClick = { onTestCloudflareHealth(probeUrlCandidate) },
                enabled = !isTestingEndpoint && probeUrlCandidate.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("admin_test_cloudflare_button")
            ) {
                if (isTestingEndpoint) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Menguji /health...")
                } else {
                    Icon(
                        imageVector = Icons.Filled.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tes Koneksi Cloudflare (/health)")
                }
            }

            AnimatedVisibility(visible = !healthTestStatus.isNullOrBlank()) {
                val isOk = healthTestStatus?.startsWith("OK:") == true
                Surface(
                    color = if (isOk) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = if (isOk) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = healthTestStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            }
                        )
                    }
                }
            }

            // LiveKit URL
            OutlinedTextField(
                value = lkUrl,
                onValueChange = { lkUrl = it },
                label = { Text("LiveKit Server URL (wss://...)") },
                placeholder = {
                    Text(envLkUrl.ifBlank { "wss://project-anda.livekit.cloud" })
                },
                leadingIcon = { Icon(Icons.Filled.VideoCall, contentDescription = null) },
                supportingText = {
                    Text(
                        if (lkUrl.isBlank() && envLkUrl.isNotBlank()) {
                            "Kosong = otomatis pakai .env ($envLkUrl)"
                        } else {
                            "Diambil otomatis dari .env jika dibiarkan kosong"
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_livekit_url_input")
            )

            // LiveKit API Key
            OutlinedTextField(
                value = lkKey,
                onValueChange = { lkKey = it },
                label = { Text("LiveKit API Key") },
                placeholder = {
                    Text(if (envLkKey.isNotBlank()) "Aktif di .env (${envLkKey.take(6)}•••)" else "APIxxxxxxxx")
                },
                leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_livekit_key_input")
            )

            // LiveKit API Secret
            OutlinedTextField(
                value = lkSecret,
                onValueChange = { lkSecret = it },
                label = { Text("LiveKit API Secret") },
                placeholder = {
                    Text(if (envLkSecret.isNotBlank()) "Tersedia di .env (tersembunyi)" else "Masukkan LiveKit API Secret")
                },
                leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                trailingIcon = {
                    IconButton(
                        onClick = { showSecret = !showSecret },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("admin_toggle_secret_visibility")
                    ) {
                        Icon(
                            imageVector = if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showSecret) "Sembunyikan Secret" else "Tampilkan Secret"
                        )
                    }
                },
                visualTransformation = if (showSecret) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_livekit_secret_input")
            )

            // Action Buttons Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        cfUrl = ""
                        lkUrl = ""
                        lkKey = ""
                        lkSecret = ""
                        onResetToEnv()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("admin_reset_env_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset .env")
                }

                Button(
                    onClick = {
                        onSaveConfig(cfUrl, lkUrl, lkKey, lkSecret)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(50.dp)
                        .testTag("admin_save_config_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Simpan & Terapkan")
                }
            }
        }
    }
}
}



