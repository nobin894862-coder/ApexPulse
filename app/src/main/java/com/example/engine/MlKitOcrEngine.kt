package com.example.engine

import android.graphics.Bitmap
import com.example.domain.NormalizedRect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class MlKitOcrEngine {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognizeText(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result.text ?: "")
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume("")
            }
    }

    /**
     * Mandatory Stage 1 hardened path for Price Axis:
     * HSV blue pill mask (+ optional high-contrast fallback) -> bbox crop -> upscale -> binary threshold -> ML Kit.
     * Caller owns [keepPreviewBitmap]: when true, returned [MaskedCropResult.bitmap] is NOT recycled here.
     */
    suspend fun recognizeMaskedPrice(
        rawPriceCrop: Bitmap,
        allowHighContrastFallback: Boolean = true,
        keepPreviewBitmap: Boolean = false
    ): Pair<String, MaskedCropResult> {
        val masked = OcrFramePreprocessor.preprocessPriceCrop(
            source = rawPriceCrop,
            allowHighContrastFallback = allowHighContrastFallback
        )
        val processed = masked.bitmap ?: return "" to masked
        val text = try {
            recognizeText(processed)
        } finally {
            if (!keepPreviewBitmap) {
                processed.recycle()
            }
        }
        return text to masked
    }

    /**
     * Upscaled binary-threshold OCR for isolated Payout, Timer, and Pair zones.
     */
    suspend fun recognizePreprocessedText(rawCrop: Bitmap): String {
        val processed = OcrFramePreprocessor.preprocessTextCrop(rawCrop) ?: return ""
        return try {
            recognizeText(processed)
        } finally {
            processed.recycle()
        }
    }

    fun cropZone(source: Bitmap, rect: NormalizedRect): Bitmap? {
        val clamped = rect.clamped()
        val x = (clamped.left * source.width).toInt().coerceIn(0, source.width - 1)
        val y = (clamped.top * source.height).toInt().coerceIn(0, source.height - 1)
        val w = (clamped.width * source.width).toInt().coerceIn(1, source.width - x)
        val h = (clamped.height * source.height).toInt().coerceIn(1, source.height - y)
        return if (w >= 4 && h >= 4) {
            runCatching { Bitmap.createBitmap(source, x, y, w, h) }.getOrNull()
        } else {
            null
        }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
