package com.example

import com.example.model.HomeSection
import com.example.model.HomeSectionConfig
import com.example.model.Product
import com.example.model.ProductCategory
import org.junit.Assert.*
import org.junit.Test

class HomeSectionTest {
    private fun product(id: String, price: Int, original: Int = price, active: Boolean = true, stock: Int = 5, created: Long = 1L): Product =
        Product(id = id, name = id, brand = "Test", category = ProductCategory.CHARGERS, price = price,
            originalPrice = original, rating = 4f, reviewCount = 0, description = "", specifications = emptyMap(),
            active = active, stock = stock, createdAt = created)

    @Test fun shelvesUseRealPricesAndAvailability() {
        val list = listOf(product("a", 299, 499), product("b", 499), product("c", 999), product("d", 100, active = false), product("e", 50, stock = 0))
        assertEquals(listOf("a"), HomeSection.DEALS.select(list, emptyList(), emptyList()).map { it.id })
        assertEquals(listOf("a"), HomeSection.UNDER_499.select(list, emptyList(), emptyList()).map { it.id })
        assertEquals(listOf("a", "b"), HomeSection.UNDER_999.select(list, emptyList(), emptyList()).map { it.id })
    }

    @Test fun rankedAndRecentSectionsPreserveOrder() {
        val list = listOf(product("a", 100), product("b", 200, created = 2L))
        assertEquals(listOf("b", "a"), HomeSection.BEST_SELLERS.select(list, emptyList(), listOf("b", "a")).map { it.id })
        assertEquals(listOf("a", "b"), HomeSection.RECENTLY_VIEWED.select(list, listOf("a", "b", "a"), emptyList()).map { it.id })
        assertEquals(listOf("b", "a"), HomeSection.NEW_ARRIVALS.select(list, emptyList(), emptyList()).map { it.id })
        assertTrue(HomeSectionConfig().sections.all { it.limit == 6 })
    }
}
