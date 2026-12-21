package com.example.engine

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PriceMaskMode(val shortLabel: String) {
    BLUE_PILL("BLUE"),
    HIGH_CONTRAST_FALLBACK("FALLBACK"),
    NONE("NONE")
}

data class PixelBuffer(
    val pixels: IntArray,
    val width: Int,
    val height: Int
)

data class MaskedCropResult(
    val bitmap: Bitmap?,
    val maskMode: PriceMaskMode,
    val matchedPixelCount: Int,
    val bboxWidth: Int,
    val bboxHeight: Int
)

data class RawMaskResult(
    val pixels: IntArray,
    val width: Int,
    val height: Int,
    val maskMode: PriceMaskMode,
    val matchedPixelCount: Int,
    val bboxWidth: Int,
    val bboxHeight: Int
)

/**
 * Stage 1 Visual Pre-processing & Color Masking pipeline.
 * Pure ARGB pixel math is kept separate from Android Bitmap wrappers so it is 100% JVM unit-testable.
 * Prohibits feeding raw unprocessed Price Axis crops directly to ML Kit.
 */
object OcrFramePreprocessor {

    // Quotex live blue price badge HSV band (covers ~#0070FF to #38BDF8 and slightly dimmed themes)
    private const val BLUE_HUE_MIN = 188f
    private const val BLUE_HUE_MAX = 240f
    private const val BLUE_SAT_MIN = 0.40f
    private const val BLUE_VAL_MIN = 0.34f

    private const val MIN_BLUE_PIXELS = 18
    private const val MIN_FALLBACK_PIXELS = 18
    private const val UPSCALE_FACTOR = 2.5f
    private const val QUIET_PAD_PX = 10

    /**
     * Pure JVM-compatible RGB -> HSV conversion (H in [0,360), S,V in [0,1]).
     */
    fun argbToHsv(argb: Int, out: FloatArray) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC

        val hue = when {
            delta <= 0.0001f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val sat = if (maxC <= 0.0001f) 0f else delta / maxC
        out[0] = hue
        out[1] = sat
        out[2] = maxC
    }

    fun isLiveBluePillPixel(argb: Int, hsvScratch: FloatArray): Boolean {
        argbToHsv(argb, hsvScratch)
        return hsvScratch[0] in BLUE_HUE_MIN..BLUE_HUE_MAX &&
            hsvScratch[1] >= BLUE_SAT_MIN &&
            hsvScratch[2] >= BLUE_VAL_MIN
    }

    fun lumaOf(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return ((r * 299) + (g * 587) + (b * 114)) / 1000
    }

