package com.example

import com.example.data.local.ApexDatabase
import com.example.data.local.TradeResultEntity
import com.example.domain.SignalType
import com.example.engine.ObservationPhase
import com.example.engine.ObservationStateMachine
import com.example.engine.StatsCalculator
import com.example.strategy.model.ClosedCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationStateMachineUnitTest {

    private fun closedCandle(openTimeMs: Long, open: Double, close: Double): ClosedCandle =
        ClosedCandle(
            openTimeMs = openTimeMs,
            closeTimeMs = openTimeMs + 59_999L,
            open = open,
            high = maxOf(open, close) + 0.0001,
            low = minOf(open, close) - 0.0001,
            close = close,
            isClosed = true
        )

    private fun feedContinuousTicks(
        sm: ObservationStateMachine,
        startMs: Long,
        endMs: Long,
        stepMs: Long = 2_000L,
        pair: String,
        startPrice: Double,
        endPrice: Double,
        candles: List<ClosedCandle> = emptyList()
    ) {
        if (endMs <= startMs) return
        var t = startMs + stepMs
        while (t < endMs) {
            val frac = (t - startMs).toDouble() / (endMs - startMs).toDouble()
            val p = startPrice + (endPrice - startPrice) * frac
            sm.onLiveFrame(t, true, pair, p, true, false, false, false, candles)
            t += stepMs
        }
    }

    @Test
    fun passes120sBuyOnEurUsdAndEnforces10sTtlThen60sCooldown() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L

        // Initially IDLE
        val idle = sm.onLiveFrame(
            nowWallMs = t0,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05000,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = false,
            closedM1Candles = emptyList()
        )
        assertEquals(ObservationPhase.IDLE, idle.phase)

        // Trigger IDLE -> OBSERVING on S/R tap
        val start = sm.onLiveFrame(
            nowWallMs = t0 + 1_000L,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05000,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = true,
            closedM1Candles = emptyList()
        )
        assertEquals(ObservationPhase.OBSERVING, start.phase)
        assertEquals(1.05000, start.p0!!, 1e-6)

        // 2 crossings (<= 3) while progressing upward with live tick cadence (<5s)
        sm.onLiveFrame(t0 + 4_000L, true, "EUR/USD", 1.05010, true, false, false, false, emptyList())
        sm.onLiveFrame(t0 + 8_000L, true, "EUR/USD", 1.04995, true, false, false, false, emptyList()) // cross 1
        val cross2 = sm.onLiveFrame(t0 + 12_000L, true, "EUR/USD", 1.05008, true, false, false, false, emptyList()) // cross 2
        assertEquals(2, cross2.chopCrossings)

        feedContinuousTicks(sm, t0 + 12_000L, t0 + 61_000L, pair = "EUR/USD", startPrice = 1.05008, endPrice = 1.05020)

        // Capture P60 at t = 60s (relative move +0.00020)
        val mid = sm.onLiveFrame(
            nowWallMs = t0 + 61_000L,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05020,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = false,
            closedM1Candles = listOf(closedCandle(t0, 1.05000, 1.05020))
        )
        assertEquals(ObservationPhase.OBSERVING, mid.phase)
        assertEquals(1.05020, mid.p60!!, 1e-6)

        feedContinuousTicks(sm, t0 + 61_000L, t0 + 121_000L, pair = "EUR/USD", startPrice = 1.05020, endPrice = 1.05047)

        // At t = 120s with 2 closed BULL M1 candles and sustained velocity -> BUY (TTL=10s)
        val candles = listOf(
            closedCandle(t0, 1.05000, 1.05020),
            closedCandle(t0 + 60_000L, 1.05020, 1.05045)
        )
        val decision = sm.onLiveFrame(
            nowWallMs = t0 + 121_000L,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05048,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = false,
            closedM1Candles = candles
        )
        assertEquals(ObservationPhase.DECISION, decision.phase)
        assertEquals(SignalType.UP, decision.signal)
        assertTrue(decision.hasEntryCall)
        assertEquals(10, decision.remainingSeconds)

        // After 10s TTL -> mandatory 60s COOLDOWN
        val cooldown = sm.onLiveFrame(
            nowWallMs = t0 + 131_000L,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05050,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = true,
            closedM1Candles = candles
        )
        assertEquals(ObservationPhase.COOLDOWN, cooldown.phase)
        assertFalse(cooldown.hasEntryCall)
        assertEquals(60, cooldown.remainingSeconds)

        // After 60s cooldown finishes -> returns to IDLE
        val afterCd = sm.onLiveFrame(
            nowWallMs = t0 + 191_000L,
            obsEnabled = true,
            pair = "EUR/USD",
            latestPrice = 1.05055,
            isOnChart = true,
            isStale = false,
            isPausedOrMasked = false,
            isSrTap = false,
            closedM1Candles = candles
        )
        assertEquals(ObservationPhase.IDLE, afterCd.phase)
    }

    @Test
    fun triggersOnNewM1CandleCloseAndSupportsHighPricePairsLikeUsdPhpAndUsdPkr() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L

        // Initial M1 baseline recorded while IDLE
        val initialCandles = listOf(closedCandle(t0 - 60_000L, 289.50, 289.42))
        val idle = sm.onLiveFrame(t0, true, "USD/PKR", 289.38, true, false, false, false, initialCandles)
        assertEquals(ObservationPhase.IDLE, idle.phase)

        // New M1 candle closes -> triggers OBSERVING on USD/PKR
        val newCandles = initialCandles + closedCandle(t0, 289.42, 289.38)
        val started = sm.onLiveFrame(t0 + 1_000L, true, "USD/PKR", 289.38, true, false, false, false, newCandles)
        assertEquals(ObservationPhase.OBSERVING, started.phase)

        feedContinuousTicks(sm, t0 + 1_000L, t0 + 61_000L, pair = "USD/PKR", startPrice = 289.38, endPrice = 289.32, candles = newCandles)
        sm.onLiveFrame(t0 + 61_000L, true, "USD/PKR", 289.32, true, false, false, false, newCandles)
        feedContinuousTicks(sm, t0 + 61_000L, t0 + 121_000L, pair = "USD/PKR", startPrice = 289.32, endPrice = 289.245, candles = newCandles)

        val bearCandles = listOf(
            closedCandle(t0, 289.38, 289.32),
            closedCandle(t0 + 60_000L, 289.32, 289.25)
        )
        val sell = sm.onLiveFrame(t0 + 121_000L, true, "USD/PKR", 289.24, true, false, false, false, bearCandles)
        assertEquals(ObservationPhase.DECISION, sell.phase)
        assertEquals(SignalType.DOWN, sell.signal)
        assertTrue(sell.hasEntryCall)
    }

    @Test
    fun rejectsFlatMarketUsingRelativeDisplacementRatioAcrossAssetScales() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L
        // USD/PHP (~64.16): raw delta +0.002 is only 0.002 / 64.16 = 0.000031 (< 0.00005 threshold!)
        sm.onLiveFrame(t0, true, "USD/PHP", 64.160, true, false, false, true, emptyList())
        feedContinuousTicks(sm, t0, t0 + 60_000L, pair = "USD/PHP", startPrice = 64.160, endPrice = 64.161)
        sm.onLiveFrame(t0 + 60_000L, true, "USD/PHP", 64.161, true, false, false, false, emptyList())
        feedContinuousTicks(sm, t0 + 60_000L, t0 + 120_000L, pair = "USD/PHP", startPrice = 64.161, endPrice = 64.162)
        val candles = listOf(
            closedCandle(t0, 64.160, 64.161),
            closedCandle(t0 + 60_000L, 64.161, 64.162)
        )
        val rejected = sm.onLiveFrame(t0 + 120_000L, true, "USD/PHP", 64.162, true, false, false, false, candles)
        assertEquals(ObservationPhase.COOLDOWN, rejected.phase)
        assertEquals("NO_TRADE_FLAT_MARKET", rejected.noTradeCode)
        assertFalse(rejected.hasEntryCall)
    }

    @Test
    fun rejectsChoppyZeroCrossingsOver3ImmediatelyIntoCooldown() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L
        sm.onLiveFrame(t0, true, "EUR/USD", 1.10000, true, false, false, true, emptyList())

        // Crossings 1, 2, 3, then 4 -> NO_TRADE_CHOPPY
        sm.onLiveFrame(t0 + 2_000L, true, "EUR/USD", 1.10020, true, false, false, false, emptyList())
        sm.onLiveFrame(t0 + 4_000L, true, "EUR/USD", 1.09980, true, false, false, false, emptyList()) // cross 1
        sm.onLiveFrame(t0 + 6_000L, true, "EUR/USD", 1.10020, true, false, false, false, emptyList()) // cross 2
        sm.onLiveFrame(t0 + 8_000L, true, "EUR/USD", 1.09980, true, false, false, false, emptyList()) // cross 3
        val choppy = sm.onLiveFrame(t0 + 10_000L, true, "EUR/USD", 1.10020, true, false, false, false, emptyList()) // cross 4

        assertEquals(ObservationPhase.COOLDOWN, choppy.phase)
        assertEquals("NO_TRADE_CHOPPY", choppy.noTradeCode)
        assertFalse(choppy.hasEntryCall)
    }

    @Test
    fun rejectsM1CandleBiasConflictAndMomentumStall() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L
        sm.onLiveFrame(t0, true, "EUR/USD", 1.08000, true, false, false, true, emptyList())
        feedContinuousTicks(sm, t0, t0 + 60_000L, pair = "EUR/USD", startPrice = 1.08000, endPrice = 1.08040)
        sm.onLiveFrame(t0 + 60_000L, true, "EUR/USD", 1.08040, true, false, false, false, emptyList())
        feedContinuousTicks(sm, t0 + 60_000L, t0 + 120_000L, pair = "EUR/USD", startPrice = 1.08040, endPrice = 1.08078)

        // Conflicting M1 candles (1 BULL, 1 BEAR)
        val mixedCandles = listOf(
            closedCandle(t0, 1.08000, 1.08040),
            closedCandle(t0 + 60_000L, 1.08060, 1.08050)
        )
        val candleFail = sm.onLiveFrame(t0 + 120_000L, true, "EUR/USD", 1.08080, true, false, false, false, mixedCandles)
        assertEquals(ObservationPhase.COOLDOWN, candleFail.phase)
        assertEquals("NO_TRADE_CANDLE_MISMATCH", candleFail.noTradeCode)

        // New machine testing velocity stall: +0.00100 in leg1, only +0.00005 in leg2 (<25%)
        val sm2 = ObservationStateMachine()
        sm2.onLiveFrame(t0, true, "EUR/USD", 1.08000, true, false, false, true, emptyList())
        feedContinuousTicks(sm2, t0, t0 + 60_000L, pair = "EUR/USD", startPrice = 1.08000, endPrice = 1.08100)
        sm2.onLiveFrame(t0 + 60_000L, true, "EUR/USD", 1.08100, true, false, false, false, emptyList())
        feedContinuousTicks(sm2, t0 + 60_000L, t0 + 120_000L, pair = "EUR/USD", startPrice = 1.08100, endPrice = 1.08104)
        val bullCandles = listOf(
            closedCandle(t0, 1.08000, 1.08100),
            closedCandle(t0 + 60_000L, 1.08100, 1.08105)
        )
        val stallFail = sm2.onLiveFrame(t0 + 120_000L, true, "EUR/USD", 1.08105, true, false, false, false, bullCandles)
        assertEquals(ObservationPhase.COOLDOWN, stallFail.phase)
        assertEquals("NO_TRADE_MOMENTUM_STALL", stallFail.noTradeCode)
    }

    @Test
    fun resetsImmediatelyOnPairSwitchStaleTicksAndNotOnChart() {
        val sm = ObservationStateMachine()
        val t0 = 1_700_000_000_000L

        // Pair switch reset
        sm.onLiveFrame(t0, true, "EUR/USD", 1.08000, true, false, false, true, emptyList())
        assertEquals(ObservationPhase.OBSERVING, sm.currentPhase())
        val pairSwitched = sm.onLiveFrame(t0 + 2_000L, true, "GBP/USD", 1.26000, true, false, false, true, emptyList())
        assertEquals(ObservationPhase.IDLE, pairSwitched.phase)
        assertNull(pairSwitched.p0)

        // NOT_ON_CHART reset
        sm.onLiveFrame(t0 + 3_000L, true, "GBP/USD", 1.26000, true, false, false, true, emptyList())
        assertEquals(ObservationPhase.OBSERVING, sm.currentPhase())
        val offChart = sm.onLiveFrame(t0 + 4_000L, true, "GBP/USD", 1.26010, false, false, false, false, emptyList())
        assertEquals(ObservationPhase.IDLE, offChart.phase)

        // STALE ticks & watchdog tick-gap reset
        sm.onLiveFrame(t0 + 5_000L, true, "GBP/USD", 1.26010, true, false, false, true, emptyList())
        assertEquals(ObservationPhase.OBSERVING, sm.currentPhase())
        val staleOut = sm.onLiveFrame(t0 + 6_000L, true, "GBP/USD", 1.26015, true, true, false, false, emptyList())
        assertEquals(ObservationPhase.IDLE, staleOut.phase)

        sm.onLiveFrame(t0 + 7_000L, true, "GBP/USD", 1.26010, true, false, false, true, emptyList())
        assertEquals(ObservationPhase.OBSERVING, sm.currentPhase())
        val watchdogReset = sm.onWatchdogTick(t0 + 13_000L) // > 5000ms gap
        assertNotNull(watchdogReset)
        assertEquals(ObservationPhase.IDLE, watchdogReset!!.phase)
    }

    @Test
    fun migration3To4AddsObsModeColumnWithDefaultOff() {
        val executedSql = mutableListOf<String>()
        val dbProxy = java.lang.reflect.Proxy.newProxyInstance(
            androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty() && args[0] is String) {
                executedSql.add(args[0] as String)
                null
            } else {
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            }
        } as androidx.sqlite.db.SupportSQLiteDatabase

        ApexDatabase.MIGRATION_3_4.migrate(dbProxy)

        assertEquals(4, ApexDatabase.SCHEMA_VERSION)
        val joined = executedSql.joinToString("\n")
        assertTrue(joined.contains("ALTER TABLE `trade_results` ADD COLUMN `obsMode` TEXT NOT NULL DEFAULT 'OFF'"))
    }

    @Test
    fun statsCalculatorIsolatesObsOnVsOffAndDetectsNonViableAtSample300() {
        val trades = mutableListOf<TradeResultEntity>()
        // 20 baseline OBS_OFF wins (100% WR)
        for (i in 1..20) {
            trades += TradeResultEntity(
                id = i.toLong(),
                timestampMs = 1_000L + i,
                pair = "EUR/USD OTC",
                isOtc = true,
                mode = "DEMO",
                expirySeconds = 60,
                timeframeStage = "Watch 1m",
                direction = "UP",
                entryPrice = 1.05,
                expiryPrice = 1.051,
                payoutPercent = 85,
                result = "WIN",
                obsMode = "OFF"
            )
        }
        // 300 OBS_ON trades with 50% WR (non-viable vs 100% baseline and negative expectancy at 85% payout)
        for (i in 1..300) {
            trades += TradeResultEntity(
                id = 1000L + i,
                timestampMs = 10_000L + i,
                pair = "EUR/USD OTC",
                isOtc = true,
                mode = "DEMO",
                expirySeconds = 60,
                timeframeStage = "Watch 1m",
                direction = "UP",
                entryPrice = 1.05,
                expiryPrice = 1.051,
                payoutPercent = 85,
                result = if (i % 2 == 0) "WIN" else "LOSS",
                obsMode = "ON"
            )
        }

        val summary = StatsCalculator.compareObsModes(trades, 85.0)
        assertEquals(300, summary.obsOn.totalDecided)
        assertEquals(20, summary.obsOff.totalDecided)
        assertTrue(summary.isSampleEvaluated)
        assertTrue(summary.isNonViable)
        assertFalse(summary.isOutperforming)
        assertEquals(20, summary.obsOff.maxWinningStreak)
        assertEquals(1, summary.obsOn.maxWinningStreak)
        assertEquals(1, summary.obsOn.maxLosingStreak)

        val csv = StatsCalculator.toCsv(trades.take(2))
        assertTrue(csv.lines().first().endsWith(",obs_mode"))
        assertTrue(csv.contains(",OFF"))
    }
}
