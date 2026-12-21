package com.example

import com.example.data.local.TradeResultEntity
import com.example.engine.FaultTestInjector
import com.example.engine.ScannerDiagnosticsTracker
import com.example.engine.ScannerHealthStatus
import com.example.engine.StatsCalculator
import com.example.strategy.filter.MarketFilterConfig
import com.example.strategy.filter.MarketFilterEngine
import com.example.strategy.model.FilterDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceDiagnosticsUnitTest {

    private fun makeTrade(
        id: Long,
        ts: Long,
        result: String,
        payoutPercent: Int = 80,
        isOtc: Boolean = true
    ): TradeResultEntity = TradeResultEntity(
        id = id,
        timestampMs = ts,
        pair = if (isOtc) "EUR/USD OTC" else "EUR/USD",
        isOtc = isOtc,
        mode = "PAPER",
        expirySeconds = 60,
        timeframeStage = "M1",
        direction = "UP",
        entryPrice = 1.08425,
        expiryPrice = if (result == "WIN") 1.08450 else 1.08400,
        payoutPercent = payoutPercent,
        result = result
    )

    @Test
    fun statsCalculator_emptyTrades_returnsZeroAndNullProfitFactor() {
        val stats = StatsCalculator.calculate(emptyList(), fallbackPayoutPercent = 85.0)
        assertEquals(0, stats.totalDecided)
        assertNull(stats.profitFactor)
        assertEquals(0.0, stats.edgePoints, 1e-6)
        assertEquals(0.0, stats.expectancyPct, 1e-6)
        assertEquals(0.0, stats.maxDrawdownPct, 1e-6)
        assertEquals(0, stats.currentLosingStreak)
        assertEquals(0, stats.maxLosingStreak)
        assertFalse(stats.isSampleSufficient)
    }

    @Test
    fun statsCalculator_zeroLosses_profitFactorIsNullForNA() {
        val trades = listOf(
            makeTrade(1, 1000L, "WIN", payoutPercent = 85),
            makeTrade(2, 2000L, "WIN", payoutPercent = 85),
            makeTrade(3, 3000L, "DRAW", payoutPercent = 85)
        )
        val stats = StatsCalculator.calculate(trades)
        assertEquals(2, stats.totalDecided)
        assertNull(stats.profitFactor) // N/A when 0 losses
        assertEquals(0, stats.currentLosingStreak)
        assertEquals(0, stats.maxLosingStreak)
        assertTrue(stats.edgePoints > 0.0)
        assertEquals(85.0, stats.expectancyPct, 1e-6)
    }

    @Test
    fun statsCalculator_exactBinaryBreakEvenEdgeExpectancyAndDrawdown() {
        // 60% win rate on 80% payout (BE = 1 / 1.8 = 55.5556%)
        // Edge = (0.60 - 0.555556) * 100 = +4.4444 pts
        // Expectancy = (0.60 * 0.80 - 0.40 * 1.00) * 100 = +8.00%
        // Profit Factor = (6 * 0.80) / (4 * 1.00) = 4.8 / 4.0 = 1.20
        val sequence = listOf("WIN", "WIN", "WIN", "LOSS", "LOSS", "LOSS", "WIN", "WIN", "WIN", "LOSS")
        val trades = sequence.mapIndexed { idx, res ->
            makeTrade(id = idx + 1L, ts = (idx + 1L) * 60_000L, result = res, payoutPercent = 80)
        } + makeTrade(id = 99L, ts = 999_999L, result = "DRAW", payoutPercent = 80)

        val stats = StatsCalculator.calculate(trades)
        val expectedBe = 1.0 / 1.8
        assertEquals(10, stats.totalDecided)
        assertEquals(expectedBe, stats.breakEvenRate, 1e-6)
        assertEquals((0.60 - expectedBe) * 100.0, stats.edgePoints, 1e-4)
        assertEquals(8.0, stats.expectancyPct, 1e-4)
        assertEquals(1.20, stats.profitFactor!!, 1e-4)
        // Peak after 3 wins = 102.4u; drop of 3 losses -> 99.4u; DD = 3.0 / 102.4 * 100 = 2.9296875%
        assertEquals((3.0 / 102.4) * 100.0, stats.maxDrawdownPct, 1e-4)
        assertEquals(3, stats.maxLosingStreak)
        // Last trade before DRAW is LOSS -> current streak = 1 (DRAW skipped)
        assertEquals(1, stats.currentLosingStreak)
        assertFalse(stats.isSampleSufficient)
    }

    @Test
    fun statsCalculator_sampleSufficiencyThresholdIs300() {
        val trades299 = (1..299).map { makeTrade(it.toLong(), it * 1000L, if (it % 2 == 0) "WIN" else "LOSS", 85) }
        val trades300 = trades299 + makeTrade(300L, 300_000L, "WIN", 85)

        assertFalse(StatsCalculator.calculate(trades299).isSampleSufficient)
        assertTrue(StatsCalculator.calculate(trades300).isSampleSufficient)
    }

    @Test
    fun faultTestInjector_cycles5Types_haltsAt10_andAutoStopsFaultTestFlag() {
        val tracker = ScannerDiagnosticsTracker(autoHaltDropLimit = 10)
        val injector = FaultTestInjector(tracker)

        tracker.setFaultTestActive(true)
        val seenKinds = mutableSetOf<String>()
        var haltedAtStep = -1

        for (step in 1..10) {
            val outcome = injector.injectNextFault(nowWallMs = 1_700_000_000_000L + step * 1000L)
            assertEquals(ScannerDiagnosticsTracker.FAULT_TEST_TAG, outcome.tag)
            assertTrue(outcome.dropped)
            seenKinds.add(outcome.kind)
            if (outcome.triggeredHalt) {
                haltedAtStep = step
            } else {
                assertTrue("Should still be running before 10th drop", step < 10)
            }
        }

        assertEquals(10, haltedAtStep)
        assertEquals(
            setOf("STALE_TS", "OUT_OF_ORDER_TS", "CLOCK_SKEW", "OUTLIER_JUMP", "GARBAGE_OCR"),
            seenKinds
        )

        val haltedSnap = tracker.snapshot(
            isServiceRunning = true,
            isOnChart = true,
            isStale = false,
            isPaused = false
        )
        assertTrue(haltedSnap.isHalted)
        assertEquals(ScannerHealthStatus.HALTED, haltedSnap.status)
        // Crucial edge case: auto-stop Fault Test so Reset & Resume won't re-trigger faults
        assertFalse(haltedSnap.isFaultTestActive)
        assertEquals(10L, haltedSnap.totalCapturedFrames)
        assertEquals(0L, haltedSnap.acceptedFrames)
        assertTrue(haltedSnap.staleDropped > 0L)
        assertTrue(haltedSnap.outOfOrderDropped > 0L)
        assertTrue(haltedSnap.clockSkewDropped > 0L)
        assertTrue(haltedSnap.outlierDropped > 0L)

        // Reset & Resume clears halt cleanly
        tracker.resetAndResume()
        val resumedSnap = tracker.snapshot(
            isServiceRunning = true,
            isOnChart = true,
            isStale = false,
            isPaused = false
        )
        assertFalse(resumedSnap.isHalted)
        assertFalse(resumedSnap.isFaultTestActive)
        assertEquals(0, resumedSnap.consecutiveDrops)
        assertEquals(ScannerHealthStatus.ACTIVE, resumedSnap.status)
    }

    @Test
    fun computeP95_handlesEmptySingleAndRolling100Safely() {
        assertEquals(0L, ScannerDiagnosticsTracker.computeP95(emptyList()))
        assertEquals(42L, ScannerDiagnosticsTracker.computeP95(listOf(42L)))
        assertEquals(0L, ScannerDiagnosticsTracker.computeP95(listOf(-5L)))

        val tracker = ScannerDiagnosticsTracker(maxLagSamples = 100)
        // Fill 120 samples: 1..120 -> rolling window keeps last 100 (21..120)
        for (i in 1L..120L) {
            tracker.recordLagSample(i)
        }
        val snap = tracker.snapshot(
            isServiceRunning = true,
            isOnChart = true,
            isStale = false,
            isPaused = false
        )
        assertEquals(100, snap.lagSampleCount)
        assertEquals(120L, snap.lastOcrLagMs)
        // 95th percentile of 21..120 (100 items) is index 94 -> value 115
        assertEquals(115L, snap.p95OcrLagMs)
    }

    @Test
    fun marketFilterEngine_newsBlackout_bypassesOtcAndBlocksReal() {
        val engine = MarketFilterEngine(
            config = MarketFilterConfig(
                isNewsBlackoutActive = true,
                allowedUtcStartHour = 0,
                allowedUtcEndHour = 23
            )
        )
        val nowMs = 1_700_000_000_000L

        val realDecision = engine.evaluate(
            midPrice = 1.08425,
            optionalSpreadBps = null,
            indicators = null,
            nowWallMs = nowMs,
            closedCandleCount = 20,
            isOtc = false
        )
        assertTrue(realDecision is FilterDecision.Rejected)
        assertEquals("NEWS_BLACKOUT", (realDecision as FilterDecision.Rejected).code)

        val otcDecision = engine.evaluate(
            midPrice = 1.08425,
            optionalSpreadBps = null,
            indicators = null,
            nowWallMs = nowMs,
            closedCandleCount = 20,
            isOtc = true
        )
        assertTrue("OTC must auto-bypass NEWS_BLACKOUT", otcDecision is FilterDecision.Passed)
    }
}
