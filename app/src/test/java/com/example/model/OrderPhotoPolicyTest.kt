package com.example.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrderPhotoPolicyTest {
    private val inline = "data:image/jpeg;base64," + "A".repeat(32544)
    private val url = "https://example.com/photo.jpg?token=a%2Fb"
    private fun product(id: String, photo: String) = Product(
        id = id, name = "Cable", brand = "Test", category = ProductCategory.DATA_CABLES,
        price = 100, originalPrice = 100, rating = 0f, reviewCount = 0,
        description = "", specifications = emptyMap(), imageUrl = photo
    )

    @Test fun fullPhotosRemainAndTruncatedLegacyPhotosAreRejected() {
        assertEquals(inline, usableOrderPhoto(inline))
        assertEquals(url, usableOrderPhoto(url))
        assertEquals("", usableOrderPhoto(inline.take(2000)))
        assertEquals("", usableOrderPhoto("data:image/jpeg;base64,AAA"))
        assertEquals("", usableOrderPhoto("javascript:bad"))
        assertEquals(inline, orderProductPhoto(product("p", inline.take(2000)).copy(images = listOf(inline))))
    }

    @Test fun catalogLookupUsesExactIdAndNeverSubstitutesAnotherSameNamedProduct() {
        val correct = product("p", inline)
        val wrong = product("other", url)
        assertEquals(correct, findOrderCatalogProduct("p", "Cable", listOf(wrong, correct)))
        assertNull(findOrderCatalogProduct("deleted", "Cable", listOf(wrong, correct)))
        assertNull(findOrderCatalogProduct("", "Cable", listOf(wrong, correct)))
        assertEquals(correct, findOrderCatalogProduct("PROD-GEN", "Cable", listOf(correct)))
    }
}
