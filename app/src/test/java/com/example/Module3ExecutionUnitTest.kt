package com.example

import com.example.execution.adapter.PaperExecutionPort
import com.example.execution.backtest.BacktestRunner
import com.example.execution.guard.ExecutionGuard
import com.example.execution.model.BacktestConfig
import com.example.execution.model.OrderRequest
import com.example.execution.model.OrderResult
import com.example.execution.model.OrderSide
import com.example.execution.model.OrderStatus
import com.example.execution.model.OrderType
import com.example.execution.model.Position
import com.example.execution.risk.RiskManager
import com.example.strategy.model.ClosedCandle
import com.example.strategy.model.SignalDirection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.TimeZone

class Module3ExecutionUnitTest {

    private fun sampleOrder(
        clientOrderId: String = "ord-001",
        side: OrderSide = OrderSide.BUY,
        quantity: BigDecimal = BigDecimal("10.0"),
        limitPrice: BigDecimal? = BigDecimal("100.00"),
        stopLoss: BigDecimal = BigDecimal("98.00"),
        takeProfit: BigDecimal = BigDecimal("104.00"),
        expiresAt: Long = 20_000L,
        createdAt: Long = 10_000L
    ) = OrderRequest(
        clientOrderId = clientOrderId,
        signalId = "sig-1",
        symbol = "EUR/USD",
        side = side,
        type = OrderType.MARKET,
        quantity = quantity,
        limitPrice = limitPrice,
        stopLoss = stopLoss,
        takeProfit = takeProfit,
        signalExpiresAtWallMs = expiresAt,
        createdAtWallMs = createdAt
    )

    @Test
    fun duplicateClientOrderIdIsRejected() {
        val guard = ExecutionGuard(nowWallMs = { 10_500L })
        val req = sampleOrder(clientOrderId = "idem-123")

        val firstCheck = guard.preTradeCheck(req, latestTickAgeMs = 150L)
        assertNull(firstCheck)

        val secondCheck = guard.preTradeCheck(req, latestTickAgeMs = 150L)
        assertEquals("DUPLICATE_CLIENT_ORDER_ID", secondCheck)
    }

    @Test
    fun expiredSignalStaleQuoteAndInvalidQtyAreRejected() {
        val guard = ExecutionGuard(nowWallMs = { 25_000L })

        val expired = sampleOrder(clientOrderId = "exp-1", expiresAt = 20_000L)
        assertEquals("SIGNAL_EXPIRED", guard.preTradeCheck(expired, latestTickAgeMs = 100L))

        val freshGuard = ExecutionGuard(nowWallMs = { 10_500L })
        val stale = sampleOrder(clientOrderId = "stale-1", expiresAt = 20_000L)
        assertEquals("STALE_QUOTE_1450MS", freshGuard.preTradeCheck(stale, latestTickAgeMs = 1450L))

        val zeroQty = sampleOrder(clientOrderId = "qty-0", quantity = BigDecimal.ZERO)
        assertEquals("INVALID_QUANTITY", freshGuard.preTradeCheck(zeroQty, latestTickAgeMs = 100L))
    }

    @Test
    fun positionSizeUsesBigDecimalRoundingDown() {
        val rm = RiskManager(maxDailyLossPct = 0.03)
        // equity = 1000, risk = 1% -> riskCapital = 10.00
        // |entry - sl| = 0.30 -> exact = 33.333333... -> RoundingMode.DOWN = 33.3333
        val qty = rm.calculatePositionSize(
            equity = BigDecimal("1000.00"),
            riskPerTradePct = 0.01,
            entryPrice = BigDecimal("10.00"),
            stopLoss = BigDecimal("9.70"),
            scale = 4
        )
        assertEquals(BigDecimal("33.3333"), qty)

        // Risk distance 0 must safely return ZERO
        val zeroDist = rm.calculatePositionSize(
            equity = BigDecimal("1000.00"),
            riskPerTradePct = 0.01,
            entryPrice = BigDecimal("10.00"),
            stopLoss = BigDecimal("10.00"),
            scale = 4
        )
        assertEquals(BigDecimal.ZERO, zeroDist)
    }

    @Test
    fun partialFillUpdatesPositionStrictlyWithFilledQuantity() {
        val rm = RiskManager()
        val initialPos = Position(
            positionId = "pos-1",
            symbol = "EUR/USD",
            direction = SignalDirection.LONG,
            entryPrice = BigDecimal("1.0800"),
            quantity = BigDecimal("100.0000"),
            stopLoss = BigDecimal("1.0750"),
            takeProfit = BigDecimal("1.0900"),
            openedAtWallMs = 10_000L
        )
        val partialResult = OrderResult(
            clientOrderId = "ord-p1",
            exchangeOrderId = "PAPER-1",
            status = OrderStatus.PARTIALLY_FILLED,
            filledQuantity = BigDecimal("37.5000"),
            avgFillPrice = BigDecimal("1.0802"),
            feePaid = BigDecimal("0.0162"),
            latencyMs = 12L
        )
        val updated = rm.applyPartialFill(initialPos, partialResult)
        assertEquals(BigDecimal("37.5000"), updated.quantity)
        assertEquals(BigDecimal("1.0802"), updated.entryPrice)
    }

