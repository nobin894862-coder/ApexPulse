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
