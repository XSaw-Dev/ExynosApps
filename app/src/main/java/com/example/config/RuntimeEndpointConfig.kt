package com.example.config

import com.example.BuildConfig
import com.example.data.preferences.DataSaverSettings
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class EffectiveEndpointConfig(
    val cloudflareRelayUrl: String = "",
    val livekitUrl: String = "",
    val livekitApiKey: String = "",
    val livekitApiSecret: String = "",
    val hasAdminOverrides: Boolean = false
) {
    val isCloudflareConfigured: Boolean
        get() = RuntimeEndpointConfig.isValidCloudflareUrl(cloudflareRelayUrl)

    val isLiveKitConfigured: Boolean
        get() = RuntimeEndpointConfig.isValidLiveKitCredentials(
            livekitUrl = livekitUrl,
            apiKey = livekitApiKey,
            apiSecret = livekitApiSecret
        )
}

object RuntimeEndpointConfig {
    private const val PLACEHOLDER_SUFFIX = "_DEFAULT_VALUE"

    @Volatile
    private var adminCloudflareOverride: String = ""

    @Volatile
    private var adminLivekitUrlOverride: String = ""

    @Volatile
    private var adminLivekitKeyOverride: String = ""

    @Volatile
    private var adminLivekitSecretOverride: String = ""

    fun applySettings(settings: DataSaverSettings) {
        adminCloudflareOverride = settings.adminCloudflareRelayUrl.trim()
        adminLivekitUrlOverride = settings.adminLivekitUrl.trim()
        adminLivekitKeyOverride = settings.adminLivekitApiKey.trim()
        adminLivekitSecretOverride = settings.adminLivekitApiSecret.trim()
    }

    fun envCloudflareUrl(): String = sanitizePlaceholder(BuildConfig.CLOUDFLARE_RELAY_URL)

    fun envLiveKitUrl(): String = sanitizePlaceholder(BuildConfig.LIVEKIT_URL)

    fun envLiveKitApiKey(): String = sanitizePlaceholder(BuildConfig.LIVEKIT_API_KEY)

    fun envLiveKitApiSecret(): String = sanitizePlaceholder(BuildConfig.LIVEKIT_API_SECRET)

    fun effectiveCloudflareUrl(): String =
        adminCloudflareOverride.ifBlank { envCloudflareUrl() }

    fun effectiveLiveKitUrl(): String =
        adminLivekitUrlOverride.ifBlank { envLiveKitUrl() }

    fun effectiveLiveKitApiKey(): String =
        adminLivekitKeyOverride.ifBlank { envLiveKitApiKey() }

    fun effectiveLiveKitApiSecret(): String =
        adminLivekitSecretOverride.ifBlank { envLiveKitApiSecret() }

    fun snapshot(): EffectiveEndpointConfig {
        val hasOverrides = adminCloudflareOverride.isNotBlank() ||
            adminLivekitUrlOverride.isNotBlank() ||
            adminLivekitKeyOverride.isNotBlank() ||
            adminLivekitSecretOverride.isNotBlank()
        return EffectiveEndpointConfig(
            cloudflareRelayUrl = effectiveCloudflareUrl(),
            livekitUrl = effectiveLiveKitUrl(),
            livekitApiKey = effectiveLiveKitApiKey(),
            livekitApiSecret = effectiveLiveKitApiSecret(),
            hasAdminOverrides = hasOverrides
        )
    }

    fun isCloudflareConfigured(): Boolean = isValidCloudflareUrl(effectiveCloudflareUrl())

    fun isLiveKitConfigured(): Boolean = isValidLiveKitCredentials(
        livekitUrl = effectiveLiveKitUrl(),
        apiKey = effectiveLiveKitApiKey(),
        apiSecret = effectiveLiveKitApiSecret()
    )

    fun isValidCloudflareUrl(raw: String): Boolean {
        val clean = raw.trim().lowercase()
        if (clean.isBlank() || clean.endsWith(PLACEHOLDER_SUFFIX.lowercase())) return false
        return clean.startsWith("https://") ||
            clean.startsWith("http://") ||
            clean.startsWith("wss://") ||
            clean.startsWith("ws://")
    }

    fun isValidLiveKitCredentials(
        livekitUrl: String,
        apiKey: String,
        apiSecret: String
    ): Boolean {
        val url = livekitUrl.trim()
        val key = apiKey.trim()
        val secret = apiSecret.trim()
        return url.isNotBlank() &&
            !url.endsWith(PLACEHOLDER_SUFFIX) &&
            (url.startsWith("wss://") || url.startsWith("ws://")) &&
            key.isNotBlank() &&
            !key.endsWith(PLACEHOLDER_SUFFIX) &&
            secret.isNotBlank() &&
            !secret.endsWith(PLACEHOLDER_SUFFIX)
    }

    fun toHttpBaseUrl(rawUrl: String): String {
        val clean = rawUrl.trim().trimEnd('/')
        return when {
            clean.startsWith("wss://", ignoreCase = true) -> "https://" + clean.substring(6)
            clean.startsWith("ws://", ignoreCase = true) -> "http://" + clean.substring(5)
            else -> clean
        }
    }

    fun toWebSocketRoomUrl(
        rawUrl: String,
        conversationId: String,
        uid: String,
        displayName: String
    ): String {
        val clean = rawUrl.trim().trimEnd('/')
        val wsBase = when {
            clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.substring(8)
            clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.substring(7)
            clean.startsWith("wss://", ignoreCase = true) || clean.startsWith("ws://", ignoreCase = true) -> clean
            else -> "wss://$clean"
        }
        val encodedRoom = URLEncoder.encode(conversationId, StandardCharsets.UTF_8.name())
        val encodedUid = URLEncoder.encode(uid, StandardCharsets.UTF_8.name())
        val encodedName = URLEncoder.encode(displayName.ifBlank { "User" }, StandardCharsets.UTF_8.name())
        return "$wsBase/ws/room/$encodedRoom?uid=$encodedUid&name=$encodedName"
    }

    private fun sanitizePlaceholder(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isBlank() || trimmed.endsWith(PLACEHOLDER_SUFFIX)) "" else trimmed
    }
}
