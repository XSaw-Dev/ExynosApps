package com.example

import com.example.data.model.CompressionPreset
import com.example.data.preferences.DataSaverSettings
import com.example.util.formatBytes
import org.junit.Assert.assertEquals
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
}
