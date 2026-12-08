package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.CompressionPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.exynosDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "exynosgram_data_saver"
)

data class DataSaverSettings(
    val compressionPreset: CompressionPreset = CompressionPreset.ECO,
    val tapToLoadImages: Boolean = false,
    val lowServerLoadMode: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val totalOriginalBytes: Long = 0L,
    val totalCompressedBytes: Long = 0L,
    val fcmToken: String? = null,
    val lastSyncedProfileKey: String? = null,
    val adminCloudflareRelayUrl: String = "",
    val adminLivekitUrl: String = "",
    val adminLivekitApiKey: String = "",
    val adminLivekitApiSecret: String = ""
) {
    val savedBytes: Long
        get() = (totalOriginalBytes - totalCompressedBytes).coerceAtLeast(0L)

    val savedPercent: Int
        get() = if (totalOriginalBytes <= 0L) 0
        else (((totalOriginalBytes - totalCompressedBytes).coerceAtLeast(0L) * 100.0) / totalOriginalBytes).toInt()
}

class DataSaverPreferences(context: Context) {
    private val dataStore = context.applicationContext.exynosDataStore

    val settingsFlow: Flow<DataSaverSettings> = dataStore.data.map { prefs ->
        DataSaverSettings(
            compressionPreset = CompressionPreset.fromRaw(prefs[KEY_PRESET]),
            tapToLoadImages = prefs[KEY_TAP_TO_LOAD] ?: false,
            lowServerLoadMode = prefs[KEY_LOW_SERVER_LOAD] ?: true,
            notificationsEnabled = prefs[KEY_NOTIFICATIONS] ?: true,
            totalOriginalBytes = prefs[KEY_ORIGINAL_BYTES] ?: 0L,
            totalCompressedBytes = prefs[KEY_COMPRESSED_BYTES] ?: 0L,
            fcmToken = prefs[KEY_FCM_TOKEN],
            lastSyncedProfileKey = prefs[KEY_LAST_SYNCED_PROFILE],
            adminCloudflareRelayUrl = prefs[KEY_ADMIN_CLOUDFLARE_URL].orEmpty(),
            adminLivekitUrl = prefs[KEY_ADMIN_LIVEKIT_URL].orEmpty(),
            adminLivekitApiKey = prefs[KEY_ADMIN_LIVEKIT_KEY].orEmpty(),
            adminLivekitApiSecret = prefs[KEY_ADMIN_LIVEKIT_SECRET].orEmpty()
        )
    }

    suspend fun setCompressionPreset(preset: CompressionPreset) {
        dataStore.edit { prefs ->
            prefs[KEY_PRESET] = preset.name
        }
    }

    suspend fun setTapToLoadImages(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_TAP_TO_LOAD] = enabled
        }
    }

    suspend fun setLowServerLoadMode(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOW_SERVER_LOAD] = enabled
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_NOTIFICATIONS] = enabled
        }
    }

    suspend fun recordImageSavings(originalBytes: Long, compressedBytes: Long) {
        if (originalBytes <= 0L || compressedBytes <= 0L) return
        dataStore.edit { prefs ->
            val currentOrig = prefs[KEY_ORIGINAL_BYTES] ?: 0L
            val currentComp = prefs[KEY_COMPRESSED_BYTES] ?: 0L
            prefs[KEY_ORIGINAL_BYTES] = currentOrig + originalBytes
            prefs[KEY_COMPRESSED_BYTES] = currentComp + compressedBytes
        }
    }

    suspend fun saveFcmToken(token: String) {
        dataStore.edit { prefs ->
            prefs[KEY_FCM_TOKEN] = token
        }
    }

    suspend fun saveLastSyncedProfileKey(key: String) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_SYNCED_PROFILE] = key
        }
    }

    suspend fun saveAdminConfig(
        cloudflareRelayUrl: String,
        livekitUrl: String,
        livekitApiKey: String,
        livekitApiSecret: String
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_ADMIN_CLOUDFLARE_URL] = cloudflareRelayUrl.trim()
            prefs[KEY_ADMIN_LIVEKIT_URL] = livekitUrl.trim()
            prefs[KEY_ADMIN_LIVEKIT_KEY] = livekitApiKey.trim()
            prefs[KEY_ADMIN_LIVEKIT_SECRET] = livekitApiSecret.trim()
        }
    }

    suspend fun clearAdminConfig() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_ADMIN_CLOUDFLARE_URL)
            prefs.remove(KEY_ADMIN_LIVEKIT_URL)
            prefs.remove(KEY_ADMIN_LIVEKIT_KEY)
            prefs.remove(KEY_ADMIN_LIVEKIT_SECRET)
        }
    }

    private companion object {
        val KEY_PRESET = stringPreferencesKey("compression_preset")
        val KEY_TAP_TO_LOAD = booleanPreferencesKey("tap_to_load_images")
        val KEY_LOW_SERVER_LOAD = booleanPreferencesKey("low_server_load_mode")
        val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val KEY_ORIGINAL_BYTES = longPreferencesKey("total_original_bytes")
        val KEY_COMPRESSED_BYTES = longPreferencesKey("total_compressed_bytes")
        val KEY_FCM_TOKEN = stringPreferencesKey("fcm_token")
        val KEY_LAST_SYNCED_PROFILE = stringPreferencesKey("last_synced_profile_key")
        val KEY_ADMIN_CLOUDFLARE_URL = stringPreferencesKey("admin_cloudflare_url")
        val KEY_ADMIN_LIVEKIT_URL = stringPreferencesKey("admin_livekit_url")
        val KEY_ADMIN_LIVEKIT_KEY = stringPreferencesKey("admin_livekit_key")
        val KEY_ADMIN_LIVEKIT_SECRET = stringPreferencesKey("admin_livekit_secret")
    }
}
