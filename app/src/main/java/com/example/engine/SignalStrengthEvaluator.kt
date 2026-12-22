package com.example.engine

import com.example.domain.CandleColor
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.strategy.engine.ConfluenceMatrixResult
import com.example.strategy.engine.IndicatorCalculator
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.Timeframe
import kotlin.math.abs

data class SignalStrengthOutcome(
    val signal: SignalType,
    val hasEntryCall: Boolean,
    val reason: String,
    val expiresAtWallMs: Long,
    val strengthTier: String,
    val liveM5Bias: SignalType,
    val isSpikeDetected: Boolean,
    val blockCode: String? = null
)

/**
 * Pure evaluator for user-controllable signal speed & strength rules (Serial 14–17):
 * - Serial 14: CANDLE_OPEN_TIMING (>= 27s remaining on current candle)
 * - Serial 15: A_PLUS_CONFLUENCE_80 (>= 80% confluence gate, A+ tier)
 * - Serial 16: MTF_M5_ALIGNMENT (1m–3m entries must align with live closed M5 candles)
 * - Serial 17: SPIKE_MOMENTUM_BOOST (>= 35.0 tpm + >= 0.55f candle body fast breakout)
 */
object SignalStrengthEvaluator {

    const val MIN_CANDLE_SECONDS_REMAINING = 27
    const val SPIKE_MIN_TPM = 35.0
    const val SPIKE_MIN_BODY_RATIO = 0.55f

    fun resolveLiveM5Bias(
        closedM5Candles: List<ClosedCandle>,
        fallbackBias: SignalType
    ): SignalType {
        val valid = IndicatorCalculator.closedOnly(closedM5Candles)
        if (valid.size >= 2) {
            val prev = valid[valid.size - 2]
            val curr = valid[valid.size - 1]
            val prevBull = prev.close > prev.open
            val currBull = curr.close > curr.open
            val prevBear = prev.close < prev.open
            val currBear = curr.close < curr.open
            if (prevBull && currBull) return SignalType.UP
            if (prevBear && currBear) return SignalType.DOWN

            val range = (curr.high - curr.low).coerceAtLeast(1e-9)
            val bodyRatio = abs(curr.close - curr.open) / range
            if (bodyRatio >= 0.45) {
                if (currBull) return SignalType.UP
                if (currBear) return SignalType.DOWN
            }
        }
        return fallbackBias
    }

