package com.example.admin.model

import com.example.model.ShopOrder
import com.example.model.RepairBooking
import com.example.model.SellRequest
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import java.text.SimpleDateFormat
import java.text.NumberFormat

object SalesAccounting {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    fun money(amount: Long): String = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
        .apply { maximumFractionDigits = 0 }.format(amount)
    fun isGateway(order: ShopOrder) = order.paymentGatewayRef.isNotBlank() || order.paymentMethod.contains("Razorpay", true)
    fun isVerifiedCapture(order: ShopOrder): Boolean =
        !order.isTestPayment && !order.orderId.startsWith("TEST-RZP-") && !order.paymentMethod.contains("(TEST)", true) &&
        order.paymentGatewayRef.matches(Regex("pay_[A-Za-z0-9]+")) &&
        order.paymentCollectedBy == "Razorpay" && (order.paymentCollectedAt ?: 0L) > 0 &&
        order.totalAmount > 0 && order.paidAmountPaise == order.totalAmount.toLong() * 100
    fun isReceived(order: ShopOrder): Boolean =
        order.isDelivered && !order.isCancelled && order.transactionStatus.equals("Paid", true) &&
            (order.paymentCollectedAt ?: 0L) > 0L && order.paymentCollectedBy.isNotBlank() && order.totalAmount > 0 &&
            !order.isTestPayment && (!isGateway(order) || (isVerifiedCapture(order) && order.refundState.isBlank()))
    fun isCashReceipt(order: ShopOrder) = !isGateway(order) && isReceived(order)
    data class GatewayTotals(val capturedPaise: Long, val refundedPaise: Long, val unresolvedPaise: Long)
    fun gatewayTotals(orders: List<ShopOrder>, filter: String, now: Long = System.currentTimeMillis()): GatewayTotals {
        val start = when(filter) { "Today" -> dayStart(now,0); "7 Days" -> dayStart(now,6); "30 Days" -> dayStart(now,29); else -> 0L }
        val verified = orders.filter { isVerifiedCapture(it) && (it.paymentCollectedAt ?: 0L) in start..now }.distinctBy { it.paymentGatewayRef }
        val refunded = verified.filter { it.refundState == "processed" && it.refundAmountPaise == it.paidAmountPaise }
        val unresolved = verified.filter { it !in refunded && (it.isCancelled || it.refundState.isNotBlank() || it.transactionStatus != "Paid") }
        return GatewayTotals(verified.sumOf { it.paidAmountPaise ?: 0L }, refunded.sumOf { it.refundAmountPaise ?: 0L }, unresolved.sumOf { it.paidAmountPaise ?: 0L })
    }
    private fun legacyPaid(order: ShopOrder) = order.transactionStatus.equals("Paid", true) ||
        order.transactionStatus.equals("Successful", true)
    private fun pending(order: ShopOrder) = order.transactionStatus.isBlank() || order.transactionStatus.equals("Pending", true)
    fun canRecord(order: ShopOrder) = order.isDelivered && !order.isCancelled && order.totalAmount > 0 &&
        !isGateway(order) && !isReceived(order) && (pending(order) || order.transactionStatus.equals("Paid", true)) &&
        (order.paymentMethod.contains("Cash", true) || order.paymentMethod.contains("COD", true) || order.paymentMethod.contains("on Delivery", true))
    fun paymentLabel(order: ShopOrder): String = when {
        order.isCancelled -> "Cancelled"
        isReceived(order) -> "Paid"
        legacyPaid(order) -> "Unverified"
        pending(order) -> "Pending"
        else -> order.transactionStatus
    }
    fun received(orders: List<ShopOrder>): Long = orders.filter(::isReceived).distinctBy { it.orderId }.sumOf { it.totalAmount.toLong() }
    fun cashReceived(orders: List<ShopOrder>): Long = orders.filter(::isCashReceipt).distinctBy { it.orderId }.sumOf { it.totalAmount.toLong() }
    fun outstanding(orders: List<ShopOrder>): Long = orders.filter { it.isDelivered && !it.isCancelled && pending(it) }.sumOf { it.totalAmount.toLong().coerceAtLeast(0L) }
    private fun dayStart(now: Long, daysAgo: Int): Long = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -daysAgo)
    }.timeInMillis
    fun receiptOrders(orders: List<ShopOrder>, filter: String, now: Long = System.currentTimeMillis()): List<ShopOrder> {
        val start = when(filter) { "Today" -> dayStart(now,0); "7 Days" -> dayStart(now,6); "30 Days" -> dayStart(now,29); else -> null }
        return orders.filter { isReceived(it) && (start == null || (it.paymentCollectedAt ?: 0L) in start..now) }
    }
    data class Report(val received: Long, val delivered: Long, val outstanding: Long, val unverified: Long,
        val cancelled: Long, val orders: Int, val repairs: Int, val trades: Int, val undated: Int)
    fun report(orders: List<ShopOrder>, repairs: List<RepairBooking>, trades: List<SellRequest>,
               filter: String, now: Long = System.currentTimeMillis()): Report {
        val start = when(filter) { "Today" -> dayStart(now,0); "7 Days" -> dayStart(now,6); "30 Days" -> dayStart(now,29); else -> null }
        fun within(time: Long?) = start == null || (time != null && time in start..now)
        val placed = orders.filter { within(it.recordedCreatedAt) }
        val delivered = placed.filter { it.isDelivered && !it.isCancelled }
        return Report(cashReceived(orders.filter { within(it.paymentCollectedAt) }),
            delivered.sumOf { it.totalAmount.toLong().coerceAtLeast(0L) }, outstanding(placed),
            delivered.filter { !isReceived(it) && legacyPaid(it) }.sumOf { it.totalAmount.toLong().coerceAtLeast(0L) },
            placed.filter { it.isCancelled }.sumOf { it.totalAmount.toLong().coerceAtLeast(0L) },
            placed.size, repairs.count { it.status.equals("Delivered", true) && within(it.bookingTimestamp) },
            trades.count { (it.status == "Purchased" || it.status == "Accepted") && within(it.timestamp) },
            orders.count { it.recordedCreatedAt == null })
    }
    fun dailyReceipts(orders: List<ShopOrder>, now: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
        val fmt = SimpleDateFormat("EEE", Locale.ENGLISH).apply { timeZone = zone }
        return (6 downTo 0).map { ago ->
            val start = dayStart(now, ago)
            val end = if (ago == 0) now else dayStart(now, ago - 1) - 1
            fmt.format(java.util.Date(start)) to received(orders.filter { (it.paymentCollectedAt ?: 0L) in start..end })
        }
    }
}
