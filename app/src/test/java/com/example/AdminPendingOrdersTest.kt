package com.example

import com.example.admin.viewmodel.AdminUiState
import com.example.model.ShopOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class AdminPendingOrdersTest {
    private fun order(status: String) = ShopOrder(
        orderId = status, items = emptyList(), subtotal = 0, discount = 0, deliveryFee = 0,
        totalAmount = 0, customerName = "Test", mobileNumber = "", address = "",
        deliveryOption = "Delivery", paymentMethod = "COD", orderDate = "", status = status
    )

    @Test fun allOpenOrderStagesCountAsPending() {
        val open = listOf("Pending", "Order Placed", "Confirmed", "Order Confirmed",
            "Processing", "Preparing / Packed", "Shipped", "Shipped / Out for Delivery")
        val closed = listOf("Delivered", "Cancelled")
        val state = AdminUiState(orders = (open + closed).map(::order))
        assertEquals(10, state.totalOrdersCount)
        assertEquals(8, state.pendingOrdersCount)
    }
}
