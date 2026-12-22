package com.example

import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.strategy.engine.ClosedCandleAggregator
import com.example.strategy.engine.CompositeStrategyEvaluator
import com.example.strategy.engine.IndicatorCalculator
import com.example.strategy.filter.MarketFilterConfig
import com.example.strategy.filter.MarketFilterEngine
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.FilterDecision
import com.example.strategy.model.RiskRewardPlan
import com.example.strategy.model.RiskRewardValidator
import com.example.strategy.model.SignalDirection
import com.example.strategy.model.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Calendar
import java.util.TimeZone

class Module2StrategyUnitTest {

    @Test
    fun zeroLookAheadBias_ignoresFormingUnclosedCandles() {
        val baseTime = 1_700_000_040_000L
        val closed1 = ClosedCandle(baseTime, baseTime + 59_999L, 1.0800, 1.0810, 1.0795, 1.0805, isClosed = true)
        val closed2 = ClosedCandle(baseTime + 60_000L, baseTime + 119_999L, 1.0805, 1.0815, 1.0800, 1.0810, isClosed = true)
        val formingHugeSpike = ClosedCandle(baseTime + 120_000L, baseTime + 179_999L, 1.0810, 1.5000, 1.0810, 1.4900, isClosed = false)

        val snapWithoutForming = IndicatorCalculator.snapshotFromClosedCandles(listOf(closed1, closed2))
        val snapWithForming = IndicatorCalculator.snapshotFromClosedCandles(listOf(closed1, closed2, formingHugeSpike))

        assertNotNull(snapWithoutForming)
        assertNotNull(snapWithForming)
        assertEquals(snapWithoutForming!!.emaFast, snapWithForming!!.emaFast, 0.0000001)
        assertEquals(snapWithoutForming.rsi14, snapWithForming.rsi14, 0.0000001)
        assertEquals(snapWithoutForming.calculatedAtCloseTimeMs, snapWithForming.calculatedAtCloseTimeMs)

        // Aggregator emits closed candle only after bucket rolls over
        val agg = ClosedCandleAggregator()
        agg.pushTick("EUR/USD", 1.0800, 60_000L)
        agg.pushTick("EUR/USD", 1.0808, 90_000L)
        assertEquals(0, agg.getClosedCount(Timeframe.M1))
        agg.pushTick("EUR/USD", 1.0812, 120_000L)
        assertEquals(1, agg.getClosedCount(Timeframe.M1))
        assertTrue(agg.getLatestClosedCandle(Timeframe.M1)!!.isClosed)
    }

    @Test
    fun rsi_flatMarketIs50_pureUptrendIs100_neverNaN() {
        val flat = List(20) { 1.0800 }
        assertEquals(50.0, IndicatorCalculator.calculateRsi14(flat), 0.0001)

        val pureUp = List(20) { i -> 1.0800 + i * 0.0010 }
        assertEquals(100.0, IndicatorCalculator.calculateRsi14(pureUp), 0.0001)

        val pureDown = List(20) { i -> 1.1200 - i * 0.0010 }
        assertEquals(0.0, IndicatorCalculator.calculateRsi14(pureDown), 0.0001)
    }

    @Test
    fun ema_skipsNaNAndInfinityValues() {
        val poisoned = listOf(1.0800, Double.NaN, 1.0810, Double.POSITIVE_INFINITY, 1.0820, Double.NEGATIVE_INFINITY)
        val ema = IndicatorCalculator.calculateEma(poisoned, 3)
        assertTrue(ema.isFinite())
        val clean = listOf(1.0800, 1.0810, 1.0820)
        assertEquals(IndicatorCalculator.calculateEma(clean, 3), ema, 0.0000001)
    }

    @Test
    fun marketFilter_utcBoundaries_news_optionalSpread_andAtr() {
        val utcHour10 = utcEpoch(hour = 10)
        val utcHour23 = utcEpoch(hour = 23)
        val utcHour2 = utcEpoch(hour = 2)

        // Standard window 8..18 UTC
        val engine = MarketFilterEngine(
            MarketFilterConfig(
                maxSpreadBps = 15.0,
                minAtrRatio = 0.0005,
                maxAtrRatio = 0.03,
                allowedUtcStartHour = 8,
                allowedUtcEndHour = 18,
                isNewsBlackoutActive = false
            )
        )
        assertTrue(engine.evaluate(1.0800, optionalSpreadBps = null, indicators = null, nowWallMs = utcHour10) is FilterDecision.Passed)
        val outside = engine.evaluate(1.0800, optionalSpreadBps = null, indicators = null, nowWallMs = utcHour23)
        assertTrue(outside is FilterDecision.Rejected)
        assertEquals("OUTSIDE_SESSION", (outside as FilterDecision.Rejected).code)

        // Overnight wrap-around window 22..4 UTC
        assertTrue(MarketFilterEngine.isHourAllowed(23, 22, 4))
        assertTrue(MarketFilterEngine.isHourAllowed(2, 22, 4))
        assertFalse(MarketFilterEngine.isHourAllowed(10, 22, 4))

        // Optional spread skipped when null, enforced when > maxSpreadBps
        val wideSpread = engine.evaluate(1.0800, optionalSpreadBps = 22.0, indicators = null, nowWallMs = utcHour10)
        assertEquals("SPREAD_TOO_WIDE", (wideSpread as FilterDecision.Rejected).code)

        // News blackout blocks immediately
        val newsEngine = MarketFilterEngine(MarketFilterConfig(isNewsBlackoutActive = true))
        val news = newsEngine.evaluate(1.0800, optionalSpreadBps = null, indicators = null, nowWallMs = utcHour10)
        assertEquals("NEWS_BLACKOUT", (news as FilterDecision.Rejected).code)
    }

