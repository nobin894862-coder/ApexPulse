package com.example.strategy.engine

import com.example.domain.ConfluenceFactorSnapshot
import com.example.domain.SignalType
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.IndicatorSnapshot

data class ConfluenceMatrixResult(
    val scorePercent: Int,
    val bias: SignalType,
    val factors: List<ConfluenceFactorSnapshot>,
    val bbSqueezeActive: Boolean,
    val bbBandwidth: Double?,
    val stochK: Double?,
    val stochD: Double?
)

/**
 * Feature B: Multi-Indicator Confluence Matrix.
 * Aggregates 5 quantitative signals from strictly closed candles + S/R Price Action
 * into a calibrated 0%..100% directional confidence score:
 * 1. EMA 9 / 21 Trend Alignment (20 pts)
 * 2. RSI-14 Momentum & Safe Zone (20 pts)
 * 3. MACD (12, 26, 9) Histogram / Crossover (20 pts)
 * 4. Bollinger Bands (20, 2.0) Position + Squeeze Breakout (20 pts)
 * 5. Stochastic (14, 3) %K/%D Cross + S/R Rejection (20 pts)
 */
object ConfluenceEngine {

    fun evaluate(
        closedCandles: List<ClosedCandle>,
        indicators: IndicatorSnapshot?,
        latestPrice: Double?,
        primarySrSignal: SignalType
    ): ConfluenceMatrixResult {
        val validClosed = IndicatorCalculator.closedOnly(closedCandles)
        val closes = validClosed.map { it.close }
        val bb = IndicatorCalculator.calculateBollingerBands(closes)
        val stoch = IndicatorCalculator.calculateStochastic(validClosed)
        val prevHist = IndicatorCalculator.calculateMacdPrevHistogram(closes)

        var bullPoints = 0
        var bearPoints = 0
        val factors = ArrayList<ConfluenceFactorSnapshot>(5)

        // 1. EMA 9/21 Alignment (20 pts)
        val emaTag = when {
            indicators == null -> "NEUTRAL"
            indicators.emaFast > indicators.emaSlow -> {
                bullPoints += 20
                "BULL"
            }
            indicators.emaFast < indicators.emaSlow -> {
                bearPoints += 20
                "BEAR"
            }
            else -> "NEUTRAL"
        }
        factors.add(ConfluenceFactorSnapshot("EMA 9/21", emaTag, 20))

        // 2. RSI-14 Momentum (20 pts)
        val rsiTag = when {
            indicators == null -> "NEUTRAL"
            indicators.rsi14 in 52.0..73.0 -> {
                bullPoints += 20
                "BULL"
            }
            indicators.rsi14 in 27.0..48.0 -> {
                bearPoints += 20
                "BEAR"
            }
            else -> "NEUTRAL"
        }
        factors.add(ConfluenceFactorSnapshot("RSI-14", rsiTag, 20))

        // 3. MACD Crossover / Histogram Expansion (20 pts)
        val macdTag = when {
            indicators == null -> "NEUTRAL"
            indicators.macdHistogram > 0.0 && (prevHist == null || indicators.macdHistogram >= prevHist) -> {
                bullPoints += 20
                "BULL"
            }
            indicators.macdHistogram < 0.0 && (prevHist == null || indicators.macdHistogram <= prevHist) -> {
                bearPoints += 20
                "BEAR"
            }
            else -> "NEUTRAL"
        }
        factors.add(ConfluenceFactorSnapshot("MACD 12/26/9", macdTag, 20))

        // 4. Bollinger Bands (20, 2.0) + Squeeze (20 pts)
        val bbTag = when {
            bb == null || latestPrice == null -> "NEUTRAL"
            latestPrice >= bb.middle && (bb.isSqueeze || latestPrice < bb.upper) -> {
                bullPoints += 20
                "BULL"
            }
            latestPrice <= bb.middle && (bb.isSqueeze || latestPrice > bb.lower) -> {
                bearPoints += 20
                "BEAR"
            }
            else -> "NEUTRAL"
        }
        val bbLabel = if (bb?.isSqueeze == true) "BB SQUEEZE" else "BB 20/2"
        factors.add(ConfluenceFactorSnapshot(bbLabel, bbTag, 20))

        // 5. Stochastic %K/%D + S/R Price Action (20 pts)
        val stochBull = stoch != null && stoch.k > stoch.d && stoch.k < 82.0
        val stochBear = stoch != null && stoch.k < stoch.d && stoch.k > 18.0
        val paTag = when {
            primarySrSignal == SignalType.UP && (stoch == null || stochBull) -> {
                bullPoints += 20
                "BULL"
            }
            primarySrSignal == SignalType.DOWN && (stoch == null || stochBear) -> {
                bearPoints += 20
                "BEAR"
            }
            stochBull -> {
                bullPoints += 12
                "BULL"
            }
            stochBear -> {
                bearPoints += 12
                "BEAR"
            }
            else -> "NEUTRAL"
        }
        factors.add(ConfluenceFactorSnapshot("STOCH + S/R", paTag, 20))

        val dominantScore: Int
        val bias: SignalType
        when {
            bullPoints > bearPoints && bullPoints >= 40 -> {
                dominantScore = bullPoints.coerceIn(0, 100)
                bias = SignalType.UP
            }
            bearPoints > bullPoints && bearPoints >= 40 -> {
                dominantScore = bearPoints.coerceIn(0, 100)
                bias = SignalType.DOWN
            }
            else -> {
                dominantScore = maxOf(bullPoints, bearPoints).coerceIn(0, 100)
                bias = SignalType.WAIT
            }
        }

        return ConfluenceMatrixResult(
            scorePercent = dominantScore,
            bias = bias,
            factors = factors,
            bbSqueezeActive = bb?.isSqueeze ?: false,
            bbBandwidth = bb?.bandwidth,
            stochK = stoch?.k,
            stochD = stoch?.d
        )
    }
}
