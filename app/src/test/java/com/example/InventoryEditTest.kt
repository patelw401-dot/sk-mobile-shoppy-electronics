package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class InventoryEditTest {
    private val product = Product("p", "Charger", "Brand", ProductCategory.ACCESSORIES,
        price = 100, originalPrice = 100, rating = 0f, reviewCount = 0, description = "",
        specifications = emptyMap(), stock = 10)

    @Test fun metadataEditDoesNotOverwriteReservedStock() {
        val current = product.copy(stock = 8)
        val saved = InventoryEdit.resolve(current, product.copy(price = 120), product)
        assertEquals(8, saved.stock)
        assertEquals(120, saved.price)
    }

    @Test fun staleStockEditIsRejected() {
        assertTrue(runCatching { InventoryEdit.resolve(product.copy(stock = 8), product.copy(stock = 15), product) }.isFailure)
    }

    @Test fun activationAndStockAreIndependent() {
        val inactive = InventoryEdit.resolve(product, product.copy(active = false), product)
        assertFalse(inactive.inStock)
        assertEquals(10, inactive.stock)
        val empty = product.copy(stock = 0, inStock = false)
        val restocked = InventoryEdit.resolve(empty, empty.copy(stock = 5), empty)
        assertTrue(restocked.inStock)
        val off = inactive.copy(stock = 0)
        assertFalse(InventoryEdit.resolve(off, off.copy(stock = 5), off).inStock)
    }
}
