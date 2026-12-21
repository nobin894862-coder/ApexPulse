package com.example.execution.risk

import com.example.domain.StakeMode
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.pow

data class StakeCalculationInput(
    val mode: StakeMode,
    val balance: Double,
    val baseStake: Double,
    val riskPercent: Double,
    val payoutPercent: Int,
    val consecutiveLosses: Int,
    val consecutiveWins: Int,
    val martingaleMultiplier: Double,
    val maxSteps: Int
)

data class StakeCalculationResult(
    val mode: StakeMode,
    val nextStake: BigDecimal,
    val stepIndex: Int,
    val expectedProfitOnWin: BigDecimal,
    val payoutRecoveryStake: BigDecimal,
    val riskOfBalancePct: Double,
    val isCappedByMaxSteps: Boolean,
    val isCappedByBalance: Boolean
)

/**
 * Feature A: Smart Martingale & Dynamic Compound Stake Calculator.
 * Uses BigDecimal with RoundingMode.HALF_UP for exact currency precision and protects
 * the account from oversizing via max-step caps and balance ceilings.
 */
object MoneyManagementEngine {

    private val MIN_STAKE = BigDecimal("1.00")

    fun recommendedMartingaleMultiplier(payoutPercent: Int): Double {
        val payoutDec = (payoutPercent.coerceIn(50, 99) / 100.0)
        // Minimum multiplier to recover prior loss + 1 base profit unit: (1 + payout) / payout
        return ((1.0 + payoutDec) / payoutDec).coerceIn(1.5, 3.5)
    }

    fun calculate(input: StakeCalculationInput): StakeCalculationResult {
        val safeBalance = input.balance.takeIf { it.isFinite() && it >= 1.0 } ?: 1.0
        val balanceBd = BigDecimal.valueOf(safeBalance).setScale(2, RoundingMode.DOWN)
        val safeBase = input.baseStake.takeIf { it.isFinite() && it >= 1.0 } ?: 1.0
        val baseBd = BigDecimal.valueOf(safeBase).setScale(2, RoundingMode.HALF_UP)
        val safeRiskPct = input.riskPercent.takeIf { it.isFinite() }?.coerceIn(0.25, 25.0) ?: 2.0
        val safeMultiplier = input.martingaleMultiplier.takeIf { it.isFinite() }?.coerceIn(1.2, 4.0) ?: 2.15
        val safeMaxSteps = input.maxSteps.coerceIn(1, 6)
        val safePayout = input.payoutPercent.coerceIn(50, 99)
        val payoutDecimal = BigDecimal.valueOf(safePayout / 100.0)

        val rawStake: BigDecimal
        val stepIndex: Int
        var cappedByMaxSteps = false

        when (input.mode) {
            StakeMode.FIXED -> {
                stepIndex = 0
                rawStake = baseBd
            }
            StakeMode.PERCENTAGE -> {
                stepIndex = 0
                val compounded = balanceBd
                    .multiply(BigDecimal.valueOf(safeRiskPct / 100.0))
                    .setScale(2, RoundingMode.DOWN)
                rawStake = if (compounded < MIN_STAKE && balanceBd >= MIN_STAKE) MIN_STAKE else compounded
            }
            StakeMode.MARTINGALE -> {
                val losses = input.consecutiveLosses.coerceAtLeast(0)
                cappedByMaxSteps = losses > safeMaxSteps
                stepIndex = losses.coerceAtMost(safeMaxSteps)
                val factor = safeMultiplier.pow(stepIndex.toDouble())
                rawStake = baseBd.multiply(BigDecimal.valueOf(factor)).setScale(2, RoundingMode.HALF_UP)
            }
            StakeMode.ANTI_MARTINGALE -> {
                val wins = input.consecutiveWins.coerceAtLeast(0)
                cappedByMaxSteps = wins > safeMaxSteps
                stepIndex = wins.coerceAtMost(safeMaxSteps)
                val factor = safeMultiplier.pow(stepIndex.toDouble())
                rawStake = baseBd.multiply(BigDecimal.valueOf(factor)).setScale(2, RoundingMode.HALF_UP)
            }
        }

        val cappedByBalance = rawStake > balanceBd
        val finalStake = rawStake.min(balanceBd).max(
            if (balanceBd >= MIN_STAKE) MIN_STAKE else balanceBd
        ).setScale(2, RoundingMode.HALF_UP)

        val expectedProfit = finalStake.multiply(payoutDecimal).setScale(2, RoundingMode.HALF_UP)

        // Exact payout-adjusted Martingale step-up stake needed to cover cumulative prior losses + 1 base unit
        val lossesToRecover = input.consecutiveLosses.coerceIn(0, safeMaxSteps)
        val cumulativePriorLoss = if (lossesToRecover == 0) {
            BigDecimal.ZERO
        } else {
            var sum = BigDecimal.ZERO
            for (s in 0 until lossesToRecover) {
                sum = sum.add(baseBd.multiply(BigDecimal.valueOf(safeMultiplier.pow(s.toDouble()))))
            }
            sum
        }
        val targetRecoveryProfit = cumulativePriorLoss.add(baseBd.multiply(payoutDecimal))
        val recoveryStakeRaw = if (lossesToRecover == 0) {
            baseBd
        } else {
            targetRecoveryProfit.divide(payoutDecimal, 2, RoundingMode.CEILING)
        }
        val recoveryStake = recoveryStakeRaw.min(balanceBd).setScale(2, RoundingMode.HALF_UP)

        val riskOfBalancePct = if (balanceBd > BigDecimal.ZERO) {
            finalStake.divide(balanceBd, 6, RoundingMode.HALF_UP).toDouble() * 100.0
        } else 0.0

        return StakeCalculationResult(
            mode = input.mode,
            nextStake = finalStake,
            stepIndex = stepIndex,
            expectedProfitOnWin = expectedProfit,
            payoutRecoveryStake = recoveryStake,
            riskOfBalancePct = riskOfBalancePct.coerceIn(0.0, 100.0),
            isCappedByMaxSteps = cappedByMaxSteps,
            isCappedByBalance = cappedByBalance
        )
    }
}
