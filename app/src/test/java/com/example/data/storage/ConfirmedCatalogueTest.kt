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
