package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Stores sample Quotex calibration screenshots privately inside app internal storage,
 * keeping Portrait and Landscape files completely separate with zero broad storage permissions.
 */
class CalibrationSampleStore(private val context: Context) {

    companion object {
        private const val MAX_DIMENSION_PX = 1600
        private const val PORTRAIT_FILE = "calib_portrait.jpg"
        private const val LANDSCAPE_FILE = "calib_landscape.jpg"
        private const val JPEG_QUALITY = 92
    }

    private fun fileFor(isLandscape: Boolean): File =
        File(context.filesDir, if (isLandscape) LANDSCAPE_FILE else PORTRAIT_FILE)

    suspend fun loadSample(isLandscape: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val file = fileFor(isLandscape)
        if (!file.exists() || file.length() == 0L) return@withContext null
        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    suspend fun saveSample(isLandscape: Boolean, sourceUri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching null

            val maxRaw = max(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxRaw / (sampleSize * 2) >= MAX_DIMENSION_PX) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOpts)
            } ?: return@runCatching null

            val finalBitmap = scaleDownIfNeeded(decoded, MAX_DIMENSION_PX)
            if (finalBitmap !== decoded) {
                decoded.recycle()
            }

            val targetFile = fileFor(isLandscape)
            FileOutputStream(targetFile).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            finalBitmap
        }.getOrNull()
    }

    suspend fun clearSample(isLandscape: Boolean) = withContext(Dispatchers.IO) {
        val file = fileFor(isLandscape)
        if (file.exists()) {
            runCatching { file.delete() }
        }
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxEdge) return source
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val newW = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (source.height * ratio).roundToInt().coerceAtLeast(1)
        val matrix = Matrix().apply { postScale(newW.toFloat() / source.width, newH.toFloat() / source.height) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}
