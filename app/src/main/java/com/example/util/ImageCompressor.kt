package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import android.util.LruCache
import com.example.data.model.CompressionPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class CompressedImageResult(
    val base64Data: String,
    val width: Int,
    val height: Int,
    val originalBytes: Long,
    val compressedBytes: Int
) {
    val compressedKbLabel: String
        get() = formatBytes(compressedBytes.toLong())

    val savingsPercent: Int
        get() = if (originalBytes <= 0L) 0
        else (((originalBytes - compressedBytes).coerceAtLeast(0L) * 100.0) / originalBytes).roundToInt()
}

fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
        else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
    }
}

/**
 * Low-RAM bounded bitmap cache tailored for low-end devices.
 * Capped at 6 MB using RGB_565 decoding to minimize heap pressure and GC pauses.
 */
object ImageMemoryCache {
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(key: String): Bitmap? = cache.get(key)

    fun decodeAndCache(key: String, base64Data: String): Bitmap? {
        cache.get(key)?.let { return it }
        return try {
            val bytes = Base64.decode(base64Data, Base64.NO_WRAP)
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            if (bitmap != null) {
                cache.put(key, bitmap)
            }
            bitmap
        } catch (_: Exception) {
            null
        }
    }

    fun clear() {
        cache.evictAll()
    }
}

object ImageCompressor {
    private const val MAX_BASE64_BYTES = 260_000

    suspend fun compressForLowData(
        context: Context,
        uri: Uri,
        preset: CompressionPreset
    ): Result<CompressedImageResult> = withContext(Dispatchers.Default) {
        try {
            val resolver = context.applicationContext.contentResolver
            val originalBytes = queryFileSize(context, uri)

            // 1. Read bounds without allocating full pixel buffer
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return@withContext Result.failure(IllegalStateException("Gagal membaca berkas gambar"))

            val rawWidth = boundsOpts.outWidth
            val rawHeight = boundsOpts.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) {
                return@withContext Result.failure(IllegalArgumentException("Format gambar tidak valid"))
            }

            // 2. Read EXIF orientation cleanly
            val rotationDegrees = resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            // 3. Calculate sub-sampling for minimal RAM footprint on low-end CPUs
            val sampleSize = calculateInSampleSize(rawWidth, rawHeight, preset.maxDimension)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val sampledBitmap = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext Result.failure(IllegalStateException("Gagal memuat gambar"))

            // 4. Resize & rotate cleanly while recycling intermediate bitmaps immediately
            var workingBitmap = transformBitmap(sampledBitmap, preset.maxDimension, rotationDegrees)
            if (workingBitmap !== sampledBitmap) {
                sampledBitmap.recycle()
            }

            // 5. Compress to WebP with adaptive quality step-down to honor bandwidth & Firestore bounds
            var quality = preset.webpQuality
            var compressedBytes: ByteArray
            var base64: String
            var attempts = 0

            while (true) {
                val out = ByteArrayOutputStream()
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                workingBitmap.compress(format, quality, out)
                compressedBytes = out.toByteArray()
                base64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)

                if ((compressedBytes.size <= preset.targetMaxBytes && base64.length <= MAX_BASE64_BYTES) || attempts >= 5) {
                    break
                }
                attempts++
                quality = (quality - 10).coerceAtLeast(22)
                if (attempts >= 3 && base64.length > MAX_BASE64_BYTES) {
                    val downscaled = scaleDownByFactor(workingBitmap, 0.78f)
                    if (downscaled !== workingBitmap) {
                        workingBitmap.recycle()
                        workingBitmap = downscaled
                    }
                }
            }

            val finalWidth = workingBitmap.width
            val finalHeight = workingBitmap.height
            workingBitmap.recycle()

            val effectiveOriginal = if (originalBytes > 0L) originalBytes else (rawWidth.toLong() * rawHeight.toLong() / 2L)
            Result.success(
                CompressedImageResult(
                    base64Data = base64,
                    width = finalWidth,
                    height = finalHeight,
                    originalBytes = effectiveOriginal,
                    compressedBytes = compressedBytes.size
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
                } else 0L
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, targetMax: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        if (maxSide > targetMax) {
            while ((maxSide / inSampleSize) > targetMax * 2) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun transformBitmap(source: Bitmap, maxDim: Int, rotationDegrees: Float): Bitmap {
        val currentMax = max(source.width, source.height)
        val scale = if (currentMax > maxDim) maxDim.toFloat() / currentMax.toFloat() else 1f
        if (scale == 1f && rotationDegrees == 0f) return source

        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
            if (rotationDegrees != 0f) postRotate(rotationDegrees)
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun scaleDownByFactor(source: Bitmap, factor: Float): Bitmap {
        val newW = (source.width * factor).roundToInt().coerceAtLeast(120)
        val newH = (source.height * factor).roundToInt().coerceAtLeast(120)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }
}
