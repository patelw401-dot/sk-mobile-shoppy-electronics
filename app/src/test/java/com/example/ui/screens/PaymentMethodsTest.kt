package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class PaymentMethodsTest {
    @Test fun deliveryRequiresBothStoreAndVerifiedCustomerPermission() {
        assertEquals(true, showCashOnDelivery(true, "customer", true))
        assertEquals(false, showCashOnDelivery(false, "customer", true))
        assertEquals(false, showCashOnDelivery(true, "customer", false))
        assertEquals(false, showCashOnDelivery(true, null, true))
        assertEquals(false, showCashOnDelivery(true, "customer", null))
    }

    @Test fun onlyEnabledMethodsCanBeSelected() {
        val cod = "Cash on Delivery"
        val online = "Razorpay Online"
        assertEquals(online, selectedCheckoutMethod(listOf(cod, online), online))
        assertEquals(cod, selectedCheckoutMethod(listOf(cod, online), cod))
        assertEquals(online, selectedCheckoutMethod(listOf(online), cod))
        assertEquals(cod, selectedCheckoutMethod(listOf(cod), online))
        assertEquals("", selectedCheckoutMethod(emptyList(), online))
        assertEquals("", selectedCheckoutMethod(emptyList(), cod))
    }
}
