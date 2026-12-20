package com.example.execution.model

import com.example.strategy.model.SignalDirection
import java.math.BigDecimal

enum class OrderSide { BUY, SELL }
enum class OrderType { MARKET, LIMIT }
enum class ExecutionMode { BACKTEST, PAPER, LIVE }

enum class OrderStatus {
    PENDING,
    SUBMITTED,
    PARTIALLY_FILLED,
    FILLED,
    REJECTED,
    CANCELLED,
    TIMED_OUT
}

data class OrderRequest(
    val clientOrderId: String,
    val signalId: String,
    val symbol: String,
    val side: OrderSide,
    val type: OrderType,
    val quantity: BigDecimal,
    val limitPrice: BigDecimal? = null,
    val stopLoss: BigDecimal,
    val takeProfit: BigDecimal,
    val signalExpiresAtWallMs: Long,
    val createdAtWallMs: Long
)

data class OrderResult(
    val clientOrderId: String,
    val exchangeOrderId: String?,
    val status: OrderStatus,
    val filledQuantity: BigDecimal,
    val avgFillPrice: BigDecimal?,
    val feePaid: BigDecimal,
    val latencyMs: Long,
    val rejectReason: String? = null
)

data class Position(
    val positionId: String,
    val symbol: String,
    val direction: SignalDirection,
    val entryPrice: BigDecimal,
    val quantity: BigDecimal,
    val stopLoss: BigDecimal,
    val takeProfit: BigDecimal,
    val openedAtWallMs: Long,
    val realizedPnl: BigDecimal = BigDecimal.ZERO
)

data class BacktestConfig(
    val initialCapital: BigDecimal = BigDecimal("10000.00"),
    val riskPerTradePct: Double = 0.01,
    val feeBpsPerSide: Double = 4.0,
    val slippageBps: Double = 2.0,
    val maxDailyLossPct: Double = 0.03
)

data class BacktestMetrics(
    val totalTrades: Int,
    val winningTrades: Int,
    val losingTrades: Int,
    val winRate: Double,
    val profitFactor: Double,
    val maxDrawdownPct: Double,
    val netPnl: BigDecimal,
    val finalEquity: BigDecimal,
    val totalFeesPaid: BigDecimal = BigDecimal.ZERO,
    val haltedDaysByKillSwitch: Int = 0,
    val equityCurve: List<Double> = emptyList()
)

interface OrderExecutionPort {
    val mode: ExecutionMode
    suspend fun submitOrder(request: OrderRequest): OrderResult
    suspend fun cancelOrder(clientOrderId: String): Boolean
}
