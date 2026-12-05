package com.example.admin.model

import com.example.model.ShopOrder
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

/** Private cost ledger; all values in paise to avoid rounding purchase costs. */
object PurchaseProfit {
    const val MAX_PAISE = 214748364700L
    fun parsePaise(input: String): Long? = runCatching {
        val raw = input.trim()
        require(raw.matches(Regex("[0-9]+(\\.[0-9]{1,2})?")))
        BigDecimal(raw).movePointRight(2).longValueExact().also { require(it in 0..MAX_PAISE) }
    }.getOrNull()
    fun input(paise: Long): String = BigDecimal.valueOf(paise, 2).stripTrailingZeros().toPlainString()
    fun money(paise: Long): String = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
        .format(BigDecimal.valueOf(paise, 2))
    fun suggestedCost(order: ShopOrder, unitCosts: Map<String, Long>): Long? {
        if (order.items.isEmpty()) return null
        return runCatching {
            order.items.fold(0L) { sum, item ->
                require(item.quantity > 0)
                val cost = unitCosts[item.product.id] ?: error("Cost missing")
                Math.addExact(sum, Math.multiplyExact(cost, item.quantity.toLong()))
            }.also { require(it in 0..MAX_PAISE) }
        }.getOrNull()
    }
    data class Summary(val salesPaise: Long, val costPaise: Long, val grossPaise: Long,
        val recorded: Int, val missing: Int)
    fun summarize(orders: List<ShopOrder>, costs: Map<String, Long>): Summary {
        val paid = orders.filter(SalesAccounting::isReceived).distinctBy { it.orderId }
        val known = paid.filter { costs[it.orderId]?.let { cost -> cost in 0..MAX_PAISE } == true }
        val sales = known.sumOf { (it.totalAmount.toLong() - it.deliveryFee.toLong()).coerceAtLeast(0L) * 100L }
        val cost = known.sumOf { costs.getValue(it.orderId) }
        return Summary(sales, cost, sales - cost, known.size, paid.size - known.size)
    }
}
