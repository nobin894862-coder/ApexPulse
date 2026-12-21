package com.example

import com.example.engine.ConsensusResult
import com.example.engine.OcrFramePreprocessor
import com.example.engine.PixelBuffer
import com.example.engine.PriceMaskMode
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.QuotexAnchorDetector
import com.example.engine.TemporalConsensusVoter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrHardeningUnitTest {

    @Test
    fun bluePillMask_isolatesBadgeAndHandlesFallback() {
        val w = 80
        val h = 100
        val darkBg = 0xFF0B1117.toInt()
        val quotexBlue = 0xFF0088FF.toInt()
        val white = 0xFFFFFFFF.toInt()
        val pixels = IntArray(w * h) { darkBg }

        // Draw a blue price pill around y=40..54, x=15..65 with white digit bars inside
        for (y in 40..54) {
            for (x in 15..65) {
                pixels[y * w + x] = quotexBlue
            }
        }
        for (y in 44..50) {
            pixels[y * w + 25] = white
            pixels[y * w + 35] = white
            pixels[y * w + 45] = white
        }

        val blueResult = OcrFramePreprocessor.maskAndThresholdPricePixels(
            PixelBuffer(pixels, w, h),
            allowHighContrastFallback = true
        )
        assertEquals(PriceMaskMode.BLUE_PILL, blueResult.maskMode)
        assertTrue(blueResult.bboxHeight < 30)
        assertTrue(blueResult.pixels.any { it == 0xFF000000.toInt() }) // black binary digit pixels

        // Frame with NO blue pixels: strict mode returns NONE, fallback returns HIGH_CONTRAST_FALLBACK
        val grayPixels = IntArray(w * h) { darkBg }
        for (y in 30..36) {
            for (x in 20..50) grayPixels[y * w + x] = white
        }
        val strictNone = OcrFramePreprocessor.maskAndThresholdPricePixels(
            PixelBuffer(grayPixels, w, h),
            allowHighContrastFallback = false
        )
        assertEquals(PriceMaskMode.NONE, strictNone.maskMode)

        val fallback = OcrFramePreprocessor.maskAndThresholdPricePixels(
            PixelBuffer(grayPixels, w, h),
            allowHighContrastFallback = true
        )
        assertEquals(PriceMaskMode.HIGH_CONTRAST_FALLBACK, fallback.maskMode)
    }

    @Test
    fun strictRegexLocking_enforcesGrammarAcrossPricePayoutTimer() {
        // Price: valid 2..5 decimals (USD/PHP 3 decimals, XAU/USD 2, EUR/USD 5)
        val php = PriceSanityParser.parsePrice("64.163")
        assertTrue(php is PriceParseResult.Valid)
        assertEquals(3, (php as PriceParseResult.Valid).decimalCount)

        val gold = PriceSanityParser.parsePrice("2650.45")
        assertTrue(gold is PriceParseResult.Valid)
        assertEquals(2, (gold as PriceParseResult.Valid).decimalCount)

        val eur = PriceSanityParser.parsePrice("1.08425")
        assertTrue(eur is PriceParseResult.Valid)
        assertEquals(5, (eur as PriceParseResult.Valid).decimalCount)

        // Dynamic decimal lock mismatch rejected
        val mismatch = PriceSanityParser.parsePrice("64.16300", lockedDecimals = 3)
        assertTrue(mismatch is PriceParseResult.Rejected)
        assertEquals("REGEX_DECIMAL_MISMATCH", (mismatch as PriceParseResult.Rejected).reason)

        // Reject noisy/multi-line/invalid strings
        assertTrue(PriceSanityParser.parsePrice("1.08425\n1.08430") is PriceParseResult.Rejected)
        assertTrue(PriceSanityParser.parsePrice("1.084256") is PriceParseResult.Rejected)
        assertTrue(PriceSanityParser.parsePrice("1.0") is PriceParseResult.Rejected)
        assertTrue(PriceSanityParser.parsePrice("O.85432") is PriceParseResult.Rejected)
        assertTrue(PriceSanityParser.parsePrice("1792.84 - 92%") is PriceParseResult.Rejected)

        // Payout strictly ^([5-9]\d|100)%$
        assertEquals(50, PriceSanityParser.parsePayoutPercent("50%"))
        assertEquals(92, PriceSanityParser.parsePayoutPercent("92%"))
        assertEquals(100, PriceSanityParser.parsePayoutPercent("100%"))
        assertNull(PriceSanityParser.parsePayoutPercent("49%"))
        assertNull(PriceSanityParser.parsePayoutPercent("101%"))
        assertNull(PriceSanityParser.parsePayoutPercent("92 %"))
        assertNull(PriceSanityParser.parsePayoutPercent("92%\n85%"))

        // Timer strictly ^[0-5]?\d:[0-5]\d$
        assertEquals(42, PriceSanityParser.parseTimerSeconds("00:42"))
        assertEquals(309, PriceSanityParser.parseTimerSeconds("5:09"))
        assertEquals(3599, PriceSanityParser.parseTimerSeconds("59:59"))
        assertNull(PriceSanityParser.parseTimerSeconds("00:60"))
        assertNull(PriceSanityParser.parseTimerSeconds("60:00"))
        assertNull(PriceSanityParser.parseTimerSeconds("00:42\n00:41"))
        assertNull(PriceSanityParser.parseTimerSeconds("00 : 42"))
    }

    @Test
    fun temporalConsensus_votes2Of3_rejectsOutliers_autoResetsAfter5_andLocksDecimalsDynamically() {
        val voter = TemporalConsensusVoter()

        // Frame 1 discarded (Pending)
        val f1 = voter.submit("USD/PHP", 64.163, "64.163", 3)
        assertTrue(f1 is ConsensusResult.Pending)

        // Frame 2 agrees -> Accepted (2/3)
        val f2 = voter.submit("USD/PHP", 64.163, "64.163", 3)
        assertTrue(f2 is ConsensusResult.Accepted)
        assertEquals(2, (f2 as ConsensusResult.Accepted).votes)
        assertNull(f2.lockedDecimals) // not locked yet (needs 3 consensus ticks)

        // Outlier jump > 0.5% dropped
        val out = voter.submit("USD/PHP", 66.000, "66.000", 3)
        assertTrue(out is ConsensusResult.OutlierDropped)
        assertEquals("OUTLIER_OVER_0_5_PCT", (out as ConsensusResult.OutlierDropped).reason)

        // 2 more consensus ticks -> locks USD/PHP dynamically at 3 decimals!
        val f3 = voter.submit("USD/PHP", 64.163, "64.163", 3)
        assertTrue(f3 is ConsensusResult.Accepted)
        val f4 = voter.submit("USD/PHP", 64.163, "64.163", 3)
        assertTrue(f4 is ConsensusResult.Accepted)
        assertEquals(3, voter.currentLockedDecimals())

        // Switching to EUR/USD resets buffer & dynamic decimal lock cleanly
        val sw = voter.submit("EUR/USD", 1.08425, "1.08425", 5)
        assertTrue(sw is ConsensusResult.Pending)
        assertNull(voter.currentLockedDecimals())

        // 5 consecutive outlier drops auto-reset the poisoned buffer so scanning never stalls
        val recoveryVoter = TemporalConsensusVoter()
        recoveryVoter.submit("XAU/USD", 100.00, "100.00", 2) // bad initial seed
        for (i in 1..4) {
            val drop = recoveryVoter.submit("XAU/USD", 2650.00, "2650.00", 2)
            assertTrue(drop is ConsensusResult.OutlierDropped)
        }
        val resetRes = recoveryVoter.submit("XAU/USD", 2650.00, "2650.00", 2)
        assertTrue(resetRes is ConsensusResult.BufferReset)
        assertEquals("OUTLIER_BUFFER_RESET", (resetRes as ConsensusResult.BufferReset).reason)

        // Next valid frame immediately achieves 2/3 consensus on real price!
        val recovered = recoveryVoter.submit("XAU/USD", 2650.00, "2650.00", 2)
        assertTrue(recovered is ConsensusResult.Accepted)
        assertEquals(2650.00, (recovered as ConsensusResult.Accepted).price, 0.001)
    }

    @Test
    fun anchorDetector_detectsQuotexButtonsAndHaltsWhenMissing() {
        val w = 100
        val h = 200
        val bg = 0xFF0B1117.toInt()
        val greenBuy = 0xFF0FAF59.toInt()
        val redSell = 0xFFE53935.toInt()

        // Blank Guards/non-chart screen -> NOT_ON_CHART
        val blank = QuotexAnchorDetector.detectFromPixels(
            PixelBuffer(IntArray(w * h) { bg }, w, h),
            isLandscape = false
        )
        assertFalse(blank.isOnChart)
        assertEquals("NOT_ON_CHART", blank.statusCode)

        // Chart frame with bottom-left red Sell & bottom-right green Buy
        val chart = IntArray(w * h) { bg }
        for (y in 160..185) {
            for (x in 10..42) chart[y * w + x] = redSell
            for (x in 58..90) chart[y * w + x] = greenBuy
        }
        val detected = QuotexAnchorDetector.detectFromPixels(
            PixelBuffer(chart, w, h),
            isLandscape = false
        )
        assertTrue(detected.isOnChart)
        assertTrue(detected.buyFound)
        assertTrue(detected.sellFound)
        assertEquals("OK", detected.statusCode)
        assertNotNull(detected.statusCode)

        // Only Green present -> still NOT_ON_CHART
        val onlyGreen = IntArray(w * h) { bg }
        for (y in 160..185) {
            for (x in 58..90) onlyGreen[y * w + x] = greenBuy
        }
        val partial = QuotexAnchorDetector.detectFromPixels(
            PixelBuffer(onlyGreen, w, h),
            isLandscape = false
        )
        assertFalse(partial.isOnChart)
        assertEquals("NOT_ON_CHART", partial.statusCode)
    }
}
