package com.example

import com.example.domain.MarketMode
import com.example.domain.MarketModeResolver
import com.example.strategy.filter.MarketFilterConfig
import com.example.strategy.filter.MarketFilterEngine
import com.example.strategy.model.FilterDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketModeOverrideUnitTest {

    @Test
    fun resolveIsOtc_manualModesStrictlyIgnoreOcrLabel() {
        // Hard OTC always returns true regardless of OCR saying REAL (false) or null
        assertTrue(MarketModeResolver.resolveIsOtc(MarketMode.OTC, ocrIsOtc = false, prevIsOtc = false))
        assertTrue(MarketModeResolver.resolveIsOtc(MarketMode.OTC, ocrIsOtc = null, prevIsOtc = false))

        // Hard REAL always returns false regardless of OCR saying OTC (true) or null
        assertFalse(MarketModeResolver.resolveIsOtc(MarketMode.REAL, ocrIsOtc = true, prevIsOtc = true))
        assertFalse(MarketModeResolver.resolveIsOtc(MarketMode.REAL, ocrIsOtc = null, prevIsOtc = true))

        // AUTO preserves OCR detection and falls back to previous value when null
        assertTrue(MarketModeResolver.resolveIsOtc(MarketMode.AUTO, ocrIsOtc = true, prevIsOtc = false))
        assertFalse(MarketModeResolver.resolveIsOtc(MarketMode.AUTO, ocrIsOtc = false, prevIsOtc = true))
        assertTrue(MarketModeResolver.resolveIsOtc(MarketMode.AUTO, ocrIsOtc = null, prevIsOtc = true))
    }

    @Test
    fun normalizePairLabel_preventsContradictoryOtcSuffixes() {
        assertEquals("EUR/USD OTC", MarketModeResolver.normalizePairLabel("EUR/USD", MarketMode.OTC))
        assertEquals("EUR/USD OTC", MarketModeResolver.normalizePairLabel("EUR/USD OTC", MarketMode.OTC))
        assertEquals("EUR/USD", MarketModeResolver.normalizePairLabel("EUR/USD OTC", MarketMode.REAL))
        assertEquals("EUR/USD", MarketModeResolver.normalizePairLabel("EUR/USD (OTC)", MarketMode.REAL))
        assertEquals("EUR/USD OTC", MarketModeResolver.normalizePairLabel("EUR/USD OTC", MarketMode.AUTO))
        assertEquals("--", MarketModeResolver.normalizePairLabel("--", MarketMode.OTC))
    }

    @Test
    fun filterEngine_hardOtcBypassesNewsBlackoutAndSpreadEvenWhenOcrSaysReal() {
        val engine = MarketFilterEngine(
            config = MarketFilterConfig(
                isNewsBlackoutActive = true,
                maxSpreadBps = 10.0,
                allowedUtcStartHour = 0,
                allowedUtcEndHour = 23
            )
        )
        val decision = engine.evaluate(
            midPrice = 1.08425,
            optionalSpreadBps = 35.0, // exceeds maxSpreadBps = 10.0
            indicators = null,
            nowWallMs = 1_700_000_000_000L,
            closedCandleCount = 20,
            isOtc = false, // OCR misread as REAL!
            marketMode = MarketMode.OTC // Manual HARD override!
        )
        assertTrue("Hard OTC must bypass both NEWS_BLACKOUT and SPREAD_TOO_WIDE", decision is FilterDecision.Passed)
    }

    @Test
    fun filterEngine_hardRealEnforcesNewsBlackoutAndSpreadEvenWhenOcrSaysOtc() {
        val nowMs = 1_700_000_000_000L

        // News blackout active -> blocked on HARD REAL even if OCR said OTC
        val newsEngine = MarketFilterEngine(
            config = MarketFilterConfig(
                isNewsBlackoutActive = true,
                maxSpreadBps = 10.0,
                allowedUtcStartHour = 0,
                allowedUtcEndHour = 23
            )
        )
        val newsDecision = newsEngine.evaluate(
            midPrice = 1.08425,
            optionalSpreadBps = 5.0,
            indicators = null,
            nowWallMs = nowMs,
            closedCandleCount = 20,
            isOtc = true, // OCR misread as OTC!
            marketMode = MarketMode.REAL // Manual HARD override!
        )
        assertTrue(newsDecision is FilterDecision.Rejected)
        assertEquals("NEWS_BLACKOUT", (newsDecision as FilterDecision.Rejected).code)

        // News blackout off, wide spread -> blocked on HARD REAL even if OCR said OTC
        val spreadEngine = MarketFilterEngine(
            config = MarketFilterConfig(
                isNewsBlackoutActive = false,
                maxSpreadBps = 10.0,
                allowedUtcStartHour = 0,
                allowedUtcEndHour = 23
            )
        )
        val spreadDecision = spreadEngine.evaluate(
            midPrice = 1.08425,
            optionalSpreadBps = 25.0,
            indicators = null,
            nowWallMs = nowMs,
            closedCandleCount = 20,
            isOtc = true, // OCR misread as OTC!
            marketMode = MarketMode.REAL // Manual HARD override!
        )
        assertTrue(spreadDecision is FilterDecision.Rejected)
        assertEquals("SPREAD_TOO_WIDE", (spreadDecision as FilterDecision.Rejected).code)
    }
}
