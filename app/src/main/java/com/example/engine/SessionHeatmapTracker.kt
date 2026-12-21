package com.example.engine

import java.util.Calendar
import java.util.TimeZone

enum class SessionVolatilityRegime(val labelBn: String, val labelEn: String) {
    IDLE("অপেক্ষমান", "IDLE"),
    WARMING_UP("তথ্য সংগ্রহ", "WARMING UP"),
    DEAD("মৃত / কম গতি", "DEAD"),
    CHOPPY("এলোমেলো (Choppy)", "CHOPPY"),
    HIGH("উচ্চ ভলাটিলিটি", "HIGH VOLATILITY"),
    TRENDING("মসৃণ ট্রেন্ড", "TRENDING")
}

data class SessionHeatmapSnapshot(
    val ticksPerMinute: Double = 0.0,
    val ticksPerSecond: Double = 0.0,
    val activeTradingSession: String = "--",
    val volatilityRegime: SessionVolatilityRegime = SessionVolatilityRegime.IDLE,
    val asianActivityScore: Float = 0f,
    val londonActivityScore: Float = 0f,
    val newYorkActivityScore: Float = 0f,
    val isOverlapSession: Boolean = false
)

/**
 * Feature C: Session Volatility & Tick Speed Heatmap tracker.
 * Computes live tick velocity (sliding 60s window) and classifies active Asian, London,
 * and New York market sessions cleanly in UTC (API 24+ safe).
 */
class SessionHeatmapTracker {

    private val recentTickMs = ArrayDeque<Long>(512)

    @Synchronized
    fun recordTick(timestampMs: Long) {
        if (timestampMs <= 0L) return
        recentTickMs.addLast(timestampMs)
        pruneLocked(timestampMs)
    }

    @Synchronized
    fun reset() {
        recentTickMs.clear()
    }

    @Synchronized
    fun snapshot(
        nowWallMs: Long,
        marketRegime: String,
        atrRatio: Double?,
        isServiceRunning: Boolean
    ): SessionHeatmapSnapshot {
        pruneLocked(nowWallMs)

        val ticks1m = recentTickMs.size
        val ticks10s = recentTickMs.count { nowWallMs - it <= 10_000L }
        val tpm = ticks1m.toDouble()
        val tps = ticks10s / 10.0

        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = nowWallMs
        }
        val utcHour = utcCal.get(Calendar.HOUR_OF_DAY)
        val dayOfWeek = utcCal.get(Calendar.DAY_OF_WEEK)
        val isWeekend = dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY

        val isAsian = !isWeekend && utcHour in 0..8
        val isLondon = !isWeekend && utcHour in 8..16
        val isNewYork = !isWeekend && utcHour in 13..21
        val isOverlap = isLondon && isNewYork

        val speedFactor = (tpm / 45.0).coerceIn(0.0, 1.0).toFloat()
        val asianScore = when {
            isWeekend -> 0.15f * speedFactor
            isAsian -> (0.55f + 0.45f * speedFactor).coerceIn(0f, 1f)
            else -> 0.15f
        }
        val londonScore = when {
            isWeekend -> 0.15f * speedFactor
            isLondon -> (0.60f + 0.40f * speedFactor).coerceIn(0f, 1f)
            else -> 0.15f
        }
        val nyScore = when {
            isWeekend -> 0.15f * speedFactor
            isNewYork -> (0.60f + 0.40f * speedFactor).coerceIn(0f, 1f)
            else -> 0.15f
        }

        val sessionLabel = when {
            isWeekend -> "OTC WEEKEND"
            isOverlap -> "LDN + NY"
            isLondon -> "LONDON"
            isNewYork -> "NEW YORK"
            isAsian -> "ASIAN"
            else -> "OFF-PEAK"
        }

        val regime = classifyVolatility(
            isServiceRunning = isServiceRunning,
            ticksPerMinute = tpm,
            marketRegime = marketRegime,
            atrRatio = atrRatio
        )

        return SessionHeatmapSnapshot(
            ticksPerMinute = tpm,
            ticksPerSecond = tps,
            activeTradingSession = sessionLabel,
            volatilityRegime = regime,
            asianActivityScore = asianScore,
            londonActivityScore = londonScore,
            newYorkActivityScore = nyScore,
            isOverlapSession = isOverlap
        )
    }

    private fun pruneLocked(nowWallMs: Long) {
        val cutoff = nowWallMs - 60_000L
        while (recentTickMs.isNotEmpty() && recentTickMs.first() < cutoff) {
            recentTickMs.removeFirst()
        }
        while (recentTickMs.size > 500) {
            recentTickMs.removeFirst()
        }
    }

    companion object {
        fun classifyVolatility(
            isServiceRunning: Boolean,
            ticksPerMinute: Double,
            marketRegime: String,
            atrRatio: Double?
        ): SessionVolatilityRegime {
            if (!isServiceRunning && ticksPerMinute <= 0.0) return SessionVolatilityRegime.IDLE
            if (ticksPerMinute < 4.0) return SessionVolatilityRegime.WARMING_UP
            if (marketRegime == "LOW_LIQUIDITY" || (atrRatio != null && atrRatio < 0.00005)) {
                return SessionVolatilityRegime.DEAD
            }
            if (marketRegime == "HIGH_VOLATILITY" || ticksPerMinute >= 42.0) {
                return SessionVolatilityRegime.HIGH
            }
            if (marketRegime == "TRENDING_UP" || marketRegime == "TRENDING_DOWN") {
                return SessionVolatilityRegime.TRENDING
            }
            return SessionVolatilityRegime.CHOPPY
        }
    }
}
