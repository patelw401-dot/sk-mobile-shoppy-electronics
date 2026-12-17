package com.example.admin.backup

/** Recovery policy: never replay historical orders, payments, stock or identity records.
 * A separate reviewed recovery operation is required for any database write.
 */
object BackupRecoveryPlan {
    private val protectedCollections = setOf(
        "orders", "repairBookings", "customers", "productCosts", "orderCosts", "shopExpenses",
        "oldPhoneRequests", "notifications", "settings", "repair_services", "reviews", "reels"
    )

    data class Plan(val catalogRecords: Int, val protectedRecords: Int, val total: Int)

    fun from(summary: BackupSummary): Plan {
        require(summary.collections.values.all { it >= 0 })
        require(summary.collections.values.sumOf { it.toLong() } == summary.documentCount.toLong())
        require(summary.collections.keys.all { it == "products" || it == "categories" || it in protectedCollections })
        val catalog = (summary.collections["products"] ?: 0) + (summary.collections["categories"] ?: 0)
        return Plan(catalog, summary.documentCount - catalog, summary.documentCount)
    }
}
