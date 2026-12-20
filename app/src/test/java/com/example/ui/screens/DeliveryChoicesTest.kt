package com.example.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class DeliveryChoicesTest {
    private fun choices(home: Boolean, pickup: Boolean) =
        deliveryChoices(home, pickup, "SK", "Udgir")

    @Test fun allSwitchCombinations() {
        val standard = "Standard Free Delivery in Udgir"
        val express = "Express 2-Hour Delivery in Udgir"
        val pickup = "Store Pickup at SK"
        assertEquals(listOf(standard, express, pickup), choices(true, true).map { it.first })
        assertEquals(listOf(standard, express), choices(true, false).map { it.first })
        assertEquals(listOf(pickup), choices(false, true).map { it.first })
        assertEquals(0, choices(false, false).size)
    }

    @Test fun changedSettingsNeverSilentlySwitchFulfillment() {
        for ((label, _) in choices(true, true)) {
            assertEquals(label, selectedDelivery(choices(true, true), label))
            val wasPickup = label.startsWith("Store Pickup")
            assertEquals("", selectedDelivery(choices(wasPickup, !wasPickup), label))
            assertEquals("", selectedDelivery(choices(false, false), label))
        }
    }
}
