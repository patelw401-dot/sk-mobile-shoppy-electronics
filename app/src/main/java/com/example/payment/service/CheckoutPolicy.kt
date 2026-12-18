package com.example.payment.service

internal enum class CheckoutAction { RESUME, START_NEW, BLOCK, SHOW_STATUS }

/** Only a verified response for the checkout still on screen may open Razorpay. */
internal fun recoveredCheckoutAction(
    status: String,
    expectedPaise: Long,
    recoveredPaise: Long,
    currency: String,
    checkoutMatched: Boolean,
    canStartNew: Boolean,
    stillCurrent: Boolean
): CheckoutAction = when (status) {
    "ready" -> if (stillCurrent && checkoutMatched && !canStartNew && currency == "INR" &&
        expectedPaise in 100L..Int.MAX_VALUE.toLong() && recoveredPaise == expectedPaise
    ) CheckoutAction.RESUME else CheckoutAction.BLOCK
    "superseded" -> if (stillCurrent && canStartNew && !checkoutMatched &&
        expectedPaise in 100L..Int.MAX_VALUE.toLong()
    ) CheckoutAction.START_NEW else CheckoutAction.SHOW_STATUS
    else -> CheckoutAction.SHOW_STATUS
}
