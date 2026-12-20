package com.example.execution.backtest

import com.example.data.local.RecordedTickEntity
import com.example.execution.model.BacktestConfig
import com.example.execution.model.BacktestMetrics
import com.example.execution.risk.RiskManager
import com.example.strategy.engine.IndicatorCalculator
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.RiskRewardValidator
import com.example.strategy.model.SignalDirection
import com.example.strategy.model.Timeframe
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Deterministic Module 3 BacktestRunner.
 * - Replays strictly isClosed == true historical candles (zero look-ahead bias)
 * - Applies adverse slippage (higher fill on BUY, lower fill on SELL)
 * - Deducts maker/taker fees on BOTH entry and exit
 * - Resolves same-bar SL/TP ambiguity conservatively (SL HIT FIRST)
 * - Enforces UTC-reset daily drawdown kill-switch
 * - Tracks running peakEquity for exact maxDrawdownPct formula
 * - Uses BigDecimal for all money & quantity math with RoundingMode.DOWN for sizing
 */
class BacktestRunner(
    private val config: BacktestConfig = BacktestConfig()
) {
    /**
     * Converts locally recorded Room ticks into strictly closed candles for backtesting.
     */
    fun aggregateTicksToClosedCandles(
        ticks: List<RecordedTickEntity>,
        timeframe: Timeframe = Timeframe.M1
    ): List<ClosedCandle> {
        val sorted = ticks.sortedBy { it.timestampMs }
        if (sorted.isEmpty()) return emptyList()

        val result = mutableListOf<ClosedCandle>()
        var currentBucket = -1L
        var open = 0.0
        var high = 0.0
        var low = 0.0
        var close = 0.0

        for (tick in sorted) {
            if (!tick.price.isFinite() || tick.price <= 0.0) continue
            val bucket = (tick.timestampMs / timeframe.durationMs) * timeframe.durationMs
            if (currentBucket == -1L) {
                currentBucket = bucket
                open = tick.price
                high = tick.price
                low = tick.price
                close = tick.price
            } else if (bucket > currentBucket) {
                result.add(
                    ClosedCandle(
                        openTimeMs = currentBucket,
                        closeTimeMs = currentBucket + timeframe.durationMs - 1L,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        isClosed = true
                    )
                )
                currentBucket = bucket
                open = tick.price
                high = tick.price
                low = tick.price
                close = tick.price
            } else {
                if (tick.price > high) high = tick.price
                if (tick.price < low) low = tick.price
                close = tick.price
            }
        }
        return result
    }

    /**
     * Runs a deterministic closed-candle replay using EMA9/21 trend alignment + RSI-14 safe zone
     * combined with conservative SL-first exit resolution.
     * Can also accept an optional custom signal provider for unit testing.
     */
    fun run(
        candles: List<ClosedCandle>,
        signalProvider: ((history: List<ClosedCandle>) -> SignalDirection)? = null
    ): BacktestMetrics {
        val closed = IndicatorCalculator.closedOnly(candles)
        var equity = config.initialCapital.setScale(4, RoundingMode.HALF_UP)
        var peakEquity = equity
        var maxDrawdownPct = 0.0

        var totalTrades = 0
        var wins = 0
        var losses = 0
        var grossProfit = BigDecimal.ZERO
        var grossLoss = BigDecimal.ZERO
        var totalFees = BigDecimal.ZERO
        val haltedDays = mutableSetOf<Int>()
        val equityCurve = mutableListOf<Double>(equity.toDouble())

        val riskManager = RiskManager(config.maxDailyLossPct)
        val slippageFactor = BigDecimal.valueOf(config.slippageBps / 10_000.0)
        val feeFactor = BigDecimal.valueOf(config.feeBpsPerSide / 10_000.0)

        var openDir: SignalDirection? = null
        var openEntry: BigDecimal = BigDecimal.ZERO
        var openQty: BigDecimal = BigDecimal.ZERO
        var openSl: BigDecimal = BigDecimal.ZERO
        var openTp: BigDecimal = BigDecimal.ZERO
        var openEntryFee: BigDecimal = BigDecimal.ZERO

        for (i in closed.indices) {
            val bar = closed[i]
            val halted = riskManager.checkOrResetDailyKillSwitch(equity, bar.closeTimeMs)

            // 1. Resolve open position against current closed bar's [low, high]
            if (openDir != null && openQty > BigDecimal.ZERO) {
                val barHigh = BigDecimal.valueOf(bar.high)
                val barLow = BigDecimal.valueOf(bar.low)

                val slHit: Boolean
                val tpHit: Boolean
                when (openDir) {
                    SignalDirection.LONG -> {
                        slHit = barLow <= openSl
                        tpHit = barHigh >= openTp
                    }
                    SignalDirection.SHORT -> {
                        slHit = barHigh >= openSl
                        tpHit = barLow <= openTp
                    }
                    SignalDirection.NEUTRAL -> {
                        slHit = false
                        tpHit = false
                    }
                }

                if (slHit || tpHit) {
                    // Conservative worst-case rule: if BOTH SL and TP hit on same bar, SL hits FIRST!
                    val isSlExit = slHit
                    val rawExitPrice = if (isSlExit) openSl else openTp

                    // Apply adverse slippage on exit
                    val exitFill = when (openDir) {
                        SignalDirection.LONG -> rawExitPrice.multiply(BigDecimal.ONE.subtract(slippageFactor))
                        SignalDirection.SHORT -> rawExitPrice.multiply(BigDecimal.ONE.add(slippageFactor))
                        SignalDirection.NEUTRAL -> rawExitPrice
                    }

                    val exitFee = exitFill.multiply(openQty).multiply(feeFactor)
                        .setScale(6, RoundingMode.HALF_UP)

                    val grossPnl = when (openDir) {
                        SignalDirection.LONG -> exitFill.subtract(openEntry).multiply(openQty)
                        SignalDirection.SHORT -> openEntry.subtract(exitFill).multiply(openQty)
                        SignalDirection.NEUTRAL -> BigDecimal.ZERO
                    }

                    val netTradePnl = grossPnl.subtract(openEntryFee).subtract(exitFee)
                        .setScale(4, RoundingMode.HALF_UP)

                    equity = equity.add(netTradePnl).coerceAtLeastZero()
                    totalFees = totalFees.add(openEntryFee).add(exitFee)
                    totalTrades++

                    if (netTradePnl > BigDecimal.ZERO) {
                        wins++
                        grossProfit = grossProfit.add(netTradePnl)
                    } else {
                        losses++
                        grossLoss = grossLoss.add(netTradePnl.abs())
                    }

                    val justHalted = riskManager.recordRealizedPnl(netTradePnl, equity, bar.closeTimeMs)
                    if (justHalted) {
                        haltedDays.add(riskManager.utcDayKey(bar.closeTimeMs))
                    }

                    // Running peakEquity & exact Max Drawdown formula: (peak - current) / peak
                    if (equity > peakEquity) peakEquity = equity
                    if (peakEquity > BigDecimal.ZERO) {
                        val dd = peakEquity.subtract(equity)
                            .divide(peakEquity, 8, RoundingMode.HALF_UP)
                            .toDouble()
                        if (dd > maxDrawdownPct) maxDrawdownPct = dd
                    }
                    equityCurve.add(equity.toDouble())

                    openDir = null
                    openQty = BigDecimal.ZERO
                }
            }

            // 2. Evaluate new entry strictly from closed history up to bar i (zero look-ahead)
            if (openDir == null && !halted && i < closed.lastIndex && equity > BigDecimal.ZERO) {
                val historySlice = closed.subList(0, i + 1)
                val direction = if (signalProvider != null) {
                    signalProvider(historySlice)
                } else {
                    defaultClosedBarSignal(historySlice)
                }

                if (direction == SignalDirection.LONG || direction == SignalDirection.SHORT) {
                    val atr = IndicatorCalculator.calculateAtr14(historySlice, 14)
                    val plan = RiskRewardValidator.buildPlan(direction, bar.close, atr)
                    if (plan != null) {
                        // Adverse slippage on entry: BUY fills higher, SELL fills lower
                        val entryFill = when (direction) {
                            SignalDirection.LONG -> plan.entryPrice.multiply(BigDecimal.ONE.add(slippageFactor))
                            SignalDirection.SHORT -> plan.entryPrice.multiply(BigDecimal.ONE.subtract(slippageFactor))
                            SignalDirection.NEUTRAL -> plan.entryPrice
                        }.setScale(6, RoundingMode.HALF_UP)

                        val qty = riskManager.calculatePositionSize(
                            equity = equity,
                            riskPerTradePct = config.riskPerTradePct,
                            entryPrice = entryFill,
                            stopLoss = plan.stopLoss,
                            scale = 4
                        )

                        if (qty > BigDecimal.ZERO) {
                            openDir = direction
                            openEntry = entryFill
                            openQty = qty
                            openSl = plan.stopLoss
                            openTp = plan.takeProfit
                            openEntryFee = entryFill.multiply(qty).multiply(feeFactor)
                                .setScale(6, RoundingMode.HALF_UP)
                        }
                    }
                }
            }
        }

        val winRate = if (totalTrades > 0) wins.toDouble() / totalTrades.toDouble() else 0.0
        val profitFactor = when {
            grossLoss > BigDecimal.ZERO -> grossProfit.divide(grossLoss, 4, RoundingMode.HALF_UP).toDouble()
            grossProfit > BigDecimal.ZERO -> 99.99
            else -> 0.0
        }
        val netPnl = equity.subtract(config.initialCapital).setScale(2, RoundingMode.HALF_UP)

        return BacktestMetrics(
            totalTrades = totalTrades,
            winningTrades = wins,
            losingTrades = losses,
            winRate = winRate,
            profitFactor = profitFactor,
            maxDrawdownPct = maxDrawdownPct,
            netPnl = netPnl,
            finalEquity = equity.setScale(2, RoundingMode.HALF_UP),
            totalFeesPaid = totalFees.setScale(2, RoundingMode.HALF_UP),
            haltedDaysByKillSwitch = haltedDays.size,
            equityCurve = equityCurve
        )
    }

    private fun defaultClosedBarSignal(history: List<ClosedCandle>): SignalDirection {
        if (history.size < 6) return SignalDirection.NEUTRAL
        val snap = IndicatorCalculator.snapshotFromClosedCandles(history) ?: return SignalDirection.NEUTRAL
        val last = history.last()
        val prev = history[history.size - 2]

        val bullish = snap.emaFast > snap.emaSlow && last.close > prev.close && snap.rsi14 in 40.0..72.0
        val bearish = snap.emaFast < snap.emaSlow && last.close < prev.close && snap.rsi14 in 28.0..60.0
        return when {
            bullish -> SignalDirection.LONG
            bearish -> SignalDirection.SHORT
            else -> SignalDirection.NEUTRAL
        }
    }

    private fun BigDecimal.coerceAtLeastZero(): BigDecimal =
        if (this < BigDecimal.ZERO) BigDecimal.ZERO else this
}
