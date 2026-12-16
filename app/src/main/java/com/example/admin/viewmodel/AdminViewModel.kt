package com.example.admin.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.admin.auth.AdminAuthService
import com.example.admin.model.AdminReviewRecord
import com.example.admin.model.AdminTab
import com.example.admin.model.CategoryRecord
import com.example.admin.model.CustomerRecord
import com.example.admin.model.PaymentRecord
import com.example.admin.model.ShopSettings
import com.example.admin.model.SalesAccounting
import com.example.data.firebase.FirebaseConfig
import com.example.data.service.DataService
import com.example.data.service.DataServiceLocator
import com.example.data.service.LocalDataService
import com.example.model.CustomerReview
import com.example.model.MockData
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.model.ReelItem
import com.example.model.RepairBooking
import com.example.model.RepairService
import com.example.model.SellRequest
import com.example.model.ShopOrder
import android.app.Activity
import android.util.Log
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AdminUiState(
    val isAuthenticated: Boolean = false,
    val isAuthenticating: Boolean = false,
    val adminEmail: String? = null,
    val currentTab: AdminTab = AdminTab.DASHBOARD,
    val isSidebarOpen: Boolean = false,
    val isDashboardVisible: Boolean = false,
    val products: List<Product> = emptyList(),
    val orders: List<ShopOrder> = emptyList(),
    val ordersSyncError: String? = null,
    val recordingPaymentId: String? = null,
    val repairs: List<RepairBooking> = emptyList(),
    val sellRequests: List<SellRequest> = emptyList(),
    val customers: List<CustomerRecord> = emptyList(),
    val categories: List<CategoryRecord> = emptyList(),
    val reviews: List<AdminReviewRecord> = emptyList(),
    val payments: List<PaymentRecord> = emptyList(),
    val settings: ShopSettings = ShopSettings(),
    val selectedReportFilter: String = "30 Days",
    val toastMessage: String? = null,
    val reels: List<ReelItem> = MockData.defaultReels,
    val repairServices: List<RepairService> = MockData.repairServices,
    val isUploadingReel: Boolean = false,
    val uploadReelProgress: Int = 0
) {
    val totalOrdersCount: Int get() = orders.size
    val pendingOrdersCount: Int get() = orders.count { !it.isDelivered && !it.isCancelled }
    val totalRepairsCount: Int get() = repairs.size
    val completedRepairsCount: Int get() = repairs.count { it.status == "Delivered" || it.status == "Ready" }
    val totalSalesAmount: Long get() = SalesAccounting.received(orders)
    val deliveredOutstanding: Long get() = SalesAccounting.outstanding(orders)
    val oldPhonesPurchasedCount: Int get() = sellRequests.count { it.status == "Purchased" || it.status == "Accepted" }
    val oldPhonesPendingCount: Int get() = sellRequests.count { it.status != "Purchased" && it.status != "Rejected" }
    val customerDetails: List<CustomerRecord>
        get() {
            val ordersByUid = orders.filter { it.customerUid.isNotBlank() }.groupBy { it.customerUid }
            val repairsByUid = repairs.filter { it.customerUid.isNotBlank() }.groupBy { it.customerUid }
            return customers.map { customer ->
                val customerOrders = ordersByUid[customer.id].orEmpty()
                val customerRepairs = repairsByUid[customer.id].orEmpty()
                val latestOrder = customerOrders.maxByOrNull { it.recordedCreatedAt ?: 0L }
                val latestRepair = customerRepairs.maxByOrNull { it.bookingTimestamp }
                customer.copy(
                    mobileNumber = customer.mobileNumber.ifBlank { latestOrder?.mobileNumber.orEmpty().ifBlank { latestRepair?.mobileNumber.orEmpty() } },
                    address = customer.address.ifBlank { latestOrder?.address.orEmpty().ifBlank { latestRepair?.address.orEmpty() } },
                    totalOrders = customerOrders.count { it.isDelivered && !it.isCancelled },
                    totalRepairs = customerRepairs.size,
                    totalSpending = SalesAccounting.received(customerOrders).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                )
            }
        }
    val totalCustomersCount: Int get() = customers.size
}

