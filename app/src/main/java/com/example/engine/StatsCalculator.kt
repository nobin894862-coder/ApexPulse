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
    val verdict: StatisticalVerdict,
    // Performance Edge quant metrics (normalized to fixed 1.0 unit risked per decided trade)
    val edgePoints: Double = 0.0,         // (winRate - breakEvenRate) * 100.0
    val expectancyPct: Double = 0.0,      // ((winRate * payout) - (lossRate * 1.0)) * 100.0
    val profitFactor: Double? = null,     // grossWinUnits / grossLossUnits; null = N/A when 0 losses
    val maxDrawdownPct: Double = 0.0,     // % peak-to-trough on 100.0u baseline (1.0u risk/trade)
    val currentLosingStreak: Int = 0,
    val maxLosingStreak: Int = 0,
    val currentWinningStreak: Int = 0,
    val maxWinningStreak: Int = 0,
    val isSampleSufficient: Boolean = false // N >= 300
)

data class ObsComparisonSummary(
    val obsOn: MarketStats,
    val obsOff: MarketStats,
    val isSampleEvaluated: Boolean,   // obsOn.totalDecided >= 300
    val isNonViable: Boolean,         // obsOn.totalDecided >= 300 and does not outperform baseline
    val isOutperforming: Boolean      // obsOn.totalDecided >= 300 and beats baseline expectancy & win rate
)

data class SplitComparison(
    val firstHalf: MarketStats,
    val secondHalf: MarketStats
)

object StatsCalculator {

    private const val Z_95 = 1.959963984540054
    private const val DD_BASELINE_UNITS = 100.0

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
        val chronological = trades.sortedBy { it.timestampMs }
        var wins = 0
        var losses = 0
        var draws = 0
        var voids = 0
        var pending = 0
        var payoutSum = 0.0
        var payoutCount = 0

        var grossWinUnits = 0.0
        var grossLossUnits = 0.0
        var equityUnits = DD_BASELINE_UNITS
        var peakEquityUnits = DD_BASELINE_UNITS
        var maxDrawdownPct = 0.0
        var runningLossStreak = 0
        var maxLossStreak = 0
        var runningWinStreak = 0
        var maxWinStreak = 0

        for (t in chronological) {
            when (t.result) {
                "WIN" -> {
                    wins++
                    val payoutDec = (t.payoutPercent / 100.0).coerceAtLeast(0.0)
                    payoutSum += t.payoutPercent
                    payoutCount++
                    grossWinUnits += payoutDec
                    equityUnits += payoutDec
                    if (equityUnits > peakEquityUnits) {
                        peakEquityUnits = equityUnits
                    }
                    runningLossStreak = 0
                    runningWinStreak++
                    if (runningWinStreak > maxWinStreak) maxWinStreak = runningWinStreak
                }
                "LOSS" -> {
                    losses++
                    payoutSum += t.payoutPercent
                    payoutCount++
                    grossLossUnits += 1.0
                    equityUnits -= 1.0
                    if (peakEquityUnits > 0.0) {
                        val ddPct = ((peakEquityUnits - equityUnits) / peakEquityUnits) * 100.0
                        if (ddPct > maxDrawdownPct) maxDrawdownPct = ddPct
                    }
                    runningWinStreak = 0
                    runningLossStreak++
                    if (runningLossStreak > maxLossStreak) maxLossStreak = runningLossStreak
                }
                "DRAW" -> draws++
                "VOID" -> voids++
                "PENDING" -> pending++
            }
        }

        // Current consecutive losing & winning streaks from most recent decided trade backward
        var currentLossStreak = 0
        for (i in chronological.lastIndex downTo 0) {
            when (chronological[i].result) {
                "LOSS" -> currentLossStreak++
                "WIN" -> break
                else -> continue // skip DRAW / VOID / PENDING
            }
        }
        var currentWinStreak = 0
        for (i in chronological.lastIndex downTo 0) {
            when (chronological[i].result) {
                "WIN" -> currentWinStreak++
                "LOSS" -> break
                else -> continue
            }
        }

