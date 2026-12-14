package com.example.payment.service

import com.example.payment.model.BankSettlementStatus
import com.example.payment.model.PaymentGatewayOrderSession
import com.example.payment.model.PaymentMethodType
import com.example.payment.model.PaymentOrderRequest
import com.example.payment.model.PaymentStatus
import com.example.payment.model.PaymentVerificationRequest
import com.example.payment.model.PaymentVerificationResult
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline COD preparation only. Online payments remain disabled until an
 * authenticated backend verifies provider signatures and settlement status.
 * No locally supplied signature or payment ID can mark an order as paid.
 */
class SecurePaymentGatewayServiceImpl : PaymentGatewayService {
    private data class PendingCod(val request: PaymentOrderRequest, val session: PaymentGatewayOrderSession)
    private val sessions = ConcurrentHashMap<String, PendingCod>()

    override suspend fun createGatewayOrderSession(request: PaymentOrderRequest): Result<PaymentGatewayOrderSession> {
        if (request.paymentMethodType != PaymentMethodType.CASH_ON_DELIVERY) {
            return Result.failure(UnsupportedOperationException("Online payment is not enabled. Use Cash on Delivery."))
        }
        if (request.amountPaise <= 0 || request.currency != "INR" ||
            request.orderId.isBlank() || request.customerUid.isBlank() || request.idempotencyKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Invalid COD payment request."))
        }
        val session = PaymentGatewayOrderSession(
            gatewayOrderId = "COD-${request.orderId}",
            provider = "OFFLINE_COD",
            amountPaise = request.amountPaise,
            clientKeyId = "",
            idempotencyKey = request.idempotencyKey,
            status = PaymentStatus.PENDING
        )
        val entry = PendingCod(request, session)
        val existing = sessions.putIfAbsent(request.idempotencyKey, entry) ?: entry
        if (existing.request != request) {
            return Result.failure(SecurityException("Payment request does not match the original checkout."))
        }
        return Result.success(existing.session)
    }

    override suspend fun verifyPaymentOnBackend(request: PaymentVerificationRequest): Result<PaymentVerificationResult> {
        val entry = sessions[request.idempotencyKey]
        if (entry == null || entry.request.orderId != request.orderId ||
            entry.session.gatewayOrderId != request.gatewayOrderId) {
            return Result.failure(SecurityException("Payment cannot be verified without a trusted backend."))
        }
        return Result.success(pending(request.orderId))
    }

    override suspend fun fetchPaymentStatus(orderId: String): Result<PaymentVerificationResult> =
        Result.success(pending(orderId))

    private fun pending(orderId: String) = PaymentVerificationResult(
        isVerified = false,
        orderId = orderId,
        paymentStatus = PaymentStatus.PENDING,
        bankSettlementStatus = BankSettlementStatus.UNSETTLED,
        message = "Payment has not been verified. COD collection must be recorded by authorized store staff."
    )
}
