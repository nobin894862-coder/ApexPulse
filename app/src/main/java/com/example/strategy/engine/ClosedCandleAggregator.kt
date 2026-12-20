package com.example.strategy.engine

import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.Timeframe

/**
 * Aggregates validated OCR price ticks into timeframe candles, emitting strictly
 * closed candles (isClosed == true) when a bucket rolls over to eliminate look-ahead bias.
 */
class ClosedCandleAggregator(
    private val maxClosedHistory: Int = 120
) {
    private val closedCandles = mutableMapOf<Timeframe, ArrayDeque<ClosedCandle>>()
    private val formingCandles = mutableMapOf<Timeframe, MutableBucket>()
    private var activeSymbol: String = ""

    private data class MutableBucket(
        val openTimeMs: Long,
        val closeTimeMs: Long,
        val open: Double,
        var high: Double,
        var low: Double,
        var close: Double
    )

    fun resetIfSymbolChanged(symbol: String) {
        if (symbol.isNotBlank() && symbol != "--" && symbol != activeSymbol) {
            closedCandles.clear()
            formingCandles.clear()
            activeSymbol = symbol
        }
    }

    fun pushTick(symbol: String, price: Double, timestampMs: Long) {
        if (!price.isFinite() || price <= 0.0) return
        resetIfSymbolChanged(symbol)

        for (tf in Timeframe.entries) {
            val bucketOpen = (timestampMs / tf.durationMs) * tf.durationMs
            val bucketClose = bucketOpen + tf.durationMs - 1L
            val existing = formingCandles[tf]

            if (existing == null) {
                formingCandles[tf] = MutableBucket(bucketOpen, bucketClose, price, price, price, price)
            } else if (bucketOpen > existing.openTimeMs) {
                // Close previous bucket cleanly before starting the new forming candle
                val finalized = ClosedCandle(
                    openTimeMs = existing.openTimeMs,
                    closeTimeMs = existing.closeTimeMs,
                    open = existing.open,
                    high = existing.high,
                    low = existing.low,
                    close = existing.close,
                    isClosed = true
                )
                val deque = closedCandles.getOrPut(tf) { ArrayDeque(maxClosedHistory) }
                if (deque.size >= maxClosedHistory) {
                    deque.removeFirst()
                }
                deque.addLast(finalized)
                formingCandles[tf] = MutableBucket(bucketOpen, bucketClose, price, price, price, price)
            } else {
                if (price > existing.high) existing.high = price
                if (price < existing.low) existing.low = price
                existing.close = price
            }
        }
    }

    fun getClosedCandles(timeframe: Timeframe): List<ClosedCandle> =
        closedCandles[timeframe]?.toList().orEmpty()

    fun getLatestClosedCandle(timeframe: Timeframe): ClosedCandle? =
        closedCandles[timeframe]?.lastOrNull()

    fun getClosedCount(timeframe: Timeframe): Int =
        closedCandles[timeframe]?.size ?: 0
}
