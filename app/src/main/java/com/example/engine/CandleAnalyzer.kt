package com.example.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.example.domain.CandleColor

data class CandleMetrics(
    val color: CandleColor,
    val bodyRatio: Float,
    val upperWickRatio: Float,
    val lowerWickRatio: Float,
    val bullPixelCount: Int,
    val bearPixelCount: Int
)

object CandleAnalyzer {

    /**
     * Samples the rightmost active candle region of the CHART bitmap crop to determine
     * Quotex bullish (green) / bearish (red) candle color and wick/body geometry ratios.
     */
    fun analyzeLatestCandle(chartBitmap: Bitmap): CandleMetrics {
        val width = chartBitmap.width
        val height = chartBitmap.height
        if (width < 12 || height < 20) {
            return CandleMetrics(CandleColor.DOJI, 0f, 0f, 0f, 0, 0)
        }

        // Scan the rightmost 22% slice where the latest forming/closed candle appears
        val startX = (width * 0.72f).toInt().coerceIn(0, width - 1)
        val endX = (width * 0.96f).toInt().coerceIn(startX + 1, width)

        val rowCounts = IntArray(height)
        var maxRowCount = 0
        var bullCount = 0
        var bearCount = 0
        var topY = height
        var bottomY = 0
        val hsv = FloatArray(3)

        val stepX = ((endX - startX) / 48).coerceAtLeast(1)
        val stepY = (height / 120).coerceAtLeast(1)

        var y = 0
        while (y < height) {
            var countInRow = 0
            var x = startX
            while (x < endX) {
                val pixel = chartBitmap.getPixel(x, y)
                Color.colorToHSV(pixel, hsv)
                val hue = hsv[0]
                val sat = hsv[1]
                val value = hsv[2]

                if (sat > 0.35f && value > 0.25f) {
                    val isGreen = hue in 95f..168f
                    val isRed = hue <= 20f || hue >= 340f
                    if (isGreen) {
                        bullCount++
                        countInRow++
                    } else if (isRed) {
                        bearCount++
                        countInRow++
                    }
                }
                x += stepX
            }
            if (countInRow > 0) {
                rowCounts[y] = countInRow
                if (y < topY) topY = y
                if (y > bottomY) bottomY = y
                if (countInRow > maxRowCount) maxRowCount = countInRow
            }
            y += stepY
        }

        val totalRange = (bottomY - topY).coerceAtLeast(0)
        if (maxRowCount == 0 || totalRange < 4 || (bullCount + bearCount) < 12) {
            return CandleMetrics(CandleColor.DOJI, 0f, 0f, 0f, bullCount, bearCount)
        }

        // Body rows have horizontal density >= 55% of the widest candle row
        val bodyThreshold = (maxRowCount * 0.55f).coerceAtLeast(2f)
        var bodyTop = height
        var bodyBottom = 0
        for (row in topY..bottomY) {
            if (rowCounts[row] >= bodyThreshold) {
                if (row < bodyTop) bodyTop = row
                if (row > bodyBottom) bodyBottom = row
            }
        }

        if (bodyBottom <= bodyTop) {
            bodyTop = topY
            bodyBottom = bottomY
        }

        val bodyHeight = (bodyBottom - bodyTop).coerceAtLeast(0).toFloat()
        val upperWick = (bodyTop - topY).coerceAtLeast(0).toFloat()
        val lowerWick = (bottomY - bodyBottom).coerceAtLeast(0).toFloat()
        val rangeF = totalRange.toFloat().coerceAtLeast(1f)

        val bodyRatio = (bodyHeight / rangeF).coerceIn(0f, 1f)
        val upperWickRatio = (upperWick / rangeF).coerceIn(0f, 1f)
        val lowerWickRatio = (lowerWick / rangeF).coerceIn(0f, 1f)

        val color = when {
            bodyRatio < 0.14f -> CandleColor.DOJI
            bullCount > bearCount * 1.15f -> CandleColor.BULL
            bearCount > bullCount * 1.15f -> CandleColor.BEAR
            else -> CandleColor.DOJI
        }

        return CandleMetrics(
            color = color,
            bodyRatio = bodyRatio,
            upperWickRatio = upperWickRatio,
            lowerWickRatio = lowerWickRatio,
            bullPixelCount = bullCount,
            bearPixelCount = bearCount
        )
    }
}
