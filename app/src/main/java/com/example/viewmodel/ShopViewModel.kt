package com.example.viewmodel

import android.app.Activity
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.admin.model.CategoryRecord
import com.example.admin.model.ShopSettings
import com.example.auth.CustomerAuthService
import com.example.data.firebase.FirebaseConfig
import com.example.data.service.DataService
import com.example.data.service.DataServiceLocator
import com.example.data.service.LocalDataService
import com.example.data.service.OrderConfirmationException
import com.example.data.service.CheckoutChangedException
import com.example.model.AppNotification
import com.example.model.CartItem
import com.example.model.CartStock
import com.example.model.CartEdit
import com.example.model.CustomerReview
import com.example.model.MockData
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.model.ReelItem
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.model.SellRequest
import com.example.model.ShopOrder
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AppScreen {
    HOME,
    PRODUCTS,
    REELS,
    PRODUCT_DETAIL,
    CART,
    CHECKOUT,
    ORDER_SUCCESS,
    MY_ORDERS,
    ORDER_DETAIL,
    REPAIR_BOOKING,
    OLD_PHONE_BUY,
    SELL_OLD_PHONE,
    NOTIFICATIONS,
    CONTACT,
    ADMIN_LOGIN,
    ADMIN_DASHBOARD
}

enum class SortOption(val label: String) {
    RECOMMENDED("Recommended"),
    PRICE_LOW_HIGH("Price: Low to High"),
    PRICE_HIGH_LOW("Price: High to Low"),
    HIGHEST_RATED("Highest Rated"),
    NEWEST("Newest")
}

data class ShopUiState(
    val currentScreen: AppScreen = AppScreen.HOME,
    val screenStack: List<AppScreen> = listOf(AppScreen.HOME),
    val products: List<Product> = emptyList(),
    val catalogueLoading: Boolean = true,
    val catalogueError: String? = null,
    val repairServices: List<RepairService> = MockData.repairServices,
    val shopInfo: ShopSettings = ShopSettings(),
    val reviews: List<CustomerReview> = MockData.customerReviews,
    val cartItems: List<CartItem> = emptyList(),
    val selectedProduct: Product? = null,
    val selectedCategory: ProductCategory = ProductCategory.ALL,
    val selectedCategorySlug: String = "all",
    val activeCategories: List<CategoryRecord> = emptyList(),
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.RECOMMENDED,
    val preselectedRepairProblem: String = "Display Replacement",
    val preselectedRepairBrand: String = "Apple",
    val activeRepairBookings: List<RepairBooking> = emptyList(),
    val activeSellRequests: List<SellRequest> = emptyList(),
    val pastOrders: List<ShopOrder> = emptyList(),
    val customerOrders: List<ShopOrder> = emptyList(),
    val selectedOrder: ShopOrder? = null,
    val isOrdersLoading: Boolean = false,
    val ordersErrorMessage: String? = null,
    val lastConfirmedBooking: RepairBooking? = null,
    val lastConfirmedSellRequest: SellRequest? = null,
    val lastConfirmedOrder: ShopOrder? = null,
    val toastMessage: String? = null,
    val isLoginSheetVisible: Boolean = false,
    val isMobileMenuOpen: Boolean = false,
    val isLoading: Boolean = false,
    val isCustomerAuthenticated: Boolean = false,
    val customerUid: String? = null,
    val customerSession: Long = 0,
    val customerEmail: String? = null,
    val customerPhone: String? = null,
    val customerPhotoUrl: String? = null,
    val isGoogleLinked: Boolean = false,
    val isPhoneLinked: Boolean = false,
    val isEmailLinked: Boolean = false,
    val isSendingOtp: Boolean = false,
    val isVerifyingOtp: Boolean = false,
    val phoneVerificationId: String? = null,
    val resendToken: PhoneAuthProvider.ForceResendingToken? = null,
    val otpSentPhoneNumber: String? = null,
    val customerAuthError: String? = null,
    val isSubmittingOrder: Boolean = false,
    val codPreviousTotal: Int? = null,
    val isSubmittingRepair: Boolean = false,
    val isSubmittingSell: Boolean = false,
    val userName: String = "Guest Customer",
    val userPhone: String = "",
    val userAddress: String = "",
    val userCity: String = "Udgir",
    val userState: String = "Maharashtra",
    val userPin: String = "413517",
    val notifications: List<AppNotification> = emptyList(),
    val notificationsLoading: Boolean = false,
    val notificationsError: String? = null,
    val notificationsBusy: Boolean = false,
    val reels: List<ReelItem> = MockData.defaultReels,
    val currentReelIndex: Int = 0,
    val isReelMuted: Boolean = false,
    val recentProductIds: List<String> = emptyList(),
    val homeSectionTitle: String? = null,
    val homeSectionProductIds: List<String>? = null
) {
    val unreadNotificationCount: Int
        get() = notifications.count { !it.isRead }

    val cartStockReady: Boolean
        get() = CartStock(cartItems, products).canCheckout

    val cartItemCount: Int
        get() = cartItems.sumOf { it.quantity }

    val cartSubtotal: Int
        get() = cartItems.sumOf { it.product.originalPrice * it.quantity }

    val cartTotal: Int
        get() = cartItems.sumOf { it.product.price * it.quantity }

    val cartTotalSavings: Int
        get() = cartSubtotal - cartTotal

    val detailOrder: ShopOrder?
        get() = (selectedOrder ?: lastConfirmedOrder)?.refreshedFrom(customerOrders)

    val deliveryFee: Int
        get() = 0 // Match the current COD and Razorpay server pricing; paid delivery is not enabled.

    // Search query matching across name, category, and brand
    val filteredProducts: List<Product>
        get() {
            var list = if (ProductCategory.canonicalSlug(selectedCategorySlug) == "all") {
                products
            } else {
                products.filter { it.categoryMatches(selectedCategorySlug) }
            }

            if (searchQuery.isNotBlank()) {
                val q = searchQuery.trim().lowercase()
                list = list.filter {
                    it.name.lowercase().contains(q) ||
                    it.brand.lowercase().contains(q) ||
                    it.category.displayName.lowercase().contains(q) ||
                    it.category.name.lowercase().contains(q) ||
                    it.categorySlug.lowercase().contains(q) ||
                    it.sku.lowercase().contains(q) ||
                    it.description.lowercase().contains(q) ||
                    it.specifications.keys.any { k -> k.lowercase().contains(q) } ||
                    it.specifications.values.any { v -> v.lowercase().contains(q) }
                }
            }

            return when (sortOption) {
                SortOption.RECOMMENDED -> list.sortedByDescending { it.reviewCount }
                SortOption.PRICE_LOW_HIGH -> list.sortedBy { it.price }
                SortOption.PRICE_HIGH_LOW -> list.sortedByDescending { it.price }
                SortOption.HIGHEST_RATED -> list.sortedByDescending { it.rating }
                SortOption.NEWEST -> list.sortedByDescending { it.releaseOrder }
            }
        }
}

