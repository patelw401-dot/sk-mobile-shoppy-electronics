package com.example.payment.service

import org.junit.Assert.assertEquals
import org.junit.Test

class CheckoutPolicyTest {
    private fun decision(
        status: String = "ready", amount: Long = 239800, matched: Boolean = true,
        allowNew: Boolean = false, current: Boolean = true, currency: String = "INR"
    ) = recoveredCheckoutAction(status, 239800, amount, currency, matched, allowNew, current)

    @Test fun neverUseOldAmountAsExpectedAmount() {
        assertEquals(CheckoutAction.BLOCK, decision(amount = 79900))
        assertEquals(CheckoutAction.BLOCK, decision(amount = 79900, matched = false))
        assertEquals(CheckoutAction.RESUME, decision())
    }

    @Test fun requireCurrentAndVerifiedCartEvenAtTheSamePrice() {
        assertEquals(CheckoutAction.BLOCK, decision(matched = false))
        assertEquals(CheckoutAction.BLOCK, decision(current = false))
        assertEquals(CheckoutAction.BLOCK, decision(currency = "USD"))
        assertEquals(CheckoutAction.BLOCK, decision(allowNew = true))
    }

    @Test fun onlyAnExplicitlyReplacedUnusedCheckoutCanRestart() {
        assertEquals(CheckoutAction.START_NEW, decision("superseded", matched = false, allowNew = true))
        assertEquals(CheckoutAction.SHOW_STATUS, decision("superseded", matched = false))
        assertEquals(CheckoutAction.SHOW_STATUS, decision("superseded", matched = false, allowNew = true, current = false))
        for (status in listOf("payment_pending", "creating", "captured_pending_fulfillment",
            "fulfilled", "refund_processed", "abandoned", "unknown")) {
            assertEquals(CheckoutAction.SHOW_STATUS, decision(status, matched = false, allowNew = true))
        }
    }
}
