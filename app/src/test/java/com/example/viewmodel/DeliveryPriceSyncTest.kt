package com.example.viewmodel

import com.example.admin.model.ShopSettings
import com.example.model.CartItem
import com.example.model.Product
import com.example.model.ProductCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class DeliveryPriceSyncTest {
    private fun item(price: Int) = CartItem(Product(
        id = "test-delivery", name = "Test accessory", brand = "Test",
        category = ProductCategory.ACCESSORIES, price = price, originalPrice = price,
        rating = 0f, reviewCount = 0, description = "", specifications = emptyMap()
    ))

    @Test fun cartUsesCurrentFreeServerPolicyEvenWithLegacyPaidDeliverySettings() {
        val settings = ShopSettings(deliveryCharge = 49, freeDeliveryThreshold = 499)
        val base = ShopUiState(shopInfo = settings)
        assertEquals(0, base.deliveryFee)
        for (price in listOf(1, 100, 498, 499, 799)) {
            val state = base.copy(cartItems = listOf(item(price)))
            assertEquals(0, state.deliveryFee)
            assertEquals(price, state.cartTotal + state.deliveryFee)
        }
        val custom = base.copy(shopInfo = settings.copy(deliveryCharge = 99, freeDeliveryThreshold = 999),
            cartItems = listOf(item(100)))
        assertEquals(100, custom.cartTotal + custom.deliveryFee)
    }
}
