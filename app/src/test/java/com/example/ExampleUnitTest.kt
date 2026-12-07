package com.example

import com.example.bluetooth.BluetoothWireCodec
import com.example.bluetooth.BluetoothWirePacket
import com.example.data.model.CompressionPreset
import com.example.data.model.UserProfile
import com.example.data.model.maskEmailAddress
import com.example.data.preferences.DataSaverSettings
import com.example.data.repository.ChatRepository
import com.example.util.WriteRateLimiter
import com.example.util.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
        val btConv = com.example.data.model.Conversation(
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
}
