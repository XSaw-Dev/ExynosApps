package com.example.calls

import com.example.BuildConfig
import java.nio.charset.StandardCharsets
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object LiveKitConfig {
    private const val PLACEHOLDER_SUFFIX = "_DEFAULT_VALUE"

    val url: String
        get() = BuildConfig.LIVEKIT_URL.trim()

    val apiKey: String
        get() = BuildConfig.LIVEKIT_API_KEY.trim()

    val apiSecret: String
        get() = BuildConfig.LIVEKIT_API_SECRET.trim()

    fun isConfigured(
        livekitUrl: String = url,
        key: String = apiKey,
        secret: String = apiSecret
    ): Boolean {
        return livekitUrl.isNotBlank() &&
            !livekitUrl.endsWith(PLACEHOLDER_SUFFIX) &&
            (livekitUrl.startsWith("wss://") || livekitUrl.startsWith("ws://")) &&
            key.isNotBlank() &&
            !key.endsWith(PLACEHOLDER_SUFFIX) &&
            secret.isNotBlank() &&
            !secret.endsWith(PLACEHOLDER_SUFFIX)
    }
}

object LiveKitTokenGenerator {
    private const val BASE64_URL_ALPHABET =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /**
     * Generates a standard LiveKit HS256 AccessToken JWT for connecting to a LiveKit room.
     */
    fun createRoomToken(
        apiKey: String = LiveKitConfig.apiKey,
        apiSecret: String = LiveKitConfig.apiSecret,
        roomName: String,
        identity: String,
        participantName: String,
        ttlSeconds: Long = 3600L,
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L
    ): String {
        require(apiKey.isNotBlank()) { "LIVEKIT_API_KEY belum diisi." }
        require(apiSecret.isNotBlank()) { "LIVEKIT_API_SECRET belum diisi." }
        require(roomName.isNotBlank()) { "Nama room LiveKit tidak boleh kosong." }
        require(identity.isNotBlank()) { "Identitas peserta tidak boleh kosong." }

        val safeName = participantName.ifBlank { identity }.take(60)
        val nbf = nowEpochSeconds - 10L
        val exp = nowEpochSeconds + ttlSeconds

        val headerJson = """{"alg":"HS256","typ":"JWT"}"""
        val payloadJson = buildString {
            append('{')
            append("\"iss\":").append(jsonString(apiKey)).append(',')
            append("\"sub\":").append(jsonString(identity)).append(',')
            append("\"name\":").append(jsonString(safeName)).append(',')
            append("\"nbf\":").append(nbf).append(',')
            append("\"exp\":").append(exp).append(',')
            append("\"video\":{")
            append("\"roomJoin\":true,")
            append("\"room\":").append(jsonString(roomName)).append(',')
            append("\"canPublish\":true,")
            append("\"canSubscribe\":true,")
            append("\"canPublishData\":true")
            append('}')
            append('}')
        }

        val encodedHeader = base64UrlEncode(headerJson.toByteArray(StandardCharsets.UTF_8))
        val encodedPayload = base64UrlEncode(payloadJson.toByteArray(StandardCharsets.UTF_8))
        val signingInput = "$encodedHeader.$encodedPayload"

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(apiSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val signatureBytes = mac.doFinal(signingInput.toByteArray(StandardCharsets.UTF_8))
        val encodedSignature = base64UrlEncode(signatureBytes)
        return "$signingInput.$encodedSignature"
    }

    private fun jsonString(raw: String): String {
        val sb = StringBuilder(raw.length + 2)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    internal fun base64UrlEncode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val hasB1 = i < data.size
            val b1 = if (hasB1) data[i++].toInt() and 0xFF else 0
            val hasB2 = i < data.size
            val b2 = if (hasB2) data[i++].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(BASE64_URL_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(BASE64_URL_ALPHABET[(triple ushr 12) and 0x3F])
            if (hasB1) sb.append(BASE64_URL_ALPHABET[(triple ushr 6) and 0x3F])
            if (hasB2) sb.append(BASE64_URL_ALPHABET[triple and 0x3F])
        }
        return sb.toString()
    }
}