    /**
     * Isolates the live blue price pill from raw Price Axis pixels, crops tightly to its
     * densest bounding box, upscales, and converts to binary black-on-white digits for OCR.
     * Falls back to high-contrast pill isolation only when [allowHighContrastFallback] is true
     * and no blue pill satisfies pixel coverage.
     */
    fun maskAndThresholdPricePixels(
        input: PixelBuffer,
        allowHighContrastFallback: Boolean = true,
        scaleFactor: Float = UPSCALE_FACTOR
    ): RawMaskResult {
        val w = input.width
        val h = input.height
        val src = input.pixels
        if (w < 6 || h < 6 || src.size < w * h) {
            return RawMaskResult(IntArray(0), 0, 0, PriceMaskMode.NONE, 0, 0, 0)
        }

        val hsv = FloatArray(3)
        val blueMask = BooleanArray(w * h)
        var blueCount = 0

        for (i in 0 until w * h) {
            if (isLiveBluePillPixel(src[i], hsv)) {
                blueMask[i] = true
                blueCount++
            }
        }

        val chosenMode: PriceMaskMode
        val activeMask: BooleanArray
        val activeCount: Int

        if (blueCount >= MIN_BLUE_PIXELS) {
            chosenMode = PriceMaskMode.BLUE_PILL
            activeMask = blueMask
            activeCount = blueCount
        } else if (allowHighContrastFallback) {
            // Optional fallback: locate high-contrast bright text/pill band ignoring dark Obsidian bg
            val fallbackMask = BooleanArray(w * h)
            var fbCount = 0
            for (i in 0 until w * h) {
                val lum = lumaOf(src[i])
                if (lum >= 185) {
                    fallbackMask[i] = true
                    fbCount++
                }
            }
            if (fbCount >= MIN_FALLBACK_PIXELS) {
                chosenMode = PriceMaskMode.HIGH_CONTRAST_FALLBACK
                activeMask = fallbackMask
                activeCount = fbCount
            } else {
                return RawMaskResult(IntArray(0), 0, 0, PriceMaskMode.NONE, 0, 0, 0)
            }
        } else {
            return RawMaskResult(IntArray(0), 0, 0, PriceMaskMode.NONE, 0, 0, 0)
        }

        // Find tight bounding box of the densest row band (drops isolated noise pixels/grid lines)
        val rowCounts = IntArray(h)
        for (y in 0 until h) {
            var c = 0
            val offset = y * w
            for (x in 0 until w) {
                if (activeMask[offset + x]) c++
            }
            rowCounts[y] = c
        }

        val peakRowCount = rowCounts.maxOrNull() ?: 0
        if (peakRowCount < 4) {
            return RawMaskResult(IntArray(0), 0, 0, PriceMaskMode.NONE, activeCount, 0, 0)
        }

        // Select the single contiguous vertical band containing the peak row (isolates 1 live pill)
        val rowThreshold = max(3, (peakRowCount * 0.25f).toInt())
        val peakY = rowCounts.indexOfFirst { it == peakRowCount }
        var top = peakY
        while (top > 0 && rowCounts[top - 1] >= rowThreshold) top--
        var bottom = peakY
        while (bottom < h - 1 && rowCounts[bottom + 1] >= rowThreshold) bottom++

        val colCounts = IntArray(w)
        for (y in top..bottom) {
            val offset = y * w
            for (x in 0 until w) {
                if (activeMask[offset + x]) colCounts[x]++
            }
        }
        val peakColCount = colCounts.maxOrNull() ?: 0
        val colThreshold = max(2, (peakColCount * 0.2f).toInt())
        var left = colCounts.indexOfFirst { it >= colThreshold }
        var right = colCounts.indexOfLast { it >= colThreshold }
        if (left < 0 || right < left) {
            return RawMaskResult(IntArray(0), 0, 0, PriceMaskMode.NONE, activeCount, 0, 0)
        }

        // Add subtle inward-safe margin (clamped to crop bounds)
        val margin = 3
        left = (left - margin).coerceAtLeast(0)
        right = (right + margin).coerceAtMost(w - 1)
        top = (top - margin).coerceAtLeast(0)
        bottom = (bottom + margin).coerceAtMost(h - 1)

        val bboxW = (right - left + 1).coerceAtLeast(1)
        val bboxH = (bottom - top + 1).coerceAtLeast(1)

        // Compute adaptive binary threshold strictly on pixels inside the isolated pill bbox
        var sumLum = 0L
        var maxLum = 0
        var minLum = 255
        var sampleTotal = 0
        for (y in top..bottom) {
            val rowOff = y * w
            for (x in left..right) {
                val lum = lumaOf(src[rowOff + x])
                sumLum += lum
                if (lum > maxLum) maxLum = lum
                if (lum < minLum) minLum = lum
                sampleTotal++
            }
        }
        val meanLum = if (sampleTotal > 0) (sumLum / sampleTotal).toInt() else 128
        // White digits inside a blue/dark pill are brighter than background
        val dynamicThreshold = ((meanLum + maxLum) / 2).coerceIn(135, 220)
        val fallbackDarkBg = meanLum < 128

        val binaryBbox = IntArray(bboxW * bboxH)
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()

        for (y in 0 until bboxH) {
            val srcOff = (top + y) * w + left
            val dstOff = y * bboxW
            for (x in 0 until bboxW) {
                val argb = src[srcOff + x]
                val lum = lumaOf(argb)
                val isForegroundDigit = if (chosenMode == PriceMaskMode.BLUE_PILL) {
                    // Digits on blue pill are bright (white) inside/near blue background
                    lum >= dynamicThreshold && !isLiveBluePillPixel(argb, hsv)
                } else {
                    if (fallbackDarkBg) lum >= dynamicThreshold else lum <= ((meanLum + minLum) / 2).coerceIn(60, 145)
                }
                binaryBbox[dstOff + x] = if (isForegroundDigit) black else white
            }
        }

        // Upscale + pad with quiet white border for razor-sharp ML Kit digit recognition
        val clampedScale = scaleFactor.coerceIn(1.0f, 4.0f)
        val scaledW = (bboxW * clampedScale).roundToInt().coerceAtLeast(bboxW)
        val scaledH = (bboxH * clampedScale).roundToInt().coerceAtLeast(bboxH)
        val outW = scaledW + QUIET_PAD_PX * 2
        val outH = scaledH + QUIET_PAD_PX * 2
        val outPixels = IntArray(outW * outH) { white }

        for (sy in 0 until scaledH) {
            val srcY = ((sy * bboxH) / scaledH).coerceIn(0, bboxH - 1)
            val dstRow = (sy + QUIET_PAD_PX) * outW + QUIET_PAD_PX
            val srcRow = srcY * bboxW
            for (sx in 0 until scaledW) {
                val srcX = ((sx * bboxW) / scaledW).coerceIn(0, bboxW - 1)
                outPixels[dstRow + sx] = binaryBbox[srcRow + srcX]
            }
        }

        return RawMaskResult(
            pixels = outPixels,
            width = outW,
            height = outH,
            maskMode = chosenMode,
            matchedPixelCount = activeCount,
            bboxWidth = bboxW,
            bboxHeight = bboxH
        )
    }

