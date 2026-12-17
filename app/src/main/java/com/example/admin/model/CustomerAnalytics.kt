package com.example.admin.model

object CustomerAnalytics {
    private const val WINDOW = 30L * 24 * 60 * 60 * 1000
    fun active(customer: CustomerRecord, now: Long): Boolean =
        customer.lastLoginAt > 0L && customer.lastLoginAt in (now - WINDOW)..now

    fun newlyRegistered(customer: CustomerRecord, now: Long): Boolean =
        customer.createdAt > 0L && customer.createdAt in (now - WINDOW)..now

    fun repeatBuyer(customer: CustomerRecord): Boolean = customer.totalOrders >= 2
}
