package com.example.strategy.engine

import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.IndicatorSnapshot
import com.example.strategy.model.MarketRegime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure, deterministic quantitative indicator calculators hardened against
 * look-ahead bias (isClosed == true only), NaN/Infinity propagation, and RSI divide-by-zero.
 */
object IndicatorCalculator {

    /**
     * Filters strictly to closed candles with finite positive OHLC values.
     */
    fun closedOnly(candles: List<ClosedCandle>): List<ClosedCandle> {
        return candles.filter { c ->
            c.isClosed &&
                c.open.isFinite() && c.open > 0.0 &&
                c.high.isFinite() && c.high > 0.0 &&
                c.low.isFinite() && c.low > 0.0 &&
                c.close.isFinite() && c.close > 0.0
        }.sortedBy { it.closeTimeMs }
    }

    /**
     * Calculates Exponential Moving Average (EMA) series while rejecting non-finite values
     * so corrupted ticks never poison EMA state.
     */
    fun calculateEmaSeries(values: List<Double>, period: Int): List<Double> {
        if (period <= 0) return emptyList()
        val finiteValues = values.filter { it.isFinite() }
        if (finiteValues.isEmpty()) return emptyList()

        val k = 2.0 / (period + 1.0)
        val result = ArrayList<Double>(finiteValues.size)
        var ema = finiteValues.first()
        result.add(ema)
        for (i in 1 until finiteValues.size) {
            val v = finiteValues[i]
            ema = (v * k) + (ema * (1.0 - k))
            result.add(ema)
        }
        return result
    }

    fun calculateEma(values: List<Double>, period: Int): Double {
        return calculateEmaSeries(values, period).lastOrNull() ?: Double.NaN
    }

    /**
     * Wilder-smoothed RSI-14 with explicit divide-by-zero protection:
     * - Both avgGain == 0 and avgLoss == 0 (flat market) -> 50.0
     * - avgLoss == 0 and avgGain > 0 (pure uptrend) -> 100.0
     * - Never returns NaN for valid non-empty finite closes.
     */
    fun calculateRsi14(closes: List<Double>, period: Int = 14): Double {
        val clean = closes.filter { it.isFinite() && it > 0.0 }
        if (clean.size < 2) return 50.0

        val effectivePeriod = period.coerceAtMost(clean.size - 1).coerceAtLeast(1)
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..effectivePeriod) {
            val diff = clean[i] - clean[i - 1]
            if (diff > 0.0) gainSum += diff else lossSum += abs(diff)
        }

        var avgGain = gainSum / effectivePeriod
        var avgLoss = lossSum / effectivePeriod

        for (i in (effectivePeriod + 1) until clean.size) {
            val diff = clean[i] - clean[i - 1]
            val gain = if (diff > 0.0) diff else 0.0
            val loss = if (diff < 0.0) abs(diff) else 0.0
            avgGain = ((avgGain * (effectivePeriod - 1)) + gain) / effectivePeriod
            avgLoss = ((avgLoss * (effectivePeriod - 1)) + loss) / effectivePeriod
        }

