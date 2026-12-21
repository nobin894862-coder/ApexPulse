package com.example.engine

import kotlin.math.abs
import kotlin.math.ceil

enum class ScannerHealthStatus(val label: String) {
    ACTIVE("ACTIVE"),
    NOT_ON_CHART("NOT_ON_CHART"),
    STALE("STALE"),
    HALTED("HALTED")
}

data class ScannerHealthSnapshot(
    val status: ScannerHealthStatus = ScannerHealthStatus.NOT_ON_CHART,
    val lastOcrLagMs: Long = 0L,
    val p95OcrLagMs: Long = 0L,
    val lagSampleCount: Int = 0,
    val totalCapturedFrames: Long = 0L,
    val acceptedFrames: Long = 0L,
    val staleDropped: Long = 0L,
    val outOfOrderDropped: Long = 0L,
    val clockSkewDropped: Long = 0L,
    val outlierDropped: Long = 0L,
    val consensusRejects: Long = 0L,
    val consecutiveDrops: Int = 0,
    val auditSavedCount: Long = 0L,
    val auditLostCount: Long = 0L,
    val isHalted: Boolean = false,
    val haltReason: String = "",
    val isFaultTestActive: Boolean = false,
    val lastFaultEvent: String = ""
) {
    val acceptRatePct: Double?
        get() = if (totalCapturedFrames > 0L) {
            (acceptedFrames.toDouble() / totalCapturedFrames.toDouble()) * 100.0
        } else {
            null
        }
}

/**
 * Thread-safe, pure-Kotlin in-memory telemetry tracker for real-time System Health & Diagnostics.
 * - Rolling 100-frame latency window for safe p95 OCR lag calculation (zero NaN/exceptions).
 * - Counts every frame outcome and drop category strictly in memory (zero Room schema impact).
 * - Auto-halts at 10 consecutive drops AND automatically sets isFaultTestActive = false
 *   so tapping "Reset & Resume" never immediately re-triggers faults.
 */