    @Test
    fun paperPortAppliesAdverseSlippageAndFees() = runBlocking {
        val guard = ExecutionGuard(nowWallMs = { 10_200L })
        val port = PaperExecutionPort(
            guard = guard,
            slippageBps = 10.0, // 0.10%
            feeBpsPerSide = 5.0, // 0.05%
            nowWallMs = { 10_200L }
        )

        val buyRes = port.submitOrder(
            sampleOrder(
                clientOrderId = "buy-1",
                side = OrderSide.BUY,
                quantity = BigDecimal("10"),
                limitPrice = BigDecimal("100.00")
            )
        )
        assertEquals(OrderStatus.FILLED, buyRes.status)
        assertNotNull(buyRes.avgFillPrice)
        // BUY fills HIGHER than 100.00 -> 100.100000
        assertEquals(0, buyRes.avgFillPrice!!.compareTo(BigDecimal("100.100000")))
        assertTrue(buyRes.feePaid > BigDecimal.ZERO)

        val sellRes = port.submitOrder(
            sampleOrder(
                clientOrderId = "sell-1",
                side = OrderSide.SELL,
                quantity = BigDecimal("10"),
                limitPrice = BigDecimal("100.00")
            )
        )
        assertEquals(OrderStatus.FILLED, sellRes.status)
        // SELL fills LOWER than 100.00 -> 99.900000
        assertEquals(0, sellRes.avgFillPrice!!.compareTo(BigDecimal("99.900000")))
        assertTrue(sellRes.feePaid > BigDecimal.ZERO)

        // Retry same clientOrderId rejected
        val dupRes = port.submitOrder(sampleOrder(clientOrderId = "buy-1", side = OrderSide.BUY))
        assertEquals(OrderStatus.REJECTED, dupRes.status)
        assertEquals("DUPLICATE_CLIENT_ORDER_ID", dupRes.rejectReason)
    }

    @Test
    fun dailyKillSwitchHaltsAndResetsAtUtcMidnight() {
        val rm = RiskManager(maxDailyLossPct = 0.03)
        val day1 = utcEpochMs(2026, Calendar.DECEMBER, 20, 23, 50)
        val day2 = utcEpochMs(2026, Calendar.DECEMBER, 21, 0, 1)

        assertFalse(rm.checkOrResetDailyKillSwitch(BigDecimal("10000.00"), day1))

        // -2% loss -> still allowed
        assertFalse(rm.recordRealizedPnl(BigDecimal("-200.00"), BigDecimal("9800.00"), day1))
        assertFalse(rm.isKillSwitchActive())

        // Another -1% -> total -3% -> kill-switch halts
        assertTrue(rm.recordRealizedPnl(BigDecimal("-100.00"), BigDecimal("9700.00"), day1))
        assertTrue(rm.isKillSwitchActive())

        // Same UTC day stays halted
        assertTrue(rm.checkOrResetDailyKillSwitch(BigDecimal("9700.00"), day1 + 60_000L))

        // Next UTC day (past 00:00 UTC) automatically resets
        assertFalse(rm.checkOrResetDailyKillSwitch(BigDecimal("9700.00"), day2))
        assertFalse(rm.isKillSwitchActive())
        assertEquals(BigDecimal.ZERO, rm.getRealizedDailyPnl())
    }

    @Test
    fun backtestResolvesSameBarAmbiguityConservativelySlFirstAndComputesMaxDrawdown() {
        val baseTime = utcEpochMs(2026, Calendar.DECEMBER, 20, 12, 0)
        val candles = mutableListOf<ClosedCandle>()

        // 16 calm closed candles so ATR-14 is stable and positive (~1.0)
        for (i in 0 until 16) {
            val open = 100.0
            val close = 100.0
            candles.add(
                ClosedCandle(
                    openTimeMs = baseTime + i * 60_000L,
                    closeTimeMs = baseTime + (i + 1) * 60_000L - 1L,
                    open = open,
                    high = 100.5,
                    low = 99.5,
                    close = close,
                    isClosed = true
                )
            )
        }

        // Bar 16: massive engulfing range touching BOTH stop-loss (<98) and take-profit (>105)
        candles.add(
            ClosedCandle(
                openTimeMs = baseTime + 16 * 60_000L,
                closeTimeMs = baseTime + 17 * 60_000L - 1L,
                open = 100.0,
                high = 120.0,
                low = 80.0,
                close = 100.0,
                isClosed = true
            )
        )

        val config = BacktestConfig(
            initialCapital = BigDecimal("10000.00"),
            riskPerTradePct = 0.02, // 2% risk
            feeBpsPerSide = 4.0,
            slippageBps = 2.0,
            maxDailyLossPct = 0.05
        )
        val runner = BacktestRunner(config)

        var emittedOnce = false
        val metrics = runner.run(candles) { history ->
            if (!emittedOnce && history.size == 16) {
                emittedOnce = true
                SignalDirection.LONG
            } else {
                SignalDirection.NEUTRAL
            }
        }

        // Must have exactly 1 trade and it MUST be a LOSS (SL hit first conservatively!)
        assertEquals(1, metrics.totalTrades)
        assertEquals(0, metrics.winningTrades)
        assertEquals(1, metrics.losingTrades)
        assertTrue("Expected negative net PnL on SL-first ambiguity", metrics.netPnl < BigDecimal.ZERO)
        assertTrue("Expected entry+exit fees to be charged", metrics.totalFeesPaid > BigDecimal.ZERO)

        // Exact max drawdown formula: (peakEquity - finalEquity) / peakEquity
        val expectedDd = BigDecimal("10000.00")
            .subtract(metrics.finalEquity)
            .divide(BigDecimal("10000.00"), 6, RoundingMode.HALF_UP)
            .toDouble()
        assertEquals(expectedDd, metrics.maxDrawdownPct, 0.001)
    }

    private fun utcEpochMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