        return when {
            avgLoss == 0.0 && avgGain == 0.0 -> 50.0
            avgLoss == 0.0 -> 100.0
            avgGain == 0.0 -> 0.0
            else -> {
                val rs = avgGain / avgLoss
                (100.0 - (100.0 / (1.0 + rs))).coerceIn(0.0, 100.0)
            }
        }
    }

    data class MacdResult(val line: Double, val signal: Double, val histogram: Double)

    fun calculateMacd(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): MacdResult {
        val clean = closes.filter { it.isFinite() && it > 0.0 }
        if (clean.isEmpty()) return MacdResult(0.0, 0.0, 0.0)

        val fastSeries = calculateEmaSeries(clean, fastPeriod)
        val slowSeries = calculateEmaSeries(clean, slowPeriod)
        val count = minOf(fastSeries.size, slowSeries.size)
        val macdSeries = ArrayList<Double>(count)
        for (i in 0 until count) {
            macdSeries.add(fastSeries[i] - slowSeries[i])
        }
        val signalSeries = calculateEmaSeries(macdSeries, signalPeriod)
        val line = macdSeries.lastOrNull() ?: 0.0
        val signal = signalSeries.lastOrNull() ?: 0.0
        val hist = line - signal
        return MacdResult(
            line = if (line.isFinite()) line else 0.0,
            signal = if (signal.isFinite()) signal else 0.0,
            histogram = if (hist.isFinite()) hist else 0.0
        )
    }

    /**
     * Average True Range (ATR-14) over closed candles only.
     */
    fun calculateAtr14(candles: List<ClosedCandle>, period: Int = 14): Double {
        val closed = closedOnly(candles)
        if (closed.isEmpty()) return 0.0
        if (closed.size == 1) {
            return (closed[0].high - closed[0].low).coerceAtLeast(0.0)
        }

        val trueRanges = ArrayList<Double>(closed.size - 1)
        for (i in 1 until closed.size) {
            val cur = closed[i]
            val prevClose = closed[i - 1].close
            val tr = max(
                cur.high - cur.low,
                max(abs(cur.high - prevClose), abs(cur.low - prevClose))
            )
            if (tr.isFinite() && tr >= 0.0) trueRanges.add(tr)
        }
        if (trueRanges.isEmpty()) return 0.0

        val effectivePeriod = period.coerceAtMost(trueRanges.size).coerceAtLeast(1)
        var atr = trueRanges.take(effectivePeriod).average()
        for (i in effectivePeriod until trueRanges.size) {
            atr = ((atr * (effectivePeriod - 1)) + trueRanges[i]) / effectivePeriod
        }
        return if (atr.isFinite()) atr else 0.0
    }

    /**
     * Builds an IndicatorSnapshot strictly from isClosed == true candles.
     */
    fun snapshotFromClosedCandles(candles: List<ClosedCandle>): IndicatorSnapshot? {
        val closed = closedOnly(candles)
        if (closed.isEmpty()) return null

        val closes = closed.map { it.close }
        val emaFast = calculateEma(closes, 9)
        val emaSlow = calculateEma(closes, 21)
        val emaTrend = calculateEma(closes, 50)
        val rsi14 = calculateRsi14(closes, 14)
        val macd = calculateMacd(closes)
        val atr14 = calculateAtr14(closed, 14)
        val latestCloseTime = closed.last().closeTimeMs

        if (!emaFast.isFinite() || !emaSlow.isFinite() || !emaTrend.isFinite()) {
            return null
        }

        return IndicatorSnapshot(
            emaFast = emaFast,
            emaSlow = emaSlow,
            emaTrend = emaTrend,
            rsi14 = rsi14,
            macdLine = macd.line,
            macdSignal = macd.signal,
            macdHistogram = macd.histogram,
            atr14 = atr14,
            calculatedAtCloseTimeMs = latestCloseTime
        )
    }

    fun classifyMarketRegime(
        snapshot: IndicatorSnapshot,
        currentPrice: Double,
        minAtrRatio: Double = 0.00005,
        maxAtrRatio: Double = 0.03
    ): MarketRegime {
        if (!currentPrice.isFinite() || currentPrice <= 0.0) return MarketRegime.LOW_LIQUIDITY
        val atrRatio = snapshot.atr14 / currentPrice
        return when {
            atrRatio > maxAtrRatio -> MarketRegime.HIGH_VOLATILITY
            atrRatio < minAtrRatio -> MarketRegime.LOW_LIQUIDITY
            snapshot.emaFast > snapshot.emaSlow && currentPrice >= snapshot.emaSlow -> MarketRegime.TRENDING_UP
            snapshot.emaFast < snapshot.emaSlow && currentPrice <= snapshot.emaSlow -> MarketRegime.TRENDING_DOWN
            else -> MarketRegime.RANGING
        }
    }

    data class BollingerBandsResult(
        val upper: Double,
        val middle: Double,
        val lower: Double,
        val bandwidth: Double,
        val isSqueeze: Boolean
    )

    fun calculateBollingerBands(
        closes: List<Double>,
        period: Int = 20,
        stdDevMult: Double = 2.0
    ): BollingerBandsResult? {
        val clean = closes.filter { it.isFinite() && it > 0.0 }
        if (clean.size < 4) return null
        val windowSize = period.coerceAtMost(clean.size)
        val window = clean.takeLast(windowSize)
        val sma = window.average()
        if (!sma.isFinite() || sma <= 0.0) return null

        var sqSum = 0.0
        for (v in window) {
            val d = v - sma
            sqSum += d * d
        }
        val stdDev = sqrt(sqSum / windowSize)
        val upper = sma + (stdDev * stdDevMult)
        val lower = (sma - (stdDev * stdDevMult)).coerceAtLeast(0.0)
        val bandwidth = ((upper - lower) / sma).coerceAtLeast(0.0)
        // Tight band contraction (< 0.25% width) indicates squeeze breakout setup
        val isSqueeze = bandwidth in 0.0..0.0025
        return BollingerBandsResult(
            upper = upper,
            middle = sma,
            lower = lower,
            bandwidth = bandwidth,
            isSqueeze = isSqueeze
        )
    }

    data class StochasticResult(val k: Double, val d: Double)

    fun calculateStochastic(
        candles: List<ClosedCandle>,
        kPeriod: Int = 14,
        dSmooth: Int = 3
    ): StochasticResult? {
        val closed = closedOnly(candles)
        if (closed.size < 3) return null
        val lookback = kPeriod.coerceAtMost(closed.size)
        val kValues = ArrayList<Double>()

        val startIdx = (closed.size - dSmooth).coerceAtLeast(lookback - 1)
        for (endIdx in startIdx until closed.size) {
            val from = (endIdx - lookback + 1).coerceAtLeast(0)
            val slice = closed.subList(from, endIdx + 1)
            val highest = slice.maxOf { it.high }
            val lowest = slice.minOf { it.low }
            val span = highest - lowest
            val k = if (span <= 1e-9) 50.0 else ((closed[endIdx].close - lowest) / span) * 100.0
            kValues.add(k.coerceIn(0.0, 100.0))
        }
        val latestK = kValues.lastOrNull() ?: 50.0
        val latestD = if (kValues.isNotEmpty()) kValues.average() else latestK
        return StochasticResult(k = latestK, d = latestD)
    }

    fun calculateMacdPrevHistogram(
        closes: List<Double>,
        fastPeriod: Int = 12,
        slowPeriod: Int = 26,
        signalPeriod: Int = 9
    ): Double? {
        val clean = closes.filter { it.isFinite() && it > 0.0 }
        if (clean.size < 3) return null
        return calculateMacd(clean.dropLast(1), fastPeriod, slowPeriod, signalPeriod).histogram
    }
}
