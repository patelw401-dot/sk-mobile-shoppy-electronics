package com.example.viewmodel

import android.content.Context
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.storage.CheckoutDetails
import com.example.data.storage.SavedCheckoutDetails
import com.example.data.storage.LocalStorageManager
import com.example.model.CartItem
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.model.RepairBooking
import com.example.model.ShopOrder
import com.example.ui.screens.CheckoutScreen
import com.example.ui.screens.RepairBookingScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class CustomerSessionTest {
    @get:Rule val compose = createComposeRule()

    private val first = ShopUiState().forCustomer("account-A").copy(
        userName = "First customer", userPhone = "1234567890", userAddress = "First address",
        customerEmail = "first@example.invalid", userCity = "Latur", userPin = "413512"
    )

    private val charger = Product(id = "vivo", name = "Vivo", brand = "SK",
        category = ProductCategory.CHARGERS, price = 799, originalPrice = 1099,
        rating = 4f, reviewCount = 0, description = "", specifications = emptyMap(), stock = 5)
    private val items = listOf(CartItem(charger), CartItem(charger.copy(id = "melbon", price = 1399)))

    @Test fun switchingCustomerClearsItemsCountAndTotalImmediately() {
        val a = first.copy(cartItems = items)
        assertEquals(2198, a.cartTotal)
        assertSame(a, a.forCustomer("account-A"))
        for (next in listOf(a.forCustomer(null), a.forCustomer("account-B"), a.forCustomer(null).forCustomer("account-B"))) {
            assertTrue(next.cartItems.isEmpty())
            assertEquals(0, next.cartItemCount)
            assertEquals(0, next.cartTotal)
        }
    }

    @Test fun persistedCartAndCacheBelongToOneUidAndIgnoreOldSharedData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = LocalStorageManager(context)
        val prefs = context.getSharedPreferences("sk_mobile_prefs", Context.MODE_PRIVATE)
        assertTrue(storage.saveCart(items, "A"))
        val old = prefs.getString("cart_v2_uid:A", null)
        assertNotNull(old)
        prefs.edit().putString("key_cart", old).apply()
        assertTrue(storage.loadCart("B").isEmpty())
        assertTrue(storage.loadCart(null).isEmpty())
        assertTrue(storage.saveCart(listOf(CartItem(charger, 3)), "B"))
        val reopened = LocalStorageManager(context)
        assertEquals(listOf("vivo", "melbon"), reopened.loadCart("A").map { it.product.id })
        assertEquals(3, reopened.loadCart("B").single().quantity)
        assertTrue(reopened.clearCart("A"))
        assertEquals(3, reopened.loadCart("B").single().quantity)
        assertTrue(reopened.loadCart("A").isEmpty())
    }

    @Test fun switchingOrSigningOutDropsContactDetailsAndOldConfirmations() {
        val order = ShopOrder(
            orderId = "o", items = emptyList(), subtotal = 99, discount = 0, deliveryFee = 0,
            totalAmount = 99, customerName = first.userName, mobileNumber = first.userPhone,
            address = first.userAddress, deliveryOption = "Pickup", paymentMethod = "Cash on Delivery",
            orderDate = "Today", customerUid = "account-A"
        )
        val repair = RepairBooking("r", first.userName, first.userPhone, "Phone", "Model", "Screen",
            true, first.userAddress, "Today", customerUid = "account-A")
        val state = first.copy(
            selectedOrder = order, lastConfirmedOrder = order, lastConfirmedBooking = repair,
            activeRepairBookings = listOf(repair), customerOrders = listOf(order), pastOrders = listOf(order),
            isSubmittingOrder = true, isSubmittingRepair = true, codPreviousTotal = 99
        )
        assertSame(state, state.forCustomer("account-A"))
        assertTrue(state.ownsOrder(order))
        val guest = state.forCustomer(null)
        for (next in listOf(guest, guest.forCustomer("account-B"), state.forCustomer("account-B"))) {
            assertNotEquals(state.customerSession, next.customerSession)
            assertEquals("", next.userAddress)
            assertEquals("", next.userPhone)
            assertEquals("Guest Customer", next.userName)
            assertEquals("Udgir", next.userCity)
            assertEquals("413517", next.userPin)
            assertNull(next.customerEmail)
            assertNull(next.selectedOrder)
            assertNull(next.lastConfirmedOrder)
            assertNull(next.lastConfirmedBooking)
            assertNull(next.codPreviousTotal)
            assertTrue(next.customerOrders.isEmpty() && next.pastOrders.isEmpty() && next.activeRepairBookings.isEmpty())
            assertFalse(next.isSubmittingOrder || next.isSubmittingRepair)
            assertFalse(next.ownsOrder(order))
            assertFalse(next.ownsOrder(order.copy(customerUid = "")))
        }
        val anonymous = repair.copy(bookingId = "guest", customerUid = "")
        val stale = listOf(anonymous, repair)
        assertTrue(guest.withRepairHistory(stale).activeRepairBookings.isEmpty())
        val second = first.forCustomer("account-B")
        assertTrue(second.withRepairHistory(stale).activeRepairBookings.isEmpty())
        assertEquals(listOf(repair), first.withRepairHistory(stale).activeRepairBookings)
        val local = guest.copy(activeRepairBookings = listOf(anonymous))
        assertSame(local, local.withRepairHistory(stale))
        assertNotEquals(first.customerSession, guest.forCustomer("account-A").customerSession)
    }

    private fun field(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode()
        .config[SemanticsProperties.EditableText].text

    @Test fun sharedDeviceRestoresOnlyTheReturningCustomersSavedAddress() {
        val store = SavedCheckoutDetails(ApplicationProvider.getApplicationContext<Context>())
        val details = CheckoutDetails(first.userName, first.userPhone, "Private saved street", "Latur", "Maharashtra", "413512")
        assertTrue(store.save(first.customerUid, details))
        val active = mutableStateOf(first)
        compose.setContent {
            val state = active.value
            key(state.customerSession) {
                CheckoutScreen(
                    cartItems = emptyList(), subtotal = 0, total = 0, totalSavings = 0, deliveryFee = 0,
                    defaultName = state.userName, defaultPhone = state.userPhone, defaultAddress = state.userAddress,
                    isCustomerAuthenticated = state.isCustomerAuthenticated, customerUid = state.customerUid,
                    checkCod = { true }, onPlaceOrder = { _, _, _, _, _, _, _, _, _ -> }, onBack = {}
                )
            }
        }
        compose.onNodeWithText(details.address).assertExists()
        compose.runOnIdle { active.value = first.forCustomer(null) }
        compose.onNodeWithText(details.address).assertDoesNotExist()
        assertEquals("", field("checkout_address_input"))
        assertEquals("", field("checkout_phone_input"))
        compose.runOnIdle { active.value = active.value.forCustomer("account-B") }
        assertEquals("", field("checkout_address_input"))
        compose.onNodeWithTag("checkout_address_input").performTextReplacement("B draft")
        assertEquals("B draft", field("checkout_address_input"))
        compose.runOnIdle { active.value = active.value.forCustomer("account-A") }
        compose.onNodeWithText(details.address).assertExists()
        compose.onNodeWithText("B draft").assertDoesNotExist()
        assertEquals(details, store.load(first.customerUid))
        assertNull(store.load("account-B"))
        store.remove(first.customerUid)
    }

    @Test fun openRepairFormDoesNotKeepThePreviousCustomersInput() {
        val active = mutableStateOf(first)
        compose.setContent {
            val state = active.value
            key(state.customerSession) {
                RepairBookingScreen(
                    initialBrand = "Apple", initialProblem = "Display Replacement",
                    defaultName = state.userName, defaultPhone = state.userPhone, defaultAddress = state.userAddress,
                    activeBookings = emptyList(), lastConfirmedBooking = null,
                    onSubmitBooking = { _, _, _, _, _, _, _, _, _ -> }, onDismissConfirmDialog = {}, onBack = {}
                )
            }
        }
        compose.onNodeWithTag("repair_customer_name").performTextReplacement("Unsaved name")
        assertEquals("Unsaved name", field("repair_customer_name"))
        assertEquals(first.userPhone, field("repair_mobile_number"))
        compose.runOnIdle { active.value = first.forCustomer("account-B").copy(userName = "Second customer") }
        assertEquals("Second customer", field("repair_customer_name"))
        assertEquals("", field("repair_mobile_number"))
    }
}
