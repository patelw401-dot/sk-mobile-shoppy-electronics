package com.example.data.storage

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.model.Product
import com.example.model.ProductCategory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ConfirmedCatalogueTest {
    @Test fun codRetrySurvivesRestartAndIsScopedToCustomerAndCart() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = java.util.UUID.randomUUID().toString()
        val order = com.example.model.ShopOrder("first", emptyList(), 100, 0, 0, 100, "Test", "1234567890",
            "Address", deliveryOption = "Pickup", paymentMethod = "Cash on Delivery", orderDate = "Today",
            customerUid = "u", couponCode = "SAVE")
        assertEquals("first", LocalStorageManager(context).reserveOrderAttempt(scope, order))
        val restarted = LocalStorageManager(context)
        val retry = order.copy(orderId = "next", totalAmount = 105)
        assertEquals("first", restarted.reserveOrderAttempt(scope, retry))
        assertEquals("next", restarted.reserveOrderAttempt(scope, retry.copy(customerUid = "other")))
        assertEquals("next", restarted.reserveOrderAttempt(scope, retry.copy(address = "Elsewhere")))
        assertTrue(restarted.savePendingOrderConfirmation("u", order))
        val confirmed = restarted.loadPendingOrderConfirmation("u")!!
        assertEquals("SAVE", confirmed.couponCode)
        restarted.releaseOrderAttempt(scope, confirmed)
        assertEquals("next", restarted.reserveOrderAttempt(scope, retry))
    }

    @Test fun confirmedCatalogueSurvivesRestartAndPreservesFields() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = "test_" + java.util.UUID.randomUUID().toString()
        val product = Product(id = "p1", name = "Cable", brand = "Brand",
            category = ProductCategory.DATA_CABLES, categorySlug = "data-cables",
            price = 100, originalPrice = 200, rating = 4.0f, reviewCount = 3,
            description = "USB cable", specifications = mapOf("Length" to "1 m"),
            inStock = false, stock = 0, stockStatus = "Inactive",
            active = false, isFeatured = true, featured = true, createdAt = 123L,
            imageUrl = "https://example.com/image.jpg", images = listOf("https://example.com/image.jpg"),
            spinImages = listOf("https://example.com/spin.jpg"))
        val storage = LocalStorageManager(context)
        assertNull(storage.loadConfirmedCatalogue(scope))
        assertTrue(storage.saveConfirmedCatalogue(scope, listOf(product), 1234L))
        val restored = LocalStorageManager(context).loadConfirmedCatalogue(scope)!!
        assertEquals(1234L, restored.syncedAt)
        assertEquals(product, restored.products.single())
        assertNull(storage.loadConfirmedCatalogue(scope + "_other"))
        assertTrue(storage.saveConfirmedCatalogue(scope, emptyList(), 1235L))
        val empty = LocalStorageManager(context).loadConfirmedCatalogue(scope)!!
        assertEquals(1235L, empty.syncedAt)
        assertTrue(empty.products.isEmpty())
    }
}
