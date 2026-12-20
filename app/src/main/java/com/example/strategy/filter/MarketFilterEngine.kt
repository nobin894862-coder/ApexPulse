package com.example.strategy.filter

import com.example.strategy.model.FilterDecision
import com.example.strategy.model.IndicatorSnapshot
import java.util.Calendar
import java.util.TimeZone

data class MarketFilterConfig(
    val maxSpreadBps: Double = 15.0,
    val minAtrRatio: Double = 0.0005,
    val maxAtrRatio: Double = 0.03,
    val allowedUtcStartHour: Int = 0,
    val allowedUtcEndHour: Int = 23,
    val isNewsBlackoutActive: Boolean = false
)

/**
 * Stage 1 Market Filter Gate (API 24-safe UTC normalization).
 * Never uses the device's local timezone for session hour checks.
 * Spread is optional for OCR charts (null or <= 0 skips spread check safely).
 */
class MarketFilterEngine(
    private val config: MarketFilterConfig = MarketFilterConfig()
) {
    fun evaluate(
        midPrice: Double,
        optionalSpreadBps: Double?,
        indicators: IndicatorSnapshot?,
        nowWallMs: Long
    ): FilterDecision {
        if (config.isNewsBlackoutActive) {
            return FilterDecision.Rejected(
                code = "NEWS_BLACKOUT",
                reason = "High-impact news blackout is active."
            )
        }

        val utcHour = utcHourOf(nowWallMs)
        if (!isHourAllowed(utcHour, config.allowedUtcStartHour, config.allowedUtcEndHour)) {
            return FilterDecision.Rejected(
                code = "OUTSIDE_SESSION",
                reason = "UTC hour $utcHour outside allowed [${config.allowedUtcStartHour}..${config.allowedUtcEndHour}] UTC."
            )
        }

        if (!midPrice.isFinite() || midPrice <= 0.0) {
            return FilterDecision.Rejected(
                code = "INVALID_PRICE",
                reason = "Mid price must be finite and positive."
            )
        }

        // Optional manual spread check (bypassed when Quotex OCR provides no spread)
        if (optionalSpreadBps != null && optionalSpreadBps.isFinite() && optionalSpreadBps > 0.0) {
            if (optionalSpreadBps > config.maxSpreadBps) {
                return FilterDecision.Rejected(
                    code = "SPREAD_TOO_WIDE",
                    reason = "Spread ${"%.1f".format(optionalSpreadBps)} bps exceeds ${config.maxSpreadBps} bps."
                )
            }
        }

        // ATR volatility band check (only when closed-candle ATR snapshot is available)
        if (indicators != null) {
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

    companion object {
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
}