// Reset personal data atomically, including on a direct account switch. The catalogue is shared,
// but the previous cart must disappear before the new account can render.
internal fun ShopUiState.forCustomer(uid: String?): ShopUiState {
    if (uid == customerUid && isCustomerAuthenticated == (uid != null)) return this
    return copy(
        cartItems = emptyList(), customerSession = customerSession + 1, customerUid = uid, isCustomerAuthenticated = uid != null,
        customerEmail = null, customerPhone = null, customerPhotoUrl = null,
        isGoogleLinked = false, isPhoneLinked = false, isEmailLinked = false,
        phoneVerificationId = null, resendToken = null, otpSentPhoneNumber = null,
        isSendingOtp = false, isVerifyingOtp = false, customerAuthError = null,
        userName = "Guest Customer", userPhone = "", userAddress = "",
        userCity = "Udgir", userState = "Maharashtra", userPin = "413517",
        codPreviousTotal = null, isSubmittingOrder = false, isSubmittingRepair = false, isSubmittingSell = false,
        pastOrders = emptyList(), customerOrders = emptyList(), selectedOrder = null,
        isOrdersLoading = false, ordersErrorMessage = null, lastConfirmedOrder = null,
        activeRepairBookings = emptyList(), lastConfirmedBooking = null,
        activeSellRequests = emptyList(), lastConfirmedSellRequest = null,
        notifications = emptyList(), notificationsBusy = false, notificationsError = null, notificationsLoading = false,
        recentProductIds = emptyList(), homeSectionTitle = null, homeSectionProductIds = null, toastMessage = null
    )
}

internal fun ShopUiState.ownsOrder(order: ShopOrder): Boolean =
    isCustomerAuthenticated && !customerUid.isNullOrBlank() && order.customerUid == customerUid

internal fun ShopUiState.withRepairHistory(repairs: List<RepairBooking>): ShopUiState {
    // A guest may have just received a local confirmation. Never restore
    // anonymous bookings from device history or overwrite this session's result.
    val owner = customerUid?.takeIf { isCustomerAuthenticated && it.isNotBlank() } ?: return this
    return copy(activeRepairBookings = repairs.filter { it.customerUid == owner })
}

