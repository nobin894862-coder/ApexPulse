package com.example.engine

import com.example.domain.SignalType
import com.example.strategy.model.ClosedCandle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

enum class ObservationPhase {
    IDLE,
    OBSERVING,
    DECISION,
    COOLDOWN
}

data class ObservationOutput(
    val phase: ObservationPhase,
    val signal: SignalType,
    val hasEntryCall: Boolean,
    val remainingSeconds: Int,
    val chopCrossings: Int,
    val p0: Double?,
    val p60: Double?,
    val p120: Double?,
    val expiresAtWallMs: Long,
    val noTradeCode: String? = null,
    val failureReason: String = "",
    val statusSummary: String
)

/**
 * Deterministic, live-OCR-only 120-Second Multi-Criteria Observation State Machine (OBS_120S).
 * Never replays historical tick buffers. Every step advances solely from live wall-clock frames.
 */
class ObservationStateMachine(
    private val observationDurationMs: Long = 120_000L,
    private val midpointOffsetMs: Long = 60_000L,
    private val decisionTtlMs: Long = 10_000L,
    private val cooldownDurationMs: Long = 60_000L,
    private val maxZeroCrossings: Int = 3,
    private val minRelativeDisplacementRatio: Double = 0.00005, // 0.5 bps relative |P120 - P0| / P0
    private val minVelocityContinuityRatio: Double = 0.25,
    private val crossingDeadbandRatio: Double = 0.000005,
    private val maxTickGapMs: Long = 5_000L
) {
    private var phase: ObservationPhase = ObservationPhase.IDLE
    private var observedPair: String = ""
    private var obsStartWallMs: Long = 0L
    private var lastLiveTickWallMs: Long = 0L
    private var p0: Double? = null
    private var p60: Double? = null
    private var p120: Double? = null
    private var chopCrossings: Int = 0
    private var lastZeroSide: Int = 0

    private var activeDecisionSignal: SignalType = SignalType.WAIT
    private var decisionExpiresAtWallMs: Long = 0L
    private var cooldownUntilWallMs: Long = 0L
    private var lastFailureReason: String = ""
    private var lastSeenM1CloseMs: Long = 0L
    private var m1CloseBaselineInitialized: Boolean = false

    fun currentPhase(): ObservationPhase = phase

    fun reset(reason: String = "") {
        phase = ObservationPhase.IDLE
        observedPair = ""
        obsStartWallMs = 0L
        lastLiveTickWallMs = 0L
        p0 = null
        p60 = null
        p120 = null
        chopCrossings = 0
        lastZeroSide = 0
        activeDecisionSignal = SignalType.WAIT
        decisionExpiresAtWallMs = 0L
        cooldownUntilWallMs = 0L
        m1CloseBaselineInitialized = false
        if (reason.isNotBlank()) {
            lastFailureReason = reason
        }
    }

    /**
     * Watchdog for frame starvation / dropped virtual display frames when no OCR frame arrived.
     * Returns a non-null ObservationOutput ONLY if an active state transitioned (e.g., tick halt reset
     * or decision TTL expiry into COOLDOWN).
     */
    fun onWatchdogTick(nowWallMs: Long): ObservationOutput? {
        return when (phase) {
            ObservationPhase.OBSERVING -> {
                if (lastLiveTickWallMs > 0L && nowWallMs - lastLiveTickWallMs > maxTickGapMs) {
                    reset("RESET_TICK_HALT")
                    buildOutput(
                        signal = SignalType.WAIT,
                        hasEntryCall = false,
                        remainingSeconds = 0,
                        expiresAtWallMs = 0L,
                        statusSummary = "OBS_120S রিসেট: লাইভ টিক বন্ধ হয়ে গেছে"
                    )
                } else null
            }
            ObservationPhase.DECISION -> {
                if (nowWallMs >= decisionExpiresAtWallMs) {
                    enterCooldown(nowWallMs, reason = lastFailureReason)
                    val rem = secondsRemaining(cooldownUntilWallMs, nowWallMs)
                    buildOutput(
                        signal = SignalType.WAIT,
                        hasEntryCall = false,
                        remainingSeconds = rem,
                        expiresAtWallMs = 0L,
                        statusSummary = "OBS_120S COOLDOWN (${rem}s)"
                    )
                } else null
            }
            ObservationPhase.COOLDOWN -> {
                if (nowWallMs >= cooldownUntilWallMs) {
                    reset()
                    buildOutput(
                        signal = SignalType.WAIT,
                        hasEntryCall = false,
                        remainingSeconds = 0,
                        expiresAtWallMs = 0L,
                        statusSummary = "OBS_120S IDLE — S/R বা নতুন M1 ক্লোজের অপেক্ষা"
                    )
                } else null
            }
            ObservationPhase.IDLE -> null
        }
    }

    fun onLiveFrame(
        nowWallMs: Long,
        obsEnabled: Boolean,
        pair: String,
        latestPrice: Double?,
        isOnChart: Boolean,
        isStale: Boolean,
        isPausedOrMasked: Boolean,
        isSrTap: Boolean,
        closedM1Candles: List<ClosedCandle>
    ): ObservationOutput {
        val newestM1CloseMs = closedM1Candles.lastOrNull()?.closeTimeMs ?: 0L

        if (!obsEnabled) {
            reset()
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "OBS_120S: OFF"
            )
        }

        // Strict integrity resets
        if (!isOnChart) {
            if (phase == ObservationPhase.OBSERVING || phase == ObservationPhase.DECISION) {
                reset("RESET_NOT_ON_CHART")
            }
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "NOT_ON_CHART — OBS_120S রিসেট (IDLE)"
            )
        }

        if (isPausedOrMasked) {
            if (phase == ObservationPhase.OBSERVING || phase == ObservationPhase.DECISION) {
                reset("RESET_PAUSED_OR_MASKED")
            }
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "স্ক্যান বিরতি/মাস্কড — OBS_120S IDLE"
            )
        }

        if (pair.isBlank() || pair == "--") {
            if (phase == ObservationPhase.OBSERVING || phase == ObservationPhase.DECISION) {
                reset("RESET_NO_PAIR")
            }
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "OBS_120S IDLE — পেয়ার শনাক্ত হচ্ছে"
            )
        }

        // Pair switch resets observation buffer immediately
        if (observedPair.isNotBlank() && !observedPair.equals(pair, ignoreCase = true) && phase != ObservationPhase.IDLE) {
            reset("RESET_PAIR_SWITCH")
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "পেয়ার পরিবর্তন ($pair) — OBS_120S রিসেট (IDLE)"
            )
        }

        // Stale or dropped ticks reset observation immediately
        if (isStale || latestPrice == null || !latestPrice.isFinite() || latestPrice <= 0.0) {
            if (phase == ObservationPhase.OBSERVING || phase == ObservationPhase.DECISION) {
                reset("RESET_STALE_OR_DROPPED_TICKS")
            }
            lastSeenM1CloseMs = newestM1CloseMs
            return buildOutput(
                signal = if (isStale) SignalType.STALE else SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = if (isStale) {
                    "STALE টিক — OBS_120S রিসেট (IDLE)"
                } else {
                    "টিক পাওয়া যায়নি — OBS_120S IDLE"
                }
            )
        }

        when (phase) {
            ObservationPhase.COOLDOWN -> {
                lastSeenM1CloseMs = newestM1CloseMs
                if (nowWallMs < cooldownUntilWallMs) {
                    val rem = secondsRemaining(cooldownUntilWallMs, nowWallMs)
                    return buildOutput(
                        signal = SignalType.WAIT,
                        hasEntryCall = false,
                        remainingSeconds = rem,
                        expiresAtWallMs = 0L,
                        statusSummary = if (lastFailureReason.isNotBlank()) {
                            "COOLDOWN ${rem}s • $lastFailureReason"
                        } else {
                            "OBS_120S COOLDOWN (${rem}s)"
                        }
                    )
                }
                reset()
                // Fall through cleanly to IDLE on completion of cooldown
            }
            ObservationPhase.DECISION -> {
                lastSeenM1CloseMs = newestM1CloseMs
                if (nowWallMs < decisionExpiresAtWallMs) {
                    val rem = secondsRemaining(decisionExpiresAtWallMs, nowWallMs)
                    return buildOutput(
                        signal = activeDecisionSignal,
                        hasEntryCall = activeDecisionSignal == SignalType.UP || activeDecisionSignal == SignalType.DOWN,
                        remainingSeconds = rem,
                        expiresAtWallMs = decisionExpiresAtWallMs,
                        statusSummary = "OBS_120S ${if (activeDecisionSignal == SignalType.UP) "BUY" else "SELL"} (${rem}s TTL) • Chop $chopCrossings/$maxZeroCrossings"
                    )
                }
                // Decision TTL expired -> mandatory 60s cooldown
                enterCooldown(nowWallMs, reason = "")
                val rem = secondsRemaining(cooldownUntilWallMs, nowWallMs)
                return buildOutput(
                    signal = SignalType.WAIT,
                    hasEntryCall = false,
                    remainingSeconds = rem,
                    expiresAtWallMs = 0L,
                    statusSummary = "সিগন্যাল TTL শেষ -> COOLDOWN (${rem}s)"
                )
            }
            else -> Unit
        }

        // Handle IDLE -> OBSERVING trigger
        if (phase == ObservationPhase.IDLE) {
            if (!m1CloseBaselineInitialized) {
                lastSeenM1CloseMs = newestM1CloseMs
                m1CloseBaselineInitialized = true
            }
            val isNewM1Close = newestM1CloseMs > 0L && newestM1CloseMs > lastSeenM1CloseMs
            lastSeenM1CloseMs = newestM1CloseMs

            if (isSrTap || isNewM1Close) {
                phase = ObservationPhase.OBSERVING
                observedPair = pair
                obsStartWallMs = nowWallMs
                lastLiveTickWallMs = nowWallMs
                p0 = latestPrice
                p60 = null
                p120 = null
                chopCrossings = 0
                lastZeroSide = 0
                lastFailureReason = ""

                val triggerLabel = if (isSrTap) "S/R Tap" else "New M1 Close"
                val rem = secondsRemaining(obsStartWallMs + observationDurationMs, nowWallMs)
                return buildOutput(
                    signal = SignalType.WAIT,
                    hasEntryCall = false,
                    remainingSeconds = rem,
                    expiresAtWallMs = 0L,
                    statusSummary = "OBSERVING ${rem}s ($triggerLabel) • P0=${formatCompact(latestPrice)} • Chop 0/$maxZeroCrossings"
                )
            }

            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "OBS_120S IDLE — S/R ট্যাপ বা নতুন M1 ক্লোজের অপেক্ষা"
            )
        }

        // Active OBSERVING phase
        lastSeenM1CloseMs = newestM1CloseMs
        if (lastLiveTickWallMs > 0L && nowWallMs - lastLiveTickWallMs > maxTickGapMs) {
            reset("RESET_TICK_HALT")
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = 0,
                expiresAtWallMs = 0L,
                statusSummary = "OBS_120S রিসেট: টিক থেমে গেছে (IDLE)"
            )
        }
        lastLiveTickWallMs = nowWallMs

        val anchorP0 = p0 ?: latestPrice
        val elapsedMs = (nowWallMs - obsStartWallMs).coerceAtLeast(0L)

        // Capture exact P60 on first live tick at or past t=60s
        if (p60 == null && elapsedMs >= midpointOffsetMs) {
            p60 = latestPrice
        }

        // Track zero-crossings around P0 with tiny deadband
        val deadband = (anchorP0 * crossingDeadbandRatio).coerceAtLeast(1e-9)
        val side = when {
            latestPrice > anchorP0 + deadband -> 1
            latestPrice < anchorP0 - deadband -> -1
            else -> 0
        }
        if (side != 0) {
            if (lastZeroSide != 0 && side != lastZeroSide) {
                chopCrossings++
            }
            lastZeroSide = side
        }

        if (chopCrossings > maxZeroCrossings) {
            val failReason = "CHOPPY (${chopCrossings}>$maxZeroCrossings crossings around P0)"
            enterCooldown(nowWallMs, reason = failReason)
            val rem = secondsRemaining(cooldownUntilWallMs, nowWallMs)
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = rem,
                expiresAtWallMs = 0L,
                noTradeCode = "NO_TRADE_CHOPPY",
                failureReason = failReason,
                statusSummary = "NO_TRADE: $failReason -> CD ${rem}s"
            )
        }

        if (elapsedMs < observationDurationMs) {
            val rem = secondsRemaining(obsStartWallMs + observationDurationMs, nowWallMs)
            return buildOutput(
                signal = SignalType.WAIT,
                hasEntryCall = false,
                remainingSeconds = rem,
                expiresAtWallMs = 0L,
                statusSummary = "OBSERVING ${rem}s • Chop $chopCrossings/$maxZeroCrossings • P0=${formatCompact(anchorP0)}"
            )
        }

        // t >= 120s reached: finalize P60 (fallback) & P120 and run full decision gate
        val finalP60 = p60 ?: latestPrice
        p60 = finalP60
        p120 = latestPrice

        return evaluateDecision(
            nowWallMs = nowWallMs,
            anchorP0 = anchorP0,
            midP60 = finalP60,
            endP120 = latestPrice,
            closedM1Candles = closedM1Candles
        )
    }

    private fun evaluateDecision(
        nowWallMs: Long,
        anchorP0: Double,
        midP60: Double,
        endP120: Double,
        closedM1Candles: List<ClosedCandle>
    ): ObservationOutput {
        // Guard 1: Relative displacement threshold (prevents flat/dead-market noise across all asset scales)
        val relDisplacement = abs(endP120 - anchorP0) / anchorP0.coerceAtLeast(1e-9)
        if (relDisplacement < minRelativeDisplacementRatio) {
            val bps = relDisplacement * 10_000.0
            val minBps = minRelativeDisplacementRatio * 10_000.0
            val reason = String.format(Locale.US, "FLAT_MARKET (%.2f bps < %.2f bps)", bps, minBps)
            return rejectToCooldown(nowWallMs, code = "NO_TRADE_FLAT_MARKET", reason = reason)
        }

        // Guard 2: Drift & P0 -> P60 -> P120 monotonicity + Momentum Continuity (velocity v1 -> v2)
        val v1 = (midP60 - anchorP0) / (midpointOffsetMs / 1000.0)
        val v2 = (endP120 - midP60) / ((observationDurationMs - midpointOffsetMs) / 1000.0)

        val bullDrift = midP60 > anchorP0 && endP120 > midP60
        val bearDrift = midP60 < anchorP0 && endP120 < midP60

        if (!bullDrift && !bearDrift) {
            return rejectToCooldown(
                nowWallMs,
                code = "NO_TRADE_DRIFT_MISMATCH",
                reason = "P0->P60->P120 drift did not sustain one direction"
            )
        }

        val bullVelocityOk = bullDrift && v1 > 0.0 && v2 > 0.0 && v2 >= v1 * minVelocityContinuityRatio
        val bearVelocityOk = bearDrift && v1 < 0.0 && v2 < 0.0 && abs(v2) >= abs(v1) * minVelocityContinuityRatio

        if (!bullVelocityOk && !bearVelocityOk) {
            return rejectToCooldown(
                nowWallMs,
                code = "NO_TRADE_MOMENTUM_STALL",
                reason = "2nd-half [60s..120s] velocity stalled (<${(minVelocityContinuityRatio * 100).toInt()}% of v1)"
            )
        }

        // Guard 3: Last 2 closed M1 candles must exist and share the exact same directional bias
        if (closedM1Candles.size < 2) {
            return rejectToCooldown(
                nowWallMs,
                code = "NO_TRADE_INSUFFICIENT_M1",
                reason = "Need 2 closed M1 candles (available=${closedM1Candles.size})"
            )
        }

        val cPrev = closedM1Candles[closedM1Candles.size - 2]
        val cLast = closedM1Candles[closedM1Candles.size - 1]
        val twoBullCandles = cPrev.close > cPrev.open && cLast.close > cLast.open
        val twoBearCandles = cPrev.close < cPrev.open && cLast.close < cLast.open

        if (!twoBullCandles && !twoBearCandles) {
            return rejectToCooldown(
                nowWallMs,
                code = "NO_TRADE_CANDLE_MISMATCH",
                reason = "Last 2 closed M1 candles lack shared directional bias"
            )
        }

        // Guard 4: All criteria must align in the exact same direction
        val alignedSignal = when {
            bullVelocityOk && twoBullCandles -> SignalType.UP
            bearVelocityOk && twoBearCandles -> SignalType.DOWN
            else -> {
                return rejectToCooldown(
                    nowWallMs,
                    code = "NO_TRADE_BIAS_CONFLICT",
                    reason = "Price drift conflicts with last 2 closed M1 candle bias"
                )
            }
        }

        // Issue Decision Signal (TTL = 10s)
        phase = ObservationPhase.DECISION
        activeDecisionSignal = alignedSignal
        decisionExpiresAtWallMs = nowWallMs + decisionTtlMs
        lastFailureReason = ""
        val rem = secondsRemaining(decisionExpiresAtWallMs, nowWallMs)
        val dirLabel = if (alignedSignal == SignalType.UP) "BUY" else "SELL"
        return buildOutput(
            signal = alignedSignal,
            hasEntryCall = true,
            remainingSeconds = rem,
            expiresAtWallMs = decisionExpiresAtWallMs,
            statusSummary = "OBS_120S $dirLabel (${rem}s TTL) • Chop $chopCrossings/$maxZeroCrossings • Δ${String.format(Locale.US, "%.2f", relDisplacement * 10_000.0)}bps"
        )
    }

    private fun rejectToCooldown(
        nowWallMs: Long,
        code: String,
        reason: String
    ): ObservationOutput {
        enterCooldown(nowWallMs, reason)
        val rem = secondsRemaining(cooldownUntilWallMs, nowWallMs)
        return buildOutput(
            signal = SignalType.WAIT,
            hasEntryCall = false,
            remainingSeconds = rem,
            expiresAtWallMs = 0L,
            noTradeCode = code,
            failureReason = reason,
            statusSummary = "NO_TRADE ($code) -> CD ${rem}s"
        )
    }

    private fun enterCooldown(nowWallMs: Long, reason: String) {
        phase = ObservationPhase.COOLDOWN
        cooldownUntilWallMs = nowWallMs + cooldownDurationMs
        activeDecisionSignal = SignalType.WAIT
        decisionExpiresAtWallMs = 0L
        if (reason.isNotBlank()) {
            lastFailureReason = reason
        }
    }

    private fun secondsRemaining(targetWallMs: Long, nowWallMs: Long): Int {
        val diff = (targetWallMs - nowWallMs).coerceAtLeast(0L)
        return ceil(diff / 1000.0).toInt()
    }

    private fun formatCompact(price: Double): String = when {
        price >= 100.0 -> String.format(Locale.US, "%.2f", price)
        price >= 10.0 -> String.format(Locale.US, "%.3f", price)
        else -> String.format(Locale.US, "%.5f", price)
    }

    private fun buildOutput(
        signal: SignalType,
        hasEntryCall: Boolean,
        remainingSeconds: Int,
        expiresAtWallMs: Long,
        noTradeCode: String? = null,
        failureReason: String = lastFailureReason,
        statusSummary: String
    ): ObservationOutput = ObservationOutput(
        phase = phase,
        signal = signal,
        hasEntryCall = hasEntryCall,
        remainingSeconds = remainingSeconds,
        chopCrossings = chopCrossings,
        p0 = p0,
        p60 = p60,
        p120 = p120,
        expiresAtWallMs = expiresAtWallMs,
        noTradeCode = noTradeCode,
        failureReason = failureReason,
        statusSummary = statusSummary
    )
}
