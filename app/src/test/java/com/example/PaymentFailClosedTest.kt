package com.example

import com.example.payment.model.*
import com.example.payment.service.SecurePaymentGatewayServiceImpl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PaymentFailClosedTest {
    private fun request(method: PaymentMethodType = PaymentMethodType.CASH_ON_DELIVERY) =
        PaymentOrderRequest("order-1", 99900, customerUid = "user-1", customerName = "Test",
            customerEmail = "", customerPhone = "", paymentMethodType = method, idempotencyKey = "key-1")

    @Test fun onlineMethodsCannotCreateMockSessions() = runBlocking {
        val service = SecurePaymentGatewayServiceImpl()
        for (method in listOf(PaymentMethodType.UPI, PaymentMethodType.CARD, PaymentMethodType.NET_BANKING)) {
            assertTrue(service.createGatewayOrderSession(request(method)).isFailure)
        }
    }

    @Test fun arbitrarySignatureAndFakeCodCannotVerifyPayment() = runBlocking {
        val service = SecurePaymentGatewayServiceImpl()
        assertTrue(service.verifyPaymentOnBackend(PaymentVerificationRequest("order-1", "gateway", "payment",
            "nonempty-signature", "key-1")).isFailure)
        assertTrue(service.verifyPaymentOnBackend(PaymentVerificationRequest("order-1", "COD-order-1", "",
            "", "key-1")).isFailure)
    }

    @Test fun codNeverBecomesPaidAndIdempotencyIsBoundToRequest() = runBlocking {
        val service = SecurePaymentGatewayServiceImpl()
        val req = request()
        val session = service.createGatewayOrderSession(req).getOrThrow()
        assertEquals(session, service.createGatewayOrderSession(req).getOrThrow())
        assertTrue(service.createGatewayOrderSession(req.copy(amountPaise = 1)).isFailure)
        val verified = service.verifyPaymentOnBackend(PaymentVerificationRequest(req.orderId,
            session.gatewayOrderId, "", "", req.idempotencyKey)).getOrThrow()
        assertFalse(verified.isVerified)
        assertEquals(PaymentStatus.PENDING, verified.paymentStatus)
        assertEquals(BankSettlementStatus.UNSETTLED, verified.bankSettlementStatus)
        assertEquals(PaymentStatus.PENDING, service.fetchPaymentStatus(req.orderId).getOrThrow().paymentStatus)
    }
}
