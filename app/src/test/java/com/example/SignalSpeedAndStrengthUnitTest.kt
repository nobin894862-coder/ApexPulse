package com.example

import com.example.domain.CandleColor
import com.example.domain.ControlRuleId
import com.example.domain.ScanSpeedMode
import com.example.domain.ScannerSettings
import com.example.domain.SignalType
import com.example.engine.ConsensusResult
import com.example.engine.SignalStrengthEvaluator
import com.example.engine.TemporalConsensusVoter
import com.example.strategy.engine.ConfluenceMatrixResult
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalSpeedAndStrengthUnitTest {

    private fun sampleConfluence(score: Int, bias: SignalType): ConfluenceMatrixResult {
        return ConfluenceMatrixResult(
            scorePercent = score,
            bias = bias,
            factors = emptyList(),
            bbSqueezeActive = false,
            bbBandwidth = null,
            stochK = null,
            stochD = null
        )
    }

    private fun closedM5List(bullish: Boolean): List<ClosedCandle> {
        return if (bullish) {
            listOf(
                ClosedCandle(1_000L, 2_000L, 1.0800, 1.0815, 1.0795, 1.0810, isClosed = true),
                ClosedCandle(2_000L, 3_000L, 1.0810, 1.0825, 1.0808, 1.0822, isClosed = true)
            )
        } else {
            listOf(
                ClosedCandle(1_000L, 2_000L, 1.0822, 1.0824, 1.0805, 1.0808, isClosed = true),
                ClosedCandle(2_000L, 3_000L, 1.0808, 1.0810, 1.0792, 1.0795, isClosed = true)
            )
        }
    }

    @Test
    fun fastConsensus_locksMovingTickOnSecondFrame_whileRejectingOutliers() {
        val fastVoter = TemporalConsensusVoter()
        fastVoter.setFastMode(true)
        assertTrue(fastVoter.submit("EUR/USD", 1.08420, "1.08420", 5) is ConsensusResult.Pending)
        val fastLock = fastVoter.submit("EUR/USD", 1.08424, "1.08424", 5)
        assertTrue("Expected Accepted on 2nd in-band frame", fastLock is ConsensusResult.Accepted)
        assertEquals(1.08424, (fastLock as ConsensusResult.Accepted).price, 1e-6)

        // > 0.5% jump must still be rejected as outlier even in fast mode
        val outlier = fastVoter.submit("EUR/USD", 1.12000, "1.12000", 5)
        assertTrue(outlier is ConsensusResult.OutlierDropped)

        // Default strict mode keeps differing strings as Pending until exact repeat
        val strictVoter = TemporalConsensusVoter()
        strictVoter.setFastMode(false)
        assertTrue(strictVoter.submit("EUR/USD", 1.08420, "1.08420", 5) is ConsensusResult.Pending)
        assertTrue(strictVoter.submit("EUR/USD", 1.08424, "1.08424", 5) is ConsensusResult.Pending)
    }

    @Test
    fun aPlusConfluence80_blocks60PercentWhenOn_andMarksAPlusAt80() {
        val baseSettings = ScannerSettings(
            enableConfluenceSignals = true,
            enableAPlusConfluence80 = true,
            enableSpikeMomentumBoost = false
        )
        val blockedAt60 = SignalStrengthEvaluator.evaluate(
            settings = baseSettings,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(60, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 45,
            ticksPerMinute = 20.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.40f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.WAIT, blockedAt60.signal)
        assertFalse(blockedAt60.hasEntryCall)

        // Primary signal with 60% confluence also blocked when A+ 80% is ON
        val primaryBlocked = SignalStrengthEvaluator.evaluate(
            settings = baseSettings,
            primarySignal = SignalType.UP,
            primaryHasEntry = true,
            primaryReason = "S/R Bounce",
            primaryExpiresAtWallMs = 105_000L,
            confluence = sampleConfluence(60, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 45,
            ticksPerMinute = 20.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.40f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals("A_PLUS_BELOW_80", primaryBlocked.blockCode)
        assertFalse(primaryBlocked.hasEntryCall)

        // 80% confluence passes as A+
        val passedAt80 = SignalStrengthEvaluator.evaluate(
            settings = baseSettings,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 45,
            ticksPerMinute = 20.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.40f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.UP, passedAt80.signal)
        assertTrue(passedAt80.hasEntryCall)
        assertEquals("A+", passedAt80.strengthTier)
    }

    @Test
    fun candleOpenTiming_blocksLateCandleEntriesOnlyWhenEnabled() {
        val timingOn = ScannerSettings(
            enableConfluenceSignals = true,
            enableCandleOpenTiming = true,
            enableSpikeMomentumBoost = false
        )
        val lateBlocked = SignalStrengthEvaluator.evaluate(
            settings = timingOn,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.DOWN),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 14,
            ticksPerMinute = 22.0,
            candleColor = CandleColor.BEAR,
            candleBodyRatio = 0.45f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals("TIMING_LATE_CANDLE", lateBlocked.blockCode)
        assertFalse(lateBlocked.hasEntryCall)

        // Fresh candle (>= 27s remaining) is allowed
        val freshAllowed = SignalStrengthEvaluator.evaluate(
            settings = timingOn,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.DOWN),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 48,
            ticksPerMinute = 22.0,
            candleColor = CandleColor.BEAR,
            candleBodyRatio = 0.45f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.DOWN, freshAllowed.signal)
        assertTrue(freshAllowed.hasEntryCall)

        // Timing OFF allows late entries too
        val timingOffAllowed = SignalStrengthEvaluator.evaluate(
            settings = timingOn.copy(enableCandleOpenTiming = false),
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(60, SignalType.DOWN),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 14,
            ticksPerMinute = 22.0,
            candleColor = CandleColor.BEAR,
            candleBodyRatio = 0.45f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertTrue(timingOffAllowed.hasEntryCall)
        assertEquals("STRONG", timingOffAllowed.strengthTier)
    }

    @Test
    fun mtfM5Alignment_blocksConflicting1mEntry_andAllowsAlignedEntry() {
        val m5Settings = ScannerSettings(
            enableConfluenceSignals = true,
            enableMtfM5Alignment = true,
            enableSpikeMomentumBoost = false
        )
        val conflict = SignalStrengthEvaluator.evaluate(
            settings = m5Settings,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 40,
            ticksPerMinute = 18.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.50f,
            closedM5Candles = closedM5List(bullish = false),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals("MTF_M5_CONFLICT", conflict.blockCode)
        assertFalse(conflict.hasEntryCall)
        assertEquals(SignalType.DOWN, conflict.liveM5Bias)

        val aligned = SignalStrengthEvaluator.evaluate(
            settings = m5Settings,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 40,
            ticksPerMinute = 18.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.50f,
            closedM5Candles = closedM5List(bullish = true),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.UP, aligned.signal)
        assertTrue(aligned.hasEntryCall)
    }

    @Test
    fun spikeMomentumBoost_elevatesFastStrongBodyBreakouts_whenEnabled() {
        val spikeOn = ScannerSettings(
            enableConfluenceSignals = true,
            enableSpikeMomentumBoost = true,
            enableAPlusConfluence80 = false
        )
        val fastBreakout = SignalStrengthEvaluator.evaluate(
            settings = spikeOn,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(40, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 42,
            ticksPerMinute = 44.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.68f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.UP, fastBreakout.signal)
        assertTrue(fastBreakout.hasEntryCall)
        assertEquals("SPIKE ⚡", fastBreakout.strengthTier)

        val aPlusSpike = SignalStrengthEvaluator.evaluate(
            settings = spikeOn,
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(80, SignalType.DOWN),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 42,
            ticksPerMinute = 45.0,
            candleColor = CandleColor.BEAR,
            candleBodyRatio = 0.66f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.DOWN, aPlusSpike.signal)
        assertEquals("A+ ⚡", aPlusSpike.strengthTier)

        // Turning spike boost OFF leaves 40% confluence as WAIT
        val spikeOff = SignalStrengthEvaluator.evaluate(
            settings = spikeOn.copy(enableSpikeMomentumBoost = false),
            primarySignal = SignalType.WAIT,
            primaryHasEntry = false,
            primaryReason = "WAIT",
            primaryExpiresAtWallMs = 0L,
            confluence = sampleConfluence(40, SignalType.UP),
            activeTimeframe = Timeframe.M1,
            candleSecondsRemaining = 42,
            ticksPerMinute = 44.0,
            candleColor = CandleColor.BULL,
            candleBodyRatio = 0.68f,
            closedM5Candles = emptyList(),
            htfBias = SignalType.WAIT,
            m5BiasFallback = SignalType.WAIT,
            validPriceAvailable = true,
            isMenuOrPaused = false,
            riskBlocked = false,
            nowWallMs = 100_000L
        )
        assertEquals(SignalType.WAIT, spikeOff.signal)
        assertFalse(spikeOff.hasEntryCall)
    }

    @Test
    fun controlsMetadata_hasAll17UniqueSerialsAndSpeedIntervals() {
        assertEquals(17, ControlRuleId.entries.size)
        assertEquals(ControlRuleId.entries.map { it.serial }.toSet().size, 17)
        assertEquals(350L, ScanSpeedMode.TURBO_350MS.intervalMs)
        assertEquals(500L, ScanSpeedMode.FAST_500MS.intervalMs)
        assertEquals(1000L, ScanSpeedMode.STANDARD_1000MS.intervalMs)
        assertFalse(ScannerSettings().enablePayoutBlock)
    }
}
