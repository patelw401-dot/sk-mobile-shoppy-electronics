package com.example.admin.model

object NetResultAccounting {
    val kinds = listOf("Repair income", "Repair cost", "Uncounted sales income", "Uncounted sales cost",
        "Gateway fee", "Refund loss", "Other income", "Other cost")
    private val income = setOf("Repair income", "Uncounted sales income", "Other income")
    data class Adjustment(val kind: String, val amountPaise: Long, val voided: Boolean = false)
    fun signedTotal(rows: List<Adjustment>): Long = rows.filterNot { it.voided }.fold(0L) { sum, row ->
        require(row.kind in kinds && row.amountPaise in 1..PurchaseProfit.MAX_PAISE)
        Math.addExact(sum, if (row.kind in income) row.amountPaise else -row.amountPaise)
    }
    fun recordedResult(grossPaise: Long, expensesPaise: Long, adjustments: List<Adjustment>): Long {
        require(expensesPaise >= 0)
        return Math.addExact(Math.subtractExact(grossPaise, expensesPaise), signedTotal(adjustments))
    }
}
