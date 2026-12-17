package com.example

import com.example.admin.model.CustomerAnalytics
import com.example.admin.model.CustomerRecord
import org.junit.Assert.*
import org.junit.Test

class CustomerAnalyticsTest {
    private val now = 1800000000000L
    private val day = 86400000L
    private fun customer(login: Long = 0L, created: Long = 0L, orders: Int = 0) =
        CustomerRecord("c", "Customer", "", "", orders, 0, 0, "Unknown",
            createdAt = created, lastLoginAt = login)

    @Test fun activeRequiresRecordedLoginWithin30Days() {
        assertTrue(CustomerAnalytics.active(customer(login = now - 30 * day), now))
        assertFalse(CustomerAnalytics.active(customer(login = now - 30 * day - 1), now))
        assertFalse(CustomerAnalytics.active(customer(), now))
        assertFalse(CustomerAnalytics.active(customer(login = now + 1), now))
    }

    @Test fun recentAndRepeatRequireRelevantRecords() {
        assertTrue(CustomerAnalytics.newlyRegistered(customer(created = now - day), now))
        assertFalse(CustomerAnalytics.newlyRegistered(customer(), now))
        assertFalse(CustomerAnalytics.newlyRegistered(customer(created = now + 1), now))
        assertFalse(CustomerAnalytics.repeatBuyer(customer(orders = 1)))
        assertTrue(CustomerAnalytics.repeatBuyer(customer(orders = 2)))
    }
}
