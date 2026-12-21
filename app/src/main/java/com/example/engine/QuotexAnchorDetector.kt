package com.example.engine

import android.graphics.Bitmap
import com.example.domain.NormalizedRect

data class AnchorCheckResult(
    val isOnChart: Boolean,
    val buyFound: Boolean,
    val sellFound: Boolean,
    val buyCoverage: Float,
    val sellCoverage: Float,
    val statusCode: String
)

/**
 * Stage 4: Quotex UI Anchor Detector & Dynamic Auto-Pause.
 * Verifies presence of the Green Buy button and Red Sell button BEFORE calling ML Kit.
 * Supports automatic bottom/right region scanning across phone sizes & orientations,
 * as well as optional user-calibrated anchor boxes.
 */
object QuotexAnchorDetector {

    // Quotex Green Buy button HSV band
    private const val BUY_HUE_MIN = 92f
    private const val BUY_HUE_MAX = 165f
    private const val BUY_SAT_MIN = 0.36f
    private const val BUY_VAL_MIN = 0.28f

    // Quotex Red Sell button HSV band (wraps across 0°/360°)
    private const val SELL_HUE_LOW_MAX = 18f
    private const val SELL_HUE_HIGH_MIN = 340f
    private const val SELL_SAT_MIN = 0.36f
    private const val SELL_VAL_MIN = 0.28f

    // Minimum fraction of sampled pixels matching green/red in the anchor search region
    private const val MIN_AUTO_COVERAGE = 0.025f
    private const val MIN_CALIBRATED_COVERAGE = 0.12f

    fun defaultBuyRegion(isLandscape: Boolean): NormalizedRect {
        return if (isLandscape) {
            NormalizedRect(0.80f, 0.38f, 0.99f, 0.72f)
        } else {
            NormalizedRect(0.50f, 0.74f, 0.98f, 0.97f)
        }
    }

    fun defaultSellRegion(isLandscape: Boolean): NormalizedRect {
        return if (isLandscape) {
            NormalizedRect(0.80f, 0.62f, 0.99f, 0.96f)
        } else {
            NormalizedRect(0.02f, 0.74f, 0.52f, 0.97f)
        }
    }

    /**
     * Pure JVM anchor verification over an ARGB PixelBuffer.
     */
    fun detectFromPixels(
        frame: PixelBuffer,
        isLandscape: Boolean,
        useCalibratedAnchors: Boolean = false,
        calibratedBuyRect: NormalizedRect? = null,
        calibratedSellRect: NormalizedRect? = null
    ): AnchorCheckResult {
        if (frame.width < 12 || frame.height < 12 || frame.pixels.size < frame.width * frame.height) {
            return AnchorCheckResult(
                isOnChart = false,
                buyFound = false,
                sellFound = false,
                buyCoverage = 0f,
                sellCoverage = 0f,
                statusCode = "NOT_ON_CHART"
            )
        }

        val buyRect = if (useCalibratedAnchors && calibratedBuyRect != null) {
            calibratedBuyRect.clamped()
        } else {
            defaultBuyRegion(isLandscape)
        }
        val sellRect = if (useCalibratedAnchors && calibratedSellRect != null) {
            calibratedSellRect.clamped()
        } else {
            defaultSellRegion(isLandscape)
        }

        val threshold = if (useCalibratedAnchors) MIN_CALIBRATED_COVERAGE else MIN_AUTO_COVERAGE
        val buyCov = sampleCoverage(frame, buyRect, isBuy = true)
        val sellCov = sampleCoverage(frame, sellRect, isBuy = false)

        // If auto-scan split misses side-by-side swapped buttons on unusual layouts, check shared panel once
        var finalBuyCov = buyCov
        var finalSellCov = sellCov
        if (!useCalibratedAnchors && (buyCov < threshold || sellCov < threshold)) {
            val sharedPanel = if (isLandscape) {
                NormalizedRect(0.76f, 0.25f, 1.0f, 0.98f)
            } else {
                NormalizedRect(0.0f, 0.72f, 1.0f, 0.99f)
            }
            if (finalBuyCov < threshold) {
                finalBuyCov = maxOf(finalBuyCov, sampleCoverage(frame, sharedPanel, isBuy = true))
            }
            if (finalSellCov < threshold) {
                finalSellCov = maxOf(finalSellCov, sampleCoverage(frame, sharedPanel, isBuy = false))
            }
        }

        val buyFound = finalBuyCov >= threshold
        val sellFound = finalSellCov >= threshold
        val onChart = buyFound && sellFound

        return AnchorCheckResult(
            isOnChart = onChart,
            buyFound = buyFound,
            sellFound = sellFound,
            buyCoverage = finalBuyCov,
            sellCoverage = finalSellCov,
            statusCode = if (onChart) "OK" else "NOT_ON_CHART"
        )
    }

    /**
     * Android Bitmap wrapper using fast strided sampling (<2ms on phone frames).
     */
    fun detect(
        fullFrame: Bitmap,
        isLandscape: Boolean,
        useCalibratedAnchors: Boolean = false,
        calibratedBuyRect: NormalizedRect? = null,
        calibratedSellRect: NormalizedRect? = null
    ): AnchorCheckResult {
        if (fullFrame.isRecycled || fullFrame.width < 12 || fullFrame.height < 12) {
            return AnchorCheckResult(false, false, false, 0f, 0f, "NOT_ON_CHART")
        }
        val w = fullFrame.width
        val h = fullFrame.height
        val pixels = IntArray(w * h)
        fullFrame.getPixels(pixels, 0, w, 0, 0, w, h)
        return detectFromPixels(
            frame = PixelBuffer(pixels, w, h),
            isLandscape = isLandscape,
            useCalibratedAnchors = useCalibratedAnchors,
            calibratedBuyRect = calibratedBuyRect,
            calibratedSellRect = calibratedSellRect
        )
    }

    private fun sampleCoverage(frame: PixelBuffer, rect: NormalizedRect, isBuy: Boolean): Float {
        val x0 = (rect.left * frame.width).toInt().coerceIn(0, frame.width - 1)
        val y0 = (rect.top * frame.height).toInt().coerceIn(0, frame.height - 1)
        val x1 = (rect.right * frame.width).toInt().coerceIn(x0 + 1, frame.width)
        val y1 = (rect.bottom * frame.height).toInt().coerceIn(y0 + 1, frame.height)

        val stepX = ((x1 - x0) / 48).coerceAtLeast(1)
        val stepY = ((y1 - y0) / 48).coerceAtLeast(1)
        val hsv = FloatArray(3)
        var total = 0
        var matched = 0

        var y = y0
        while (y < y1) {
            val rowOff = y * frame.width
            var x = x0
            while (x < x1) {
                OcrFramePreprocessor.argbToHsv(frame.pixels[rowOff + x], hsv)
                val h = hsv[0]
                val s = hsv[1]
                val v = hsv[2]
                val hit = if (isBuy) {
                    h in BUY_HUE_MIN..BUY_HUE_MAX && s >= BUY_SAT_MIN && v >= BUY_VAL_MIN
                } else {
                    (h <= SELL_HUE_LOW_MAX || h >= SELL_HUE_HIGH_MIN) && s >= SELL_SAT_MIN && v >= SELL_VAL_MIN
                }
                if (hit) matched++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total > 0) matched.toFloat() / total.toFloat() else 0f
    }
}