class AdminViewModel(
    private val dataService: DataService = DataServiceLocator.getDataService()
) : ViewModel() {

    private val auth by lazy {
        try {
            FirebaseConfig.getAuth()
        } catch (e: Exception) {
            null
        }
    }

    private var adminAuthRegistration: Pair<com.google.firebase.auth.FirebaseAuth, com.google.firebase.auth.FirebaseAuth.AuthStateListener>? = null
    private val _uiState = MutableStateFlow(AdminUiState())
    val uiState: StateFlow<AdminUiState> = _uiState.asStateFlow()

    fun retryOrdersSync() {
        viewModelScope.launch { dataService.retryAdminOrders() }
    }

    init {
        // Collect products continuously from DataService and update category counts
        viewModelScope.launch {
            dataService.observeProducts().collect { products ->
                _uiState.update { state ->
                    val updatedCategories = state.categories.map { cat ->
                        val count = products.count { p -> p.categoryMatches(cat.slug) || (p.category == cat.category) }
                        cat.copy(productCount = count)
                    }
                    state.copy(products = products, categories = updatedCategories)
                }
            }
        }

        // Collect categories continuously from DataService
        viewModelScope.launch {
            dataService.observeCategories().collect { rawCategories ->
                val currentProducts = _uiState.value.products
                val enriched = rawCategories.map { cat ->
                    val count = currentProducts.count { p -> p.categoryMatches(cat.slug) || (p.category == cat.category) }
                    cat.copy(productCount = count)
                }
                _uiState.update { it.copy(categories = enriched) }
            }
        }

        viewModelScope.launch {
            dataService.observeOrderSyncError().collect { message ->
                _uiState.update { it.copy(ordersSyncError = message) }
            }
        }

        // Collect orders and derive payment transaction records dynamically
        viewModelScope.launch {
            dataService.observeOrders().collect { orders ->
                val dynamicPayments = orders.map { order ->
                    PaymentRecord(order.paymentGatewayRef.ifBlank { "PAY-${order.orderId}" }, order.orderId,
                        order.customerName, order.totalAmount, order.paymentMethod, SalesAccounting.paymentLabel(order),
                        order.orderDate, order.bankSettlementStatus, order.paymentGatewayRef, order.idempotencyKey,
                        canRecord = SalesAccounting.canRecord(order))
                }
                _uiState.update { it.copy(orders = orders, payments = dynamicPayments) }
            }
        }

        // Collect repair bookings
        viewModelScope.launch {
            dataService.observeRepairBookings().collect { repairs ->
                _uiState.update { it.copy(repairs = repairs) }
            }
        }

        // Collect live repair service pricing
        viewModelScope.launch {
            dataService.observeRepairServices().collect { services ->
                _uiState.update { it.copy(repairServices = services) }
            }
        }

        // Collect sell requests
        viewModelScope.launch {
            dataService.observeOldPhoneRequests().collect { requests ->
                _uiState.update { it.copy(sellRequests = requests) }
            }
        }

        // Observe live shop info & settings continuously from DataService
        viewModelScope.launch {
            dataService.observeSettings().collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }

        // Load initial settings if needed
        viewModelScope.launch {
            try {
                val settings = dataService.getSettings()
                _uiState.update { it.copy(settings = settings) }
            } catch (_: Exception) {
            }
        }

        viewModelScope.launch {
            _uiState.map { Triple(it.isAuthenticated, it.isDashboardVisible, it.currentTab) }.distinctUntilChanged().collectLatest { (authenticated, visible, tab) ->
                if (!authenticated) _uiState.update { it.copy(customers = emptyList()) }
                else if (visible && (tab == AdminTab.CUSTOMERS || tab == AdminTab.DASHBOARD)) try {
                    val profiles = dataService.getCustomers()
                    _uiState.update { it.copy(customers = profiles) }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { _uiState.update { it.copy(customers = emptyList(), toastMessage = "Customer sync failed.") } }
            }
        }

        viewModelScope.launch {
            _uiState.map { Triple(it.isAuthenticated, it.isDashboardVisible, it.currentTab == AdminTab.REELS) }
                .distinctUntilChanged().collectLatest { (authenticated, visible, onTab) ->
                    if (authenticated && visible && onTab) {
                        dataService.observeAdminReels().collect { reels ->
                            _uiState.update { it.copy(reels = reels) }
                        }
                    } else {
                        _uiState.update { it.copy(reels = emptyList()) }
                    }
                }
        }

        viewModelScope.launch {
            _uiState.map { Triple(it.isAuthenticated, it.isDashboardVisible, it.currentTab == AdminTab.REVIEWS) }
                .distinctUntilChanged().collectLatest { (signedIn, visible, onTab) ->
                    if (!signedIn || !visible || !onTab) _uiState.update { it.copy(reviews = emptyList()) }
                    else dataService.observeReviewModeration().catch {
                        _uiState.update { it.copy(reviews = emptyList(), toastMessage = "Could not load reviews.") }
                    }.collect { reviews -> _uiState.update { it.copy(reviews = reviews) } }
                }
        }

        // Observe Firebase Auth state and verify administrator authorization
        try {
            val adminAuth = auth
            val listener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { fbAuth ->
                val user = fbAuth.currentUser
                if (user != null) {
                    viewModelScope.launch {
                        val isAuthorized = AdminAuthService.verifyAdminAuthorization(user)
                        if (auth?.currentUser?.uid != user.uid) return@launch
                        if (isAuthorized) {
                            _uiState.update {
                                it.copy(
                                    isAuthenticated = true,
                                    adminEmail = user.email ?: user.displayName ?: "Admin"
                                )
                            }
                        } else {
                            // Customer account: do not grant admin privileges
                            _uiState.update {
                                it.copy(
                                    isAuthenticated = false,
                                    adminEmail = null
                                )
                            }
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isAuthenticated = false,
                            adminEmail = null
                        )
                    }
                }
            }
            if (adminAuth != null) {
                adminAuthRegistration = adminAuth to listener
                adminAuth.addAuthStateListener(listener)
            }
        } catch (e: Exception) {
            // Safe fallback
        }

        // Check for pending Web OAuth results in case Activity was recreated
        try {
            auth?.pendingAuthResult?.let { pending ->
                Log.i("AdminViewModel", "Found pendingAuthResult during ViewModel initialization; attaching listener")
                pending.addOnSuccessListener { result ->
                    Log.i("AdminViewModel", "pendingAuthResult on init succeeded for user: ${result.user?.email}")
                    handleAuthResult(result) { _, _ -> }
                }.addOnFailureListener { error ->
                    Log.w("AdminViewModel", "pendingAuthResult on init failed: ${error.javaClass.simpleName} - ${error.message}")
                }
            }
        } catch (e: Exception) {
            Log.w("AdminViewModel", "Error checking pendingAuthResult on init: ${e.message}")
        }
    }

    /**
     * Authenticate Administrator using Google Sign-In with CredentialManager.
     * Enforces server-side authorization check before granting admin dashboard access.
     */
    fun signInWithGoogleToken(idToken: String, onComplete: (Boolean, String?) -> Unit) {
        val fbAuth = auth ?: run {
            Log.e("AdminViewModel", "Firebase Auth is null in signInWithGoogleToken")
            onComplete(false, "Firebase Authentication is currently unavailable.")
            return
        }

        _uiState.update { it.copy(isAuthenticating = true) }
        Log.i("AdminViewModel", "Authenticating Firebase with Google ID token credential")
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        fbAuth.signInWithCredential(credential)
            .addOnSuccessListener { result ->
                Log.i("AdminViewModel", "Firebase signInWithCredential succeeded for user: ${result.user?.email}")
                handleAuthResult(result, onComplete)
            }
            .addOnFailureListener { error ->
                _uiState.update { it.copy(isAuthenticating = false) }
                val errorMsg = AdminAuthService.parseAuthError(error)
                Log.e("AdminViewModel", "Firebase signInWithCredential failed: ${error.javaClass.simpleName} ($errorMsg)", error)
                onComplete(false, errorMsg)
            }
    }

    /**
     * Authenticate Administrator using Firebase OAuthProvider with Activity flow.
     * This web OAuth flow leverages the authorized Firebase Web Client ID and does NOT
     * require manual SHA-1 fingerprint registration in Firebase Console.
     */
    fun signInWithGoogleProvider(activity: Activity, onComplete: (Boolean, String?) -> Unit) {
        val fbAuth = auth ?: run {
            Log.e("AdminViewModel", "Firebase Auth is null in signInWithGoogleProvider")
            onComplete(false, "Firebase Authentication is currently unavailable.")
            return
        }

        _uiState.update { it.copy(isAuthenticating = true) }
        val provider = OAuthProvider.newBuilder("google.com").apply {
            addCustomParameter("prompt", "select_account")
        }.build()

        val pending = fbAuth.pendingAuthResult
        if (pending != null) {
            Log.i("AdminViewModel", "Found existing pendingAuthResult; attaching callbacks")
            pending.addOnSuccessListener { result ->
                Log.i("AdminViewModel", "Pending auth succeeded for user: ${result.user?.email}")
                handleAuthResult(result, onComplete)
            }.addOnFailureListener { error ->
                _uiState.update { it.copy(isAuthenticating = false) }
                val errorMsg = AdminAuthService.parseAuthError(error, activity)
                Log.e("AdminViewModel", "Pending auth failed: ${error.javaClass.simpleName} ($errorMsg)", error)
                onComplete(false, errorMsg)
            }
            return
        }

        Log.i("AdminViewModel", "Launching startActivityForSignInWithProvider on activity: ${activity.localClassName}")
        fbAuth.startActivityForSignInWithProvider(activity, provider)
            .addOnSuccessListener { result ->
                Log.i("AdminViewModel", "startActivityForSignInWithProvider succeeded for user: ${result.user?.email}")
                handleAuthResult(result, onComplete)
            }
            .addOnFailureListener { error ->
                _uiState.update { it.copy(isAuthenticating = false) }
                val errorMsg = AdminAuthService.parseAuthError(error, activity)
                Log.e("AdminViewModel", "startActivityForSignInWithProvider failed: ${error.javaClass.simpleName} ($errorMsg)", error)
                onComplete(false, errorMsg)
            }
    }

    /**
     * Authenticate Administrator using Firebase Email & Password Sign-In.
     * Enforces exact same authorized admin check (allowlist, custom claims, Firestore /admins)
     * and signs out immediately if unauthorized.
     */
    fun signInWithEmailPassword(email: String, password: String, onComplete: (Boolean, String?) -> Unit) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            onComplete(false, "Please enter a valid administrator email address.")
            return
        }
        if (password.isBlank()) {
            onComplete(false, "Please enter your administrator password.")
            return
        }

        val fbAuth = auth ?: run {
            Log.e("AdminViewModel", "Firebase Auth is null in signInWithEmailPassword")
            onComplete(false, "Firebase Authentication is currently unavailable.")
            return
        }

        _uiState.update { it.copy(isAuthenticating = true) }
        Log.i("AdminViewModel", "Authenticating Admin with Email/Password: $trimmedEmail")
        fbAuth.signInWithEmailAndPassword(trimmedEmail, password)
            .addOnSuccessListener { result ->
                Log.i("AdminViewModel", "Firebase Email/Password signIn succeeded for: ${result.user?.email}")
                handleAuthResult(result, onComplete)
            }
            .addOnFailureListener { error ->
                _uiState.update { it.copy(isAuthenticating = false) }
                val errorMsg = AdminAuthService.parseAuthError(error, isEmailPassword = true)
                Log.e("AdminViewModel", "Firebase Email/Password signIn failed: ${error.javaClass.simpleName} ($errorMsg)", error)
                onComplete(false, errorMsg)
            }
    }

    private fun handleAuthResult(result: AuthResult, onComplete: (Boolean, String?) -> Unit) {
        val user = result.user
        if (user == null) {
            _uiState.update { it.copy(isAuthenticating = false) }
            onComplete(false, "Authentication failed. No user profile returned.")
            return
        }

        // Verify server-side authorization (Requirement 7)
        viewModelScope.launch {
            val isAuthorized = AdminAuthService.verifyAdminAuthorization(user)
            _uiState.update { it.copy(isAuthenticating = false) }

            if (isAuthorized) {
                _uiState.update {
                    it.copy(
                        isAuthenticated = true,
                        adminEmail = user.email ?: user.displayName ?: "Admin",
                        toastMessage = "Welcome, ${user.displayName ?: user.email ?: "Administrator"}!"
                    )
                }
                onComplete(true, null)
            } else {
                // Customer or unauthorized account
                auth?.signOut()
                _uiState.update {
                    it.copy(
                        isAuthenticated = false,
                        adminEmail = null
                    )
                }
                onComplete(
                    false,
                    "Access Denied: Account '${user.email}' is not registered as an authorized store administrator."
                )
            }
        }
    }

    fun logout() {
        try {
            auth?.signOut()
        } catch (e: Exception) {
            // Ignored
        }
        _uiState.update {
            it.copy(
                isAuthenticated = false,
                currentTab = AdminTab.DASHBOARD,
                adminEmail = null,
                toastMessage = "You have logged out of the Admin Portal."
            )
        }
    }

    fun setDashboardVisible(visible: Boolean) {
        _uiState.update { it.copy(isDashboardVisible = visible) }
    }

    fun setCustomerCodBlocked(id: String, blocked: Boolean) {
        if (!_uiState.value.isAuthenticated) return
        viewModelScope.launch {
            dataService.setCustomerCodBlocked(id, blocked).fold(
                onSuccess = { _uiState.update { state -> state.copy(customers = state.customers.map { if (it.id == id) it.copy(codBlocked = blocked) else it }, toastMessage = "COD preference updated.") } },
                onFailure = { _uiState.update { it.copy(toastMessage = "COD update failed.") } }
            )
        }
    }

    fun selectTab(tab: AdminTab) {
        _uiState.update { it.copy(currentTab = tab, isSidebarOpen = false) }
    }

    fun toggleSidebar(open: Boolean? = null) {
        _uiState.update { it.copy(isSidebarOpen = open ?: !it.isSidebarOpen) }
    }

    // Product actions
    fun addProduct(product: Product) {
        viewModelScope.launch {
            val result = dataService.createProduct(product)
            _uiState.update { it.copy(toastMessage = if (result.isSuccess) "Product added" else
                "Add failed: ${result.exceptionOrNull()?.message ?: "Try again"}") }
        }
    }

    fun updateProduct(updated: Product, original: Product? = null) {
        viewModelScope.launch {
            val result = dataService.updateProduct(updated, original)
            _uiState.update { it.copy(toastMessage = if (result.isSuccess) "Product updated!" else
                "Update failed: ${result.exceptionOrNull()?.message ?: "Try again"}") }
        }
    }

    fun toggleProductActive(productId: String) {
        val prod = _uiState.value.products.find { it.id == productId } ?: return
        val active = !prod.active
        updateProduct(prod.copy(active = active, inStock = active && prod.stock > 0), prod)
    }

    fun updateProductStock(productId: String, newStock: Int) {
        if (newStock < 0) {
            _uiState.update { it.copy(toastMessage = "Stock cannot be negative") }
            return
        }
        val prod = _uiState.value.products.find { it.id == productId } ?: return
        updateProduct(prod.copy(stock = newStock, inStock = prod.active && newStock > 0), prod)
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch {
            val result = dataService.deleteProduct(productId)
            _uiState.update { it.copy(toastMessage = if (result.isSuccess) "Product removed" else
                "Remove failed: ${result.exceptionOrNull()?.message ?: "Try again"}") }
        }
    }

    // Order actions
    fun updateOrderStatus(orderId: String, newStatus: String, note: String = "") {
        val adminIdentity = _uiState.value.adminEmail ?: "Admin"
        viewModelScope.launch {
            val result = dataService.updateOrderStatusWithHistory(
                id = orderId,
                status = newStatus,
                note = note,
                updatedBy = adminIdentity
            )
            result.fold(
                onSuccess = { updatedOrder ->
                    _uiState.update { state ->
                        val updated = state.orders.map {
                            if (it.orderId == orderId) updatedOrder else it
                        }
                        state.copy(orders = updated, toastMessage = "Order $orderId status updated to $newStatus")
                    }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(toastMessage = "Failed: ${err.message}") }
                }
            )
        }
    }

    // Repair actions
    fun updateRepairStatus(bookingId: String, newStatus: String, newCost: String? = null) {
        viewModelScope.launch {
            val result = dataService.updateRepairStatus(bookingId, newStatus, newCost)
            val confirmed = result.getOrElse { error ->
                _uiState.update { it.copy(toastMessage = "Repair update failed: ${error.message}") }
                return@launch
            }
            _uiState.update { state ->
                val updated = state.repairs.map {
                    if (it.bookingId == bookingId) {
                        confirmed
                    } else it
                }
                state.copy(repairs = updated, toastMessage = "Repair $bookingId updated to $newStatus")
            }
        }
    }

    fun saveRepairServices(services: List<RepairService>) {
        viewModelScope.launch {
            val result = dataService.saveRepairServices(services)
            result.fold(
                onSuccess = { saved ->
                    _uiState.update {
                        it.copy(
                            repairServices = saved,
                            toastMessage = "Repair service prices updated in Firestore!"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(toastMessage = "Failed to save repair prices: ${err.message ?: "Permission or network error"}")
                    }
                }
            )
        }
    }

    // Sell requests actions
    fun updateSellRequestStatus(requestId: String, newStatus: String, offerMin: Int? = null, offerMax: Int? = null) {
        viewModelScope.launch {
            dataService.updateOldPhoneRequest(requestId, newStatus, offerMin, offerMax)
            _uiState.update { state ->
                val updated = state.sellRequests.map {
                    if (it.requestId == requestId) {
                        it.copy(
                            status = newStatus,
                            estimatedQuoteMin = offerMin ?: it.estimatedQuoteMin,
                            estimatedQuoteMax = offerMax ?: it.estimatedQuoteMax
                        )
                    } else it
                }
                state.copy(sellRequests = updated, toastMessage = "Sell request $requestId updated!")
            }
        }
    }

    // Category actions
    fun toggleCategoryActive(categoryId: String) {
        viewModelScope.launch {
            dataService.toggleCategoryActive(categoryId)
            _uiState.update { state ->
                val updated = state.categories.map {
                    if (it.id == categoryId) it.copy(isActive = !it.isActive) else it
                }
                val target = state.categories.find { it.id == categoryId }
                val statusStr = if (target?.isActive == true) "Hidden" else "Active"
                state.copy(categories = updated, toastMessage = "Category '${target?.name}' is now $statusStr")
            }
        }
    }

    fun saveCategory(category: CategoryRecord) {
        viewModelScope.launch {
            val result = dataService.saveCategory(category)
            if (result.isSuccess) {
                _uiState.update { state ->
                    val existingIdx = state.categories.indexOfFirst { it.id == category.id }
                    val updatedList = if (existingIdx != -1) {
                        state.categories.map { if (it.id == category.id) category else it }
                    } else {
                        state.categories + category
                    }.sortedBy { it.displayOrder }
                    state.copy(
                        categories = updatedList,
                        toastMessage = "Category '${category.name}' saved successfully!"
                    )
                }
            } else {
                _uiState.update { it.copy(toastMessage = "Could not save category: ${result.exceptionOrNull()?.message}") }
            }
        }
    }

    fun deleteCategory(categoryId: String, reassignToSlug: String? = null) {
        viewModelScope.launch {
            val cat = _uiState.value.categories.find { it.id == categoryId }
            val catName = cat?.name ?: "Category"
            val result = dataService.deleteCategory(categoryId, reassignToSlug)
            if (result.isSuccess) {
                _uiState.update { state ->
                    state.copy(
                        categories = state.categories.filterNot { it.id == categoryId },
                        toastMessage = if (!reassignToSlug.isNullOrBlank()) {
                            "Deleted '$catName'. Products reassigned to '$reassignToSlug'."
                        } else {
                            "Category '$catName' deleted successfully."
                        }
                    )
                }
            } else {
                _uiState.update { it.copy(toastMessage = "Failed to delete category") }
            }
        }
    }

    fun addCategory(name: String, slug: String) {
        val nextOrder = (_uiState.value.categories.maxOfOrNull { it.displayOrder } ?: 0) + 1
        val newCat = CategoryRecord(
            id = "cat-${slug.ifBlank { System.currentTimeMillis().toString() }}",
            name = name,
            slug = slug,
            category = ProductCategory.ACCESSORIES,
            isActive = true,
            productCount = 0,
            displayOrder = nextOrder
        )
        saveCategory(newCat)
    }

    // Review actions
    fun toggleReviewApproval(reviewId: String) {
        val review = _uiState.value.reviews.find { it.review.id == reviewId } ?: return
        viewModelScope.launch {
            try {
                dataService.setReviewApproval(reviewId, !review.isApproved)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                _uiState.update { it.copy(toastMessage = "Could not update review approval.") }
            }
        }

    }

    // Report filter
    fun recordOrderPayment(id: String) {
        if (!_uiState.value.isAuthenticated || _uiState.value.recordingPaymentId != null) return
        _uiState.update { it.copy(recordingPaymentId = id) }
        viewModelScope.launch {
            try {
                val result = dataService.recordOrderPayment(id)
                _uiState.update { it.copy(toastMessage = if (result.isSuccess) "Payment received and saved." else
                    "Payment not confirmed: ${result.exceptionOrNull()?.message ?: "Retry"}") }
            } finally { _uiState.update { it.copy(recordingPaymentId = null) } }
        }
    }

    fun setReportFilter(filter: String) {
        _uiState.update { it.copy(selectedReportFilter = filter) }
    }

    // Settings actions
    fun updateSettings(newSettings: ShopSettings) {
        viewModelScope.launch {
            val result = dataService.saveSettings(newSettings)
            if (result.isSuccess) {
                val saved = result.getOrNull() ?: newSettings
                _uiState.update {
                    it.copy(
                        settings = saved,
                        toastMessage = "Shop information updated and synced in real time!"
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        toastMessage = "Failed to save shop information: ${result.exceptionOrNull()?.message ?: "Permission or network error"}"
                    )
                }
            }
        }
    }

    // Reel Management actions
    fun createReel(reel: ReelItem) {
        viewModelScope.launch {
            val result = dataService.createReel(reel)
            if (result.isSuccess) {
                _uiState.update { it.copy(toastMessage = "Reel '${reel.title}' published successfully!") }
            } else {
                _uiState.update { it.copy(toastMessage = "Reel publish failed: ${reelSyncError(result.exceptionOrNull())}") }
            }
        }
    }

    fun updateReel(reel: ReelItem) {
        viewModelScope.launch {
            val result = dataService.updateReel(reel)
            if (result.isSuccess) {
                _uiState.update { it.copy(toastMessage = "Reel '${reel.title}' updated!") }
            } else {
                _uiState.update { it.copy(toastMessage = "Reel update failed: ${reelSyncError(result.exceptionOrNull())}") }
            }
        }
    }

    fun toggleReelPublish(reel: ReelItem) {
        val updated = reel.copy(isPublished = !reel.isPublished)
        updateReel(updated)
    }

    fun deleteReel(reelId: String) {
        viewModelScope.launch {
            val result = dataService.deleteReel(reelId)
            if (result.isSuccess) {
                _uiState.update { it.copy(toastMessage = "Reel deleted successfully!") }
            } else {
                _uiState.update { it.copy(toastMessage = "Could not delete reel: ${result.exceptionOrNull()?.message}") }
            }
        }
    }

    fun setUploadingProgress(isUploading: Boolean, progress: Int = 0) {
        _uiState.update { it.copy(isUploadingReel = isUploading, uploadReelProgress = progress) }
    }

    fun dismissToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    override fun onCleared() {
        adminAuthRegistration?.let { (auth, listener) -> auth.removeAuthStateListener(listener) }
        adminAuthRegistration = null
        super.onCleared()
    }
}


private fun reelSyncError(error: Throwable?): String {
    val code = (error as? com.google.firebase.firestore.FirebaseFirestoreException)?.code
    return when (code) {
        com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Admin permission denied"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> "Firebase quota reached"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE -> "Network or Firebase unavailable"
        com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAUTHENTICATED -> "Sign in again"
        else -> "Cloud save not confirmed. Retry after checking connection."
    }
}
