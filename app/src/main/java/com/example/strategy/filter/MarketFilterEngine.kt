package com.example.strategy.filter

import com.example.domain.MarketMode
import com.example.domain.MarketModeResolver
import com.example.strategy.model.FilterDecision
import com.example.strategy.model.IndicatorSnapshot
import java.util.Calendar
import java.util.TimeZone

data class MarketFilterConfig(
    val maxSpreadBps: Double = 15.0,
    val minAtrRatio: Double = 0.00005, // 5.0E-5 for Forex/OTC M1
    val maxAtrRatio: Double = 0.03,
    val allowedUtcStartHour: Int = 0,
    val allowedUtcEndHour: Int = 23,
    val isNewsBlackoutActive: Boolean = false,
    val enableWarmupGuard: Boolean = true,
    val enableUtcSessionGuard: Boolean = true,
    val enableSpreadGuard: Boolean = true,
    val enableAtrGuard: Boolean = true
)

/**
 * Stage 1 Market Filter Gate (API 24-safe UTC normalization).
 * Never uses the device's local timezone for session hour checks.
 * Spread is optional for OCR charts (null or <= 0 skips spread check safely).
 */
class MarketFilterEngine(
    private val config: MarketFilterConfig = MarketFilterConfig()
) {
    companion object {
        const val MIN_CLOSED_CANDLES_FOR_ATR = 15

        fun utcHourOf(epochMs: Long): Int {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
            cal.timeInMillis = epochMs
            return cal.get(Calendar.HOUR_OF_DAY)
        }

        /**
         * Supports both standard windows (e.g., 8..18 UTC) and overnight wrap-around (e.g., 22..4 UTC).
         */
        fun isHourAllowed(utcHour: Int, startHour: Int, endHour: Int): Boolean {
            val s = startHour.coerceIn(0, 23)
            val e = endHour.coerceIn(0, 23)
            return if (s <= e) {
                utcHour in s..e
            } else {
                utcHour >= s || utcHour <= e
            }
        }
    }

    fun evaluate(
        midPrice: Double,
        optionalSpreadBps: Double?,
        indicators: IndicatorSnapshot?,
        nowWallMs: Long,
        closedCandleCount: Int = MIN_CLOSED_CANDLES_FOR_ATR,
        isOtc: Boolean = false,
        marketMode: MarketMode = MarketMode.AUTO
    ): FilterDecision {
        val effectiveIsOtc = MarketModeResolver.resolveIsOtc(
            mode = marketMode,
            ocrIsOtc = isOtc,
            prevIsOtc = isOtc
        )
        val bypassNews = MarketModeResolver.shouldBypassNewsBlackout(marketMode, effectiveIsOtc)
        val bypassSpread = MarketModeResolver.shouldBypassSpreadCheck(marketMode, effectiveIsOtc)

        // When OTC is active (manual OTC or AUTO->OTC), completely bypass News Blackout checks.
        // When REAL is active, enforce normal news blackout checks.
        if (config.isNewsBlackoutActive && !bypassNews) {
            return FilterDecision.Rejected(
                code = "NEWS_BLACKOUT",
                reason = "High-impact news blackout is active."
            )
        }

        if (config.enableUtcSessionGuard) {
            val utcHour = utcHourOf(nowWallMs)
            if (!isHourAllowed(utcHour, config.allowedUtcStartHour, config.allowedUtcEndHour)) {
                return FilterDecision.Rejected(
                    code = "OUTSIDE_SESSION",
                    reason = "UTC hour $utcHour outside allowed [${config.allowedUtcStartHour}..${config.allowedUtcEndHour}] UTC."
                )
            }
        }

        if (!midPrice.isFinite() || midPrice <= 0.0) {
            return FilterDecision.Rejected(
                code = "INVALID_PRICE",
                reason = "Mid price must be finite and positive."
            )
        }

        // Bypass manual spread guard on synthetic OTC markets; enforce strictly on REAL markets when enabled
        if (config.enableSpreadGuard && !bypassSpread && optionalSpreadBps != null && optionalSpreadBps.isFinite() && optionalSpreadBps > 0.0) {
            if (optionalSpreadBps > config.maxSpreadBps) {
                return FilterDecision.Rejected(
                    code = "SPREAD_TOO_WIDE",
                    reason = "Spread ${"%.1f".format(optionalSpreadBps)} bps exceeds ${config.maxSpreadBps} bps."
                )
            }
        }

        // Warm-up guard: avoid fake ATR_OUT_OF_RANGE when < 15 closed candles exist (only when enabled)
        if (config.enableWarmupGuard && closedCandleCount < MIN_CLOSED_CANDLES_FOR_ATR) {
            return FilterDecision.Rejected(
                code = "WARMING_UP",
                reason = "WARMING_UP ($closedCandleCount/$MIN_CLOSED_CANDLES_FOR_ATR candles)"
            )
        }

        // ATR volatility band check (only when ATR guard enabled and closed candles warmed up)
        if (config.enableAtrGuard && indicators != null && closedCandleCount >= MIN_CLOSED_CANDLES_FOR_ATR) {
            val atrRatio = indicators.atr14 / midPrice
            if (!atrRatio.isFinite() || atrRatio < config.minAtrRatio || atrRatio > config.maxAtrRatio) {
                return FilterDecision.Rejected(
                    code = "ATR_OUT_OF_RANGE",
                    reason = "ATR ratio ${"%.5f".format(atrRatio)} outside [${config.minAtrRatio}, ${config.maxAtrRatio}]."
                )
            }
        }

        return FilterDecision.Passed
    }
}
