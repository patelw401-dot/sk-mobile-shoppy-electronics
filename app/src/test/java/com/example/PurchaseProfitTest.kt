package com.example

import com.example.admin.model.PurchaseProfit
import com.example.model.ShopOrder
import org.junit.Assert.*
import org.junit.Test

class PurchaseProfitTest {
    private val order = ShopOrder("o", emptyList(), 1000, 100, 50, 950, "Test", "", "",
        deliveryOption = "Home", paymentMethod = "Cash on Delivery", orderDate = "Today",
        status = "Delivered", transactionStatus = "Paid", paymentCollectedAt = 123L, paymentCollectedBy = "owner")
    @Test fun decimalsExactAndInvalidRejected() {
        assertEquals(12345L, PurchaseProfit.parsePaise("123.45"))
        assertNull(PurchaseProfit.parsePaise("-1"))
        assertNull(PurchaseProfit.parsePaise("2.123"))
    }
    @Test fun grossProfitExcludesDeliveryAndUsesRecordedCost() {
        val s = PurchaseProfit.summarize(listOf(order), mapOf("o" to 60000L))
        assertEquals(90000L,s.salesPaise)
        assertEquals(30000L,s.grossPaise)
        assertEquals(1,s.recorded)
    }
    @Test fun missingAndCancelledAreNotInvented() {
        val s = PurchaseProfit.summarize(listOf(order,order.copy(orderId="c",status="Cancelled")),emptyMap())
        assertEquals(0,s.recorded)
        assertEquals(1,s.missing)
        assertEquals(0L,s.grossPaise)
    }
}
