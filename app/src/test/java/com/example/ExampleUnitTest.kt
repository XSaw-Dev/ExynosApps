package com.example

import com.example.data.model.CompressionPreset
import com.example.data.model.UserProfile
import com.example.data.model.maskEmailAddress
import com.example.data.preferences.DataSaverSettings
import com.example.util.WriteRateLimiter
import com.example.util.formatBytes
import org.junit.Assert.assertEquals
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
}