        val decided = wins + losses
        val winRate = if (decided > 0) wins.toDouble() / decided.toDouble() else 0.0
        val lossRate = if (decided > 0) losses.toDouble() / decided.toDouble() else 0.0
        val avgPayout = if (payoutCount > 0) payoutSum / payoutCount else fallbackPayoutPercent
        val avgPayoutDecimal = avgPayout / 100.0
        val breakEven = computeBreakEven(avgPayout)
        val (lower, upper) = computeWilson95(wins, decided)

        val edgePoints = if (decided > 0) (winRate - breakEven) * 100.0 else 0.0
        val expectancyPct = if (decided > 0) {
            ((winRate * avgPayoutDecimal) - (lossRate * 1.0)) * 100.0
        } else {
            0.0
        }
        val profitFactor: Double? = when {
            decided == 0 -> null
            grossLossUnits <= 0.0 -> null // N/A when zero losses
            else -> grossWinUnits / grossLossUnits
        }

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
            verdict = verdict,
            edgePoints = edgePoints,
            expectancyPct = expectancyPct,
            profitFactor = profitFactor,
            maxDrawdownPct = maxDrawdownPct.coerceIn(0.0, 100.0),
            currentLosingStreak = currentLossStreak,
            maxLosingStreak = maxLossStreak,
            currentWinningStreak = currentWinStreak,
            maxWinningStreak = maxWinStreak,
            isSampleSufficient = decided >= 300
        )
    }

    /**
     * Isolates OBS_ON ("obs_mode" == "ON") vs baseline OBS_OFF performance within a single market (OTC or REAL).
     * If N >= 300 for OBS_ON and it does not beat baseline expectancy & win rate, marks isNonViable = true.
     */
    fun compareObsModes(
        trades: List<TradeResultEntity>,
        fallbackPayoutPercent: Double = 85.0
    ): ObsComparisonSummary {
        val obsOnTrades = trades.filter { it.obsMode.equals("ON", ignoreCase = true) }
        val obsOffTrades = trades.filter { !it.obsMode.equals("ON", ignoreCase = true) }
        val obsOn = calculate(obsOnTrades, fallbackPayoutPercent)
        val obsOff = calculate(obsOffTrades, fallbackPayoutPercent)
        val evaluated = obsOn.totalDecided >= 300
        val outperforming = evaluated &&
            obsOn.expectancyPct > obsOff.expectancyPct &&
            obsOn.winRate > obsOff.winRate
        val nonViable = evaluated && !outperforming
        return ObsComparisonSummary(
            obsOn = obsOn,
            obsOff = obsOff,
            isSampleEvaluated = evaluated,
            isNonViable = nonViable,
            isOutperforming = outperforming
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
            "id,timestamp,pair,is_otc,mode,expiry_s,stage,direction,entry_price,expiry_price,payout_pct,result,is_hypothetical_wait,latency_ms,notes,obs_mode"
        )
        for (t in trades) {
            val safeNotes = t.notes.replace("\"", "\"\"").replace("\n", " ")
            sb.appendLine(
                "${t.id},${df.format(Date(t.timestampMs))},${t.pair},${t.isOtc},${t.mode},${t.expirySeconds},${t.timeframeStage},${t.direction},${t.entryPrice},${t.expiryPrice ?: ""},${t.payoutPercent},${t.result},${t.isHypotheticalWait},${t.latencyMs},\"$safeNotes\",${t.obsMode}"
            )
        }
        return sb.toString()
    }

    /**
     * Builds a normalized cumulative unit-equity series (baseline = 100.0u)
     * strictly from decided WIN/LOSS trades sorted chronologically.
     * Returns empty list when N == 0 decided trades.
     */
    fun computeEquityCurvePoints(tradesAsc: List<TradeResultEntity>): List<Double> {
        val sorted = tradesAsc
            .filter { it.result == "WIN" || it.result == "LOSS" }
            .sortedBy { it.timestampMs }
        if (sorted.isEmpty()) return emptyList()

        val curve = ArrayList<Double>(sorted.size + 1)
        var equity = DD_BASELINE_UNITS
        curve.add(equity)
        for (t in sorted) {
            if (t.result == "WIN") {
                equity += (t.payoutPercent / 100.0).coerceAtLeast(0.0)
            } else if (t.result == "LOSS") {
                equity -= 1.0
            }
            curve.add(equity)
        }
        return curve
    }
}
