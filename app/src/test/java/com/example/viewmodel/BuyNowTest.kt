package com.example.viewmodel

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.service.DataService
import com.example.data.service.LocalDataService
import com.example.model.CartItem
import com.example.model.HomeSection
import com.example.model.HomeSectionSetting
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.ui.screens.HomeFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class BuyNowTest {
    @get:Rule val compose = createComposeRule()

    private class CartStore(initial: List<CartItem> = emptyList()) : DataService by LocalDataService.getInstance() {
        var saved = initial
        var writes = 0
        override suspend fun getCart() = saved
        override suspend fun saveCart(items: List<CartItem>): Result<Unit> {
            saved = items
            writes++
            return Result.success(Unit)
        }
    }

    private val first = Product(id = "one", name = "Box", brand = "SK", category = ProductCategory.ACCESSORIES,
        price = 1399, originalPrice = 1499, rating = 4f, reviewCount = 0,
        description = "", specifications = emptyMap(), stock = 5)
    private val second = first.copy(id = "two", price = 999)

    @Test fun tappingCartThenBuyOnHomeKeepsOneUnit() {
        val store = CartStore()
        val vm = ShopViewModel(store)
        val card = first.copy(price = 99)
        compose.setContent {
            HomeFeed(
                sections = listOf(HomeSectionSetting(HomeSection.UNDER_499) to listOf(card)),
                onOpen = {}, onCart = { vm.addToCart(it) }, onBuy = vm::buyNow, onSeeAll = {}
            ) {}
        }
        compose.onNodeWithTag("home_cart_one").performClick()
        compose.onNodeWithTag("home_buy_one").performClick()
        compose.runOnIdle {
            assertEquals(AppScreen.CHECKOUT, vm.uiState.value.currentScreen)
            assertEquals(99, vm.uiState.value.cartTotal)
            assertEquals(listOf(CartItem(card)), vm.uiState.value.cartItems)
            assertEquals(vm.uiState.value.cartItems, store.saved)
            assertEquals(1, store.writes)
        }
    }

    @Test fun repeatedBuyAndReturningFromCheckoutOnlyAddAMissingProductOnce() {
        val store = CartStore()
        val vm = ShopViewModel(store)
        vm.buyNow(first)
        vm.buyNow(first)
        assertEquals(listOf(AppScreen.HOME, AppScreen.CHECKOUT), vm.uiState.value.screenStack)
        assertTrue(vm.navigateBack())
        vm.buyNow(first)
        assertEquals(1, vm.uiState.value.cartItemCount)
        assertEquals(1399, vm.uiState.value.cartTotal)
        assertEquals(listOf(CartItem(first)), store.saved)
        assertEquals(1, store.writes)
    }

    @Test fun restoredQuantityColorAndOtherProductsSurviveBuyingTheSameId() {
        val cart = listOf(CartItem(first, 3, "Blue"), CartItem(second))
        val store = CartStore(cart)
        val vm = ShopViewModel(store)
        vm.buyNow(first.copy(name = "Updated catalogue title"))
        assertEquals(AppScreen.CHECKOUT, vm.uiState.value.currentScreen)
        assertEquals(cart, vm.uiState.value.cartItems)
        assertEquals(5196, vm.uiState.value.cartTotal)
        assertEquals(0, store.writes)
        assertEquals(cart, store.saved)
    }

    @Test fun twoProductsStayAt2398UntilAnExplicitQuantityChange() {
        val store = CartStore()
        val vm = ShopViewModel(store)
        vm.addToCart(first)
        vm.buyNow(second)
        vm.buyNow(second)
        vm.buyNow(first)
        assertEquals(listOf(CartItem(first), CartItem(second)), store.saved)
        assertEquals(2398, vm.uiState.value.cartTotal)
        vm.addToCart(second)
        vm.buyNow(second)
        assertEquals(3397, vm.uiState.value.cartTotal)
        assertEquals(listOf(1, 2), store.saved.map { it.quantity })
        vm.updateCartQuantity(second.id, -1)
        vm.buyNow(second)
        assertEquals(2398, vm.uiState.value.cartTotal)
        assertEquals(4, store.writes)
    }

    @Test fun blockedPhoneSalesStillCannotEnterCheckout() {
        val store = CartStore()
        val vm = ShopViewModel(store)
        vm.buyNow(first.copy(category = ProductCategory.MOBILE_PHONES))
        vm.buyNow(first.copy(category = ProductCategory.OLD_PHONES))
        assertEquals(AppScreen.HOME, vm.uiState.value.currentScreen)
        assertTrue(vm.uiState.value.cartItems.isEmpty())
        assertEquals(0, store.writes)
    }
}
