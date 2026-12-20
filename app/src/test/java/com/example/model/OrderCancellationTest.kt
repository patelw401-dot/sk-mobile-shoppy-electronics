package com.example.model

import org.junit.Assert.*
import org.junit.Test

class OrderCancellationTest {
    private val online = ShopOrder(
        orderId = "RZP-123", items = emptyList(), subtotal = 500, discount = 0,
        deliveryFee = 0, totalAmount = 500, customerName = "Test", mobileNumber = "",
        address = "", deliveryOption = "Standard Delivery", paymentMethod = "Razorpay Online",
        orderDate = "", customerUid = "u", paymentGatewayRef = "pay_123", lastUpdated = 10
    )

    @Test fun onlineCancellationEndsAtDispatch() {
        for (status in listOf("Pending", "Order Placed", "Confirmed", "Preparing / Packed"))
            assertTrue(online.copy(status = status).canCustomerCancel)
        for (status in listOf("Shipped", "Shipped / Out for Delivery", "Out for Delivery", "shipped")) {
            val order = online.copy(status = status)
            assertTrue(order.requiresManualReturn)
            assertFalse(order.canCustomerCancel)
        }
        for (status in listOf("Delivered", "Cancelled")) {
            assertFalse(online.copy(status = status).canCustomerCancel)
            assertFalse(online.copy(status = status).requiresManualReturn)
        }
    }

    @Test fun legacyOnlineOrdersAndCod() {
        val cod = online.copy(orderId = "o", paymentMethod = "COD", paymentGatewayRef = "", status = "Shipped")
        assertTrue(cod.canCustomerCancel)
        assertTrue(cod.copy(paymentGatewayRef = "COD-o").canCustomerCancel)
        assertFalse(cod.copy(paymentGatewayRef = "pay_123").canCustomerCancel)
        assertFalse(cod.copy(orderId = "TEST-RZP-123").canCustomerCancel)
        assertFalse(cod.copy(paymentMethod = "Razorpay Online").canCustomerCancel)
    }

    @Test fun openOrderTracksDispatchWithoutMixingCustomersOrOlderSnapshots() {
        val shipped = online.copy(status = "Shipped", lastUpdated = 11)
        assertFalse(online.refreshedFrom(listOf(shipped)).canCustomerCancel)
        assertSame(shipped, shipped.refreshedFrom(listOf(online)))
        assertSame(online, online.refreshedFrom(listOf(shipped.copy(customerUid = "other"))))
        assertSame(online, online.refreshedFrom(listOf(shipped.copy(orderId = "other"))))
    }
}
