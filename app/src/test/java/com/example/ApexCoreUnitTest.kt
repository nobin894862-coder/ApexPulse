package com.example

import com.example.data.local.TradeResultEntity
import com.example.domain.CandleColor
import com.example.domain.RiskStatus
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import com.example.engine.CandleMetrics
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.SignalEngine
import com.example.engine.StatisticalVerdict
import com.example.engine.StatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApexCoreUnitTest {

    @Test
    fun priceParser_blocksPayoutSubtractionContamination() {
        val result1 = PriceSanityParser.parsePrice("1792.84 - 92%", previousValidPrice = 1792.84, lastKnownPayout = 92)
        assertTrue(result1 is PriceParseResult.Rejected)

        val result2 = PriceSanityParser.parsePrice("1700.84", previousValidPrice = 1792.84, lastKnownPayout = 92)
        assertTrue(result2 is PriceParseResult.Rejected)
        assertEquals("PERCENT_CONTAMINATION", (result2 as PriceParseResult.Rejected).reason)
    }

    @Test
    fun priceParser_rejectsJumpOverTwoPercent() {
        val rejected = PriceSanityParser.parsePrice("1.12000", previousValidPrice = 1.08000)
        assertTrue(rejected is PriceParseResult.Rejected)
        assertEquals("JUMP_OVER_2_PCT", (rejected as PriceParseResult.Rejected).reason)

        val valid = PriceSanityParser.parsePrice("1.08500", previousValidPrice = 1.08000)
        assertTrue(valid is PriceParseResult.Valid)
        assertEquals(1.08500, (valid as PriceParseResult.Valid).price, 0.00001)
    }

    @Test
    fun payoutTimerPairParsers_extractIsolatedFields() {
        assertEquals(92, PriceSanityParser.parsePayoutPercent("92%"))
        assertEquals(42, PriceSanityParser.parseTimerSeconds("00:42"))
        assertEquals("EUR/USD" to true, PriceSanityParser.parsePair("EUR/USD (OTC)"))
        assertEquals("GBP/JPY" to false, PriceSanityParser.parsePair("GBP/JPY"))
    }

    @Test
    fun statsCalculator_exactBreakEvenAndVerdictThresholds() {
        val be85 = StatsCalculator.computeBreakEven(85.0)
        assertEquals(1.0 / 1.85, be85, 0.000001)

        // N < 300 -> INSUFFICIENT_DATA
        val smallList = List(50) { idx -> makeTrade(idx.toLong(), if (idx < 40) "WIN" else "LOSS") }
        val smallStats = StatsCalculator.calculate(smallList)
        assertEquals(StatisticalVerdict.INSUFFICIENT_DATA, smallStats.verdict)

        // N = 400, win rate 50% -> lower < BE -> NOT_PROVEN
        val unprovenList = List(400) { idx -> makeTrade(idx.toLong(), if (idx < 200) "WIN" else "LOSS") }
        val unprovenStats = StatsCalculator.calculate(unprovenList)
        assertEquals(StatisticalVerdict.NOT_PROVEN, unprovenStats.verdict)

        // N = 1000, win rate 62% -> lower > BE (54.05%) -> POTENTIAL_EDGE
        val edgeList = List(1000) { idx -> makeTrade(idx.toLong(), if (idx < 620) "WIN" else "LOSS") }
        val edgeStats = StatsCalculator.calculate(edgeList)
        assertEquals(StatisticalVerdict.POTENTIAL_EDGE, edgeStats.verdict)
        assertTrue(edgeStats.wilsonLower95 > edgeStats.breakEvenRate)

        val split = StatsCalculator.chronologicalSplit(edgeList)
        assertEquals(500, split.firstHalf.totalDecided)
        assertEquals(500, split.secondHalf.totalDecided)
    }

    @Test
    fun signalEngine_latencyGuardAndRiskGuardBlockEntryCall() {
        val engine = SignalEngine()
        val settings = ScannerSettings(
            minPayoutPercent = 85,
            maxConsecutiveLosses = 3,
            maxLatencyMs = 1500L,
            activeWorkflowStage = WorkflowStage.M1
        )
        listOf(1.0800, 1.0810, 1.0820, 1.0815, 1.0805, 1.0801).forEach { engine.pushPrice(it) }

        val bullRejection = CandleMetrics(
            color = CandleColor.BULL,
            bodyRatio = 0.52f,
            upperWickRatio = 0.08f,
            lowerWickRatio = 0.40f,
            bullPixelCount = 120,
            bearPixelCount = 10
        )

        // Latency > 1500ms -> STALE, no entry call
        val staleEval = engine.evaluate(
            pair = "EUR/USD",
            latestPrice = 1.0801,
            payoutPercent = 90,
            candle = bullRejection,
            latencyMs = 1800L,
            consecutiveLosses = 0,
            settings = settings,
            htfBias = SignalType.UP,
            m5Bias = SignalType.UP,
            isMaskedOrPaused = false
        )
        assertEquals(SignalType.STALE, staleEval.signal)
        assertFalse(staleEval.hasEntryCall)

        // Consecutive loss limit reached -> RiskGuard blocks entry call
        val blockedEval = engine.evaluate(
            pair = "EUR/USD",
            latestPrice = 1.0801,
            payoutPercent = 90,
            candle = bullRejection,
            latencyMs = 300L,
            consecutiveLosses = 3,
            settings = settings,
            htfBias = SignalType.UP,
            m5Bias = SignalType.UP,
            isMaskedOrPaused = false
        )
        assertEquals(RiskStatus.BLOCK_LOSS_LIMIT, blockedEval.riskStatus)
        assertFalse(blockedEval.hasEntryCall)
    }

    private fun makeTrade(id: Long, result: String) = TradeResultEntity(
        id = id,
        timestampMs = 1_700_000_000_000L + id * 60_000L,
        pair = "EUR/USD",
        isOtc = true,
        mode = "PAPER",
        expirySeconds = 60,
        timeframeStage = "Watch 1m",
        direction = "UP",
        entryPrice = 1.0800,
        expiryPrice = if (result == "WIN") 1.0805 else 1.0795,
        payoutPercent = 85,
        result = result,
        isHypotheticalWait = false,
        latencyMs = 350L
    )
}