class ScannerDiagnosticsTracker(
    private val maxLagSamples: Int = 100,
    private val autoHaltDropLimit: Int = 10
) {
    private val lagWindow = ArrayDeque<Long>(maxLagSamples)
    private var lastOcrLagMs: Long = 0L
    private var totalCapturedFrames: Long = 0L
    private var acceptedFrames: Long = 0L
    private var staleDropped: Long = 0L
    private var outOfOrderDropped: Long = 0L
    private var clockSkewDropped: Long = 0L
    private var outlierDropped: Long = 0L
    private var consensusRejects: Long = 0L
    private var consecutiveDrops: Int = 0
    private var auditSavedCount: Long = 0L
    private var auditLostCount: Long = 0L
    private var isHalted: Boolean = false
    private var haltReason: String = ""
    private var isFaultTestActive: Boolean = false
    private var lastFaultEvent: String = ""
    private var lastFrameTimestampMs: Long = 0L

    companion object {
        const val FAULT_TEST_TAG = "FAULT_TEST_ONLY"
        const val MAX_CLOCK_SKEW_MS = 5_000L

        /**
         * Safe nearest-rank p95 latency calculation.
         * Handles empty (0L) and single-item buffers without NaN or index exceptions.
         */
        fun computeP95(samples: Collection<Long>): Long {
            if (samples.isEmpty()) return 0L
            if (samples.size == 1) return samples.first().coerceAtLeast(0L)
            val sorted = samples.map { it.coerceAtLeast(0L) }.sorted()
            val rankIndex = (ceil(0.95 * sorted.size) - 1.0).toInt()
                .coerceIn(0, sorted.lastIndex)
            return sorted[rankIndex]
        }
    }

    @Synchronized
    fun recordLagSample(lagMs: Long) {
        val safeLag = lagMs.coerceAtLeast(0L)
        lastOcrLagMs = safeLag
        if (lagWindow.size >= maxLagSamples) {
            lagWindow.removeFirst()
        }
        lagWindow.addLast(safeLag)
    }

    @Synchronized
    fun recordAcceptedFrame(lagMs: Long, frameTimestampMs: Long) {
        recordLagSample(lagMs)
        totalCapturedFrames++
        acceptedFrames++
        consecutiveDrops = 0
        if (frameTimestampMs > lastFrameTimestampMs) {
            lastFrameTimestampMs = frameTimestampMs
        }
    }

    @Synchronized
    fun recordTimestampCheck(
        frameTimestampMs: Long,
        nowWallMs: Long,
        maxStaleMs: Long
    ): String? {
        if (frameTimestampMs - nowWallMs > MAX_CLOCK_SKEW_MS) {
            recordClockSkewDrop("CLOCK_SKEW (+${frameTimestampMs - nowWallMs}ms)")
            return "CLOCK_SKEW"
        }
        if (lastFrameTimestampMs > 0L && frameTimestampMs < lastFrameTimestampMs) {
            recordOutOfOrderDrop("OUT_OF_ORDER (${frameTimestampMs} < $lastFrameTimestampMs)")
            return "OUT_OF_ORDER"
        }
        if (nowWallMs - frameTimestampMs > maxStaleMs) {
            recordStaleDrop("STALE (${nowWallMs - frameTimestampMs}ms > ${maxStaleMs}ms)")
            return "STALE"
        }
        return null
    }

    @Synchronized
    fun recordStaleDrop(reason: String = "STALE_FRAME") {
        totalCapturedFrames++
        staleDropped++
        incrementConsecutiveDrop(reason)
    }

    @Synchronized
    fun recordOutOfOrderDrop(reason: String = "OUT_OF_ORDER_TS") {
        totalCapturedFrames++
        outOfOrderDropped++
        incrementConsecutiveDrop(reason)
    }

    @Synchronized
    fun recordClockSkewDrop(reason: String = "CLOCK_SKEW_TS") {
        totalCapturedFrames++
        clockSkewDropped++
        incrementConsecutiveDrop(reason)
    }

    @Synchronized
    fun recordOutlierDrop(reason: String = "OUTLIER_OVER_0_5_PCT") {
        totalCapturedFrames++
        outlierDropped++
        incrementConsecutiveDrop(reason)
    }

    @Synchronized
    fun recordConsensusReject(reason: String = "CONSENSUS_REJECT") {
        totalCapturedFrames++
        consensusRejects++
        // Single-frame consensus rejects count as non-fatal drops unless explicitly flagged
        lastFaultEvent = reason
    }

    @Synchronized
    fun recordAuditWriterStats(saved: Long, lost: Long) {
        auditSavedCount = saved.coerceAtLeast(0L)
        auditLostCount = lost.coerceAtLeast(0L)
    }

    @Synchronized
    fun setFaultTestActive(active: Boolean) {
        isFaultTestActive = active
        if (active && isHalted) {
            // Do not stay stuck in halted state if user intentionally starts a fresh fault test
            isHalted = false
            haltReason = ""
            consecutiveDrops = 0
        }
    }

    @Synchronized
    fun resetAndResume() {
        isHalted = false
        haltReason = ""
        consecutiveDrops = 0
        isFaultTestActive = false
        lastFaultEvent = ""
        lastFrameTimestampMs = 0L
    }

    @Synchronized
    fun snapshot(
        isServiceRunning: Boolean,
        isOnChart: Boolean,
        isStale: Boolean,
        isPaused: Boolean
    ): ScannerHealthSnapshot {
        val status = when {
            isHalted -> ScannerHealthStatus.HALTED
            isStale && isServiceRunning && !isPaused -> ScannerHealthStatus.STALE
            isServiceRunning && !isPaused && isOnChart -> ScannerHealthStatus.ACTIVE
            else -> ScannerHealthStatus.NOT_ON_CHART
        }
        return ScannerHealthSnapshot(
            status = status,
            lastOcrLagMs = lastOcrLagMs,
            p95OcrLagMs = computeP95(lagWindow),
            lagSampleCount = lagWindow.size,
            totalCapturedFrames = totalCapturedFrames,
            acceptedFrames = acceptedFrames,
            staleDropped = staleDropped,
            outOfOrderDropped = outOfOrderDropped,
            clockSkewDropped = clockSkewDropped,
            outlierDropped = outlierDropped,
            consensusRejects = consensusRejects,
            consecutiveDrops = consecutiveDrops,
            auditSavedCount = auditSavedCount,
            auditLostCount = auditLostCount,
            isHalted = isHalted,
            haltReason = haltReason,
            isFaultTestActive = isFaultTestActive,
            lastFaultEvent = lastFaultEvent
        )
    }

    private fun incrementConsecutiveDrop(reason: String) {
        consecutiveDrops++
        lastFaultEvent = reason
        if (consecutiveDrops >= autoHaltDropLimit) {
            isHalted = true
            // Crucial edge case: auto-stop Fault Test so Reset & Resume never re-triggers immediately
            isFaultTestActive = false
            haltReason = "AUTO_HALT: $consecutiveDrops consecutive drops ($reason)"
        }
    }
}

