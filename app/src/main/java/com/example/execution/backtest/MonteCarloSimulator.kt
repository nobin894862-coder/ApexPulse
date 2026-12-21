package com.example.execution.backtest

import kotlin.math.roundToInt
import kotlin.random.Random

data class MonteCarloConfig(
    val initialCapital: Double = 100.0,
    val stakeFractionPerTrade: Double = 0.02,
    val winRate: Double = 0.58,
    val payoutDecimal: Double = 0.85,
    val tradesPerRun: Int = 100,
    val numSimulations: Int = 400,
    val seed: Long = 20261221L
)

data class MonteCarloResult(
    val config: MonteCarloConfig,
    val p5FinalEquity: Double,
    val p50FinalEquity: Double,
    val p95FinalEquity: Double,
    val meanFinalEquity: Double,
    val p95MaxDrawdownPct: Double,
    val profitProbabilityPct: Double,
    val ruinProbabilityPct: Double,
    val p5Curve: List<Double>,
    val p50Curve: List<Double>,
    val p95Curve: List<Double>
)

/**
 * Feature E: Monte Carlo Risk & Equity Path Simulator.
 * Generates quantile confidence bands (p5 / p50 / p95) and max-drawdown risk bounds
 * over 100 compounded binary/fixed-risk trades using empirical Win% & Payout%.
 */
object MonteCarloSimulator {

    fun run(config: MonteCarloConfig): MonteCarloResult {
        val safeCapital = config.initialCapital.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
        val safeRisk = config.stakeFractionPerTrade.takeIf { it.isFinite() }?.coerceIn(0.0025, 0.25) ?: 0.02
        val safeWinRate = config.winRate.takeIf { it.isFinite() }?.coerceIn(0.05, 0.95) ?: 0.55
        val safePayout = config.payoutDecimal.takeIf { it.isFinite() }?.coerceIn(0.50, 1.0) ?: 0.85
        val trades = config.tradesPerRun.coerceIn(10, 300)
        val sims = config.numSimulations.coerceIn(50, 1000)

        val rng = Random(config.seed)
        val stepValues = Array(trades + 1) { DoubleArray(sims) }
        val finalEquities = DoubleArray(sims)
        val maxDrawdowns = DoubleArray(sims)
        var profitableRuns = 0
        var ruinedRuns = 0

        for (s in 0 until sims) {
            var eq = safeCapital
            var peak = safeCapital
            var maxDdPct = 0.0
            stepValues[0][s] = eq

            for (t in 1..trades) {
                val stake = eq * safeRisk
                val win = rng.nextDouble() < safeWinRate
                eq = if (win) {
                    eq + (stake * safePayout)
                } else {
                    (eq - stake).coerceAtLeast(0.0)
                }
                if (eq > peak) peak = eq
                if (peak > 0.0) {
                    val dd = ((peak - eq) / peak) * 100.0
                    if (dd > maxDdPct) maxDdPct = dd
                }
                stepValues[t][s] = eq
            }
            finalEquities[s] = eq
            maxDrawdowns[s] = maxDdPct
            if (eq > safeCapital) profitableRuns++
            if (eq <= safeCapital * 0.5) ruinedRuns++
        }

        val p5Curve = ArrayList<Double>(trades + 1)
        val p50Curve = ArrayList<Double>(trades + 1)
        val p95Curve = ArrayList<Double>(trades + 1)

        for (t in 0..trades) {
            val sortedStep = stepValues[t].sortedArray()
            p5Curve.add(percentile(sortedStep, 0.05))
            p50Curve.add(percentile(sortedStep, 0.50))
            p95Curve.add(percentile(sortedStep, 0.95))
        }

        val sortedFinal = finalEquities.sortedArray()
        val sortedDd = maxDrawdowns.sortedArray()

        return MonteCarloResult(
            config = config.copy(
                initialCapital = safeCapital,
                stakeFractionPerTrade = safeRisk,
                winRate = safeWinRate,
                payoutDecimal = safePayout,
                tradesPerRun = trades,
                numSimulations = sims
            ),
            p5FinalEquity = percentile(sortedFinal, 0.05),
            p50FinalEquity = percentile(sortedFinal, 0.50),
            p95FinalEquity = percentile(sortedFinal, 0.95),
            meanFinalEquity = finalEquities.average(),
            p95MaxDrawdownPct = percentile(sortedDd, 0.95).coerceIn(0.0, 100.0),
            profitProbabilityPct = (profitableRuns.toDouble() / sims) * 100.0,
            ruinProbabilityPct = (ruinedRuns.toDouble() / sims) * 100.0,
            p5Curve = p5Curve,
            p50Curve = p50Curve,
            p95Curve = p95Curve
        )
    }

    private fun percentile(sorted: DoubleArray, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val idx = ((sorted.size - 1) * q.coerceIn(0.0, 1.0)).roundToInt()
        return sorted[idx.coerceIn(0, sorted.lastIndex)]
    }
}
