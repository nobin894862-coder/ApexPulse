package com.example.engine

import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.domain.NormalizedRect
import kotlin.math.roundToInt

/**
 * Integer screen-space pixel rectangle aligned to the full physical display buffer
 * (matching MediaProjection capture coordinates, independent of status bar / notch / nav bar).
 */
data class PixelRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(1)
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/**
 * Pure Kotlin coordinate mapper converting between overlay view coordinates reported by
 * View.getLocationOnScreen() and full physical display normalized ratios (0.0f..1.0f).
 * Ensures zero status-bar / notch / gesture-bar drift between overlay boxes and MediaProjection frames.
 */
object ScreenCoordinateMapper {

    /**
     * Converts absolute physical screen-space pixels (from getLocationOnScreen) into a clamped
     * NormalizedRect (0.0f..1.0f) relative to the full physical display bounds.
     */
    fun toNormalizedRect(
        screenLeftPx: Int,
        screenTopPx: Int,
        widthPx: Int,
        heightPx: Int,
        displayWidthPx: Int,
        displayHeightPx: Int
    ): NormalizedRect {
        val safeW = displayWidthPx.coerceAtLeast(1).toFloat()
        val safeH = displayHeightPx.coerceAtLeast(1).toFloat()
        val safeBoxW = widthPx.coerceAtLeast(1).toFloat()
        val safeBoxH = heightPx.coerceAtLeast(1).toFloat()

        val l = (screenLeftPx.toFloat() / safeW).coerceIn(0f, 1f)
        val t = (screenTopPx.toFloat() / safeH).coerceIn(0f, 1f)
        val r = ((screenLeftPx.toFloat() + safeBoxW) / safeW).coerceIn(0f, 1f)
        val b = ((screenTopPx.toFloat() + safeBoxH) / safeH).coerceIn(0f, 1f)

        return NormalizedRect(l, t, r, b).clamped()
    }

    /**
     * Converts a saved NormalizedRect (0.0f..1.0f) back into exact absolute physical display pixels.
     */
    fun toScreenRectPx(
        rect: NormalizedRect,
        displayWidthPx: Int,
        displayHeightPx: Int
    ): PixelRect {
        val clamped = rect.clamped()
        val safeW = displayWidthPx.coerceAtLeast(1)
        val safeH = displayHeightPx.coerceAtLeast(1)

        val l = (clamped.left * safeW).roundToInt().coerceIn(0, safeW - 1)
        val t = (clamped.top * safeH).roundToInt().coerceIn(0, safeH - 1)
        val r = (clamped.right * safeW).roundToInt().coerceIn(l + 1, safeW)
        val b = (clamped.bottom * safeH).roundToInt().coerceIn(t + 1, safeH)
        return PixelRect(l, t, r, b)
    }

    /**
     * Clamps a dragged or resized overlay box so it stays strictly inside the full physical display
     * and never shrinks below usable touch/OCR minimums.
     */
    fun clampScreenBox(
        leftPx: Int,
        topPx: Int,
        widthPx: Int,
        heightPx: Int,
        displayWidthPx: Int,
        displayHeightPx: Int,
        minWidthPx: Int,
        minHeightPx: Int
    ): PixelRect {
        val safeDisplayW = displayWidthPx.coerceAtLeast(1)
        val safeDisplayH = displayHeightPx.coerceAtLeast(1)
        val safeMinW = minWidthPx.coerceIn(1, safeDisplayW)
        val safeMinH = minHeightPx.coerceIn(1, safeDisplayH)

        val clampedW = widthPx.coerceIn(safeMinW, safeDisplayW)
        val clampedH = heightPx.coerceIn(safeMinH, safeDisplayH)
        val clampedL = leftPx.coerceIn(0, (safeDisplayW - clampedW).coerceAtLeast(0))
        val clampedT = topPx.coerceIn(0, (safeDisplayH - clampedH).coerceAtLeast(0))

        return PixelRect(
            left = clampedL,
            top = clampedT,
            right = clampedL + clampedW,
            bottom = clampedT + clampedH
        )
    }

    /**
     * Determines orientation directly from physical display bounds (matches MediaProjection frame ratio).
     */
    fun isLandscape(displayWidthPx: Int, displayHeightPx: Int): Boolean {
        return displayWidthPx > displayHeightPx
    }

    /**
     * Reads full physical screen bounds including status bar, cutout/notch, and navigation bar.
     * Matches MediaProjection's full display buffer on both API 30+ (WindowMetrics) and API 24-29.
     */
    fun getFullDisplayBounds(windowManager: WindowManager): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.maximumWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }
}