    @Test
    fun riskRewardValidator_rejectsInvertedPlans() {
        val validLong = RiskRewardPlan(
            entryPrice = BigDecimal("1.0850"),
            stopLoss = BigDecimal("1.0840"),
            takeProfit = BigDecimal("1.0870"),
            riskRewardRatio = 2.0
        )
        assertTrue(RiskRewardValidator.validate(SignalDirection.LONG, validLong))

        val invertedLong = RiskRewardPlan(
            entryPrice = BigDecimal("1.0850"),
            stopLoss = BigDecimal("1.0860"), // SL above entry -> INVALID
            takeProfit = BigDecimal("1.0840"),
            riskRewardRatio = 1.8
        )
        assertFalse(RiskRewardValidator.validate(SignalDirection.LONG, invertedLong))

        val invertedShort = RiskRewardPlan(
            entryPrice = BigDecimal("1.0850"),
            stopLoss = BigDecimal("1.0840"), // SL below entry -> INVALID
            takeProfit = BigDecimal("1.0870"),
            riskRewardRatio = 1.8
        )
        assertFalse(RiskRewardValidator.validate(SignalDirection.SHORT, invertedShort))
    }

    @Test
    fun strategyEvaluator_enforcesCandleStalenessAndSignalTtl() {
        val evaluator = CompositeStrategyEvaluator()
        val now = utcEpoch(hour = 12)
        val settings = ScannerSettings(
            minAtrRatio = 0.0001,
            maxAtrRatio = 0.05,
            allowedUtcStartHour = 0,
            allowedUtcEndHour = 23,
            enableEmaRsiFilter = false,
            enableRsiExhaustionFilter = false
        )

        val staleCandle = listOf(
            ClosedCandle(
                openTimeMs = now - 300_000L,
                closeTimeMs = now - 180_000L, // > 2 * 60_000ms for M1
                open = 1.0800,
                high = 1.0812,
                low = 1.0798,
                close = 1.0810,
                isClosed = true
            )
        )
        val staleOut = evaluator.evaluate("EUR/USD", Timeframe.M1, 1.0810, SignalType.UP, staleCandle, now, settings)
        assertEquals("CANDLE_STALE", (staleOut.filterDecision as FilterDecision.Rejected).code)

        // Warm-up guard: < 15 closed candles returns WARMING_UP instead of fake ATR_OUT_OF_RANGE: 0.00000
        val singleFreshCandle = listOf(
            ClosedCandle(
                openTimeMs = now - 65_000L,
                closeTimeMs = now - 5_000L,
                open = 1.0800,
                high = 1.0800,
                low = 1.0800,
                close = 1.0800,
                isClosed = true
            )
        )
        val warmOut = evaluator.evaluate("EUR/USD", Timeframe.M1, 1.0800, SignalType.UP, singleFreshCandle, now, settings)
        assertTrue(warmOut.filterDecision is FilterDecision.Rejected)
        val warmRej = warmOut.filterDecision as FilterDecision.Rejected
        assertEquals("WARMING_UP", warmRej.code)
        assertEquals("WARMING_UP (1/15 candles)", warmRej.reason)

        // 15 fresh closed candles -> passes and stamps 5s TTL for M1, 15s TTL for M15
        val fifteenFreshCandles = (0 until 15).map { idx ->
            val closeMs = now - 5_000L - (14 - idx) * 60_000L
            ClosedCandle(
                openTimeMs = closeMs - 60_000L,
                closeTimeMs = closeMs,
                open = 1.0800,
                high = 1.0815,
                low = 1.0795,
                close = 1.0810,
                isClosed = true
            )
        }
        val m1Out = evaluator.evaluate("EUR/USD", Timeframe.M1, 1.0810, SignalType.UP, fifteenFreshCandles, now, settings)
        assertTrue(m1Out.filterDecision is FilterDecision.Passed)
        assertNotNull(m1Out.strategySignal)
        assertEquals(now + 5_000L, m1Out.strategySignal!!.expiresAtWallMs)

        val m15Out = evaluator.evaluate("EUR/USD", Timeframe.M15, 1.0810, SignalType.UP, fifteenFreshCandles, now, settings)
        assertEquals(now + 15_000L, m15Out.strategySignal!!.expiresAtWallMs)
    }

    @Test
    fun module2DefaultsAndAlertTransitionThrottling() {
        // Lowered Forex/OTC M1 default min ATR ratio = 5.0E-5
        assertEquals(0.00005, MarketFilterConfig().minAtrRatio, 0.0000001)
        assertEquals(0.00005, ScannerSettings().minAtrRatio, 0.0000001)

        // Filter-block alerts fire strictly on state transitions only
        assertTrue(com.example.alerts.ApexAlertDispatcher.shouldNotifyFilterTransition("PASSED", "NEWS_BLACKOUT"))
        assertFalse(com.example.alerts.ApexAlertDispatcher.shouldNotifyFilterTransition("NEWS_BLACKOUT", "NEWS_BLACKOUT"))
        assertTrue(com.example.alerts.ApexAlertDispatcher.shouldNotifyFilterTransition("NEWS_BLACKOUT", "OUTSIDE_SESSION"))
        assertFalse(com.example.alerts.ApexAlertDispatcher.shouldNotifyFilterTransition("OUTSIDE_SESSION", "PASSED"))
        assertFalse(com.example.alerts.ApexAlertDispatcher.shouldNotifyFilterTransition("PASSED", "WARMING_UP"))
    }

    private fun utcEpoch(hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.set(2026, Calendar.DECEMBER, 20, hour, 30, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }
}
