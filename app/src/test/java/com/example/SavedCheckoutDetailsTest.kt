package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.storage.CheckoutDetails
import com.example.data.storage.SavedCheckoutDetails
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SavedCheckoutDetailsTest {
    @Test fun savesAcrossInstancesAndIsolatesAccounts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SavedCheckoutDetails(context)
        val first = CheckoutDetails("Test Customer", "1234567890", "Test Street", "Udgir", "Maharashtra", "413517")
        assertTrue(store.save("customer-a", first))
        assertEquals(first, SavedCheckoutDetails(context).load("customer-a"))
        assertNull(store.load("customer-b"))
        assertNull(store.load(null))
        assertFalse(store.save(null, first))
        assertFalse(store.save("customer-a", first.copy(phone = "")))
        assertFalse(store.save("customer-a", first.copy(pinCode = "123")))
        assertEquals(first, store.load("customer-a"))
        val updated = first.copy(address = "New Test Street")
        assertTrue(store.save("customer-a", updated))
        assertEquals(updated, store.load("customer-a"))
        assertTrue(store.remove("customer-a"))
        assertNull(store.load("customer-a"))
    }
}