class ShopViewModel(
    private val dataService: DataService = DataServiceLocator.getDataService()
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShopUiState())
    val uiState: StateFlow<ShopUiState> = _uiState.asStateFlow()

    private var catalogueJob: kotlinx.coroutines.Job? = null

    suspend fun customerCodAllowed(uid: String): Boolean = dataService.customerCodAllowed(uid)

    private fun restoreCart(start: ShopUiState) {
        viewModelScope.launch {
            val saved = try {
                dataService.getCart(start.customerUid)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            _uiState.update { current ->
                if (current.customerSession == start.customerSession &&
                    current.customerUid == start.customerUid && current.cartItems === start.cartItems)
                    current.copy(cartItems = saved) else current
            }
        }
    }

    suspend fun verifyCheckoutCart() {
        val initial = _uiState.value
        val verified = dataService.verifyCheckoutCart(initial.cartItems)
        _uiState.update {
            check(it.customerSession == initial.customerSession && it.cartItems == initial.cartItems) {
                "Cart changed. Retry checkout."
            }
            it.copy(cartItems = verified)
        }
        dataService.saveCart(verified, initial.customerUid)
    }

    fun refreshCatalogue(retry: Boolean = true) {
        if (catalogueJob?.isActive == true) return
        catalogueJob = viewModelScope.launch {
            _uiState.update { it.copy(catalogueLoading = true) }
            try {
                val loaded = kotlinx.coroutines.withTimeoutOrNull(30_000L) {
                    if (retry) dataService.retryCatalogue() else dataService.getProducts()
                }
                if (loaded == null && _uiState.value.products.isEmpty()) {
                    _uiState.update { it.copy(catalogueError = "Catalogue sync timed out. Check connection and retry.") }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                Log.w("ShopViewModel", "Catalogue refresh failed", e)
                _uiState.update { it.copy(catalogueError = "Unable to load products. Retry catalogue sync.") }
            } finally {
                _uiState.update { it.copy(catalogueLoading = false) }
            }
        }
    }

    private var notifsJob: kotlinx.coroutines.Job? = null
    private var customerOrdersJob: kotlinx.coroutines.Job? = null
    private val notifiedTransitions = mutableSetOf<String>()

    private var notificationSession = 0L
    private var notificationsUid: String? = null
    private var ordersUid: String? = null
    private var customerAuthRegistration: Pair<FirebaseAuth, FirebaseAuth.AuthStateListener>? = null

    fun observeCustomerNotifications(uid: String?, force: Boolean = false) {
        if (!force && !uid.isNullOrBlank() && notificationsUid == uid && notifsJob?.isActive == true) return
        notifsJob?.cancel()
        notifsJob = null
        notificationsUid = uid
        val session = ++notificationSession
        _uiState.update { it.copy(notifications = emptyList(), notificationsLoading = !uid.isNullOrBlank(),
            notificationsError = null, notificationsBusy = false) }
        if (uid.isNullOrBlank()) return
        notifsJob = viewModelScope.launch {
            try {
                dataService.observeNotifications(uid).collect { notifs ->
                    if (notificationSession != session || _uiState.value.customerUid != uid) return@collect
                    _uiState.update { it.copy(notifications = notifs.filter { n -> n.customerId == uid },
                        notificationsLoading = false, notificationsError = null) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (notificationSession == session && _uiState.value.customerUid == uid) {
                    _uiState.update { it.copy(notificationsLoading = false,
                        notificationsError = "Notifications could not sync. Check your connection and retry.") }
                }
            }
        }
    }

    fun retryNotifications() = observeCustomerNotifications(_uiState.value.customerUid, force = true)

    fun observeCustomerOrders(uid: String?) {
        if (!uid.isNullOrBlank() && ordersUid == uid && customerOrdersJob?.isActive == true) return
        customerOrdersJob?.cancel()
        customerOrdersJob = null
        ordersUid = uid
        if (uid.isNullOrBlank()) {
            _uiState.update { it.copy(customerOrders = emptyList()) }
            return
        }
        customerOrdersJob = viewModelScope.launch {
            _uiState.update { it.copy(isOrdersLoading = true, ordersErrorMessage = null) }
            try {
                dataService.observeCustomerOrders(uid).collect { orders ->
                    if (_uiState.value.customerUid != uid) return@collect
                    for (order in orders) {
                        if (order.customerUid.ifBlank { order.customerId } != uid || order.status.isBlank()) continue
                        val transitionKey = "ORD_${order.orderId}_${order.status.uppercase()}"
                        if (com.example.BuildConfig.ORDER_API.isBlank() && notifiedTransitions.add(transitionKey)) {
                            dataService.createNotification(AppNotification.createOrderNotification(
                                orderId = order.orderId,
                                customerId = uid,
                                status = order.status,
                                orderDate = order.orderDate
                            ))
                        }
                    }
                    _uiState.update { current ->
                        if (current.customerUid != uid) return@update current
                        val owned = orders.filter(current::ownsOrder)
                        current.copy(
                            customerOrders = owned,
                            pastOrders = owned,
                            isOrdersLoading = false,
                            ordersErrorMessage = null
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ShopViewModel", "Error observing customer orders: ${e.message}", e)
                if (_uiState.value.customerUid == uid && ordersUid == uid) {
                    _uiState.update { it.copy(isOrdersLoading = false, ordersErrorMessage = e.message) }
                }
            }
        }
    }

    init {
        // Collect products continuously from DataService (reflects admin changes in real time)
        viewModelScope.launch {
            dataService.observeProducts().collect { products ->
                _uiState.update { it.copy(products = products, catalogueLoading = if (products.isNotEmpty()) false else it.catalogueLoading) }
            }
        }

        viewModelScope.launch {
            dataService.observeCatalogueError().collect { error ->
                _uiState.update { it.copy(catalogueError = error) }
            }
        }
        refreshCatalogue(retry = false)

        // Observe published reels only on the Reels screen.
        viewModelScope.launch {
            _uiState.map { it.currentScreen == AppScreen.REELS }.distinctUntilChanged().collectLatest { visible ->
                if (visible) dataService.observeReels().collect { allReels ->
                    val published = allReels.filter { it.isPublished }
                    _uiState.update { state -> state.copy(reels = published.filterNot(MockData::isLegacyDemoReel)) }
                }
            }
        }

        // Collect categories continuously from DataService
        viewModelScope.launch {
            dataService.observeCategories().collect { categories ->
                val active = categories.filter { it.isActive }
                _uiState.update { it.copy(activeCategories = active) }
            }
        }

        // Collect live repair service pricing continuously from DataService
        viewModelScope.launch {
            dataService.observeRepairServices().collect { services ->
                _uiState.update { it.copy(repairServices = services) }
            }
        }

        // Collect live shop info continuously from DataService (Call, WhatsApp, Address, Hours, Services)
        viewModelScope.launch {
            dataService.observeSettings().collect { info ->
                _uiState.update { it.copy(shopInfo = info) }
            }
        }

        // Collect orders & detect customer order status updates
        viewModelScope.launch {
            dataService.observeOrders().collect { orders ->
                _uiState.update { state -> state.copy(pastOrders = orders.filter(state::ownsOrder)) }

                val currentUid = _uiState.value.customerUid
                if (!currentUid.isNullOrBlank()) {
                    for (order in orders) {
                        val orderCust = order.customerUid.ifBlank { order.customerId }
                        if (orderCust == currentUid && order.status.isNotBlank()) {
                            val transitionKey = "ORD_${order.orderId}_${order.status.uppercase()}"
                            if (com.example.BuildConfig.ORDER_API.isBlank() && notifiedTransitions.add(transitionKey)) {
                                val notif = AppNotification.createOrderNotification(
                                    orderId = order.orderId,
                                    customerId = currentUid,
                                    status = order.status,
                                    orderDate = order.orderDate
                                )
                                viewModelScope.launch {
                                    dataService.createNotification(notif)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Collect repair bookings & detect customer repair status updates
        viewModelScope.launch {
            dataService.observeRepairBookings().collect { repairs ->
                _uiState.update { it.withRepairHistory(repairs) }

                val currentUid = _uiState.value.customerUid
                if (!currentUid.isNullOrBlank()) {
                    for (repair in repairs) {
                        val repairCust = repair.customerUid.ifBlank { repair.customerId }
                        if (repairCust == currentUid && repair.status.isNotBlank()) {
                            val transitionKey = "REP_${repair.bookingId}_${repair.status.uppercase()}"
                            if (com.example.BuildConfig.ORDER_API.isBlank() && notifiedTransitions.add(transitionKey)) {
                                val notif = AppNotification.createRepairNotification(
                                    bookingId = repair.bookingId,
                                    customerId = currentUid,
                                    status = repair.status,
                                    brand = repair.brand,
                                    model = repair.model,
                                    cost = repair.estimatedCost
                                )
                                viewModelScope.launch {
                                    dataService.createNotification(notif)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Collect sell requests
        viewModelScope.launch {
            dataService.observeOldPhoneRequests().collect { sellRequests ->
                _uiState.update { state -> state.copy(activeSellRequests = sellRequests.filter { it.customerUid == state.customerUid }) }
            }
        }

        restoreCart(_uiState.value)

        // Observe Customer Firebase Authentication state & persist session
        try {
            val customerAuth = CustomerAuthService.getFirebaseAuth()
            val listener = FirebaseAuth.AuthStateListener { fbAuth ->
                val priorSession = _uiState.value.customerSession
                val user = fbAuth.currentUser
                if (user != null && (user.isEmailVerified || user.providerData.none { it.providerId == EmailAuthProvider.PROVIDER_ID } || user.providerData.any { it.providerId == PhoneAuthProvider.PROVIDER_ID })) {
                    val isGoogle = user.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }
                    val isPhone = user.providerData.any { it.providerId == PhoneAuthProvider.PROVIDER_ID }
                    val isEmail = user.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }
                    val name = user.displayName ?: if (!user.phoneNumber.isNullOrBlank()) "Customer (${user.phoneNumber})" else if (!user.email.isNullOrBlank()) user.email!!.substringBefore("@") else "Customer"
                    val phone = user.phoneNumber?.removePrefix("+91")?.trim().orEmpty()

                    _uiState.update { previous ->
                        val current = previous.forCustomer(user.uid)
                        current.copy(
                            customerEmail = user.email,
                            customerPhone = user.phoneNumber,
                            customerPhotoUrl = user.photoUrl?.toString(),
                            isGoogleLinked = isGoogle,
                            isPhoneLinked = isPhone,
                            isEmailLinked = isEmail,
                            userName = if (user.displayName.isNullOrBlank()) (if (current.userName == "Guest Customer") name else current.userName) else name,
                            userPhone = if (phone.isNotBlank()) phone else current.userPhone,
                            customerAuthError = null
                        )
                    }
                    if (_uiState.value.customerSession != priorSession) restoreCart(_uiState.value)
                    observeCustomerNotifications(user.uid)
                    observeCustomerOrders(user.uid)
                } else {
                    _uiState.update { it.forCustomer(null) }
                    observeCustomerNotifications(null)
                    observeCustomerOrders(null)
                }
            }
            if (customerAuth != null) {
                customerAuthRegistration = customerAuth to listener
                customerAuth.addAuthStateListener(listener)
            }
        } catch (e: Exception) {
            Log.w("ShopViewModel", "Auth listener setup skipped or error: ${e.message}")
        }
    }

    fun navigateTo(screen: AppScreen) {
        _uiState.update { state ->
            val newStack = if (state.currentScreen == screen) state.screenStack else state.screenStack + screen
            state.copy(
                currentScreen = screen,
                screenStack = newStack,
                homeSectionTitle = if (screen == AppScreen.PRODUCTS) null else state.homeSectionTitle,
                homeSectionProductIds = if (screen == AppScreen.PRODUCTS) null else state.homeSectionProductIds,
                isMobileMenuOpen = false
            )
        }
    }

    fun toggleMobileMenu(open: Boolean? = null) {
        _uiState.update { it.copy(isMobileMenuOpen = open ?: !it.isMobileMenuOpen) }
    }

    fun navigateBack(): Boolean {
        var handled = false
        _uiState.update { state ->
            if (state.isMobileMenuOpen) {
                handled = true
                state.copy(isMobileMenuOpen = false)
            } else if (state.screenStack.size > 1) {
                val newStack = state.screenStack.dropLast(1)
                handled = true
                state.copy(currentScreen = newStack.last(), screenStack = newStack)
            } else if (state.currentScreen != AppScreen.HOME) {
                handled = true
                state.copy(currentScreen = AppScreen.HOME, screenStack = listOf(AppScreen.HOME))
            } else {
                handled = false
                state
            }
        }
        return handled
    }

    fun selectProduct(product: Product?) {
        if (product == null) {
            _uiState.update { it.copy(toastMessage = "Product is currently unavailable") }
            return
        }
        _uiState.update { state ->
            val newStack = if (state.currentScreen == AppScreen.PRODUCT_DETAIL) state.screenStack else state.screenStack + AppScreen.PRODUCT_DETAIL
            state.copy(
                selectedProduct = product,
                recentProductIds = (listOf(product.id) + state.recentProductIds.filterNot { it == product.id }).take(50),
                currentScreen = AppScreen.PRODUCT_DETAIL,
                screenStack = newStack
            )
        }
    }

    fun openHomeSection(title: String, productIds: List<String>) {
        _uiState.update { state ->
            state.copy(
                selectedCategory = ProductCategory.ALL, selectedCategorySlug = "all", searchQuery = "",
                sortOption = SortOption.RECOMMENDED,
                homeSectionTitle = title, homeSectionProductIds = productIds.distinct(),
                currentScreen = AppScreen.PRODUCTS,
                screenStack = if (state.currentScreen == AppScreen.PRODUCTS) state.screenStack else state.screenStack + AppScreen.PRODUCTS,
                isMobileMenuOpen = false
            )
        }
    }

    fun clearHomeSection() {
        _uiState.update { it.copy(homeSectionTitle = null, homeSectionProductIds = null) }
    }

    fun filterByCategory(category: ProductCategory) {
        clearHomeSection()
        val slug = category.slug
        _uiState.update { state ->
            if (category == ProductCategory.REPAIR_SERVICES) {
                state.copy(currentScreen = AppScreen.REPAIR_BOOKING, screenStack = state.screenStack + AppScreen.REPAIR_BOOKING, isMobileMenuOpen = false)
            } else if (category == ProductCategory.OLD_PHONES) {
                state.copy(
                    selectedCategory = ProductCategory.OLD_PHONES,
                    selectedCategorySlug = "old-phones",
                    currentScreen = AppScreen.OLD_PHONE_BUY,
                    screenStack = state.screenStack + AppScreen.OLD_PHONE_BUY,
                    isMobileMenuOpen = false
                )
            } else {
                state.copy(
                    selectedCategory = category,
                    selectedCategorySlug = if (category == ProductCategory.ALL) "all" else slug,
                    currentScreen = AppScreen.PRODUCTS,
                    screenStack = if (state.currentScreen == AppScreen.PRODUCTS) state.screenStack else state.screenStack + AppScreen.PRODUCTS,
                    isMobileMenuOpen = false
                )
            }
        }
    }

    fun filterByCategoryRecord(categoryRecord: CategoryRecord) {
        clearHomeSection()
        val slug = categoryRecord.slug.lowercase()
        if (slug == "repair" || categoryRecord.category == ProductCategory.REPAIR_SERVICES) {
            filterByCategory(ProductCategory.REPAIR_SERVICES)
        } else if (slug == "old-phones" || slug == "old_phones" || categoryRecord.category == ProductCategory.OLD_PHONES) {
            filterByCategory(ProductCategory.OLD_PHONES)
        } else {
            _uiState.update { state ->
                state.copy(
                    selectedCategory = categoryRecord.category,
                    selectedCategorySlug = slug,
                    currentScreen = AppScreen.PRODUCTS,
                    screenStack = if (state.currentScreen == AppScreen.PRODUCTS) state.screenStack else state.screenStack + AppScreen.PRODUCTS,
                    isMobileMenuOpen = false
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        if (query.isNotBlank()) clearHomeSection()
        _uiState.update { state ->
            if (query.isNotBlank()) {
                state.copy(
                    searchQuery = query,
                    selectedCategory = ProductCategory.ALL,
                    selectedCategorySlug = "all"
                )
            } else {
                state.copy(searchQuery = query)
            }
        }
    }

    fun submitSearch() {
        clearHomeSection()
        _uiState.update { state ->
            val isOnProducts = state.currentScreen == AppScreen.PRODUCTS
            val newStack = if (isOnProducts) state.screenStack else state.screenStack + AppScreen.PRODUCTS
            state.copy(
                selectedCategory = ProductCategory.ALL,
                selectedCategorySlug = "all",
                currentScreen = AppScreen.PRODUCTS,
                screenStack = newStack,
                isMobileMenuOpen = false
            )
        }
    }

    fun updateSortOption(sortOption: SortOption) {
        _uiState.update { it.copy(sortOption = sortOption) }
    }

    private fun phoneComingSoon(product: Product): Boolean = product.category in listOf(ProductCategory.MOBILE_PHONES, ProductCategory.OLD_PHONES)

    private fun ownerShoppingBlocked(): Boolean {
        val user = runCatching { FirebaseConfig.getAuth().currentUser }.getOrNull()
        if (user?.email.equals("skmobileshoppyandelectronics@gmail.com", ignoreCase = true)) {
            showToast("Admin accounts cannot place customer orders.")
            return true
        }
        return false
    }

    fun addToCart(product: Product, quantity: Int = 1) {
        if (ownerShoppingBlocked()) return
        if (phoneComingSoon(product)) { showToast("Phone sales — Coming Soon"); return }
        editCart("Added ${product.name.take(24)} to cart") { it.add(product.id, quantity, buy = false) }
    }

    // Re-evaluate the limit on each attempt. Never persist a rejected edit.
    private fun editCart(message: String? = null, edit: (CartStock) -> CartEdit): Boolean {
        while (true) {
            val state = _uiState.value
            val change = edit(CartStock(state.cartItems, state.products))
            val changed = change.items !== state.cartItems
            val next = state.copy(
                cartItems = change.items,
                toastMessage = change.error ?: message?.takeIf { changed } ?: state.toastMessage
            )
            if (!_uiState.compareAndSet(state, next)) continue
            if (changed) viewModelScope.launch { dataService.saveCart(change.items, state.customerUid) }
            return change.error == null
        }
    }

    fun updateCartQuantity(productId: String, delta: Int) {
        editCart { it.adjust(productId, delta) }
    }

    fun proceedToCheckout() {
        val state = _uiState.value
        if (!state.cartStockReady) {
            showToast("Check stock and quantities in your cart.")
            return
        }
        navigateTo(AppScreen.CHECKOUT)
    }

    fun removeFromCart(productId: String) {
        while (true) {
            val state = _uiState.value
            val removed = state.cartItems.find { it.product.id == productId } ?: return
            val next = state.cartItems.filterNot { it.product.id == productId }
            if (!_uiState.compareAndSet(state, state.copy(
                    cartItems = next, toastMessage = "Removed ${removed.product.name.take(20)} from cart"
                ))) continue
            viewModelScope.launch { dataService.saveCart(next, state.customerUid) }
            return
        }
    }

    fun clearCart() {
        val start = _uiState.value
        _uiState.update { if (it.customerSession == start.customerSession) it.copy(cartItems = emptyList()) else it }
        viewModelScope.launch { dataService.clearCart(start.customerUid) }
    }

    fun completeVerifiedOnlineOrder(owner: String, clearMatchingCart: Boolean) {
        check(_uiState.value.customerUid == owner)
        if (clearMatchingCart) clearCart()
        _uiState.update { state ->
            val stack = state.screenStack.filterNot { it == AppScreen.CHECKOUT || it == AppScreen.MY_ORDERS }
                .ifEmpty { listOf(AppScreen.HOME) }
            state.copy(
                currentScreen = AppScreen.MY_ORDERS,
                screenStack = stack + AppScreen.MY_ORDERS,
                isMobileMenuOpen = false,
                toastMessage = "Online payment verified"
            )
        }
        refreshCustomerOrders()
    }

    fun buyNow(product: Product) {
        if (ownerShoppingBlocked()) return
        if (phoneComingSoon(product)) { showToast("Phone sales — Coming Soon"); return }
        if (editCart { it.add(product.id, 1, buy = true) }) proceedToCheckout()
        else if (_uiState.value.cartItems.isNotEmpty() && !_uiState.value.cartStockReady) navigateTo(AppScreen.CART)
    }

    fun bookRepairWithProblem(problem: String, brand: String = "Apple") {
        _uiState.update { state ->
            state.copy(
                preselectedRepairProblem = problem,
                preselectedRepairBrand = brand,
                currentScreen = AppScreen.REPAIR_BOOKING,
                screenStack = state.screenStack + AppScreen.REPAIR_BOOKING,
                isMobileMenuOpen = false
            )
        }
    }

    private val repairCounter = java.util.concurrent.atomic.AtomicInteger(1001)
    private val sellCounter = java.util.concurrent.atomic.AtomicInteger(1001)

    fun submitRepairBooking(
        session: Long,
        customerName: String,
        mobileNumber: String,
        brand: String,
        model: String,
        problem: String,
        pickupRequired: Boolean,
        address: String,
        preferredDate: String,
        additionalDetails: String,
        photos: List<android.net.Uri> = emptyList(),
        photoContext: android.content.Context? = null
    ): kotlinx.coroutines.Job {
        val start = _uiState.value
        if (start.customerSession != session) return kotlinx.coroutines.Job().apply { complete() }
        val currentUid = start.customerUid.orEmpty()
        if (start.isSubmittingRepair) {
            Log.w("ShopViewModel", "submitRepairBooking skipped: duplicate submission prevented")
            return kotlinx.coroutines.Job().apply { complete() }
        }

        val trimmedName = customerName.trim()
        val trimmedPhone = mobileNumber.trim()
        val trimmedModel = model.trim()

        if (trimmedName.isBlank() || trimmedPhone.isBlank() || trimmedModel.isBlank()) {
            val err = "Please enter customer name, phone number, and device model."
            _uiState.update { it.copy(isSubmittingRepair = false, toastMessage = err) }
            return kotlinx.coroutines.Job().apply { complete() }
        }

        _uiState.update { it.copy(isSubmittingRepair = true) }

        return viewModelScope.launch {
            try {
                val nextNumber = 1000 + _uiState.value.activeRepairBookings.size + repairCounter.getAndIncrement()
                val bookingId = if (com.example.BuildConfig.ORDER_API.isNotBlank()) "SKM-REP-${java.util.UUID.randomUUID()}" else "SKM-REP-$nextNumber"
                if (_uiState.value.customerSession != session) return@launch
                if (photos.isNotEmpty()) {
                    require(photos.size <= 4)
                    require(currentUid.isNotBlank() && FirebaseConfig.getAuth().currentUser?.uid == currentUid) { "Sign in before uploading photos" }
                    val uploadContext = requireNotNull(photoContext)
                    photos.forEachIndexed { index, uri ->
                        com.example.ui.components.PrivateCustomerPhotos.save(uploadContext, currentUid, "repairPhotos/$currentUid/$bookingId/${index + 1}.jpg", uri)
                    }
                }
                val trimmedProblem = problem.trim()
                val booking = RepairBooking(
                    bookingId = bookingId,
                    customerName = trimmedName,
                    mobileNumber = trimmedPhone,
                    brand = brand.trim(),
                    model = trimmedModel,
                    problem = trimmedProblem,
                    pickupRequired = pickupRequired,
                    address = address.trim(),
                    preferredDate = preferredDate.trim(),
                    additionalDetails = additionalDetails.trim(),
                    status = if (pickupRequired) "Pickup Scheduled" else "Appointment Booked",
                    estimatedCost = "",
                    customerUid = currentUid
                )

                if (_uiState.value.customerSession != session) return@launch
                val result = dataService.createRepairBooking(booking)
                if (_uiState.value.customerSession != session) return@launch
                result.fold(
                    onSuccess = { createdBooking ->
                        _uiState.update { state ->
                            val updatedList = listOf(createdBooking) + state.activeRepairBookings.filterNot { it.bookingId == createdBooking.bookingId }
                            state.copy(
                                activeRepairBookings = updatedList,
                                lastConfirmedBooking = createdBooking,
                                toastMessage = "Your repair request ($bookingId) has been booked successfully."
                            )
                        }
                    },
                    onFailure = { error ->
                        val errMsg = error.message ?: "Failed to book repair. Please try again."
                        Log.e("ShopViewModel", "createRepairBooking failed: $errMsg", error)
                        _uiState.update { state ->
                            state.copy(toastMessage = errMsg)
                        }
                    }
                )
            } catch (e: Exception) {
                if (_uiState.value.customerSession != session) return@launch
                val errMsg = e.message ?: "An unexpected error occurred while booking repair."
                Log.e("ShopViewModel", "submitRepairBooking error", e)
                _uiState.update { state ->
                    state.copy(toastMessage = errMsg)
                }
            } finally {
                _uiState.update { if (it.customerSession == session) it.copy(isSubmittingRepair = false) else it }
            }
        }
    }

    fun submitSellRequest(
        customerName: String,
        mobileNumber: String,
        brand: String,
        model: String,
        storage: String,
        condition: String,
        expectedPrice: String,
        address: String
    ): SellRequest {
        if (_uiState.value.isSubmittingSell) {
            _uiState.value.lastConfirmedSellRequest?.let { return it }
        }
        _uiState.update { it.copy(isSubmittingSell = true) }

        val nextNumber = 1000 + _uiState.value.activeSellRequests.size + sellCounter.getAndIncrement()
        val requestId = "SKM-SELL-$nextNumber"
        val currentUid = try {
            FirebaseConfig.getAuth().currentUser?.uid
        } catch (e: Exception) {
            null
        } ?: _uiState.value.customerUid.orEmpty()

        // Realistic valuation calculation based on condition & storage
        val baseVal = when (brand.lowercase()) {
            "apple" -> 22000
            "oneplus" -> 16000
            "samsung" -> 14000
            else -> 10000
        }
        val conditionMult = when (condition) {
            "Like New (Flawless)" -> 1.0
            "Good (Minor usage)" -> 0.85
            "Fair (Scratches/Dents)" -> 0.70
            else -> 0.45
        }
        val quoteMin = (baseVal * conditionMult * 0.9).toInt()
        val quoteMax = (baseVal * conditionMult * 1.15).toInt()

        val request = SellRequest(
            requestId = requestId,
            customerName = customerName,
            mobileNumber = mobileNumber,
            brand = brand,
            model = model,
            storage = storage,
            condition = condition,
            expectedPrice = expectedPrice,
            address = address,
            estimatedQuoteMin = quoteMin,
            estimatedQuoteMax = quoteMax,
            customerUid = currentUid
        )

        _uiState.update { state ->
            state.copy(
                isSubmittingSell = false,
                activeSellRequests = listOf(request) + state.activeSellRequests,
                lastConfirmedSellRequest = request,
                toastMessage = "Valuation created! Quote: ₹$quoteMin - ₹$quoteMax"
            )
        }
        viewModelScope.launch {
            try {
                dataService.createOldPhoneRequest(request)
            } catch (e: Exception) {
                Log.w("ShopViewModel", "Sell request offline or network fallback: ${e.message}")
            }
        }
        return request
    }

    private var pendingOrderAttempt: ShopOrder? = null

    fun dismissCodReview() = _uiState.update { it.copy(codPreviousTotal = null) }

    private suspend fun reviewChangedCheckout(attempt: ShopOrder, session: Long) {
        // Only a definite rejection can discard the retry key. Never submit on refresh.
        pendingOrderAttempt = null
        fun isCurrent(state: ShopUiState) = state.currentScreen == AppScreen.CHECKOUT &&
            state.customerUid == attempt.customerUid && state.cartItems == attempt.items
        if (_uiState.value.customerSession != session) return
        if (!isCurrent(_uiState.value)) {
            _uiState.update { it.copy(isSubmittingOrder = false) }
            return
        }
        val updated = try {
            kotlinx.coroutines.withTimeoutOrNull(20_000L) { dataService.verifyCheckoutCart(attempt.items) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { null }
        if (_uiState.value.customerSession != session) return
        if (!isCurrent(_uiState.value)) {
            _uiState.update { it.copy(isSubmittingOrder = false) }
            return
        }
        if (updated == null) {
            _uiState.update { it.copy(isSubmittingOrder = false,
                toastMessage = "No order placed. Could not refresh prices. Review the cart and retry.") }
            navigateTo(AppScreen.CART)
            return
        }
        _uiState.update { it.copy(isSubmittingOrder = false, cartItems = updated, codPreviousTotal = attempt.totalAmount) }
        dataService.saveCart(updated, attempt.customerUid)
    }

    fun placeOrder(
        session: Long,
        customerName: String,
        mobileNumber: String,
        address: String,
        city: String,
        state: String,
        pinCode: String,
        deliveryOption: String,
        paymentMethod: String,
        expectedTotal: Int,
        couponCode: String = ""
    ) {
        if (ownerShoppingBlocked()) return
        if (couponCode.isNotBlank() && dataService !is com.example.data.service.FirestoreDataService) { showToast("Coupon checkout requires the online order service."); return }
        val currentUiState = _uiState.value
        val currentUid = currentUiState.customerUid ?: return
        if (currentUiState.customerSession != session || !currentUiState.isCustomerAuthenticated) return
        if (currentUiState.isSubmittingOrder || !currentUiState.cartStockReady) return
        if (currentUiState.codPreviousTotal != null || expectedTotal < 1) return
        if (currentUiState.cartItems.any { phoneComingSoon(it.product) }) { showToast("Phone sales — Coming Soon. Remove phones from cart."); return }
        if (paymentMethod != "Cash on Delivery") return
        if (!currentUiState.shopInfo.codEnabled) {
            showToast("Cash on Delivery is currently unavailable.")
            return
        }

        _uiState.update { it.copy(isSubmittingOrder = true) }
        val proposedId = "SKM-ORD-${java.util.UUID.randomUUID()}"
        val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val currentDate = sdf.format(Date())

        val candidate = ShopOrder(
            orderId = proposedId,
            items = currentUiState.cartItems,
            subtotal = currentUiState.cartSubtotal,
            discount = currentUiState.cartTotalSavings,
            deliveryFee = currentUiState.deliveryFee,
            totalAmount = expectedTotal,
            customerName = customerName,
            mobileNumber = mobileNumber,
            address = address,
            city = city,
            state = state,
            pinCode = pinCode,
            deliveryOption = deliveryOption,
            paymentMethod = paymentMethod,
            orderDate = currentDate,
            status = "Order Placed",
            customerUid = currentUid,
            paymentGatewayRef = "COD-$proposedId",
            transactionStatus = "Pending",
            bankSettlementStatus = "Unsettled",
            idempotencyKey = proposedId,
            couponCode = couponCode,
            offerExpectedTotal = expectedTotal.takeIf { couponCode.isNotBlank() }
        )

        val previous = pendingOrderAttempt
        val order = if (previous != null &&
            previous.items.map { Triple(it.product.id, it.quantity, it.selectedColor) } ==
                candidate.items.map { Triple(it.product.id, it.quantity, it.selectedColor) } &&
            previous.customerUid == candidate.customerUid &&
            previous.customerName == candidate.customerName && previous.mobileNumber == candidate.mobileNumber &&
            previous.address == candidate.address && previous.city == candidate.city &&
            previous.state == candidate.state && previous.pinCode == candidate.pinCode &&
            previous.deliveryOption == candidate.deliveryOption && previous.couponCode == candidate.couponCode
        ) candidate.copy(orderId = previous.orderId, idempotencyKey = previous.idempotencyKey,
            paymentGatewayRef = previous.paymentGatewayRef) else candidate
        pendingOrderAttempt = order
        val orderId = order.orderId

        viewModelScope.launch {
            val result = dataService.createOrder(order)
            if (_uiState.value.customerSession != session) return@launch
            if (result.exceptionOrNull() is CheckoutChangedException) {
                reviewChangedCheckout(order, session)
                return@launch
            }
            val confirmed = result.getOrNull()
            if (confirmed == null || !currentUiState.ownsOrder(confirmed)) {
                val message = (result.exceptionOrNull() as? OrderConfirmationException)?.message
                    ?: "Could not place order. Please try again."
                _uiState.update {
                    it.copy(isSubmittingOrder = false, toastMessage = message)
                }
                return@launch
            }

            pendingOrderAttempt = null
            _uiState.update { current ->
                current.copy(
                    isSubmittingOrder = false,
                    pastOrders = listOf(confirmed) + current.pastOrders.filterNot { it.orderId == orderId },
                    customerOrders = listOf(confirmed) + current.customerOrders.filterNot { it.orderId == orderId },
                    lastConfirmedOrder = confirmed,
                    selectedOrder = confirmed,
                    cartItems = emptyList(),
                    currentScreen = AppScreen.ORDER_SUCCESS,
                    screenStack = current.screenStack + AppScreen.ORDER_SUCCESS,
                    toastMessage = "Order placed successfully!"
                )
            }
            if (dataService.clearCart(currentUiState.customerUid).isSuccess) {
                dataService.acknowledgeOrderConfirmation(confirmed)
            }
        }
    }

    fun clearConfirmedBooking() {
        _uiState.update { it.copy(lastConfirmedBooking = null) }
    }

    fun clearConfirmedSellRequest() {
        _uiState.update { it.copy(lastConfirmedSellRequest = null) }
    }

    fun clearConfirmedOrder() {
        _uiState.update { it.copy(lastConfirmedOrder = null) }
    }

    fun dismissToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun setLoginSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(isLoginSheetVisible = visible) }
    }

    fun setCustomerAuthError(error: String?) {
        _uiState.update { it.copy(customerAuthError = error) }
    }

    /**
     * Customer Google Sign-In via Credential Manager token.
     */
    fun signInCustomerWithGoogle(idToken: String, onComplete: (Boolean, String?) -> Unit) {
        runCustomerGoogleSignIn(onComplete) {
            CustomerAuthService.signInWithGoogle(idToken)
        }
    }

    fun signInCustomerWithGoogleProvider(activity: Activity, onComplete: (Boolean, String?) -> Unit) {
        runCustomerGoogleSignIn(onComplete) {
            CustomerAuthService.signInWithGoogleProvider(activity)
        }
    }

    private fun runCustomerGoogleSignIn(
        onComplete: (Boolean, String?) -> Unit,
        signIn: suspend () -> Result<FirebaseUser>
    ) {
        _uiState.update { it.copy(isLoading = true, customerAuthError = null) }
        viewModelScope.launch {
            val result = signIn()
            _uiState.update { it.copy(isLoading = false) }
            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            toastMessage = "Welcome, ${user.displayName ?: "Customer"}!"
                        )
                    }
                    onComplete(true, null)
                },
                onFailure = { error ->
                    val errorMsg = CustomerAuthService.parseGoogleSignInError(error)
                    _uiState.update { it.copy(customerAuthError = errorMsg) }
                    onComplete(false, errorMsg)
                }
            )
        }
    }

    /**
     * Customer Email & Password Sign-In.
     */
    fun signInCustomerWithEmail(
        email: String,
        password: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            val err = "Please enter a valid email address."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }
        if (password.isBlank()) {
            val err = "Please enter your password."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        _uiState.update { it.copy(isLoading = true, customerAuthError = null) }
        viewModelScope.launch {
            val result = CustomerAuthService.signInWithEmailPassword(trimmedEmail, password)
            _uiState.update { it.copy(isLoading = false) }
            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            toastMessage = "Welcome back, ${user.displayName ?: user.email ?: "Customer"}!"
                        )
                    }
                    onComplete(true, null)
                },
                onFailure = { error ->
                    val errorMsg = CustomerAuthService.parseAuthError(error)
                    _uiState.update { it.copy(customerAuthError = errorMsg) }
                    onComplete(false, errorMsg)
                }
            )
        }
    }

    /**
     * Customer Email & Password Account Creation.
     */
    fun signUpCustomerWithEmail(
        name: String,
        email: String,
        password: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val trimmedName = name.trim()
        val trimmedEmail = email.trim()
        if (trimmedName.isBlank()) {
            val err = "Please enter your full name."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }
        if (trimmedEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            val err = "Please enter a valid email address."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }
        if (password.length < 6) {
            val err = "Password must be at least 6 characters long."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        _uiState.update { it.copy(isLoading = true, customerAuthError = null) }
        viewModelScope.launch {
            val result = CustomerAuthService.signUpWithEmailPassword(trimmedName, trimmedEmail, password)
            _uiState.update { it.copy(isLoading = false) }
            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            userName = if (it.customerUid == user.uid) user.displayName?.takeIf { n -> n.isNotBlank() } ?: trimmedName else it.userName,
                            toastMessage = "Account created! Welcome, ${trimmedName}!"
                        )
                    }
                    onComplete(true, null)
                },
                onFailure = { error ->
                    val errorMsg = CustomerAuthService.parseAuthError(error)
                    _uiState.update { it.copy(customerAuthError = errorMsg) }
                    onComplete(false, errorMsg)
                }
            )
        }
    }

    /**
     * Send password reset link to customer's email address.
     */
    fun sendCustomerPasswordReset(
        email: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            val err = "Please enter your registered email address to reset your password."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        _uiState.update { it.copy(isLoading = true, customerAuthError = null) }
        viewModelScope.launch {
            val result = CustomerAuthService.sendPasswordResetEmail(trimmedEmail)
            _uiState.update { it.copy(isLoading = false) }
            result.fold(
                onSuccess = {
                    val msg = "Password reset link sent to $trimmedEmail. Please check your inbox or spam folder."
                    _uiState.update { it.copy(toastMessage = msg) }
                    onComplete(true, msg)
                },
                onFailure = { error ->
                    val errorMsg = CustomerAuthService.parseAuthError(error)
                    _uiState.update { it.copy(customerAuthError = errorMsg) }
                    onComplete(false, errorMsg)
                }
            )
        }
    }

    /**
     * Initiate phone OTP dispatch using real Firebase Phone Authentication.
     */
    fun sendCustomerPhoneOtp(
        activity: Activity,
        rawPhoneInput: String,
        isResend: Boolean = false,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val formattedPhone = CustomerAuthService.sanitizeAndValidateIndianPhone(rawPhoneInput)
        if (formattedPhone == null) {
            val err = "Please enter a valid 10-digit Indian mobile number."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        _uiState.update {
            it.copy(
                isSendingOtp = true,
                customerAuthError = null,
                otpSentPhoneNumber = formattedPhone
            )
        }

        val resendToken = if (isResend) _uiState.value.resendToken else null

        CustomerAuthService.sendVerificationCode(
            activity = activity,
            phoneNumberE164 = formattedPhone,
            forceResendingToken = resendToken,
            onCodeSent = { verificationId, token ->
                _uiState.update {
                    it.copy(
                        isSendingOtp = false,
                        phoneVerificationId = verificationId,
                        resendToken = token,
                        toastMessage = "OTP sent to $formattedPhone via SMS"
                    )
                }
                onComplete(true, null)
            },
            onVerificationCompleted = { phoneCredential ->
                _uiState.update { it.copy(isSendingOtp = false) }
                // Auto-retrieval / instant verification completed by Google Play Services
                viewModelScope.launch {
                    val signInResult = CustomerAuthService.signInWithPhoneCredential(phoneCredential)
                    signInResult.fold(
                        onSuccess = { user ->
                            _uiState.update {
                                it.copy(
                                    phoneVerificationId = null,
                                    toastMessage = "Phone verified automatically! Welcome, ${user.phoneNumber}."
                                )
                            }
                            onComplete(true, null)
                        },
                        onFailure = { err ->
                            val msg = CustomerAuthService.parseAuthError(err)
                            _uiState.update { it.copy(customerAuthError = msg) }
                            onComplete(false, msg)
                        }
                    )
                }
            },
            onVerificationFailed = { error ->
                val errorMsg = CustomerAuthService.parseAuthError(error)
                _uiState.update {
                    it.copy(
                        isSendingOtp = false,
                        customerAuthError = errorMsg
                    )
                }
                onComplete(false, errorMsg)
            }
        )
    }

    /**
     * Verify customer OTP manually entered into UI.
     */
    fun verifyCustomerOtp(
        otpCode: String,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val verificationId = _uiState.value.phoneVerificationId
        if (verificationId.isNullOrBlank()) {
            val err = "Session expired. Please request a new OTP."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        val cleanOtp = otpCode.trim()
        if (cleanOtp.length != 6 || !cleanOtp.all { it.isDigit() }) {
            val err = "Please enter the complete 6-digit OTP received via SMS."
            _uiState.update { it.copy(customerAuthError = err) }
            onComplete(false, err)
            return
        }

        _uiState.update { it.copy(isVerifyingOtp = true, customerAuthError = null) }

        val credential = PhoneAuthProvider.getCredential(verificationId, cleanOtp)
        viewModelScope.launch {
            val currentUser = CustomerAuthService.getFirebaseAuth()?.currentUser
            // Check if customer is already signed in (linking flow) or signing in fresh
            val result = if (currentUser != null && !_uiState.value.isPhoneLinked) {
                CustomerAuthService.linkCredential(currentUser, credential)
            } else {
                CustomerAuthService.signInWithPhoneCredential(credential)
            }

            _uiState.update { it.copy(isVerifyingOtp = false) }

            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            phoneVerificationId = null,
                            toastMessage = "Phone verified successfully! Welcome to SK Mobile Shoppy and Electronics."
                        )
                    }
                    onComplete(true, null)
                },
                onFailure = { error ->
                    val msg = CustomerAuthService.parseAuthError(error)
                    _uiState.update { it.copy(customerAuthError = msg) }
                    onComplete(false, msg)
                }
            )
        }
    }

    /**
     * Link Google account to an existing Phone-authenticated customer session.
     */
    fun linkGoogleAccount(idToken: String, onComplete: (Boolean, String?) -> Unit) {
        val currentUser = CustomerAuthService.getFirebaseAuth()?.currentUser
        if (currentUser == null) {
            onComplete(false, "No active customer session to link.")
            return
        }

        _uiState.update { it.copy(isLoading = true, customerAuthError = null) }
        viewModelScope.launch {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val result = CustomerAuthService.linkCredential(currentUser, credential)
            _uiState.update { it.copy(isLoading = false) }

            result.fold(
                onSuccess = { user ->
                    _uiState.update {
                        it.copy(
                            toastMessage = "Google account (${user.email}) linked successfully!"
                        )
                    }
                    onComplete(true, null)
                },
                onFailure = { error ->
                    val msg = CustomerAuthService.parseAuthError(error)
                    _uiState.update { it.copy(customerAuthError = msg) }
                    onComplete(false, msg)
                }
            )
        }
    }

    /**
     * Customer Logout.
     */
    fun logoutCustomer() {
        CustomerAuthService.signOut()
        observeCustomerNotifications(null)
        observeCustomerOrders(null)
        notifiedTransitions.clear()
        _uiState.update { it.forCustomer(null).copy(toastMessage = "Signed out of customer account.") }
    }

    private fun changeNotifications(action: suspend (String) -> Result<Boolean>) {
        val uid = _uiState.value.customerUid ?: return
        val session = notificationSession
        if (_uiState.value.notificationsBusy) return
        _uiState.update { it.copy(notificationsBusy = true, notificationsError = null) }
        viewModelScope.launch {
            try {
                val result = action(uid)
                if (notificationSession != session || _uiState.value.customerUid != uid) return@launch
                if (result.isFailure) {
                    _uiState.update { it.copy(notificationsError = "Notification update failed. Retry when connected.") }
                }
            } finally {
                if (notificationSession == session && _uiState.value.customerUid == uid) {
                    _uiState.update { it.copy(notificationsBusy = false) }
                }
            }
        }
    }

    fun markNotificationAsRead(id: String) = changeNotifications { uid ->
        dataService.markNotificationAsRead(id, uid)
    }

    fun markAllNotificationsAsRead() = changeNotifications { uid ->
        dataService.markAllNotificationsAsRead(uid)
    }

    fun clearNotifications() = changeNotifications { uid ->
        dataService.clearNotifications(uid)
    }

    fun updateUserProfile(name: String, phone: String, address: String, session: Long) {
        val currentUser = CustomerAuthService.getFirebaseAuth()?.currentUser
        if (_uiState.value.customerSession != session || _uiState.value.customerUid != currentUser?.uid) return
        _uiState.update {
            it.copy(
                userName = name,
                userPhone = phone,
                userAddress = address,
                isLoginSheetVisible = false,
                toastMessage = "Profile updated!"
            )
        }
        if (currentUser != null) {
            viewModelScope.launch {
                CustomerAuthService.syncCustomerProfileToFirestore(
                    user = currentUser,
                    customDeliveryAddress = address
                )
            }
        }
    }

    fun toggleReelLike(reelId: String) {
        val currentReels = _uiState.value.reels
        val reel = currentReels.find { it.id == reelId } ?: return
        val newLiked = !reel.isLikedByMe
        val newLikesCount = if (newLiked) reel.likesCount + 1 else (reel.likesCount - 1).coerceAtLeast(0)
        _uiState.update { state ->
            state.copy(
                reels = state.reels.map {
                    if (it.id == reelId) it.copy(isLikedByMe = newLiked, likesCount = newLikesCount) else it
                }
            )
        }
        viewModelScope.launch {
            dataService.toggleReelLike(reelId, newLiked)
        }
    }

    fun shareReel(reelId: String) {
        _uiState.update { state ->
            state.copy(
                reels = state.reels.map {
                    if (it.id == reelId) it.copy(sharesCount = it.sharesCount + 1) else it
                }
            )
        }
        viewModelScope.launch {
            dataService.incrementReelShare(reelId)
        }
    }

    fun toggleReelMute() {
        _uiState.update { it.copy(isReelMuted = !it.isReelMuted) }
    }

    fun setCurrentReelIndex(index: Int) {
        _uiState.update { it.copy(currentReelIndex = index) }
    }

    fun openReelProduct(productId: String) {
        val product = _uiState.value.products.find { it.id == productId }
        if (product != null) {
            selectProduct(product)
            navigateTo(AppScreen.PRODUCT_DETAIL)
        } else {
            navigateTo(AppScreen.PRODUCTS)
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(toastMessage = message) }
    }

    // --- CUSTOMER ORDER TRACKING ---

    fun selectOrderForDetail(order: ShopOrder) {
        if (!_uiState.value.ownsOrder(order)) return
        _uiState.update { it.copy(selectedOrder = order) }
        navigateTo(AppScreen.ORDER_DETAIL)
    }

    fun navigateToOrderTracking(orderId: String) {
        val session = _uiState.value.customerSession
        val found = _uiState.value.customerOrders.find { it.orderId == orderId }
            ?: _uiState.value.pastOrders.find { it.orderId == orderId }
        if (found != null) {
            selectOrderForDetail(found)
        } else {
            viewModelScope.launch {
                val order = dataService.getOrderById(orderId)
                if (_uiState.value.customerSession != session) return@launch
                if (order != null) {
                    selectOrderForDetail(order)
                } else {
                    showToast("Order #$orderId not found")
                }
            }
        }
    }

    fun refreshCustomerOrders() {
        val start = _uiState.value
        val uid = start.customerUid ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isOrdersLoading = true, ordersErrorMessage = null) }
            try {
                val orders = dataService.getCustomerOrders(uid).filter(start::ownsOrder)
                _uiState.update {
                    if (it.customerSession != start.customerSession) return@update it
                    it.copy(
                        customerOrders = orders,
                        pastOrders = orders,
                        isOrdersLoading = false,
                        ordersErrorMessage = null
                    )
                }
            } catch (e: Exception) {
                if (_uiState.value.customerSession != start.customerSession) return@launch
                Log.w("ShopViewModel", "refreshCustomerOrders error", e)
                _uiState.update {
                    it.copy(
                        isOrdersLoading = false,
                        ordersErrorMessage = e.message ?: "Failed to refresh orders"
                    )
                }
            }
        }
    }

    fun cancelCustomerOrder(orderId: String, reason: String) {
        val start = _uiState.value
        val uid = start.customerUid ?: return
        val order = start.detailOrder
        if (order == null || order.orderId != orderId || !start.ownsOrder(order) || !order.canCustomerCancel) {
            showToast("Cancellation unavailable. Check the current status or contact the store.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isOrdersLoading = true) }
            val result = dataService.cancelOrder(orderId, reason, uid)
            if (_uiState.value.customerSession != start.customerSession) return@launch
            result.fold(
                onSuccess = { cancelledOrder ->
                    showToast("Order #${cancelledOrder.orderId} cancelled.")
                    _uiState.update { current ->
                        val updatedList = current.customerOrders.map { if (it.orderId == orderId) cancelledOrder else it }
                        val currentSelected = if (current.selectedOrder?.orderId == orderId) cancelledOrder else current.selectedOrder
                        current.copy(
                            customerOrders = updatedList,
                            pastOrders = updatedList,
                            selectedOrder = currentSelected,
                            isOrdersLoading = false
                        )
                    }
                },
                onFailure = { err ->
                    showToast(err.message ?: "Failed to cancel order")
                    refreshCustomerOrders()
                }
            )
        }
    }
    override fun onCleared() {
        customerAuthRegistration?.let { (auth, listener) -> auth.removeAuthStateListener(listener) }
        customerAuthRegistration = null
        notifsJob?.cancel()
        customerOrdersJob?.cancel()
        super.onCleared()
    }
}
