package com.example
import com.example.admin.model.SalesAccounting
import com.example.model.ShopOrder
import org.junit.Assert.*
import org.junit.Test

class SalesAccountingTest {
    private val now = 1796486400000L
    private val order = ShopOrder("o", emptyList(), 100, 0, 0, 100, "Test", "", "",
        deliveryOption = "Pickup", paymentMethod = "Cash on Delivery", orderDate = "Today",
        status = "Delivered", recordedCreatedAt = now - 1000)
    @Test fun deliveredDoesNotMeanPaid() {
        assertEquals("Pending", order.paymentStatus)
        assertEquals(0L, SalesAccounting.received(listOf(order)))
        assertEquals(100L, SalesAccounting.outstanding(listOf(order)))
        assertTrue(SalesAccounting.canRecord(order))
    }
    @Test fun legacyPaidAndCancelledExcluded() {
        val legacy = order.copy(transactionStatus = "Paid")
        val paid = legacy.copy(paymentCollectedAt = now, paymentCollectedBy = "owner")
        assertEquals(100L, SalesAccounting.received(listOf(legacy, paid, paid.copy(status = "Cancelled"))))
        assertEquals("Unverified", SalesAccounting.paymentLabel(legacy))
    }
    @Test fun receiptDateAndOrderDateDiffer() {
        val paid = order.copy(recordedCreatedAt = now - 40L * 86400000, transactionStatus = "Paid",
            paymentCollectedAt = now, paymentCollectedBy = "owner")
        val report = SalesAccounting.report(listOf(paid), emptyList(), emptyList(), "Today", now)
        assertEquals(100L, report.received)
        assertEquals(0, report.orders)
        assertEquals(100L, SalesAccounting.dailyReceipts(listOf(paid), now).last().second)
    }
    @Test fun gatewayCapturesAreSeparateFromCashAndBankDeposits() {
        val online = order.copy(orderId = "RZP-order", paymentMethod = "Razorpay Online",
            paymentGatewayRef = "pay_Abc123", paymentCollectedBy = "Razorpay",
            paymentCollectedAt = now, transactionStatus = "Paid", paidAmountPaise = 10000L)
        assertTrue(SalesAccounting.isVerifiedCapture(online))
        assertTrue(SalesAccounting.isReceived(online))
        assertEquals(0L, SalesAccounting.cashReceived(listOf(online)))
        assertEquals(100L, SalesAccounting.received(listOf(online)))
        assertFalse(SalesAccounting.isReceived(online.copy(paidAmountPaise = 1)))
        assertFalse(SalesAccounting.isVerifiedCapture(online.copy(isTestPayment = true)))
        val refunded = online.copy(status = "Cancelled", transactionStatus = "Refunded",
            refundState = "processed", refundAmountPaise = 10000L)
        assertFalse(SalesAccounting.isReceived(refunded))
        val totals = SalesAccounting.gatewayTotals(listOf(refunded, refunded), "All Time", now)
        assertEquals(10000L, totals.capturedPaise)
        assertEquals(10000L, totals.refundedPaise)
        assertEquals(0L, totals.unresolvedPaise)
        assertEquals(10000L, SalesAccounting.gatewayTotals(listOf(online.copy(status = "Cancelled", transactionStatus = "Refund Required")), "All Time", now).unresolvedPaise)
    }
}
