package com.example

import com.example.alerts.WebhookAlertDispatcher
import com.example.data.local.TradeResultEntity
import com.example.data.prefs.AppLanguage
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.domain.StakeMode
import com.example.engine.SessionHeatmapTracker
import com.example.engine.SessionVolatilityRegime
import com.example.engine.StatsCalculator
import com.example.execution.backtest.MonteCarloConfig
import com.example.execution.backtest.MonteCarloSimulator
import com.example.execution.risk.MoneyManagementEngine
import com.example.execution.risk.StakeCalculationInput
import com.example.strategy.engine.ConfluenceEngine
import com.example.strategy.engine.IndicatorCalculator
import com.example.strategy.model.ClosedCandle
import com.example.ui.i18n.bilingual
import java.math.BigDecimal
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedFeaturesUnitTest {

    @Test
    fun bilingualHelperSwitchesBetweenBanglaAndEnglish() {
        assertEquals("স্ক্যানার", bilingual(AppLanguage.BN, "স্ক্যানার", "Scanner"))
        assertEquals("Scanner", bilingual(AppLanguage.EN, "স্ক্যানার", "Scanner"))
    }

    @Test
    fun moneyManagementEngineSupportsCompoundMartingaleAndCaps() {
        // Compound %
        val pct = MoneyManagementEngine.calculate(
            StakeCalculationInput(
                mode = StakeMode.PERCENTAGE,
                balance = 250.0,
                baseStake = 5.0,
                riskPercent = 4.0,
                payoutPercent = 85,
                consecutiveLosses = 0,
                consecutiveWins = 0,
                martingaleMultiplier = 2.0,
                maxSteps = 3
            )
        )
        assertEquals(BigDecimal("10.00"), pct.nextStake)
        assertEquals(BigDecimal("8.50"), pct.expectedProfitOnWin)

        // Martingale capped by maxSteps=2 even when consecutiveLosses=5
        val mg = MoneyManagementEngine.calculate(
            StakeCalculationInput(
                mode = StakeMode.MARTINGALE,
                balance = 500.0,
                baseStake = 5.0,
                riskPercent = 2.0,
                payoutPercent = 85,
                consecutiveLosses = 5,
                consecutiveWins = 0,
                martingaleMultiplier = 2.0,
                maxSteps = 2
            )
        )
        assertEquals(2, mg.stepIndex)
        assertTrue(mg.isCappedByMaxSteps)
        assertEquals(BigDecimal("20.00"), mg.nextStake)

        // Balance ceiling protection
        val balanceCap = MoneyManagementEngine.calculate(
            StakeCalculationInput(
                mode = StakeMode.ANTI_MARTINGALE,
                balance = 15.0,
                baseStake = 10.0,
                riskPercent = 2.0,
                payoutPercent = 85,
                consecutiveLosses = 0,
                consecutiveWins = 3,
                martingaleMultiplier = 2.0,
                maxSteps = 4
            )
        )
        assertTrue(balanceCap.isCappedByBalance)
        assertEquals(BigDecimal("15.00"), balanceCap.nextStake)

        // Recommended multiplier at 85% payout: (1 + 0.85)/0.85 ~= 2.176
        val rec = MoneyManagementEngine.recommendedMartingaleMultiplier(85)
        assertTrue(rec in 2.15..2.20)
    }

    @Test
    fun confluenceMatrixDetectsBullishTrendAndBollingerSqueeze() {
        var price = 1.1000
        val candles = (0 until 32).map { idx ->
            val delta = if (idx % 3 == 2) -0.00035 else 0.00045
            val open = price
            price += delta
            ClosedCandle(
                openTimeMs = idx * 60_000L,
                closeTimeMs = (idx + 1) * 60_000L - 1L,
                open = open,
                high = maxOf(open, price) + 0.0002,
                low = minOf(open, price) - 0.0002,
                close = price,
                isClosed = true
            )
        }
        val indicators = IndicatorCalculator.snapshotFromClosedCandles(candles)
        assertNotNull(indicators)

        val confluence = ConfluenceEngine.evaluate(
            closedCandles = candles,
            indicators = indicators,
            latestPrice = candles.last().close,
            primarySrSignal = SignalType.UP
        )
        assertEquals(SignalType.UP, confluence.bias)
        assertTrue("Expected >= 60% bullish confluence, got ${confluence.scorePercent}", confluence.scorePercent >= 60)
        assertEquals(5, confluence.factors.size)

        // Flat closes trigger Bollinger squeeze
        val flatCloses = List(25) { 1.1200 + (it % 2) * 0.0001 }
        val bb = IndicatorCalculator.calculateBollingerBands(flatCloses)
        assertNotNull(bb)
        assertTrue(bb!!.isSqueeze)
    }

    @Test
    fun sessionHeatmapTracksVelocityAndUtcSessions() {
        val tracker = SessionHeatmapTracker()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.DECEMBER, 21, 14, 30, 0) // Monday 14:30 UTC -> LDN + NY overlap
        }
        val nowMs = cal.timeInMillis
        for (i in 0 until 20) {
            tracker.recordTick(nowMs - i * 1_000L)
        }
        val snap = tracker.snapshot(
            nowWallMs = nowMs,
            marketRegime = "TRENDING_UP",
            atrRatio = 0.0012,
            isServiceRunning = true
        )
        assertEquals("LDN + NY", snap.activeTradingSession)
        assertEquals(SessionVolatilityRegime.TRENDING, snap.volatilityRegime)
        assertEquals(20.0, snap.ticksPerMinute, 0.1)
        assertTrue(snap.isOverlapSession)
        assertTrue(snap.londonActivityScore >= 0.6f)
        assertTrue(snap.newYorkActivityScore >= 0.6f)
    }

    @Test
    fun webhookDispatcherValidatesConfigurationAndMasksTokens() {
        val emptySettings = ScannerSettings()
        assertFalse(WebhookAlertDispatcher.isConfigured(emptySettings))

        val tgSettings = emptySettings.copy(
            telegramBotToken = "123456:ABCDEFGH",
            telegramChatId = "-100999"
        )
        assertTrue(WebhookAlertDispatcher.isConfigured(tgSettings))
        assertEquals("1234...EFGH", WebhookAlertDispatcher.maskSecret("123456:ABCDEFGH"))

        val httpUnsafe = emptySettings.copy(customWebhookUrl = "http://insecure.example.com")
        assertFalse(WebhookAlertDispatcher.isConfigured(httpUnsafe))

        val httpsHook = emptySettings.copy(customWebhookUrl = "https://discord.com/api/webhooks/1/a")
        assertTrue(WebhookAlertDispatcher.isConfigured(httpsHook))
    }

    @Test
    fun equityCurveAndMonteCarloProduceConsistentQuantitativeBounds() {
        // N == 0 -> empty curve
        assertTrue(StatsCalculator.computeEquityCurvePoints(emptyList()).isEmpty())

        val trades = listOf(
            TradeResultEntity(1, 1000L, "EUR/USD", false, "DEMO", 60, "M1", "UP", 1.1, 1.101, 85, "WIN", false, 200L),
            TradeResultEntity(2, 2000L, "EUR/USD", false, "DEMO", 60, "M1", "DOWN", 1.101, 1.102, 85, "LOSS", false, 200L),
            TradeResultEntity(3, 3000L, "EUR/USD", false, "DEMO", 60, "M1", "UP", 1.102, 1.103, 85, "WIN", false, 200L)
        )
        val curve = StatsCalculator.computeEquityCurvePoints(trades)
        assertEquals(4, curve.size)
        assertEquals(100.0, curve[0], 0.001)
        assertEquals(100.85, curve[1], 0.001)
        assertEquals(99.85, curve[2], 0.001)
        assertEquals(100.70, curve[3], 0.001)

        val mc = MonteCarloSimulator.run(
            MonteCarloConfig(
                initialCapital = 100.0,
                stakeFractionPerTrade = 0.02,
                winRate = 0.62,
                payoutDecimal = 0.85,
                tradesPerRun = 100,
                numSimulations = 300
            )
        )
        assertEquals(101, mc.p50Curve.size)
        assertTrue(mc.p5FinalEquity <= mc.p50FinalEquity)
        assertTrue(mc.p50FinalEquity <= mc.p95FinalEquity)
        assertTrue(mc.p95MaxDrawdownPct in 0.0..100.0)
        assertTrue(mc.profitProbabilityPct > 50.0)
    }

    @Test
    fun payoutParserAndNoBlockRuleAllowAllPayoutsFrom10To100() {
        assertEquals(100, com.example.engine.PriceSanityParser.parsePayoutPercent("100%"))
        assertEquals(100, com.example.engine.PriceSanityParser.parsePayoutFlexible("100%"))
        assertEquals(92, com.example.engine.PriceSanityParser.parsePayoutFlexible("92 %"))
        assertEquals(77, com.example.engine.PriceSanityParser.parsePayoutFlexible("Payout: 77%"))
        assertEquals(100, com.example.engine.PriceSanityParser.parsePayoutFlexible("Profit 100%"))

        val signalEngine = com.example.engine.SignalEngine()
        signalEngine.resetForPair("CAD/JPY")
        listOf(1.0800, 1.0810, 1.0820, 1.0815, 1.0805, 1.0801).forEach { signalEngine.pushPrice(it) }
        val bullCandle = com.example.engine.CandleMetrics(
            color = com.example.domain.CandleColor.BULL,
            bodyRatio = 0.55f,
            upperWickRatio = 0.05f,
            lowerWickRatio = 0.40f,
            bullPixelCount = 120,
            bearPixelCount = 10
        )

        val unblockedSettings = ScannerSettings(
            minPayoutPercent = 85,
            enablePayoutBlock = false,
            activeWorkflowStage = com.example.domain.WorkflowStage.M1
        )
        listOf(10, 77, 85, 92, 100).forEach { payout ->
            val eval = signalEngine.evaluate(
                pair = "CAD/JPY",
                latestPrice = 1.0801,
                payoutPercent = payout,
                candle = bullCandle,
                latencyMs = 250L,
                consecutiveLosses = 0,
                settings = unblockedSettings,
                htfBias = SignalType.UP,
                m5Bias = SignalType.UP,
                isMaskedOrPaused = false
            )
            assertEquals(com.example.domain.RiskStatus.OK, eval.riskStatus)
            assertTrue("Expected UP signal at $payout% payout when PayoutBlock is OFF", eval.signal == SignalType.UP)
            assertTrue("Expected entry allowed at $payout% payout", eval.hasEntryCall)
        }
    }

    @Test
    fun modularRuleTogglesSkipDisabledFiltersAndSupport2m3mTimeframes() {
        val evaluator = com.example.strategy.engine.CompositeStrategyEvaluator()
        val now = 1_766_230_200_000L // clean UTC timestamp

        // With warmup, ATR, UTC, spread, EMA, RSI disabled -> passes cleanly with just 1 closed candle on 2m/3m
        val relaxedSettings = ScannerSettings(
            analysisTimeframe = com.example.strategy.model.Timeframe.M2,
            enableWarmupGuard = false,
            enableAtrFilter = false,
            enableUtcSessionGuard = false,
            enableSpreadGuard = false,
            enableEmaRsiFilter = false,
            enableRsiExhaustionFilter = false,
            allowedUtcStartHour = 2,
            allowedUtcEndHour = 3,
            optionalSpreadBps = 80.0
        )
        val oneM2Candle = listOf(
            ClosedCandle(
                openTimeMs = now - 125_000L,
                closeTimeMs = now - 5_000L,
                open = 1.0800,
                high = 1.0820,
                low = 1.0795,
                close = 1.0815,
                isClosed = true
            )
        )
        val outM2 = evaluator.evaluate(
            symbol = "EUR/USD",
            timeframe = com.example.strategy.model.Timeframe.M2,
            latestPrice = 1.0815,
            primarySrSignal = SignalType.UP,
            closedCandles = oneM2Candle,
            nowWallMs = now,
            settings = relaxedSettings
        )
        assertTrue(outM2.filterDecision is com.example.strategy.model.FilterDecision.Passed)
        assertNotNull(outM2.strategySignal)
        assertEquals(now + com.example.strategy.model.Timeframe.M2.signalTtlMs, outM2.strategySignal!!.expiresAtWallMs)

        // Verify M3 (180s) aggregation closes properly
        val agg = com.example.strategy.engine.ClosedCandleAggregator()
        agg.pushTick("CAD/JPY", 113.400, 180_000L)
        agg.pushTick("CAD/JPY", 113.450, 300_000L)
        assertEquals(0, agg.getClosedCount(com.example.strategy.model.Timeframe.M3))
        agg.pushTick("CAD/JPY", 113.520, 360_000L)
        assertEquals(1, agg.getClosedCount(com.example.strategy.model.Timeframe.M3))
        assertEquals(180_000L, com.example.strategy.model.Timeframe.M3.durationMs)
    }
}
