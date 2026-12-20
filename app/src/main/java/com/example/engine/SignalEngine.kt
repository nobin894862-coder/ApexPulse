package com.example.engine

import com.example.domain.CandleColor
import com.example.domain.RiskStatus
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import kotlin.math.abs

data class SignalEvaluation(
    val signal: SignalType,
    val hasEntryCall: Boolean,
    val riskStatus: RiskStatus,
    val supportLevel: Double?,
    val resistanceLevel: Double?,
    val reason: String
)

/**
 * Rule Engine: Support/Resistance rejection + candle body ratio
 * guarded strictly by LatencyGuard (>1.5s -> STALE) and RiskGuard
 * (payout < configured min or consecutive loss limit hit).
 */
class SignalEngine {

    private val priceHistory = ArrayDeque<Double>(MAX_HISTORY)
    private var lastPair: String = ""

    companion object {
        const val MAX_HISTORY = 60
        const val MIN_POINTS_FOR_SR = 6
    }

    fun resetForPair(pair: String) {
        if (pair != lastPair) {
            priceHistory.clear()
            lastPair = pair
        }
    }

    fun pushPrice(price: Double) {
        if (price <= 0.0 || !price.isFinite()) return
        if (priceHistory.size >= MAX_HISTORY) {
            priceHistory.removeFirst()
        }
        priceHistory.addLast(price)
    }

    fun evaluate(
        pair: String,
        latestPrice: Double?,
        payoutPercent: Int?,
        candle: CandleMetrics,
        latencyMs: Long,
        consecutiveLosses: Int,
        settings: ScannerSettings,
        htfBias: SignalType,
        m5Bias: SignalType,
        isMaskedOrPaused: Boolean
    ): SignalEvaluation {
        if (pair.isNotBlank() && pair != "--") {
            resetForPair(pair)
        }
        if (latestPrice != null) {
            pushPrice(latestPrice)
        }

        // 1. RiskGuard evaluation
        val riskStatus = evaluateRiskGuard(payoutPercent, consecutiveLosses, settings)

        // 2. Compute rolling S/R levels from captured valid price ticks
        val support = if (priceHistory.size >= MIN_POINTS_FOR_SR) priceHistory.minOrNull() else null
        val resistance = if (priceHistory.size >= MIN_POINTS_FOR_SR) priceHistory.maxOrNull() else null

        if (isMaskedOrPaused) {
            return SignalEvaluation(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                riskStatus = riskStatus,
                supportLevel = support,
                resistanceLevel = resistance,
                reason = "মেনু খোলা/বিরতি — স্ক্যান মাস্ক করা আছে"
            )
        }

        // 3. LatencyGuard: strictly mark STALE and hide entry call if latency > threshold (default 1500ms)
        if (latencyMs > settings.maxLatencyMs) {
            return SignalEvaluation(
                signal = SignalType.STALE,
                hasEntryCall = false,
                riskStatus = riskStatus,
                supportLevel = support,
                resistanceLevel = resistance,
                reason = "LatencyGuard: ${latencyMs}ms > ${settings.maxLatencyMs}ms"
            )
        }

        if (latestPrice == null || support == null || resistance == null) {
            return SignalEvaluation(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                riskStatus = riskStatus,
                supportLevel = support,
                resistanceLevel = resistance,
                reason = "S/R লেভেল তৈরির জন্য ডেটা সংগ্রহ হচ্ছে (${priceHistory.size}/$MIN_POINTS_FOR_SR)"
            )
        }

        val srSpan = (resistance - support).coerceAtLeast(latestPrice * 0.00005)
        val distToSupport = abs(latestPrice - support) / srSpan
        val distToResistance = abs(resistance - latestPrice) / srSpan

        val nearSupport = distToSupport <= 0.28
        val nearResistance = distToResistance <= 0.28

        val bullRejection = nearSupport &&
            candle.lowerWickRatio >= settings.srRejectionThreshold &&
            candle.bodyRatio >= settings.minBodyRatio &&
            candle.color == CandleColor.BULL

        val bearRejection = nearResistance &&
            candle.upperWickRatio >= settings.srRejectionThreshold &&
            candle.bodyRatio >= settings.minBodyRatio &&
            candle.color == CandleColor.BEAR

        // Check HTF/5m alignment only when stage is M1 (Watch 1m)
        val htfBlocksUp = settings.activeWorkflowStage == WorkflowStage.M1 && htfBias == SignalType.DOWN
        val htfBlocksDown = settings.activeWorkflowStage == WorkflowStage.M1 && htfBias == SignalType.UP
        val m5BlocksUp = settings.activeWorkflowStage == WorkflowStage.M1 && m5Bias == SignalType.DOWN
        val m5BlocksDown = settings.activeWorkflowStage == WorkflowStage.M1 && m5Bias == SignalType.UP

        val rawSignal = when {
            bullRejection && !htfBlocksUp && !m5BlocksUp -> SignalType.UP
            bearRejection && !htfBlocksDown && !m5BlocksDown -> SignalType.DOWN
            else -> SignalType.WAIT
        }

        val riskBlocked = riskStatus == RiskStatus.BLOCK_LOW_PAYOUT ||
            riskStatus == RiskStatus.BLOCK_LOSS_LIMIT

        // Strictly never emit entry call on WAIT, STALE, or RiskGuard block
        val canEnter = (rawSignal == SignalType.UP || rawSignal == SignalType.DOWN) &&
            !riskBlocked &&
            settings.activeWorkflowStage == WorkflowStage.M1

        val reason = when {
            riskStatus == RiskStatus.BLOCK_LOSS_LIMIT ->
                "টানা লস লিমিট স্পর্শ করেছে ($consecutiveLosses/${settings.maxConsecutiveLosses})"
            riskStatus == RiskStatus.BLOCK_LOW_PAYOUT ->
                "পেআউট ${payoutPercent ?: 0}% < ${settings.minPayoutPercent}% (ব্লক)"
            rawSignal == SignalType.UP ->
                "সাপোর্ট রিজেকশন (${(candle.lowerWickRatio * 100).toInt()}%) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            rawSignal == SignalType.DOWN ->
                "রেজিস্ট্যান্স রিজেকশন (${(candle.upperWickRatio * 100).toInt()}%) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            bullRejection && (htfBlocksUp || m5BlocksUp) ->
                "HTF/5m ট্রেন্ড বিপরীত — এন্ট্রি বাতিল"
            bearRejection && (htfBlocksDown || m5BlocksDown) ->
                "HTF/5m ট্রেন্ড বিপরীত — এন্ট্রি বাতিল"
            else ->
                "স্পষ্ট S/R রিজেকশন + বডি কনফার্মেশন নেই"
        }

        return SignalEvaluation(
            signal = rawSignal,
            hasEntryCall = canEnter,
            riskStatus = riskStatus,
            supportLevel = support,
            resistanceLevel = resistance,
            reason = reason
        )
    }

    fun evaluateRiskGuard(
        payoutPercent: Int?,
        consecutiveLosses: Int,
        settings: ScannerSettings
    ): RiskStatus {
        if (consecutiveLosses >= settings.maxConsecutiveLosses) {
            return RiskStatus.BLOCK_LOSS_LIMIT
        }
        if (payoutPercent != null && payoutPercent < settings.minPayoutPercent) {
            return if (payoutPercent < settings.minPayoutPercent - 3) {
                RiskStatus.BLOCK_LOW_PAYOUT
            } else {
                RiskStatus.WARN_LOW_PAYOUT
            }
        }
        return RiskStatus.OK
    }
}
