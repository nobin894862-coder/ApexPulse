package com.example.engine

import com.example.data.local.TradeResultEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

enum class StatisticalVerdict(val bengaliLabel: String) {
    INSUFFICIENT_DATA("অপর্যাপ্ত ডেটা"),
    NOT_PROVEN("প্রমাণিত নয়"),
    POTENTIAL_EDGE("সম্ভাব্য এজ")
}

data class MarketStats(
    val totalDecided: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val voids: Int,
    val pending: Int,
    val winRate: Double,          // 0.0..1.0
    val avgPayoutPercent: Double, // e.g., 85.0
    val breakEvenRate: Double,    // 1 / (1 + payout)
    val wilsonLower95: Double,    // 0.0..1.0
    val wilsonUpper95: Double,    // 0.0..1.0
    val verdict: StatisticalVerdict
)

data class SplitComparison(
    val firstHalf: MarketStats,
    val secondHalf: MarketStats
)

object StatsCalculator {

    private const val Z_95 = 1.959963984540054

    /**
     * Exact break-even win rate: BE = 1 / (1 + payout)
     * Example: 85% payout (0.85) -> 1 / 1.85 = 0.54054 (54.05%)
     */
    fun computeBreakEven(payoutPercent: Double): Double {
        val payoutDecimal = (payoutPercent / 100.0).coerceAtLeast(0.01)
        return 1.0 / (1.0 + payoutDecimal)
    }

    /**
     * 95% Wilson score confidence interval for binomial proportion.
     */
    fun computeWilson95(wins: Int, total: Int): Pair<Double, Double> {
        if (total <= 0) return 0.0 to 0.0
        val n = total.toDouble()
        val p = (wins.toDouble() / n).coerceIn(0.0, 1.0)
        val z2 = Z_95 * Z_95
        val denom = 1.0 + z2 / n
        val center = (p + z2 / (2.0 * n)) / denom
        val margin = (Z_95 * sqrt((p * (1.0 - p) + z2 / (4.0 * n)) / n)) / denom
        return (center - margin).coerceIn(0.0, 1.0) to (center + margin).coerceIn(0.0, 1.0)
    }

    fun calculate(trades: List<TradeResultEntity>, fallbackPayoutPercent: Double = 85.0): MarketStats {
        var wins = 0
        var losses = 0
        var draws = 0
        var voids = 0
        var pending = 0
        var payoutSum = 0.0
        var payoutCount = 0

        for (t in trades) {
            when (t.result) {
                "WIN" -> {
                    wins++
                    payoutSum += t.payoutPercent
                    payoutCount++
                }
                "LOSS" -> {
                    losses++
                    payoutSum += t.payoutPercent
                    payoutCount++
                }
                "DRAW" -> draws++
                "VOID" -> voids++
                "PENDING" -> pending++
            }
        }

        val decided = wins + losses
        val winRate = if (decided > 0) wins.toDouble() / decided.toDouble() else 0.0
        val avgPayout = if (payoutCount > 0) payoutSum / payoutCount else fallbackPayoutPercent
        val breakEven = computeBreakEven(avgPayout)
        val (lower, upper) = computeWilson95(wins, decided)

        val verdict = when {
            decided < 300 -> StatisticalVerdict.INSUFFICIENT_DATA
            lower < breakEven -> StatisticalVerdict.NOT_PROVEN
            decided >= 1000 && lower > breakEven -> StatisticalVerdict.POTENTIAL_EDGE
            else -> StatisticalVerdict.NOT_PROVEN
        }

        return MarketStats(
            totalDecided = decided,
            wins = wins,
            losses = losses,
            draws = draws,
            voids = voids,
            pending = pending,
            winRate = winRate,
            avgPayoutPercent = avgPayout,
            breakEvenRate = breakEven,
            wilsonLower95 = lower,
            wilsonUpper95 = upper,
            verdict = verdict
        )
    }

    /**
     * Chronological 50/50 out-of-sample split on ordered trade history.
     */
    fun chronologicalSplit(
        tradesAsc: List<TradeResultEntity>,
        fallbackPayoutPercent: Double = 85.0
    ): SplitComparison {
        val sorted = tradesAsc.sortedBy { it.timestampMs }
        val mid = sorted.size / 2
        val first = sorted.subList(0, mid)
        val second = sorted.subList(mid, sorted.size)
        return SplitComparison(
            firstHalf = calculate(first, fallbackPayoutPercent),
            secondHalf = calculate(second, fallbackPayoutPercent)
        )
    }

    /**
     * Serializes trades to standards-compliant CSV.
     */
    fun toCsv(trades: List<TradeResultEntity>): String {
        val df = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine(
            "id,timestamp,pair,is_otc,mode,expiry_s,stage,direction,entry_price,expiry_price,payout_pct,result,is_hypothetical_wait,latency_ms,notes"
        )
        for (t in trades) {
            val safeNotes = t.notes.replace("\"", "\"\"").replace("\n", " ")
            sb.appendLine(
                "${t.id},${df.format(Date(t.timestampMs))},${t.pair},${t.isOtc},${t.mode},${t.expirySeconds},${t.timeframeStage},${t.direction},${t.entryPrice},${t.expiryPrice ?: ""},${t.payoutPercent},${t.result},${t.isHypotheticalWait},${t.latencyMs},\"$safeNotes\""
            )
        }
        return sb.toString()
    }
}
