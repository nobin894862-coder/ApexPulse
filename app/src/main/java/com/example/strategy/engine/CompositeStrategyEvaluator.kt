package com.example.strategy.engine

import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.strategy.filter.MarketFilterConfig
import com.example.strategy.filter.MarketFilterEngine
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.FilterDecision
import com.example.strategy.model.IndicatorSnapshot
import com.example.strategy.model.MarketRegime
import com.example.strategy.model.RiskRewardValidator
import com.example.strategy.model.SignalDirection
import com.example.strategy.model.StrategySignal
import com.example.strategy.model.Timeframe
import java.util.UUID

data class StrategyEvaluationOutput(
    val filterDecision: FilterDecision,
    val regime: MarketRegime,
    val indicators: IndicatorSnapshot?,
    val strategySignal: StrategySignal?,
    val inferenceDurationMs: Double,
    val isBudgetExceeded: Boolean
)

/**
 * Module 2 Strategy Layer wrapping the primary S/R rejection + candle body signal
 * with closed-candle verification, MarketFilterEngine, EMA + RSI-14 confirmation filter,
 * RiskRewardPlan sign checks, Signal TTL stamping, and 50 ms inference budget guard.
 */
class CompositeStrategyEvaluator {

    companion object {
        const val INFERENCE_BUDGET_MS = 50.0
    }

