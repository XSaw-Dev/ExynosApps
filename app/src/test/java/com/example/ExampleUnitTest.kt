package com.example

import com.example.bluetooth.BluetoothWireCodec
import com.example.bluetooth.BluetoothWirePacket
import com.example.data.model.CompressionPreset
import com.example.data.model.Conversation
import com.example.data.model.RelayPurgeDirective
import com.example.data.model.UserProfile
import com.example.data.model.maskEmailAddress
import com.example.data.preferences.DataSaverSettings
import com.example.data.repository.ChatRepository
import com.example.util.WriteRateLimiter
import com.example.util.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun compressionPresetFallbackAndBoundsAreValid() {
        assertEquals(CompressionPreset.ECO, CompressionPreset.fromRaw("UNKNOWN"))
        assertEquals(CompressionPreset.BALANCED, CompressionPreset.fromRaw("BALANCED"))
        assertEquals(480, CompressionPreset.ECO.maxDimension)
    }

    @Test
    fun dataSaverTelemetryComputesSavingsAccurately() {
        val settings = DataSaverSettings(
            compressionPreset = CompressionPreset.ECO,
            totalOriginalBytes = 2_000_000L,
            totalCompressedBytes = 100_000L
        )
        assertEquals(1_900_000L, settings.savedBytes)
        assertEquals(95, settings.savedPercent)
        assertEquals("24 KB", formatBytes(24_576L))
    }

    @Test
    fun writeRateLimiterBlocksBurstAndAllowsAfterCooldown() {
        val limiter = WriteRateLimiter(
            minIntervalMs = 1200L,
            windowMs = 15_000L,
            maxWritesPerWindow = 6
        )

        assertTrue(limiter.tryAcquire(1_000L) is WriteRateLimiter.Decision.Allowed)

        val rapidSecond = limiter.tryAcquire(1_500L)
        assertTrue(rapidSecond is WriteRateLimiter.Decision.Throttled)
        assertEquals(700L, (rapidSecond as WriteRateLimiter.Decision.Throttled).waitMillis)

        assertTrue(limiter.tryAcquire(2_300L) is WriteRateLimiter.Decision.Allowed)
    }

    @Test
    fun writeRateLimiterEnforcesWindowCap() {
        val limiter = WriteRateLimiter(
            minIntervalMs = 1200L,
            windowMs = 15_000L,
            maxWritesPerWindow = 6
        )

        var now = 10_000L
        repeat(6) {
            assertTrue(limiter.tryAcquire(now) is WriteRateLimiter.Decision.Allowed)
            now += 1_500L
        }

        val seventhWithinWindow = limiter.tryAcquire(now)
        assertTrue(seventhWithinWindow is WriteRateLimiter.Decision.Throttled)

        // Advance past 15s window from first write (10_000 + 15_001 = 25_001)
        assertTrue(limiter.tryAcquire(25_100L) is WriteRateLimiter.Decision.Allowed)
    }

    @Test
    fun emailMaskingAndAtUsernameWorkProperly() {
        assertEquals("ke•••••@gmail.com", maskEmailAddress("kevinalvarro18@gmail.com"))
        assertEquals("Disembunyikan", maskEmailAddress(null))
        val profile = UserProfile(username = "kevin_dev", displayName = "Kevin")
        assertEquals("@kevin_dev", profile.atUsername)
        assertNull(UserProfile(username = null).atUsername)
    }

    @Test
    fun bluetoothConversationAndRelayModelDefaultsWorkProperly() {
        assertEquals("bt_AABBCCDDEEFF", ChatRepository.btConversationId("aa:bb:cc:dd:ee:ff"))
        val btConv = Conversation(
            id = "bt_AABBCCDDEEFF",
            type = "BLUETOOTH",
            title = "Galaxy S24",
            bluetoothAddress = "AA:BB:CC:DD:EE:FF"
        )
        assertEquals("Galaxy S24", btConv.displayTitle("uid-1"))

        val relayMsg = com.example.data.model.ChatMessage(
            id = "m1",
            conversationId = "dm_1_2",
            senderId = "uid-1",
            senderName = "Kevin",
            text = "Halo!",
            replyToId = "m0",
            replyToSender = "Budi",
            replyToText = "Pagi",
            reactions = mapOf("uid-2" to "🔥"),
            transport = "RELAY",
            serverCleared = true
        )
        assertEquals("m0", relayMsg.replyToId)
        assertEquals("🔥", relayMsg.reactions["uid-2"])
        assertTrue(relayMsg.serverCleared)
    }

    @Test
    fun groupModerationRolesAndCanPostRulesWorkProperly() {
        val group = Conversation(
            id = "grp_1",
            type = "GROUP",
            title = "Tim Dev",
            creatorId = "owner_1",
            memberUids = listOf("owner_1", "admin_2", "member_3", "muted_4"),
            adminUids = listOf("admin_2"),
            mutedUids = listOf("muted_4"),
            bannedUids = listOf("banned_5"),
            onlyAdminsCanPost = false
        )
        assertTrue(group.isOwner("owner_1"))
        assertFalse(group.isOwner("admin_2"))
        assertTrue(group.isAdmin("owner_1"))
        assertTrue(group.isAdmin("admin_2"))
        assertFalse(group.isAdmin("member_3"))
        assertTrue(group.isMuted("muted_4"))
        assertTrue(group.canPost("member_3"))
        assertFalse(group.canPost("muted_4"))

        val lockedGroup = group.copy(onlyAdminsCanPost = true)
        assertTrue(lockedGroup.canPost("owner_1"))
        assertTrue(lockedGroup.canPost("admin_2"))
        assertFalse(lockedGroup.canPost("member_3"))

        val purge = RelayPurgeDirective(
            id = "p1",
            conversationId = "grp_1",
            action = "DELETE_MSG",
            actorId = "owner_1",
            targetMessageId = "m99",
            ackBy = listOf("owner_1")
        )
        assertEquals("DELETE_MSG", purge.action)
        assertEquals("m99", purge.targetMessageId)
    }

    @Test
    fun liveKitConfigValidationAndRoomTokenGenerationWorkProperly() {
        assertFalse(
            com.example.calls.LiveKitConfig.isConfigured(
                livekitUrl = "LIVEKIT_URL_DEFAULT_VALUE",
                key = "APIabc",
                secret = "SECxyz"
            )
        )
        assertFalse(
            com.example.calls.LiveKitConfig.isConfigured(
                livekitUrl = "https://example.livekit.cloud",
                key = "APIabc",
                secret = "SECxyz"
            )
        )
        assertTrue(
            com.example.calls.LiveKitConfig.isConfigured(
                livekitUrl = "wss://exynos.livekit.cloud",
                key = "API_TEST_KEY",
                secret = "SECRET_TEST_VALUE"
            )
        )

        val token = com.example.calls.LiveKitTokenGenerator.createRoomToken(
            apiKey = "API_TEST_KEY",
            apiSecret = "SECRET_TEST_VALUE",
            roomName = ChatRepository.buildLiveKitRoomName("grp_dev_1"),
            identity = "uid_kevin",
            participantName = "Kevin \"Exynos\"",
            nowEpochSeconds = 1_700_000_000L
        )
        val parts = token.split(".")
        assertEquals(3, parts.size)

        val decodedHeader = String(java.util.Base64.getUrlDecoder().decode(parts[0]))
        val decodedPayload = String(java.util.Base64.getUrlDecoder().decode(parts[1]))
        assertTrue(decodedHeader.contains("\"HS256\""))
        assertTrue(decodedPayload.contains("\"iss\":\"API_TEST_KEY\""))
        assertTrue(decodedPayload.contains("\"sub\":\"uid_kevin\""))
        assertTrue(decodedPayload.contains("\"room\":\"exynos_grp_dev_1\""))
        assertTrue(decodedPayload.contains("\"roomJoin\":true"))

        val call = com.example.data.model.ActiveCallSession(
            conversationId = "grp_dev_1",
            conversationType = "GROUP",
            callType = "VIDEO",
            participantUids = listOf("uid_kevin", "uid_budi")
        )
        assertTrue(call.isVideoCall)
        assertEquals(2, call.participantUids.size)
    }

    @Test
    fun cloudflareAndAdminEndpointConfigWorksProperly() {
        assertFalse(com.example.config.RuntimeEndpointConfig.isValidCloudflareUrl(""))
        assertFalse(com.example.config.RuntimeEndpointConfig.isValidCloudflareUrl("CLOUDFLARE_RELAY_URL_DEFAULT_VALUE"))
        assertFalse(com.example.config.RuntimeEndpointConfig.isValidCloudflareUrl("ftp://invalid.example"))
        assertTrue(com.example.config.RuntimeEndpointConfig.isValidCloudflareUrl("https://exynosgram-relay.demo.workers.dev"))
        assertTrue(com.example.config.RuntimeEndpointConfig.isValidCloudflareUrl("wss://exynosgram-relay.demo.workers.dev"))

        assertEquals(
            "https://exynosgram-relay.demo.workers.dev",
            com.example.config.RuntimeEndpointConfig.toHttpBaseUrl("wss://exynosgram-relay.demo.workers.dev/")
        )
        val wsUrl = com.example.config.RuntimeEndpointConfig.toWebSocketRoomUrl(
            rawUrl = "https://exynosgram-relay.demo.workers.dev/",
            conversationId = "dm_1_2",
            uid = "u123",
            displayName = "Kevin Dev"
        )
        assertEquals(
            "wss://exynosgram-relay.demo.workers.dev/ws/room/dm_1_2?uid=u123&name=Kevin+Dev",
            wsUrl
        )

        com.example.config.RuntimeEndpointConfig.applySettings(
            DataSaverSettings(
                adminCloudflareRelayUrl = "https://relay.custom.workers.dev",
                adminLivekitUrl = "wss://custom.livekit.cloud",
                adminLivekitApiKey = "API_CUSTOM",
                adminLivekitApiSecret = "SECRET_CUSTOM"
            )
        )
        val snap = com.example.config.RuntimeEndpointConfig.snapshot()
        assertTrue(snap.hasAdminOverrides)
        assertTrue(snap.isCloudflareConfigured)
        assertTrue(snap.isLiveKitConfigured)
        assertEquals("https://relay.custom.workers.dev", snap.cloudflareRelayUrl)

        com.example.config.RuntimeEndpointConfig.applySettings(DataSaverSettings())
        val cleared = com.example.config.RuntimeEndpointConfig.snapshot()
        assertFalse(cleared.hasAdminOverrides)
    }

    @Test
    fun founderVerificationAndCentangBiruAreStrictlyEnforced() {
        val founderEmail = "gwceonih@gmail.com"
        assertTrue(com.example.data.model.isFounderEmail(founderEmail))
        assertTrue(com.example.data.model.isFounderEmail(" GWCEONIH@GMAIL.COM "))
        assertFalse(com.example.data.model.isFounderEmail("kevinalvarro18@gmail.com"))
        assertFalse(com.example.data.model.isFounderEmail(null))
        assertFalse(com.example.data.model.isFounderEmail(""))

        assertTrue(com.example.data.model.FounderRegistry.isFounder(founderEmail))
        assertFalse(com.example.data.model.FounderRegistry.isFounder("other@gmail.com"))

        assertTrue(com.example.data.model.FounderRegistry.isVerified(email = founderEmail))
        assertTrue(com.example.data.model.FounderRegistry.isVerified(handle = "gwceonih"))
        assertTrue(com.example.data.model.FounderRegistry.isVerified(handle = "@gwceonih"))
        assertTrue(com.example.data.model.FounderRegistry.isVerified(handle = "exy_gwceonih"))
        assertTrue(com.example.data.model.FounderRegistry.isVerified(name = "Founder & CEO (gwceonih)"))
        assertFalse(com.example.data.model.FounderRegistry.isVerified(handle = "john_doe", name = "John"))

        val founderProfile = UserProfile(
            userId = "uid_founder_123",
            handle = "gwceonih",
            username = "gwceonih",
            displayName = "Founder & CEO",
            email = founderEmail
        )
        assertTrue(founderProfile.isFounder)
        assertTrue(founderProfile.isVerified)

        val regularProfile = UserProfile(
            userId = "uid_reg_456",
            handle = "exy_reg456",
            username = "reguser",
            displayName = "Pengguna Biasa",
            email = "user@example.com"
        )
        assertFalse(regularProfile.isFounder)
        assertFalse(regularProfile.isVerified)
    }
}
