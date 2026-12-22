package com.example.strategy.model

import java.math.BigDecimal
import java.math.RoundingMode

enum class Timeframe(
    val durationMs: Long,
    val signalTtlMs: Long,
    val label: String,
    val displayLabel: String
) {
    M1(60_000L, 5_000L, "M1", "1m"),
    M2(120_000L, 8_000L, "M2", "2m"),
    M3(180_000L, 8_000L, "M3", "3m"),
    M5(300_000L, 5_000L, "M5", "5m"),
    M15(900_000L, 15_000L, "M15", "15m"),
    H1(3_600_000L, 15_000L, "H1", "1h"),
    H4(14_400_000L, 15_000L, "H4", "4h");

    companion object {
        val analysisOptions: List<Timeframe> = listOf(M1, M2, M3, M5)
    }
}

enum class MarketRegime {
    TRENDING_UP,
    TRENDING_DOWN,
    RANGING,
    HIGH_VOLATILITY,
    LOW_LIQUIDITY
}

enum class SignalDirection {
    LONG,
    SHORT,
    NEUTRAL
}

data class ClosedCandle(
    val openTimeMs: Long,
    val closeTimeMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val isClosed: Boolean
)

data class IndicatorSnapshot(
    val emaFast: Double,
    val emaSlow: Double,
    val emaTrend: Double,
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val atr14: Double,
    val calculatedAtCloseTimeMs: Long
)

sealed class FilterDecision {
    data object Passed : FilterDecision()
    data class Rejected(val code: String, val reason: String) : FilterDecision()
}

data class RiskRewardPlan(
    val entryPrice: BigDecimal,
    val stopLoss: BigDecimal,
    val takeProfit: BigDecimal,
    val riskRewardRatio: Double
)

object RiskRewardValidator {
    /**
     * Validates R:R geometry strictly to prevent sign inversion errors:
     * - LONG: stopLoss < entryPrice < takeProfit
     * - SHORT: takeProfit < entryPrice < stopLoss
     */
    fun validate(direction: SignalDirection, plan: RiskRewardPlan, minRatio: Double = 1.0): Boolean {
        if (!plan.riskRewardRatio.isFinite() || plan.riskRewardRatio < minRatio) return false
        return when (direction) {
            SignalDirection.LONG ->
                plan.stopLoss < plan.entryPrice && plan.entryPrice < plan.takeProfit
            SignalDirection.SHORT ->
                plan.takeProfit < plan.entryPrice && plan.entryPrice < plan.stopLoss
            SignalDirection.NEUTRAL -> false
        }
    }

    fun buildPlan(
        direction: SignalDirection,
        entryPrice: Double,
        atr14: Double,
        slAtrMultiplier: Double = 1.0,
        tpAtrMultiplier: Double = 1.8
    ): RiskRewardPlan? {
        if (!entryPrice.isFinite() || entryPrice <= 0.0) return null
        val safeAtr = if (atr14.isFinite() && atr14 > 0.0) atr14 else entryPrice * 0.001
        val riskDist = (safeAtr * slAtrMultiplier).coerceAtLeast(entryPrice * 0.0001)
        val rewardDist = (safeAtr * tpAtrMultiplier).coerceAtLeast(riskDist * 1.0)
        val ratio = rewardDist / riskDist

        val scale = if (entryPrice >= 100.0) 4 else 6
        val entry = BigDecimal.valueOf(entryPrice).setScale(scale, RoundingMode.HALF_UP)
        val sl: BigDecimal
        val tp: BigDecimal

        when (direction) {
            SignalDirection.LONG -> {
                sl = BigDecimal.valueOf(entryPrice - riskDist).setScale(scale, RoundingMode.HALF_UP)
                tp = BigDecimal.valueOf(entryPrice + rewardDist).setScale(scale, RoundingMode.HALF_UP)
            }
            SignalDirection.SHORT -> {
                sl = BigDecimal.valueOf(entryPrice + riskDist).setScale(scale, RoundingMode.HALF_UP)
                tp = BigDecimal.valueOf(entryPrice - rewardDist).setScale(scale, RoundingMode.HALF_UP)
            }
            SignalDirection.NEUTRAL -> return null
        }

        val plan = RiskRewardPlan(entry, sl, tp, ratio)
        return if (validate(direction, plan)) plan else null
    }
}

data class StrategySignal(
    val signalId: String,
    val symbol: String,
    val direction: SignalDirection,
    val regime: MarketRegime,
    val confidence: Double,
    val riskReward: RiskRewardPlan,
    val generatedAtWallMs: Long,
    val expiresAtWallMs: Long,
    val rationale: List<String>
)
