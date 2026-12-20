package com.example.execution.risk

import com.example.execution.model.OrderResult
import com.example.execution.model.Position
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.TimeZone

/**
 * Module 3 RiskManager:
 * - Fixed-fractional position sizing using BigDecimal with explicit RoundingMode.DOWN
 * - UTC-reset daily drawdown kill-switch (API 24-safe via TimeZone.getTimeZone("UTC"))
 * - Partial fill accounting strictly using filledQuantity (never requested quantity)
 */
class RiskManager(
    private val maxDailyLossPct: Double = 0.03
) {
    private var currentUtcDayKey: Int = -1
    private var dayStartEquity: BigDecimal = BigDecimal.ZERO
    private var realizedDailyPnl: BigDecimal = BigDecimal.ZERO
    private var isHaltedForDay: Boolean = false

    fun utcDayKey(epochMs: Long): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = epochMs
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    }

    /**
     * Checks and resets daily realized PnL strictly at 00:00 UTC.
     * Returns true if new entries are halted by the daily drawdown kill-switch.
     */
    fun checkOrResetDailyKillSwitch(currentEquity: BigDecimal, nowWallMs: Long): Boolean {
        val dayKey = utcDayKey(nowWallMs)
        if (dayKey != currentUtcDayKey) {
            currentUtcDayKey = dayKey
            dayStartEquity = if (currentEquity > BigDecimal.ZERO) currentEquity else BigDecimal.ONE
            realizedDailyPnl = BigDecimal.ZERO
            isHaltedForDay = false
        }
        return isHaltedForDay
    }

    fun recordRealizedPnl(pnl: BigDecimal, currentEquity: BigDecimal, nowWallMs: Long): Boolean {
        checkOrResetDailyKillSwitch(currentEquity, nowWallMs)
        realizedDailyPnl = realizedDailyPnl.add(pnl)

        if (dayStartEquity > BigDecimal.ZERO && realizedDailyPnl < BigDecimal.ZERO) {
            val lossRatio = realizedDailyPnl.abs()
                .divide(dayStartEquity, 8, RoundingMode.HALF_UP)
                .toDouble()
            if (lossRatio >= maxDailyLossPct) {
                isHaltedForDay = true
            }
        }
        return isHaltedForDay
    }

    fun getRealizedDailyPnl(): BigDecimal = realizedDailyPnl
    fun isKillSwitchActive(): Boolean = isHaltedForDay

    /**
     * Fixed-fractional position size:
     *   riskCapital = equity * riskPerTradePct
     *   quantity = riskCapital / |entry - stopLoss|
     * Always uses explicit RoundingMode.DOWN to avoid oversizing.
     */
    fun calculatePositionSize(
        equity: BigDecimal,
        riskPerTradePct: Double,
        entryPrice: BigDecimal,
        stopLoss: BigDecimal,
        scale: Int = 4
    ): BigDecimal {
        if (equity <= BigDecimal.ZERO || riskPerTradePct <= 0.0) return BigDecimal.ZERO
        val riskDistance = entryPrice.subtract(stopLoss).abs()
        if (riskDistance <= BigDecimal.ZERO) return BigDecimal.ZERO

        val riskCapital = equity.multiply(BigDecimal.valueOf(riskPerTradePct))
        return riskCapital.divide(riskDistance, scale, RoundingMode.DOWN)
            .max(BigDecimal.ZERO)
    }

    /**
     * Partial fill accounting rule: update position size strictly from filledQuantity,
     * never from originally requested quantity.
     */
    fun applyPartialFill(position: Position, orderResult: OrderResult): Position {
        return position.copy(
            quantity = orderResult.filledQuantity.max(BigDecimal.ZERO),
            entryPrice = orderResult.avgFillPrice ?: position.entryPrice
        )
    }
}