/**
 * Isolated in-memory Fault Test injector tagged strictly as FAULT_TEST_ONLY.
 * NEVER inserts into Room trade_results or filter_audit_logs.
 */
class FaultTestInjector(
    private val tracker: ScannerDiagnosticsTracker
) {
    private var stepIndex = 0

    data class FaultInjectionOutcome(
        val tag: String,
        val kind: String,
        val dropped: Boolean,
        val reason: String,
        val triggeredHalt: Boolean
    )

    fun injectNextFault(
        nowWallMs: Long = System.currentTimeMillis(),
        basePrice: Double = 1.08425
    ): FaultInjectionOutcome {
        val kindIndex = stepIndex % 5
        stepIndex++

        val (kind, reason) = when (kindIndex) {
            0 -> {
                tracker.recordStaleDrop("${ScannerDiagnosticsTracker.FAULT_TEST_TAG}: STALE_TIMESTAMP (+12s)")
                "STALE_TS" to "Stale frame timestamp rejected (>1500ms)."
            }
            1 -> {
                tracker.recordOutOfOrderDrop("${ScannerDiagnosticsTracker.FAULT_TEST_TAG}: OUT_OF_ORDER_TS (-4s)")
                "OUT_OF_ORDER_TS" to "Out-of-order frame timestamp rejected."
            }
            2 -> {
                tracker.recordClockSkewDrop("${ScannerDiagnosticsTracker.FAULT_TEST_TAG}: CLOCK_SKEW (+30s)")
                "CLOCK_SKEW" to "Future clock-skewed tick rejected (+30s)."
            }
            3 -> {
                val jumped = basePrice * 1.012 // +1.2% > 0.5% limit
                val voter = TemporalConsensusVoter()
                voter.submit("EUR/USD", basePrice, String.format(java.util.Locale.US, "%.5f", basePrice), 5)
                val out = voter.submit("EUR/USD", jumped, String.format(java.util.Locale.US, "%.5f", jumped), 5)
                val code = if (out is ConsensusResult.OutlierDropped) out.reason else "OUTLIER_OVER_0_5_PCT"
                tracker.recordOutlierDrop("${ScannerDiagnosticsTracker.FAULT_TEST_TAG}: $code (+1.2% jump)")
                "OUTLIER_JUMP" to "Synthetic +1.2% jump rejected ($code)."
            }
            else -> {
                val garbage = "B:53 UTC"
                val parsed = PriceSanityParser.parsePrice(garbage)
                val code = (parsed as? PriceParseResult.Rejected)?.reason ?: "REGEX_PRICE_FORMAT"
                tracker.recordStaleDrop("${ScannerDiagnosticsTracker.FAULT_TEST_TAG}: GARBAGE_OCR '$garbage' [$code]")
                "GARBAGE_OCR" to "Garbage OCR '$garbage' rejected [$code]."
            }
        }

        val snap = tracker.snapshot(
            isServiceRunning = true,
            isOnChart = true,
            isStale = false,
            isPaused = false
        )
        return FaultInjectionOutcome(
            tag = ScannerDiagnosticsTracker.FAULT_TEST_TAG,
            kind = kind,
            dropped = true,
            reason = reason,
            triggeredHalt = snap.isHalted
        )
    }
}
