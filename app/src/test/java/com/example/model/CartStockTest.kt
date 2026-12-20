package com.example.model

import org.junit.Assert.*
import org.junit.Test

class CartStockTest {
    private val p = Product(id = "box", name = "Box", brand = "SK", category = ProductCategory.ACCESSORIES,
        price = 1399, originalPrice = 1499, rating = 4f, reviewCount = 0,
        description = "", specifications = emptyMap(), stock = 2)
    private val q = p.copy(id = "other", price = 999)
    private fun stock(cart: List<CartItem> = emptyList(), products: List<Product> = listOf(p, q)) =
        CartStock(cart, products)

    @Test fun repeatedAddsAndPlusStopExactlyAtStock() {
        var items = emptyList<CartItem>()
        repeat(20) { items = stock(items).add(p.id, 1, false).items }
        assertEquals(listOf(CartItem(p, 2)), items)
        val limit = stock(items)
        assertFalse(limit.status(p.id).canIncrease)
        assertTrue(limit.canCheckout)
        assertSame(items, limit.adjust(p.id, 1).items)
        assertNotNull(limit.adjust(p.id, 1).error)
        assertNull(limit.add(p.id, 1, true).error)
        assertSame(items, limit.add(p.id, 1, true).items)
    }

    @Test fun refusesOversizedInputWithoutPartiallyAddingIt() {
        val items = listOf(CartItem(p))
        for (units in listOf(0, -1, 2, 100, Int.MAX_VALUE)) {
            val result = stock(items).add(p.id, units, false)
            assertNotNull(result.error)
            assertSame(items, result.items)
        }
        assertNotNull(stock().add(p.id, 3, true).error)
        assertNotNull(stock(items).adjust(p.id, Int.MAX_VALUE).error)
    }

    @Test fun authoritativeCatalogueRejectsMissingInactiveOrUnavailableProducts() {
        val old = listOf(CartItem(p))
        for (product in listOf(p.copy(inStock = false), p.copy(stock = 0), p.copy(stock = -1),
            p.copy(active = false), p.copy(price = 0), p.copy(category = ProductCategory.OLD_PHONES), q)) {
            val inventory = stock(old, listOf(product))
            assertFalse(inventory.canCheckout)
            assertNotNull(inventory.add(p.id, 1, true).error)
            assertNotNull(inventory.adjust(p.id, 1).error)
            assertTrue(inventory.adjust(p.id, -1).items.isEmpty())
            assertTrue(stock(products = listOf(product)).add(p.id, 1, false).items.isEmpty())
        }
    }

    @Test fun stockDropDoesNotSilentlyEditTheCartAndRestockEnablesPlus() {
        val items = listOf(CartItem(p.copy(stock = 8), 4, "Blue"), CartItem(q))
        val limited = stock(items)
        assertFalse(limited.canCheckout)
        assertNotNull(limited.add(q.id, 1, true).error)
        val reduced = limited.adjust(p.id, -1).items
        assertEquals(4, items.first().quantity)
        assertFalse(stock(reduced).canCheckout)
        val ready = stock(reduced).adjust(p.id, -1).items
        assertEquals("Blue", ready.first().selectedColor)
        assertEquals(items.last(), ready.last())
        assertTrue(stock(ready).canCheckout)
        assertFalse(stock(ready).status(p.id).canIncrease)
        assertTrue(stock(ready, listOf(p.copy(stock = 3), q)).status(p.id).canIncrease)
    }

    @Test fun restoredRowsShareOneLimitEvenWithDifferentColours() {
        val items = listOf(CartItem(p, 1, "Blue"), CartItem(p, 1, "Grey"))
        assertFalse(stock(items).status(p.id).canIncrease)
        assertSame(items, stock(items).adjust(p.id, 1).items)
        assertEquals(listOf(items[1]), stock(items).adjust(p.id, -1).items)
        assertFalse(stock(items, listOf(p.copy(stock = 1))).canCheckout)
    }

    @Test fun honoursServerLimitAndRejectsMalformedSavedQuantities() {
        val many = listOf(p.copy(stock = 150))
        val full = stock(products = many).add(p.id, 99, false).items
        assertEquals(99, full.single().quantity)
        assertTrue(stock(full, many).canCheckout)
        assertNotNull(stock(full, many).adjust(p.id, 1).error)
        assertFalse(stock(listOf(CartItem(p, 0))).canCheckout)
        assertFalse(stock(listOf(CartItem(p, Int.MAX_VALUE), CartItem(p, 2))).canCheckout)
        assertFalse(stock().canCheckout)
    }

    @Test fun twoProductsStillTotal2398AndBuyDoesNotDuplicate() {
        val items = stock(listOf(CartItem(p))).add(q.id, 1, true).items
        val result = stock(items).add(p.id, 1, true)
        assertNull(result.error)
        assertSame(items, result.items)
        assertEquals(2398, result.items.sumOf { it.quantity * it.product.price })
    }
}
