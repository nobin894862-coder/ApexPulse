package com.example.execution.adapter

import com.example.execution.guard.ExecutionGuard
import com.example.execution.model.ExecutionMode
import com.example.execution.model.OrderExecutionPort
import com.example.execution.model.OrderRequest
import com.example.execution.model.OrderResult
import com.example.execution.model.OrderSide
import com.example.execution.model.OrderStatus
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/**
 * Local-only PAPER adapter implementing OrderExecutionPort.
 * Never connects to any live broker or taps Quotex Buy/Sell buttons.
 */
class PaperExecutionPort(
    private val guard: ExecutionGuard = ExecutionGuard(),
    private val slippageBps: Double = 2.0,
    private val feeBpsPerSide: Double = 4.0,
    private val nowWallMs: () -> Long = { System.currentTimeMillis() }
) : OrderExecutionPort {

    override val mode: ExecutionMode = ExecutionMode.PAPER

    override suspend fun submitOrder(request: OrderRequest): OrderResult {
        val startMs = nowWallMs()
        val tickAgeMs = (startMs - request.createdAtWallMs).coerceAtLeast(0L)

        val rejection = guard.preTradeCheck(request, latestTickAgeMs = tickAgeMs)
        if (rejection != null) {
            return OrderResult(
                clientOrderId = request.clientOrderId,
                exchangeOrderId = null,
                status = OrderStatus.REJECTED,
                filledQuantity = BigDecimal.ZERO,
                avgFillPrice = null,
                feePaid = BigDecimal.ZERO,
                latencyMs = (nowWallMs() - startMs).coerceAtLeast(0L),
                rejectReason = rejection
            )
        }

        // Bounded execution timeout (never blindly retry timed-out orders)
        val result = withTimeoutOrNull(3_000L) {
            val basePrice = request.limitPrice ?: request.stopLoss.add(request.takeProfit)
                .divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP)
            val slippage = BigDecimal.valueOf(slippageBps / 10_000.0)
            val fillPrice = when (request.side) {
                OrderSide.BUY -> basePrice.multiply(BigDecimal.ONE.add(slippage))
                OrderSide.SELL -> basePrice.multiply(BigDecimal.ONE.subtract(slippage))
            }.setScale(6, RoundingMode.HALF_UP)

            val fee = fillPrice.multiply(request.quantity)
                .multiply(BigDecimal.valueOf(feeBpsPerSide / 10_000.0))
                .setScale(6, RoundingMode.HALF_UP)

            guard.recordStatus(request.clientOrderId, OrderStatus.FILLED)
            OrderResult(
                clientOrderId = request.clientOrderId,
                exchangeOrderId = "PAPER-${UUID.randomUUID().toString().take(8)}",
                status = OrderStatus.FILLED,
                filledQuantity = request.quantity,
                avgFillPrice = fillPrice,
                feePaid = fee,
                latencyMs = (nowWallMs() - startMs).coerceAtLeast(1L)
            )
        }

        return result ?: run {
            guard.recordStatus(request.clientOrderId, OrderStatus.TIMED_OUT)
            OrderResult(
                clientOrderId = request.clientOrderId,
                exchangeOrderId = null,
                status = OrderStatus.TIMED_OUT,
                filledQuantity = BigDecimal.ZERO,
                avgFillPrice = null,
                feePaid = BigDecimal.ZERO,
                latencyMs = 3_000L,
                rejectReason = "EXECUTION_TIMEOUT_RECONCILE_REQUIRED"
            )
        }
    }

    override suspend fun cancelOrder(clientOrderId: String): Boolean {
        val current = guard.getStatus(clientOrderId) ?: return false
        return if (current == OrderStatus.PENDING || current == OrderStatus.SUBMITTED) {
            guard.recordStatus(clientOrderId, OrderStatus.CANCELLED)
            true
        } else {
            false
        }
    }
}
