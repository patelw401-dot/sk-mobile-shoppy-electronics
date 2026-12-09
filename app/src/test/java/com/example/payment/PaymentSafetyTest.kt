package com.example.payment

import com.example.payment.model.BankSettlementStatus
import com.example.payment.model.PaymentMethodType
import com.example.payment.model.PaymentOrderRequest
import com.example.payment.model.PaymentStatus
import com.example.payment.model.PaymentVerificationRequest
import com.example.payment.service.SecurePaymentGatewayServiceImpl
import com.example.model.ShopOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentSafetyTest {
    @Test
    fun deliveryOrOnlineMethodAloneNeverImpliesPaid() {
        val order = ShopOrder(
            orderId = "order", items = emptyList(), subtotal = 100, discount = 0,
            deliveryFee = 0, totalAmount = 100, customerName = "Test",
            mobileNumber = "", address = "", deliveryOption = "Delivery",
            paymentMethod = "Cash on Delivery", orderDate = "", status = "Delivered"
        )
        assertEquals("Pending", order.paymentStatus)
        assertEquals("Pending", order.copy(paymentMethod = "UPI", status = "Order Placed").paymentStatus)
        assertEquals("Paid", order.copy(transactionStatus = "Paid").paymentStatus)
    }

    @Test
    fun paidStatusIsNotConfusedWithBankSettlement() {
        assertEquals(PaymentStatus.SUCCESSFUL, PaymentStatus.fromString("Paid"))
        assertEquals(PaymentStatus.SUCCESSFUL, PaymentStatus.fromString("paid"))
        assertEquals(BankSettlementStatus.UNSETTLED, BankSettlementStatus.fromString("Paid"))
        assertEquals(PaymentStatus.PENDING, PaymentStatus.fromString("unknown"))
    }

    @Test
    fun placeholderCannotCreateOnlinePaymentOrPretendToVerifySignature() = runBlocking {
        val service = SecurePaymentGatewayServiceImpl()
        val order = PaymentOrderRequest(
            orderId = "order", amountPaise = 100, customerUid = "user",
            customerName = "Test", customerEmail = "test@example.invalid", customerPhone = "0000000000",
            paymentMethodType = PaymentMethodType.UPI, idempotencyKey = "attempt"
        )
        assertTrue(service.createGatewayOrderSession(order).isFailure)
        assertTrue(service.verifyPaymentOnBackend(PaymentVerificationRequest(
            orderId = "order", gatewayOrderId = "gateway", gatewayPaymentId = "payment",
            gatewaySignature = "any-nonempty-signature", idempotencyKey = "attempt"
        )).isFailure)
        val status = service.fetchPaymentStatus("order").getOrThrow()
        assertTrue(!status.isVerified)
        assertEquals(PaymentStatus.PENDING, status.paymentStatus)
        assertEquals(BankSettlementStatus.UNSETTLED, status.bankSettlementStatus)
    }

    @Test
    fun codSessionAndUntrustedCallbackStayPending() = runBlocking {
        val service = SecurePaymentGatewayServiceImpl()
        val order = PaymentOrderRequest(
            orderId = "order", amountPaise = 100, customerUid = "user",
            customerName = "Test", customerEmail = "test@example.invalid", customerPhone = "0000000000",
            paymentMethodType = PaymentMethodType.CASH_ON_DELIVERY, idempotencyKey = "attempt"
        )
        val session = service.createGatewayOrderSession(order).getOrThrow()
        assertEquals(PaymentStatus.PENDING, session.status)
        val response = service.verifyPaymentOnBackend(PaymentVerificationRequest(
            orderId = "order", gatewayOrderId = session.gatewayOrderId, gatewayPaymentId = "fake",
            gatewaySignature = "fake", idempotencyKey = "attempt"
        )).getOrThrow()
        assertTrue(!response.isVerified)
        assertEquals(PaymentStatus.PENDING, response.paymentStatus)
        assertEquals(BankSettlementStatus.UNSETTLED, response.bankSettlementStatus)
    }
}
