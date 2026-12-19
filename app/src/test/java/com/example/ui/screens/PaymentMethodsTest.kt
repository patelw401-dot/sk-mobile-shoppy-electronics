package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class PaymentMethodsTest {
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