    fun evaluate(
        settings: ScannerSettings,
        primarySignal: SignalType,
        primaryHasEntry: Boolean,
        primaryReason: String,
        primaryExpiresAtWallMs: Long,
        confluence: ConfluenceMatrixResult,
        activeTimeframe: Timeframe,
        candleSecondsRemaining: Int,
        ticksPerMinute: Double,
        candleColor: CandleColor,
        candleBodyRatio: Float,
        closedM5Candles: List<ClosedCandle>,
        htfBias: SignalType,
        m5BiasFallback: SignalType,
        validPriceAvailable: Boolean,
        isMenuOrPaused: Boolean,
        riskBlocked: Boolean,
        nowWallMs: Long
    ): SignalStrengthOutcome {
        val liveM5Bias = resolveLiveM5Bias(closedM5Candles, m5BiasFallback)
        val spikeDirection = when (candleColor) {
            CandleColor.BULL -> SignalType.UP
            CandleColor.BEAR -> SignalType.DOWN
            CandleColor.DOJI -> SignalType.WAIT
        }
        val isSpikeDetected = settings.enableSpikeMomentumBoost &&
            ticksPerMinute >= SPIKE_MIN_TPM &&
            candleBodyRatio >= SPIKE_MIN_BODY_RATIO &&
            spikeDirection != SignalType.WAIT

        val requiredConfluence = if (settings.enableAPlusConfluence80) 80 else 60
        val primaryActionable = primarySignal == SignalType.UP || primarySignal == SignalType.DOWN

        var candidateSignal = primarySignal
        var candidateHasEntry = primaryHasEntry && primaryActionable
        var candidateReason = primaryReason
        var candidateExpiresAt = if (candidateHasEntry) primaryExpiresAtWallMs else 0L

        if (!primaryActionable && !isMenuOrPaused && !riskBlocked && validPriceAvailable) {
            val confluenceDirectionOk = confluence.bias == SignalType.UP || confluence.bias == SignalType.DOWN
            val htfOkForConfluence = !settings.enableHtfBiasBlock ||
                (htfBias != oppositeSignal(confluence.bias) && liveM5Bias != oppositeSignal(confluence.bias))

            val standardConfluencePass = settings.enableConfluenceSignals &&
                confluenceDirectionOk &&
                confluence.scorePercent >= requiredConfluence &&
                htfOkForConfluence

            val spikeConfluenceAssistPass = !settings.enableAPlusConfluence80 &&
                settings.enableConfluenceSignals &&
                isSpikeDetected &&
                confluenceDirectionOk &&
                confluence.bias == spikeDirection &&
                confluence.scorePercent >= 40 &&
                htfOkForConfluence

            val htfOkForSpike = !settings.enableHtfBiasBlock ||
                (htfBias != oppositeSignal(spikeDirection) && liveM5Bias != oppositeSignal(spikeDirection))

            val pureSpikeBreakoutPass = !settings.enableAPlusConfluence80 &&
                isSpikeDetected &&
                htfOkForSpike

            when {
                standardConfluencePass -> {
                    candidateSignal = confluence.bias
                    candidateHasEntry = true
                    val tag = if (settings.enableAPlusConfluence80) "A+" else "কনফ্লুয়েন্স"
                    candidateReason = "$tag এন্ট্রি (${confluence.scorePercent}% • ${activeTimeframe.displayLabel}) — ${confluence.bias.asciiLabel}"
                    candidateExpiresAt = nowWallMs + activeTimeframe.signalTtlMs
                }
                spikeConfluenceAssistPass -> {
                    candidateSignal = spikeDirection
                    candidateHasEntry = true
                    candidateReason = "স্পাইক+কনফ্লুয়েন্স বুস্ট (${confluence.scorePercent}% • ${ticksPerMinute.toInt()} TPM) — ${spikeDirection.asciiLabel}"
                    candidateExpiresAt = nowWallMs + activeTimeframe.signalTtlMs
                }
                pureSpikeBreakoutPass -> {
                    candidateSignal = spikeDirection
                    candidateHasEntry = true
                    candidateReason = "ব্রেকআউট স্পাইক বুস্ট (${(candleBodyRatio * 100).toInt()}% বডি • ${ticksPerMinute.toInt()} TPM) — ${spikeDirection.asciiLabel}"
                    candidateExpiresAt = nowWallMs + activeTimeframe.signalTtlMs
                }
            }
        }

        val entryActionable = candidateHasEntry && (candidateSignal == SignalType.UP || candidateSignal == SignalType.DOWN)

        // Serial 15: Strict A+ 80% Confluence Gate applies to all entries when ON
        if (entryActionable && settings.enableAPlusConfluence80 &&
            (confluence.scorePercent < 80 || confluence.bias != candidateSignal)
        ) {
            return SignalStrengthOutcome(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                reason = "A+ গেট: কনফ্লুয়েন্স ${confluence.scorePercent}% (<80%) — শক্তিশালী সেটআপের অপেক্ষা",
                expiresAtWallMs = 0L,
                strengthTier = if (isSpikeDetected) "SPIKE ⚡" else "--",
                liveM5Bias = liveM5Bias,
                isSpikeDetected = isSpikeDetected,
                blockCode = "A_PLUS_BELOW_80"
            )
        }

        // Serial 14: Candle-Open Timing Gate
        if (entryActionable && settings.enableCandleOpenTiming &&
            candleSecondsRemaining < MIN_CANDLE_SECONDS_REMAINING
        ) {
            return SignalStrengthOutcome(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                reason = "টাইমিং গেট: ${candleSecondsRemaining}s বাকি (<${MIN_CANDLE_SECONDS_REMAINING}s) — নতুন ক্যান্ডেলের অপেক্ষা",
                expiresAtWallMs = 0L,
                strengthTier = computeTier(
                    hasEntry = false,
                    confluenceScore = confluence.scorePercent,
                    isSpike = isSpikeDetected
                ),
                liveM5Bias = liveM5Bias,
                isSpikeDetected = isSpikeDetected,
                blockCode = "TIMING_LATE_CANDLE"
            )
        }

        // Serial 16: Live Closed M5 Alignment Gate for 1m–3m timeframes
        if (entryActionable &&
            settings.enableMtfM5Alignment &&
            activeTimeframe != Timeframe.M5 &&
            liveM5Bias != SignalType.WAIT &&
            candidateSignal != liveM5Bias
        ) {
            return SignalStrengthOutcome(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                reason = "M5 ট্রেন্ড কনফ্লিক্ট: M5=${liveM5Bias.asciiLabel} বনাম ${candidateSignal.asciiLabel}",
                expiresAtWallMs = 0L,
                strengthTier = computeTier(
                    hasEntry = false,
                    confluenceScore = confluence.scorePercent,
                    isSpike = isSpikeDetected
                ),
                liveM5Bias = liveM5Bias,
                isSpikeDetected = isSpikeDetected,
                blockCode = "MTF_M5_CONFLICT"
            )
        }

        val tier = computeTier(
            hasEntry = entryActionable,
            confluenceScore = confluence.scorePercent,
            isSpike = isSpikeDetected
        )

        val finalReason = if (entryActionable && isSpikeDetected && !candidateReason.contains("⚡")) {
            "$candidateReason [$tier]"
        } else {
            candidateReason
        }

        return SignalStrengthOutcome(
            signal = candidateSignal,
            hasEntryCall = entryActionable,
            reason = finalReason,
            expiresAtWallMs = if (entryActionable) candidateExpiresAt else 0L,
            strengthTier = tier,
            liveM5Bias = liveM5Bias,
            isSpikeDetected = isSpikeDetected,
            blockCode = null
        )
    }

    private fun computeTier(
        hasEntry: Boolean,
        confluenceScore: Int,
        isSpike: Boolean
    ): String {
        return when {
            hasEntry && confluenceScore >= 80 && isSpike -> "A+ ⚡"
            hasEntry && confluenceScore >= 80 -> "A+"
            hasEntry && isSpike -> "SPIKE ⚡"
            hasEntry && confluenceScore >= 60 -> "STRONG"
            hasEntry -> "STD"
            isSpike -> "SPIKE ⚡"
            confluenceScore >= 80 -> "A+"
            else -> "--"
        }
    }

    private fun oppositeSignal(signal: SignalType): SignalType = when (signal) {
        SignalType.UP -> SignalType.DOWN
        SignalType.DOWN -> SignalType.UP
        else -> SignalType.WAIT
    }
}
