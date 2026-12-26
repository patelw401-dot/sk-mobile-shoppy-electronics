package com.example

import android.os.Bundle
import android.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.Alignment
import com.razorpay.Checkout
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.example.payment.service.RazorpayTestClient
import com.example.payment.service.CheckoutAction
import com.example.payment.service.recoveredCheckoutAction
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.example.admin.auth.AdminAuthService
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.admin.ui.AdminDashboardLayout
import com.example.admin.viewmodel.AdminViewModel
import com.example.data.service.DataServiceLocator
import com.example.data.storage.LocalStorageManager
import com.example.model.ProductCategory
import com.example.ui.components.AppBottomNavBar
import com.example.ui.components.AppHeader
import com.example.ui.components.MobileMenuDrawerSheet
import com.example.ui.components.ProfileSheet
import com.example.ui.components.UpdateAvailableDialog
import com.example.update.AppUpdateChecker
import com.example.update.AppUpdateInfo
import com.example.update.UpdateDownloadService
import com.example.update.showUpdatePrompt
import com.example.ui.screens.CartScreen
import com.example.ui.screens.CheckoutScreen
import com.example.ui.screens.ContactScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.MyOrdersScreen
import com.example.ui.screens.NotificationCenterScreen
import com.example.ui.screens.OldPhoneScreen
import com.example.ui.screens.OrderDetailScreen
import com.example.ui.screens.OrderSuccessScreen
import com.example.ui.screens.ProductDetailScreen
import com.example.ui.screens.ProductsScreen
import com.example.ui.screens.ReelsScreen
import com.example.ui.screens.RepairBookingScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WELCOME_SPLASH_HOLD_MS
import com.example.ui.screens.WELCOME_SPLASH_EXIT_MS
import com.example.ui.theme.BlackBackground
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.AppScreen
import com.example.viewmodel.ShopViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
    var testPaymentBusy by mutableStateOf(false)
        private set
    private val paymentShopViewModel by lazy { androidx.lifecycle.ViewModelProvider(this)[ShopViewModel::class.java] }
    private val testClient by lazy { RazorpayTestClient(applicationContext) }
    private var checkoutOwner: String? = null
    private var checkoutSession: String? = null

    private fun testNotice(title: String, message: String) {
        if (!isFinishing && !isDestroyed) AlertDialog.Builder(this)
            .setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private fun showTestResult(id: String, result: JSONObject) {
        check(result.has("testMode") && result.optBoolean("testMode") == testClient.testMode && result.optString("sessionId") == id)
        when (result.optString("status")) {
            "fulfilled" -> {
                val orderId = result.getString("orderId")
                check(orderId == (if (testClient.testMode) "TEST-RZP-" else "RZP-") + id)
                val owner = checkNotNull(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser).uid
                val state = paymentShopViewModel.uiState.value
                check(state.customerUid == owner)
                val matches = testClient.matchesPaidCart(id, state.cartItems)
                testClient.clearClosedSession(id, result)
                paymentShopViewModel.completeVerifiedOnlineOrder(owner, matches)
                testNotice("Payment verified", "Order " + orderId + " created. " +
                    if (matches || state.cartItems.isEmpty()) "View My Orders." else "View My Orders. Your changed or unrecognized cart was retained; review it before ordering again.")
            }
            "abandoned", "superseded" -> {
                testClient.clearClosedSession(id, result)
                testNotice("Unused checkout closed", "You can start a new order safely.")
            }
            "refund_processed" -> {
                testClient.clearClosedSession(id, result)
                testNotice("Refund processed", "Verify actual credit to the original payment method.")
            }
            "ready" -> testNotice("Payment not confirmed", "Return to your cart to review the current total. If money was deducted, do not pay again.")
            "online_disabled" -> testNotice("Online payment paused", "Check My Orders if you already paid. Do not pay twice.")
            "payment_pending" -> testNotice("Payment under review", "A payment attempt was found. Check My Orders and contact the shop before paying again.")
            "creating" -> testNotice("Payment session pending", "Do not start a new payment. Existing gateway session needs reconciliation.")
            else -> testNotice("Payment status: " + result.optString("status"), "Do not pay again. Recover the existing payment or contact the store owner.")
        }
    }

    private fun openExistingCheckout(user: String, id: String, result: JSONObject, expectedPaise: Long) {
        check(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == user)
        check(result.has("testMode") && result.optBoolean("testMode") == testClient.testMode && result.optString("sessionId") == id && result.optString("status") == "ready")
        val key = result.getString("clientKeyId")
        val gatewayId = result.getString("gatewayOrderId")
        val amount = result.getLong("amountPaise")
        check(key.matches(Regex(if (testClient.testMode) "rzp_test_[A-Za-z0-9]+" else "rzp_live_[A-Za-z0-9]+")) && gatewayId.matches(Regex("order_[A-Za-z0-9]+")))
        check(result.getString("currency") == "INR" && amount == expectedPaise && amount >= 100L && amount <= Int.MAX_VALUE.toLong()) { "Server total differs. Do not pay; contact owner to reconcile this session." }
        checkoutOwner = user
        checkoutSession = id
        val checkout = Checkout()
        checkout.setKeyID(key)
        checkout.open(this@MainActivity, JSONObject().put("name", if (testClient.testMode) "SK Mobile - TEST" else "SK Mobile Shoppy and Electronics")
            .put("description", if (testClient.testMode) "Test payment only - no real charge" else "Online order payment")
            .put("order_id", gatewayId).put("currency", "INR").put("amount", amount)
            .put("retry", JSONObject().put("enabled", false)))
    }

    fun startTestCheckout(payload: JSONObject, expectedPaise: Long, isCurrent: () -> Boolean) {
        val buyer = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
        if (buyer?.email.equals("skmobileshoppyandelectronics@gmail.com", ignoreCase = true)) {
            testNotice("Checkout unavailable", "Admin accounts cannot place customer orders.")
            return
        }
        if (BuildConfig.ORDER_API.isBlank() || testPaymentBusy) return
        testPaymentBusy = true
        lifecycleScope.launch {
            try {
                // Reconcile before starting any new order; never create a second gateway order.
                val originalUser = checkNotNull(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser).uid
                val submittedCart = paymentShopViewModel.uiState.value.cartItems
                fun currentCheckout(): Boolean {
                    val state = paymentShopViewModel.uiState.value
                    return isCurrent() && state.cartStockReady && state.shopInfo.onlinePaymentEnabled && state.currentScreen == AppScreen.CHECKOUT &&
                        state.customerUid == originalUser && state.cartItems == submittedCart &&
                        com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == originalUser
                }
                check(currentCheckout() && submittedCart.isNotEmpty() && payload.getLong("expectedAmountPaise") == expectedPaise)
                val existing = testClient.discoverPending()
                if (!currentCheckout()) return@launch
                if (existing != null) {
                    check(testClient.pendingId() == existing)
                    val recovered = testClient.call("recover", JSONObject().put("sessionId", existing).put("checkout", payload))
                    check(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == originalUser)
                    check(recovered.get("testMode") == testClient.testMode && recovered.getString("sessionId") == existing)
                    when (recoveredCheckoutAction(
                        recovered.getString("status"), expectedPaise, recovered.optLong("amountPaise", -1L),
                        recovered.optString("currency"), recovered.opt("checkoutMatched") == true,
                        recovered.opt("canStartNew") == true, currentCheckout()
                    )) {
                        CheckoutAction.RESUME -> {
                            testClient.rememberMatchedQuote(existing, payload)
                            openExistingCheckout(originalUser, existing, recovered, expectedPaise)
                            return@launch
                        }
                        CheckoutAction.BLOCK -> {
                            testNotice("Checkout changed", "The previous payment does not match this checkout. No payment opened. Review your cart or contact the shop.")
                            return@launch
                        }
                        CheckoutAction.SHOW_STATUS -> {
                            showTestResult(existing, recovered)
                            return@launch
                        }
                        CheckoutAction.START_NEW -> testClient.clearClosedSession(existing, recovered)
                    }
                }
                val available = testClient.call("availability", JSONObject())
                if (!currentCheckout()) return@launch
                check(available.has("testMode") && available.optBoolean("testMode") == testClient.testMode && available.optBoolean("checkoutEnabled")) { "Online checkout is not enabled." }
                check(testClient.testMode || available.optBoolean("publicCheckout") || expectedPaise <= 1000L) { "Live pilot limit ₹10." }
                val id = testClient.sessionFor(payload)
                val user = originalUser
                val result = testClient.call("start", JSONObject(payload.toString()).put("sessionId", id).put("publicCheckoutVersion", 1))
                check(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == user)
                check(result.has("testMode") && result.optBoolean("testMode") == testClient.testMode && result.optString("sessionId") == id)
                if (result.optString("status") != "ready") {
                    showTestResult(id, testClient.call("recover", JSONObject().put("sessionId", id)))
                    return@launch
                }
                if (currentCheckout()) openExistingCheckout(user, id, result, expectedPaise)
                return@launch
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                checkoutOwner = null
                checkoutSession = null
                testNotice("Online checkout unavailable", "No order has been confirmed by the app. Tap Pay Order to check the existing payment before any new payment. If money was deducted, check My Orders and do not pay again.")
            } finally {
                if (checkoutSession == null) testPaymentBusy = false
            }
        }
    }

    fun recoverTestCheckout() {
        if (BuildConfig.ORDER_API.isBlank() || testPaymentBusy) return
        testPaymentBusy = true
        lifecycleScope.launch {
            try {
                val user = checkNotNull(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser).uid
                val id = testClient.discoverPending()
                if (id == null) testNotice("Payment recovery", "No pending checkout on this account.")
                else {
                    val result = testClient.call("recover", JSONObject().put("sessionId", id))
                    check(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == user)
                    showTestResult(id, result)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { testNotice("Recovery incomplete", "Check connection and configuration. Do not create a second payment.") }
            finally { testPaymentBusy = false }
        }
    }

    override fun onPaymentSuccess(razorpayPaymentID: String?, paymentData: PaymentData?) {
        val owner = checkoutOwner
        val id = checkoutSession
        checkoutOwner = null
        checkoutSession = null
        if (id == null || owner == null || com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid != owner) {
            testPaymentBusy = false
            testNotice("Payment verification needed", "Sign into the original account and use Recover Payment.")
            return
        }
        testPaymentBusy = true
        lifecycleScope.launch {
            try {
                val signature = paymentData?.signature
                val result = if (!signature.isNullOrBlank() && !razorpayPaymentID.isNullOrBlank()) {
                    testClient.call("verify", JSONObject().put("sessionId", id).put("paymentId", razorpayPaymentID).put("signature", signature))
                } else testClient.call("recover", JSONObject().put("sessionId", id))
                check(com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid == owner)
                showTestResult(id, result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { testNotice("Verification pending", "Payment is not confirmed yet. Use Recover Payment; do not pay again.") }
            finally { testPaymentBusy = false }
        }
    }

    override fun onPaymentError(code: Int, response: String?, paymentData: PaymentData?) {
        checkoutOwner = null
        checkoutSession = null
        testPaymentBusy = false
        testNotice("Checkout closed or failed", "No order confirmed by the app. Tap Pay Order to check the same payment. If money was deducted, do not pay again.")
    }

    private val pushPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) com.example.notification.PushRegistration.sync(applicationContext)
    }
    private val pushAuthListener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { auth ->
        if (auth.currentUser != null) {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                val prefs = getSharedPreferences("push_permission", MODE_PRIVATE)
                if (!prefs.getBoolean("asked", false)) {
                    prefs.edit().putBoolean("asked", true).apply()
                    pushPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        com.example.notification.PushRegistration.sync(applicationContext)
    }

    override fun onStart() {
        super.onStart()
        if (com.example.data.firebase.FirebaseConfig.isConfigured(this)) {
            com.example.data.firebase.FirebaseConfig.getAuth().addAuthStateListener(pushAuthListener)
        }
    }

    override fun onStop() {
        if (com.example.data.firebase.FirebaseConfig.isConfigured(this)) {
            com.example.data.firebase.FirebaseConfig.getAuth().removeAuthStateListener(pushAuthListener)
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalStorageManager.getInstance(applicationContext)
        DataServiceLocator.initialize(applicationContext)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                SKMobileApp(shopViewModel = paymentShopViewModel)
            }
        }
    }
}

@Composable
fun SKMobileApp(
    shopViewModel: ShopViewModel = viewModel(),
    adminViewModel: AdminViewModel? = null
) {
    var showSplash by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(WELCOME_SPLASH_HOLD_MS.toLong())
        showSplash = false
    }

    Crossfade(
        targetState = showSplash,
        animationSpec = tween(durationMillis = WELCOME_SPLASH_EXIT_MS),
        label = "splash_crossfade"
    ) { showingSplash ->
        if (showingSplash) {
            SplashScreen()
        } else {
            SKMobileMainContent(
                shopViewModel = shopViewModel,
                adminViewModel = adminViewModel
            )
        }
    }
}

@Composable
private fun SKMobileMainContent(
    shopViewModel: ShopViewModel,
    adminViewModel: AdminViewModel?
) {
    val shopUiState by shopViewModel.uiState.collectAsState()
    val formSession = shopUiState.customerSession
    val currentScreen = shopUiState.currentScreen
    val collapsibleHeader = currentScreen == AppScreen.HOME || currentScreen == AppScreen.PRODUCTS
    var headerVisible by remember(currentScreen, shopUiState.selectedCategorySlug) { mutableStateOf(true) }
    val scrollThreshold = with(LocalDensity.current) { 24.dp.toPx() }
    val headerScrollConnection = remember(currentScreen, shopUiState.selectedCategorySlug, scrollThreshold) {
        object : NestedScrollConnection {
            private var dragDistance = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || kotlin.math.abs(available.y) <= kotlin.math.abs(available.x)) return Offset.Zero
                val delta = available.y
                if ((dragDistance > 0f && delta < 0f) || (dragDistance < 0f && delta > 0f)) dragDistance = 0f
                dragDistance += delta
                if (dragDistance <= -scrollThreshold && headerVisible) {
                    headerVisible = false
                    dragDistance = 0f
                } else if (dragDistance >= scrollThreshold && !headerVisible) {
                    headerVisible = true
                    dragDistance = 0f
                } else if ((headerVisible && dragDistance > 0f) || (!headerVisible && dragDistance < 0f)) {
                    dragDistance = 0f
                }
                return Offset.Zero
            }
        }
    }
    var notificationDetail by remember(shopUiState.customerUid) { mutableStateOf<com.example.model.AppNotification?>(null) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                shopViewModel.refreshCatalogue(retry = false)
                delay(15 * 60 * 1000L)
            }
        }
    }
    var checkoutVerifyRetry by remember { mutableStateOf(0) }
    val cartKey = shopUiState.cartItems.map { Triple(it.product.id, it.quantity, it.selectedColor) }
    var checkoutVerified by remember(currentScreen, cartKey, shopUiState.customerUid, checkoutVerifyRetry) { mutableStateOf(false) }
    var checkoutVerifyError by remember(currentScreen, cartKey, shopUiState.customerUid, checkoutVerifyRetry) { mutableStateOf<String?>(null) }
    LaunchedEffect(currentScreen, cartKey, shopUiState.customerUid, checkoutVerifyRetry) {
        if (currentScreen == AppScreen.CHECKOUT && shopUiState.isCustomerAuthenticated) {
            try {
                kotlinx.coroutines.withTimeout(20_000L) { shopViewModel.verifyCheckoutCart() }
                checkoutVerified = true
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                checkoutVerifyError = "Could not verify current stock and price. Retry when online."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                checkoutVerifyError = "Cart could not be verified. Check connection, availability and quantity."
            }
        }
    }
    val sessionAuth = remember { runCatching { com.example.data.firebase.FirebaseConfig.getAuth() }.getOrNull() }
    var ownerUid by remember { mutableStateOf<String?>(null) }
    DisposableEffect(sessionAuth) {
        val listener = com.google.firebase.auth.FirebaseAuth.IdTokenListener { auth ->
            val user = auth.currentUser
            ownerUid = user?.takeIf { AdminAuthService.canOpenAdmin(it.email, it.isEmailVerified) }?.uid
        }
        sessionAuth?.addIdTokenListener(listener)
        onDispose { sessionAuth?.removeIdTokenListener(listener) }
    }
    val canOpenAdmin = ownerUid != null && ownerUid == sessionAuth?.currentUser?.uid && AdminAuthService.canOpenAdmin(sessionAuth?.currentUser?.email, sessionAuth?.currentUser?.isEmailVerified == true)
    var updateDismissed by rememberSaveable { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    val updateTransfer by UpdateDownloadService.state.collectAsState()
    val downloadingUpdate = updateTransfer.running
    var updateMessage by remember { mutableStateOf<String?>(null) }

    suspend fun checkUpdate(manual: Boolean) {
        if (checkingUpdate || downloadingUpdate) return
        checkingUpdate = true
        try {
            val latest = AppUpdateChecker.checkForUpdate(context)
            if (latest != null && latest.versionCode != availableUpdate?.versionCode) {
                availableUpdate = latest
                updateDismissed = false
                updateMessage = null
            }
            if (manual) {
                if (latest != null) {
                    UpdateDownloadService.allowManualRetry()
                    updateDismissed = false
                } else {
                    shopViewModel.showToast("No verified new update found. Check your connection and try again later.")
                }
            }
        } finally {
            checkingUpdate = false
        }
    }

    // Recheck on foreground entry, and periodically while the app is visible.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                checkUpdate(false)
                delay(15 * 60 * 1000L)
            }
        }
    }

    LaunchedEffect(shopUiState.toastMessage) {
        shopUiState.toastMessage?.let {
            snackbarHostState.showSnackbar(it)
            shopViewModel.dismissToast()
        }
    }

    // Back handling: pop customer screen stack or return to store
    BackHandler(enabled = currentScreen != AppScreen.HOME) {
        if (currentScreen == AppScreen.ADMIN_DASHBOARD || currentScreen == AppScreen.ADMIN_LOGIN) {
            shopViewModel.navigateTo(AppScreen.HOME)
        } else {
            shopViewModel.navigateBack()
        }
    }

    // Admin screen is never mounted for guests or customers. Legacy navigation
    // targets are redirected without opening a second login screen.
    if (currentScreen == AppScreen.ADMIN_LOGIN || currentScreen == AppScreen.ADMIN_DASHBOARD) {
        LaunchedEffect(currentScreen, canOpenAdmin) {
            if (!canOpenAdmin) shopViewModel.navigateTo(AppScreen.HOME)
            else if (currentScreen == AppScreen.ADMIN_LOGIN) shopViewModel.navigateTo(AppScreen.ADMIN_DASHBOARD)
        }
        if (canOpenAdmin && currentScreen == AppScreen.ADMIN_DASHBOARD) {
            val activeAdminViewModel: AdminViewModel = adminViewModel ?: viewModel(key = "admin-${ownerUid}")
            val adminUiState by activeAdminViewModel.uiState.collectAsState()
            if (adminUiState.isAuthenticated) {
                AdminDashboardLayout(
                    adminViewModel = activeAdminViewModel,
                    uiState = adminUiState,
                    onReturnToStore = { shopViewModel.navigateTo(AppScreen.HOME) }
                )
            }
        }
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            MobileMenuDrawerSheet(
                currentScreen = currentScreen,
                canOpenAdmin = canOpenAdmin,
                updateVersion = availableUpdate?.versionName,
                checkingUpdate = checkingUpdate || downloadingUpdate,
                onCheckUpdate = {
                    if (!downloadingUpdate) {
                        if (availableUpdate != null) {
                            UpdateDownloadService.allowManualRetry()
                            updateMessage = null
                            updateDismissed = false
                            shopViewModel.navigateTo(AppScreen.HOME)
                        } else {
                            shopViewModel.navigateTo(AppScreen.HOME)
                            coroutineScope.launch { checkUpdate(true) }
                        }
                    }
                },
                cartCount = shopUiState.cartItemCount,
                userName = shopUiState.userName,
                unreadNotificationCount = shopUiState.unreadNotificationCount,
                shopInfo = shopUiState.shopInfo,
                onNavigate = { screen ->
                    coroutineScope.launch { drawerState.close() }
                    shopViewModel.navigateTo(screen)
                },
                onProfileClick = {
                    coroutineScope.launch { drawerState.close() }
                    shopViewModel.setLoginSheetVisible(true)
                },
                onClose = {
                    coroutineScope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(BlackBackground),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                if (currentScreen == AppScreen.HOME) {
                    Box(Modifier.statusBarsPadding()) {
                        AnimatedVisibility(visible = headerVisible, enter = expandVertically(), exit = shrinkVertically()) {
                    AppHeader(
                        cartCount = shopUiState.cartItemCount,
                        searchQuery = shopUiState.searchQuery,
                        shopInfo = shopUiState.shopInfo,
                        onSearchChange = { shopViewModel.updateSearchQuery(it) },
                        onSearchSubmit = { shopViewModel.submitSearch() },
                        onCartClick = { shopViewModel.navigateTo(AppScreen.CART) },
                        onProfileClick = { shopViewModel.setLoginSheetVisible(true) },
                        onLogoClick = { shopViewModel.navigateTo(AppScreen.HOME) },
                        onMenuClick = { coroutineScope.launch { drawerState.open() } },
                        notificationCount = shopUiState.unreadNotificationCount,
                        onNotificationClick = { shopViewModel.navigateTo(AppScreen.NOTIFICATIONS) }
                    )
                        }
                    }
                }
            },
            bottomBar = {
                AppBottomNavBar(
                    currentScreen = currentScreen,
                    cartCount = shopUiState.cartItemCount,
                    onAccountClick = { shopViewModel.setLoginSheetVisible(true) },
                    accountSelected = shopUiState.isLoginSheetVisible,
                    onNavigate = { screen -> shopViewModel.navigateTo(screen) }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .then(if (collapsibleHeader) Modifier.nestedScroll(headerScrollConnection) else Modifier)
            ) {
                when (currentScreen) {
                    AppScreen.HOME -> {
                        HomeScreen(
                            featuredProducts = shopUiState.products,
                            recentProductIds = shopUiState.recentProductIds,
                            onViewSection = { section, ids -> shopViewModel.openHomeSection(section, ids) },
                            repairServices = shopUiState.repairServices,
                            customerReviews = shopUiState.reviews,
                            categories = shopUiState.activeCategories,
                            shopInfo = shopUiState.shopInfo,
                            onSelectProduct = { prod ->
                                shopViewModel.selectProduct(prod)
                                shopViewModel.navigateTo(AppScreen.PRODUCT_DETAIL)
                            },
                            onAddToCart = { prod -> shopViewModel.addToCart(prod) },
                            onBuyNow = { prod ->
                                shopViewModel.buyNow(prod)
                            },
                            onCategoryClick = { cat ->
                                shopViewModel.filterByCategory(cat)
                                shopViewModel.navigateTo(AppScreen.PRODUCTS)
                            },
                            onCategoryRecordClick = { cat ->
                                shopViewModel.filterByCategoryRecord(cat)
                            },
                            onNavigate = { screen ->
                                if (screen == AppScreen.PRODUCTS) {
                                    shopViewModel.updateSearchQuery("")
                                    shopViewModel.filterByCategory(com.example.model.ProductCategory.ALL)
                                } else shopViewModel.navigateTo(screen)
                            },
                            onBookRepairProblem = { prob ->
                                shopViewModel.bookRepairWithProblem(prob)
                                shopViewModel.navigateTo(AppScreen.REPAIR_BOOKING)
                            }
                        )
                    }

                    AppScreen.PRODUCTS -> {
                        ProductsScreen(
                            products = shopUiState.products,
                            catalogueLoading = shopUiState.catalogueLoading,
                            catalogueError = shopUiState.catalogueError,
                            onRetryCatalogue = { shopViewModel.refreshCatalogue() },
                            homeSectionTitle = shopUiState.homeSectionTitle,
                            homeSectionProductIds = shopUiState.homeSectionProductIds,
                            onClearHomeSection = { shopViewModel.clearHomeSection() },
                            headerVisible = headerVisible,
                            selectedCategory = shopUiState.selectedCategory,
                            selectedCategorySlug = shopUiState.selectedCategorySlug,
                            activeCategories = shopUiState.activeCategories,
                            searchQuery = shopUiState.searchQuery,
                            sortOption = shopUiState.sortOption,
                            onCategorySelect = { shopViewModel.filterByCategory(it) },
                            onCategoryRecordSelect = { shopViewModel.filterByCategoryRecord(it) },
                            onSortSelect = { shopViewModel.updateSortOption(it) },
                            onClearSearch = { shopViewModel.updateSearchQuery("") },
                            onSearchChange = { shopViewModel.updateSearchQuery(it) },
                            onCartClick = { shopViewModel.navigateTo(AppScreen.CART) },
                            onSelectProduct = { prod ->
                                shopViewModel.selectProduct(prod)
                                shopViewModel.navigateTo(AppScreen.PRODUCT_DETAIL)
                            },
                            onAddToCart = { prod -> shopViewModel.addToCart(prod) },
                            onBuyNow = { prod ->
                                shopViewModel.buyNow(prod)
                            },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.REELS -> {
                        ReelsScreen(
                            reels = shopUiState.reels,
                            isMuted = shopUiState.isReelMuted,
                            onToggleMute = { shopViewModel.toggleReelMute() },
                            onLikeClick = { reelId -> shopViewModel.toggleReelLike(reelId) },
                            onShareClick = { reelId -> shopViewModel.shareReel(reelId) },
                            onShopNowClick = { productId -> shopViewModel.openReelProduct(productId) },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.PRODUCT_DETAIL -> {
                        shopUiState.selectedProduct?.let { product ->
                            ProductDetailScreen(
                                product = product,
                                relatedProducts = shopUiState.products.filter { it.category == product.category && it.id != product.id },
                                shopInfo = shopUiState.shopInfo,
                                onAddToCart = { prod -> shopViewModel.addToCart(prod) },
                                onBuyNow = { prod ->
                                    shopViewModel.buyNow(prod)
                                },
                                onSelectRelatedProduct = { prod ->
                                    shopViewModel.selectProduct(prod)
                                },
                                onBack = { shopViewModel.navigateBack() }
                            )
                        } ?: run {
                            shopViewModel.navigateTo(AppScreen.PRODUCTS)
                        }
                    }

                    AppScreen.CART -> {
                        CartScreen(
                            cartItems = shopUiState.cartItems,
                            catalogue = shopUiState.products,
                            onRefreshStock = { shopViewModel.refreshCatalogue() },
                            subtotal = shopUiState.cartSubtotal,
                            total = shopUiState.cartTotal,
                            totalSavings = shopUiState.cartTotalSavings,
                            deliveryFee = shopUiState.deliveryFee,
                            onIncreaseQuantity = { id -> shopViewModel.updateCartQuantity(id, 1) },
                            onDecreaseQuantity = { id -> shopViewModel.updateCartQuantity(id, -1) },
                            onRemoveItem = { id -> shopViewModel.removeFromCart(id) },
                            onContinueShopping = { shopViewModel.navigateTo(AppScreen.PRODUCTS) },
                            onProceedToCheckout = shopViewModel::proceedToCheckout,
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.CHECKOUT -> key(formSession) {
                        if (canOpenAdmin) {
                            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text("Admin accounts cannot place customer orders.")
                                TextButton(onClick = { shopViewModel.navigateTo(AppScreen.CART) }) { Text("Return to cart") }
                            }
                        } else if (!shopUiState.cartStockReady && !shopUiState.isSubmittingOrder) {
                            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text("Check product availability and quantities before checkout.")
                                TextButton(onClick = { shopViewModel.navigateTo(AppScreen.CART) }) { Text("Review cart") }
                                TextButton(onClick = { shopViewModel.navigateTo(AppScreen.MY_ORDERS) }) { Text("My orders / recover payment") }
                            }
                        } else if (shopUiState.isCustomerAuthenticated && !checkoutVerified) {
                            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                if (checkoutVerifyError == null) CircularProgressIndicator()
                                Text(checkoutVerifyError ?: "Checking current prices and stock…")
                                if (checkoutVerifyError != null) TextButton(onClick = { checkoutVerifyRetry++ }) { Text("Retry") }
                                TextButton(onClick = { shopViewModel.navigateTo(AppScreen.CART) }) { Text("Return to cart") }
                                TextButton(onClick = { shopViewModel.navigateTo(AppScreen.MY_ORDERS) }) { Text("My orders / recover payment") }
                            }
                        } else CheckoutScreen(
                            checkCod = shopViewModel::customerCodAllowed,
                            codPreviousTotal = shopUiState.codPreviousTotal,
                            onReviewPrices = shopViewModel::dismissCodReview,
                            cartItems = shopUiState.cartItems,
                            subtotal = shopUiState.cartSubtotal,
                            total = shopUiState.cartTotal,
                            totalSavings = shopUiState.cartTotalSavings,
                            deliveryFee = shopUiState.deliveryFee,
                            defaultName = shopUiState.userName,
                            defaultPhone = shopUiState.userPhone,
                            defaultAddress = shopUiState.userAddress,
                            customerUid = shopUiState.customerUid,
                            shopInfo = shopUiState.shopInfo,
                            isCustomerAuthenticated = shopUiState.isCustomerAuthenticated,
                            onSignInRequired = { shopViewModel.setLoginSheetVisible(true) },
                            isSubmitting = shopUiState.isSubmittingOrder || (context as? MainActivity)?.testPaymentBusy == true,
                            onTestPayment = if (BuildConfig.ORDER_API.isNotBlank() && context is MainActivity) {
                                { payload, amount, isCurrent ->
                                    context.startTestCheckout(payload, amount) {
                                        shopViewModel.uiState.value.customerSession == formSession && isCurrent()
                                    }
                                }
                            } else null,
                            onPlaceOrder = { name, phone, address, city, state, pin, delivery, payment, expected ->
                                shopViewModel.placeOrder(formSession, name, phone, address, city, state, pin, delivery, payment, expected)
                            },
                            onPlaceOfferOrder = { name, phone, address, city, state, pin, delivery, payment, code, expected ->
                                shopViewModel.placeOrder(formSession, name, phone, address, city, state, pin, delivery, payment, expected, code)
                            },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.ORDER_SUCCESS -> {
                        OrderSuccessScreen(
                            order = shopUiState.lastConfirmedOrder,
                            onContinueShopping = {
                                shopViewModel.clearConfirmedOrder()
                                shopViewModel.navigateTo(AppScreen.HOME)
                            },
                            onTrackOrder = { orderId ->
                                shopViewModel.navigateToOrderTracking(orderId)
                            }
                        )
                    }

                    AppScreen.MY_ORDERS -> key(formSession) {
                        MyOrdersScreen(
                            orders = if (shopUiState.customerOrders.isNotEmpty()) shopUiState.customerOrders else shopUiState.pastOrders,
                            isLoading = shopUiState.isOrdersLoading,
                            errorMessage = shopUiState.ordersErrorMessage,
                            onSelectOrder = { order -> shopViewModel.selectOrderForDetail(order) },
                            onRefresh = { shopViewModel.refreshCustomerOrders() },
                            onBrowseShop = { shopViewModel.navigateTo(AppScreen.PRODUCTS) },
                            onBack = { shopViewModel.navigateBack() },
                            products = shopUiState.products,
                            repairs = shopUiState.activeRepairBookings.filter { shopUiState.customerUid != null && it.customerUid == shopUiState.customerUid },
                            onTrackRepair = { shopViewModel.navigateTo(AppScreen.REPAIR_BOOKING) },
                            onRecoverPayment = if (BuildConfig.ORDER_API.isNotBlank() && context is MainActivity) ({ context.recoverTestCheckout() }) else null
                        )
                    }

                    AppScreen.ORDER_DETAIL -> key(formSession) {
                        OrderDetailScreen(
                            order = shopUiState.detailOrder,
                            shopInfo = shopUiState.shopInfo,
                            products = shopUiState.products,
                            onCancelOrder = { orderId, reason ->
                                shopViewModel.cancelCustomerOrder(orderId, reason)
                            },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.REPAIR_BOOKING -> key(formSession) {
                        RepairBookingScreen(
                            initialProblem = shopUiState.preselectedRepairProblem,
                            initialBrand = shopUiState.preselectedRepairBrand,
                            defaultName = shopUiState.userName,
                            defaultPhone = shopUiState.userPhone,
                            defaultAddress = shopUiState.userAddress,
                            shopInfo = shopUiState.shopInfo,
                            repairServices = shopUiState.repairServices,
                            activeBookings = shopUiState.activeRepairBookings.filter { shopUiState.customerUid != null && it.customerUid == shopUiState.customerUid },
                            lastConfirmedBooking = shopUiState.lastConfirmedBooking,
                            isCustomerAuthenticated = shopUiState.isCustomerAuthenticated,
                            isSubmitting = shopUiState.isSubmittingRepair,
                            onSubmitBooking = { name, phone, brand, model, prob, pickup, addr, date, details ->
                                shopViewModel.submitRepairBooking(formSession, name, phone, brand, model, prob, pickup, addr, date, details)
                            },
                            onSubmitWithPhotos = { name, phone, brand, model, prob, pickup, addr, date, details, photos ->
                                shopViewModel.submitRepairBooking(formSession, name, phone, brand, model, prob, pickup, addr, date, details, photos, context.applicationContext)
                            },
                            onDismissConfirmDialog = { shopViewModel.clearConfirmedBooking() },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.OLD_PHONE_BUY, AppScreen.SELL_OLD_PHONE -> {
                        Box(Modifier.fillMaxSize().background(BlackBackground), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            androidx.compose.material3.Text("Old Phone Sales & Exchange — Coming Soon", color = com.example.ui.theme.GoldPrimary, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(24.dp))
                        }
                    }

                    AppScreen.NOTIFICATIONS -> {
                        NotificationCenterScreen(
                            notifications = shopUiState.notifications,
                            unreadCount = shopUiState.unreadNotificationCount,
                            isLoading = shopUiState.notificationsLoading,
                            syncError = shopUiState.notificationsError,
                            isBusy = shopUiState.notificationsBusy,
                            onRetry = shopViewModel::retryNotifications,
                            onMarkAsRead = { shopViewModel.markNotificationAsRead(it) },
                            onMarkAllAsRead = { shopViewModel.markAllNotificationsAsRead() },
                            onClearAll = { shopViewModel.clearNotifications() },
                            onNotificationClick = { notif ->
                                when (notif.type) {
                                    com.example.model.NotificationType.ORDER -> {
                                        val order = shopUiState.customerOrders.find { it.orderId == notif.referenceId }
                                        if (order != null) shopViewModel.selectOrderForDetail(order)
                                        else notificationDetail = notif
                                    }
                                    com.example.model.NotificationType.REPAIR,
                                    com.example.model.NotificationType.SYSTEM -> notificationDetail = notif
                                }
                            },
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    AppScreen.CONTACT -> {
                        ContactScreen(
                            shopInfo = shopUiState.shopInfo,
                            onBack = { shopViewModel.navigateBack() }
                        )
                    }

                    else -> {
                        HomeScreen(
                            featuredProducts = shopUiState.products,
                            repairServices = shopUiState.repairServices,
                            customerReviews = shopUiState.reviews,
                            categories = shopUiState.activeCategories,
                            shopInfo = shopUiState.shopInfo,
                            onSelectProduct = { prod ->
                                shopViewModel.selectProduct(prod)
                                shopViewModel.navigateTo(AppScreen.PRODUCT_DETAIL)
                            },
                            onAddToCart = { prod -> shopViewModel.addToCart(prod) },
                            onBuyNow = { prod ->
                                shopViewModel.buyNow(prod)
                            },
                            onCategoryClick = { cat ->
                                shopViewModel.filterByCategory(cat)
                                shopViewModel.navigateTo(AppScreen.PRODUCTS)
                            },
                            onCategoryRecordClick = { cat ->
                                shopViewModel.filterByCategoryRecord(cat)
                            },
                            onNavigate = { screen -> shopViewModel.navigateTo(screen) },
                            onBookRepairProblem = { prob ->
                                shopViewModel.bookRepairWithProblem(prob)
                                shopViewModel.navigateTo(AppScreen.REPAIR_BOOKING)
                            }
                        )
                    }
                }
            }
        }
    }

    if (shopUiState.isLoginSheetVisible) key(formSession) {
        ProfileSheet(
            uiState = shopUiState,
            canOpenAdmin = canOpenAdmin,
            onGoogleSignIn = { idToken, onComplete ->
                shopViewModel.signInCustomerWithGoogle(idToken) { success, error ->
                    onComplete(success, error)
                    if (success) {
                        shopViewModel.setLoginSheetVisible(false)
                    }
                }
            },
            onGoogleSignInProvider = { activity, onComplete ->
                shopViewModel.signInCustomerWithGoogleProvider(activity) { success, error ->
                    onComplete(success, error)
                    if (success) {
                        shopViewModel.setLoginSheetVisible(false)
                    }
                }
            },
            onGoogleSignInError = { error ->
                shopViewModel.setCustomerAuthError(error)
            },
            onEmailSignIn = { email, password, onComplete ->
                shopViewModel.signInCustomerWithEmail(email, password) { success, error ->
                    onComplete(success, error)
                    if (success) {
                        shopViewModel.setLoginSheetVisible(false)
                    }
                }
            },
            onEmailSignUp = { name, email, password, onComplete ->
                shopViewModel.signUpCustomerWithEmail(name, email, password) { success, error ->
                    onComplete(success, error)
                    if (success) {
                        shopViewModel.setLoginSheetVisible(false)
                    }
                }
            },
            onSendPasswordReset = { email, onComplete ->
                shopViewModel.sendCustomerPasswordReset(email, onComplete)
            },
            onLogout = { shopViewModel.logoutCustomer() },
            onClearAuthError = { shopViewModel.setCustomerAuthError(null) },
            onResetOtp = { shopViewModel.resetCustomerOtp() },
            onSendOtp = { activity, phone, resend ->
                shopViewModel.sendCustomerPhoneOtp(activity, phone, resend) { _, _ -> }
            },
            onVerifyOtp = { otp -> shopViewModel.verifyCustomerOtp(otp) { _, _ -> } },
            onUpdateProfile = { name, phone, addr ->
                shopViewModel.updateUserProfile(name, phone, addr, formSession)
            },
            onViewOrders = {
                shopViewModel.setLoginSheetVisible(false)
                shopViewModel.navigateTo(AppScreen.MY_ORDERS)
            },
            onTrackOrder = { order ->
                shopViewModel.setLoginSheetVisible(false)
                shopViewModel.selectOrderForDetail(order)
            },
            onOpenAdmin = {
                shopViewModel.setLoginSheetVisible(false)
                if (canOpenAdmin) shopViewModel.navigateTo(AppScreen.ADMIN_DASHBOARD)
            },
            onDismiss = { shopViewModel.setLoginSheetVisible(false) },
            onStoreNavigate = { screen ->
                shopViewModel.setLoginSheetVisible(false)
                shopViewModel.navigateTo(screen)
            }
        )
    }

    notificationDetail?.let { notif ->
        val repair = shopUiState.activeRepairBookings.find {
            it.bookingId == notif.referenceId && it.customerUid == shopUiState.customerUid && shopUiState.customerUid != null
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { notificationDetail = null },
            title = { androidx.compose.material3.Text(notif.title) },
            text = {
                androidx.compose.material3.Text(
                    if (notif.type == com.example.model.NotificationType.REPAIR && repair != null)
                        "${notif.message}\n\nRepair ID: ${repair.bookingId}\nDevice: ${repair.brand} ${repair.model}"
                    else notif.message
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    notificationDetail = null
                    if (notif.type == com.example.model.NotificationType.REPAIR || notif.type == com.example.model.NotificationType.ORDER) {
                        shopViewModel.navigateTo(AppScreen.MY_ORDERS)
                    }
                }) {
                    androidx.compose.material3.Text(if (notif.type == com.example.model.NotificationType.SYSTEM) "Close" else "My Orders")
                }
            }
        )
    }

    val pendingUpdate = availableUpdate
    if (pendingUpdate != null && showUpdatePrompt(pendingUpdate.versionCode, updateDismissed, updateTransfer) && currentScreen == AppScreen.HOME && !shopUiState.isLoginSheetVisible && drawerState.isClosed) {
        UpdateAvailableDialog(
            updateInfo = pendingUpdate,
            message = updateMessage,
            onUpdateNow = {
                if (!downloadingUpdate) {
                    updateMessage = null
                    if (!UpdateDownloadService.notificationsAvailable(context)) {
                        updateMessage = "Enable app notifications to see download progress, then tap Update Now."
                        runCatching {
                            val settings = if (android.os.Build.VERSION.SDK_INT >= 26)
                                android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                            else android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + context.packageName))
                            context.startActivity(settings)
                        }
                    } else if (android.os.Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                        updateMessage = "Allow installation for this app, then tap Update Now again."
                        runCatching {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:" + context.packageName)))
                        }
                    } else if (UpdateDownloadService.begin(context, pendingUpdate)) {
                        updateDismissed = true
                    } else {
                        updateMessage = "Could not start update. Please retry."
                    }
                }
            },
            onLater = {
                if (!downloadingUpdate) updateDismissed = true
            }
        )
    }
}
