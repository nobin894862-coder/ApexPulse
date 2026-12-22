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

        // 3. LatencyGuard: strictly mark STALE only when enabled
        if (settings.enableLatencyGuard && latencyMs > settings.maxLatencyMs) {
            return SignalEvaluation(
                signal = SignalType.STALE,
                hasEntryCall = false,
                riskStatus = riskStatus,
                supportLevel = support,
                resistanceLevel = resistance,
                reason = "LatencyGuard: ${latencyMs}ms > ${settings.maxLatencyMs}ms"
            )
        }

        if (latestPrice == null || (settings.enableSrRejectionFilter && (support == null || resistance == null))) {
            return SignalEvaluation(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                riskStatus = riskStatus,
                supportLevel = support,
                resistanceLevel = resistance,
                reason = "S/R ও প্রাইস ডেটা সংগ্রহ হচ্ছে (${priceHistory.size}/$MIN_POINTS_FOR_SR)"
            )
        }

        val effectiveSupport = support ?: latestPrice
        val effectiveResistance = resistance ?: latestPrice
        val srSpan = (effectiveResistance - effectiveSupport).coerceAtLeast(latestPrice * 0.00005)
        val distToSupport = abs(latestPrice - effectiveSupport) / srSpan
        val distToResistance = abs(effectiveResistance - latestPrice) / srSpan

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

        // Fast momentum path when strict S/R rejection filter is switched OFF
        val recentAvg = if (priceHistory.size >= 3) {
            priceHistory.take((priceHistory.size - 1).coerceAtLeast(1)).average()
        } else {
            latestPrice
        }
        val bullMomentum = !settings.enableSrRejectionFilter &&
            candle.color == CandleColor.BULL &&
            (candle.bodyRatio >= 0.30f || candle.lowerWickRatio >= 0.25f) &&
            latestPrice >= recentAvg
        val bearMomentum = !settings.enableSrRejectionFilter &&
            candle.color == CandleColor.BEAR &&
            (candle.bodyRatio >= 0.30f || candle.upperWickRatio >= 0.25f) &&
            latestPrice <= recentAvg

        // Check HTF/5m alignment only when enabled AND stage is M1
        val enforceHtfBlock = settings.enableHtfBiasBlock && settings.activeWorkflowStage == WorkflowStage.M1
        val htfBlocksUp = enforceHtfBlock && htfBias == SignalType.DOWN
        val htfBlocksDown = enforceHtfBlock && htfBias == SignalType.UP
        val m5BlocksUp = enforceHtfBlock && m5Bias == SignalType.DOWN
        val m5BlocksDown = enforceHtfBlock && m5Bias == SignalType.UP

        val bullTrigger = bullRejection || bullMomentum
        val bearTrigger = bearRejection || bearMomentum

        val rawSignal = when {
            bullTrigger && !htfBlocksUp && !m5BlocksUp -> SignalType.UP
            bearTrigger && !htfBlocksDown && !m5BlocksDown -> SignalType.DOWN
            else -> SignalType.WAIT
        }

        val riskBlocked = (settings.enablePayoutBlock && riskStatus == RiskStatus.BLOCK_LOW_PAYOUT) ||
            (settings.enableLossLimitGuard && riskStatus == RiskStatus.BLOCK_LOSS_LIMIT)

        val stageAllowsEntry = !settings.enableHtfBiasBlock || settings.activeWorkflowStage == WorkflowStage.M1
        val canEnter = (rawSignal == SignalType.UP || rawSignal == SignalType.DOWN) &&
            !riskBlocked &&
            stageAllowsEntry

        val reason = when {
            riskStatus == RiskStatus.BLOCK_LOSS_LIMIT ->
                "টানা লস লিমিট স্পর্শ করেছে ($consecutiveLosses/${settings.maxConsecutiveLosses})"
            riskStatus == RiskStatus.BLOCK_LOW_PAYOUT ->
                "পেআউট ${payoutPercent ?: 0}% < ${settings.minPayoutPercent}% (ব্লক)"
            rawSignal == SignalType.UP && bullRejection ->
                "সাপোর্ট রিজেকশন (${(candle.lowerWickRatio * 100).toInt()}%) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            rawSignal == SignalType.DOWN && bearRejection ->
                "রেজিস্ট্যান্স রিজেকশন (${(candle.upperWickRatio * 100).toInt()}%) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            rawSignal == SignalType.UP ->
                "বুলিশ মোমেন্টাম পুশ (${settings.analysisTimeframe.displayLabel}) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            rawSignal == SignalType.DOWN ->
                "বেয়ারিশ মোমেন্টাম পুশ (${settings.analysisTimeframe.displayLabel}) + বডি ${(candle.bodyRatio * 100).toInt()}%"
            bullTrigger && (htfBlocksUp || m5BlocksUp) ->
                "HTF/5m ট্রেন্ড বিপরীত — এন্ট্রি বাতিল"
            bearTrigger && (htfBlocksDown || m5BlocksDown) ->
                "HTF/5m ট্রেন্ড বিপরীত — এন্ট্রি বাতিল"
            else ->
                if (settings.enableSrRejectionFilter) {
                    "স্পষ্ট S/R রিজেকশন + বডি কনফার্মেশন নেই"
                } else {
                    "কনফ্লুয়েন্স ও মোমেন্টাম সিগন্যাল বিশ্লেষণ চলছে (${settings.analysisTimeframe.displayLabel})"
                }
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
        if (settings.enableLossLimitGuard && consecutiveLosses >= settings.maxConsecutiveLosses) {
            return RiskStatus.BLOCK_LOSS_LIMIT
        }
        if (settings.enablePayoutBlock && payoutPercent != null && payoutPercent < settings.minPayoutPercent) {
            return if (payoutPercent < settings.minPayoutPercent - 3) {
                RiskStatus.BLOCK_LOW_PAYOUT
            } else {
                RiskStatus.WARN_LOW_PAYOUT
            }
        }
        return RiskStatus.OK
    }
}
