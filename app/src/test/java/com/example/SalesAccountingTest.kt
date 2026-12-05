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
}