    /**
     * Android Bitmap wrapper for Stage 1 price pill isolation, upscaling, and binary thresholding.
     */
    fun preprocessPriceCrop(
        source: Bitmap,
        allowHighContrastFallback: Boolean = true
    ): MaskedCropResult {
        if (source.isRecycled || source.width < 6 || source.height < 6) {
            return MaskedCropResult(null, PriceMaskMode.NONE, 0, 0, 0)
        }
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val result = maskAndThresholdPricePixels(
            PixelBuffer(pixels, w, h),
            allowHighContrastFallback = allowHighContrastFallback
        )
        if (result.maskMode == PriceMaskMode.NONE || result.width <= 0 || result.height <= 0) {
            return MaskedCropResult(null, result.maskMode, result.matchedPixelCount, 0, 0)
        }
        val bmp = Bitmap.createBitmap(result.width, result.height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(result.pixels, 0, result.width, 0, 0, result.width, result.height)
        return MaskedCropResult(
            bitmap = bmp,
            maskMode = result.maskMode,
            matchedPixelCount = result.matchedPixelCount,
            bboxWidth = result.bboxWidth,
            bboxHeight = result.bboxHeight
        )
    }

    /**
     * Lightweight upscale + high-contrast binary threshold for Payout / Timer / Pair zones.
     */
    fun preprocessTextCrop(source: Bitmap, scaleFactor: Float = 2.0f): Bitmap? {
        if (source.isRecycled || source.width < 4 || source.height < 4) return null
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        var sumLum = 0L
        var maxLum = 0
        for (px in src) {
            val l = lumaOf(px)
            sumLum += l
            if (l > maxLum) maxLum = l
        }
        val meanLum = (sumLum / src.size).toInt()
        val threshold = ((meanLum + maxLum) / 2).coerceIn(115, 205)

        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val scaledW = (w * scaleFactor).roundToInt().coerceIn(w, w * 3)
        val scaledH = (h * scaleFactor).roundToInt().coerceIn(h, h * 3)
        val pad = 8
        val outW = scaledW + pad * 2
        val outH = scaledH + pad * 2
        val out = IntArray(outW * outH) { white }

        for (sy in 0 until scaledH) {
            val srcY = ((sy * h) / scaledH).coerceIn(0, h - 1)
            val dstRow = (sy + pad) * outW + pad
            val srcRow = srcY * w
            for (sx in 0 until scaledW) {
                val srcX = ((sx * w) / scaledW).coerceIn(0, w - 1)
                val lum = lumaOf(src[srcRow + srcX])
                // Invert white/bright UI labels on dark Quotex background to black-on-white
                out[dstRow + sx] = if (lum >= threshold) black else white
            }
        }
        val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, outW, 0, 0, outW, outH)
        return bmp
    }
}
