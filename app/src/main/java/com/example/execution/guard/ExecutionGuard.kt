package com.example.execution.guard

import com.example.execution.model.OrderRequest
import com.example.execution.model.OrderStatus
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap

/**
 * Enforces Module 3 execution safeguards before any simulated/paper order dispatch:
 * 1. Idempotent clientOrderId duplicate rejection
 * 2. Signal TTL expiration check
 * 3. Pre-trade quote freshness check
 * 4. Positive quantity validation
 */
class ExecutionGuard(
    private val nowWallMs: () -> Long = { System.currentTimeMillis() }
) {
    private val seenOrders = ConcurrentHashMap<String, OrderStatus>()

    /**
     * Returns null if valid and ready to dispatch, or an explicit rejection code string.
     */
    fun preTradeCheck(
        request: OrderRequest,
        latestTickAgeMs: Long,
        maxTickAgeMs: Long = 1_000L
    ): String? {
        if (request.clientOrderId.isBlank()) return "EMPTY_CLIENT_ORDER_ID"

        // Idempotency guard: prevent duplicate submissions on retries
        val priorStatus = seenOrders.putIfAbsent(request.clientOrderId, OrderStatus.PENDING)
        if (priorStatus != null) {
            return "DUPLICATE_CLIENT_ORDER_ID"
        }

        if (nowWallMs() > request.signalExpiresAtWallMs) {
            seenOrders[request.clientOrderId] = OrderStatus.REJECTED
            return "SIGNAL_EXPIRED"
        }

        if (latestTickAgeMs > maxTickAgeMs) {
            seenOrders[request.clientOrderId] = OrderStatus.REJECTED
            return "STALE_QUOTE_${latestTickAgeMs}MS"
        }

        if (request.quantity <= BigDecimal.ZERO) {
            seenOrders[request.clientOrderId] = OrderStatus.REJECTED
            return "INVALID_QUANTITY"
        }

        return null
    }

    fun recordStatus(clientOrderId: String, status: OrderStatus) {
        if (clientOrderId.isNotBlank()) {
            seenOrders[clientOrderId] = status
        }
    }

    fun getStatus(clientOrderId: String): OrderStatus? = seenOrders[clientOrderId]

    fun clearHistory() {
        seenOrders.clear()
    }
}
