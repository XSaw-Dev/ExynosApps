package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.CompressionPreset
import com.example.data.preferences.DataSaverSettings
import com.example.util.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ExynosGram", appName)
    }

    @Test
    fun `data saver savings calculation is accurate`() {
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