    fun evaluate(
        symbol: String,
        timeframe: Timeframe,
        latestPrice: Double,
        primarySrSignal: SignalType,
        closedCandles: List<ClosedCandle>,
        nowWallMs: Long,
        settings: ScannerSettings,
        enforceCandleFreshness: Boolean = true,
        isOtc: Boolean = false
    ): StrategyEvaluationOutput {
        val nanoStart = System.nanoTime()

        // 1. Strict closed-candle slice (zero look-ahead bias)
        val validClosed = IndicatorCalculator.closedOnly(closedCandles)
        val latestClosed = validClosed.lastOrNull()

        if (enforceCandleFreshness && latestClosed != null) {
            if (!latestClosed.isClosed) {
                return buildRejectedOutput(
                    nanoStart = nanoStart,
                    code = "CANDLE_NOT_CLOSED",
                    reason = "Forming candle rejected to prevent look-ahead bias.",
                    regime = MarketRegime.RANGING,
                    indicators = null
                )
            }
            val ageMs = nowWallMs - latestClosed.closeTimeMs
            if (ageMs > 2L * timeframe.durationMs) {
                return buildRejectedOutput(
                    nanoStart = nanoStart,
                    code = "CANDLE_STALE",
                    reason = "Closed candle age ${ageMs}ms exceeds 2x ${timeframe.label} duration.",
                    regime = MarketRegime.LOW_LIQUIDITY,
                    indicators = null
                )
            }
        }

        // 2. Deterministic NaN-safe indicator calculation
        val indicators = IndicatorCalculator.snapshotFromClosedCandles(validClosed)
        val regime = if (indicators != null) {
            IndicatorCalculator.classifyMarketRegime(
                snapshot = indicators,
                currentPrice = latestPrice,
                minAtrRatio = settings.minAtrRatio,
                maxAtrRatio = settings.maxAtrRatio
            )
        } else {
            MarketRegime.RANGING
        }

        // 3. Stage 1 Market Filter Gate
        val filterEngine = MarketFilterEngine(
            MarketFilterConfig(
                maxSpreadBps = settings.maxSpreadBps,
                minAtrRatio = settings.minAtrRatio,
                maxAtrRatio = settings.maxAtrRatio,
                allowedUtcStartHour = settings.allowedUtcStartHour,
                allowedUtcEndHour = settings.allowedUtcEndHour,
                isNewsBlackoutActive = settings.isNewsBlackoutActive,
                enableWarmupGuard = settings.enableWarmupGuard,
                enableUtcSessionGuard = settings.enableUtcSessionGuard,
                enableSpreadGuard = settings.enableSpreadGuard,
                enableAtrGuard = settings.enableAtrFilter
            )
        )
        val filterDecision = filterEngine.evaluate(
            midPrice = latestPrice,
            optionalSpreadBps = settings.optionalSpreadBps,
            indicators = indicators,
            nowWallMs = nowWallMs,
            closedCandleCount = validClosed.size,
            isOtc = isOtc,
            marketMode = settings.marketMode
        )

        if (filterDecision is FilterDecision.Rejected) {
            val elapsedMs = (System.nanoTime() - nanoStart) / 1_000_000.0
            return StrategyEvaluationOutput(
                filterDecision = filterDecision,
                regime = regime,
                indicators = indicators,
                strategySignal = null,
                inferenceDurationMs = elapsedMs,
                isBudgetExceeded = elapsedMs > INFERENCE_BUDGET_MS
            )
        }

        // 4. Primary S/R signal must be actionable (UP or DOWN)
        val direction = when (primarySrSignal) {
            SignalType.UP -> SignalDirection.LONG
            SignalType.DOWN -> SignalDirection.SHORT
            else -> SignalDirection.NEUTRAL
        }

        if (direction == SignalDirection.NEUTRAL) {
            val elapsedMs = (System.nanoTime() - nanoStart) / 1_000_000.0
            return StrategyEvaluationOutput(
                filterDecision = FilterDecision.Passed,
                regime = regime,
                indicators = indicators,
                strategySignal = null,
                inferenceDurationMs = elapsedMs,
                isBudgetExceeded = elapsedMs > INFERENCE_BUDGET_MS
            )
        }

        val rationale = mutableListOf<String>("Signal (${timeframe.displayLabel})")

        // 5a. Optional EMA 9/21 trend alignment filter
        if (settings.enableEmaRsiFilter && indicators != null) {
            val emaAligned = when (direction) {
                SignalDirection.LONG -> indicators.emaFast >= indicators.emaSlow
                SignalDirection.SHORT -> indicators.emaFast <= indicators.emaSlow
                SignalDirection.NEUTRAL -> false
            }
            if (!emaAligned) {
                return buildRejectedOutput(
                    nanoStart = nanoStart,
                    code = "EMA_TREND_CONFLICT",
                    reason = "EMA9 (${"%.5f".format(indicators.emaFast)}) vs EMA21 (${"%.5f".format(indicators.emaSlow)}) opposes $direction.",
                    regime = regime,
                    indicators = indicators
                )
            }
            rationale.add("EMA9/21 trend aligned")
        }

        // 5b. Optional RSI-14 exhaustion filter
        if (settings.enableRsiExhaustionFilter && indicators != null && validClosed.size >= 3) {
            val rsiExhausted = when (direction) {
                SignalDirection.LONG -> indicators.rsi14 >= 75.0
                SignalDirection.SHORT -> indicators.rsi14 <= 25.0
                SignalDirection.NEUTRAL -> true
            }
            if (rsiExhausted) {
                return buildRejectedOutput(
                    nanoStart = nanoStart,
                    code = "RSI_EXHAUSTION",
                    reason = "RSI-14 (${"%.1f".format(indicators.rsi14)}) in exhaustion zone for $direction.",
                    regime = regime,
                    indicators = indicators
                )
            }
            rationale.add("RSI-14 ${"%.1f".format(indicators.rsi14)} safe")
        }

        // 6. Validate RiskRewardPlan sign geometry (no inverted SL/TP)
        val atrForPlan = indicators?.atr14 ?: (latestPrice * 0.001)
        val rrPlan = RiskRewardValidator.buildPlan(
            direction = direction,
            entryPrice = latestPrice,
            atr14 = atrForPlan
        ) ?: return buildRejectedOutput(
            nanoStart = nanoStart,
            code = "INVALID_RR_PLAN",
            reason = "RiskRewardPlan failed sign/ratio validation.",
            regime = regime,
            indicators = indicators
        )

        val ttlMs = timeframe.signalTtlMs
        val elapsedMs = (System.nanoTime() - nanoStart) / 1_000_000.0
        val signal = StrategySignal(
            signalId = UUID.randomUUID().toString(),
            symbol = symbol,
            direction = direction,
            regime = regime,
            confidence = if (indicators != null) 0.72 else 0.58,
            riskReward = rrPlan,
            generatedAtWallMs = nowWallMs,
            expiresAtWallMs = nowWallMs + ttlMs,
            rationale = rationale
        )

        return StrategyEvaluationOutput(
            filterDecision = FilterDecision.Passed,
            regime = regime,
            indicators = indicators,
            strategySignal = signal,
            inferenceDurationMs = elapsedMs,
            isBudgetExceeded = elapsedMs > INFERENCE_BUDGET_MS
        )
    }

    private fun buildRejectedOutput(
        nanoStart: Long,
        code: String,
        reason: String,
        regime: MarketRegime,
        indicators: IndicatorSnapshot?
    ): StrategyEvaluationOutput {
        val elapsedMs = (System.nanoTime() - nanoStart) / 1_000_000.0
        return StrategyEvaluationOutput(
            filterDecision = FilterDecision.Rejected(code, reason),
            regime = regime,
            indicators = indicators,
            strategySignal = null,
            inferenceDurationMs = elapsedMs,
            isBudgetExceeded = elapsedMs > INFERENCE_BUDGET_MS
        )
    }
}
