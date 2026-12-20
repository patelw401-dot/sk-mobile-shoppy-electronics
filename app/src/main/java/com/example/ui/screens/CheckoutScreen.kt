package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Money
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.example.data.storage.CheckoutDetails
import com.example.data.storage.SavedCheckoutDetails
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.ShopSettings
import com.example.model.CartItem
import com.example.ui.components.formatInr
import com.example.ui.theme.*

@Composable
fun CheckoutScreen(
    cartItems: List<CartItem>,
    subtotal: Int,
    total: Int,
    totalSavings: Int,
    deliveryFee: Int,
    defaultName: String,
    defaultPhone: String,
    defaultAddress: String,
    shopInfo: ShopSettings = ShopSettings(),
    isCustomerAuthenticated: Boolean = true,
    onSignInRequired: () -> Unit = {},
    isSubmitting: Boolean = false,
    onPlaceOrder: (
        customerName: String,
        mobileNumber: String,
        address: String,
        city: String,
        state: String,
        pinCode: String,
        deliveryOption: String,
        paymentMethod: String,
        expectedTotal: Int
    ) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPlaceOfferOrder: ((String, String, String, String, String, String, String, String, String, Int) -> Unit)? = null,
    onTestPayment: ((org.json.JSONObject, Long, () -> Boolean) -> Unit)? = null,
    customerUid: String? = null,
    codPreviousTotal: Int? = null,
    onReviewPrices: () -> Unit = {},
    checkCod: suspend (String) -> Boolean = { error("COD eligibility unavailable.") }
) {
    val onlinePaymentLabel = if (com.example.BuildConfig.STAGING_ORDER_API.isNotBlank()) "Razorpay Online (TEST)" else "Razorpay Online"
    val context = androidx.compose.ui.platform.LocalContext.current
    val offerStore = remember(context) { com.example.data.firebase.OfferBannerStore(context.applicationContext) }
    var offers by remember { mutableStateOf(emptyList<com.example.model.OfferBanner>()) }
    var coupon by remember { mutableStateOf("") }
    var offerNow by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.DisposableEffect(offerStore, onPlaceOfferOrder != null) {
        val registration = if (onPlaceOfferOrder != null) runCatching { offerStore.listen({ offers = it }, { offers = emptyList() }) }.getOrNull() else null
        onDispose { registration?.remove() }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); offerNow = System.currentTimeMillis() } }
    val matchedOffer = offers.singleOrNull { it.isVisible(offerNow) && it.couponPercent > 0 && it.couponCode.equals(coupon.trim(), true) }
    val couponDiscount = matchedOffer?.let { offer -> (cartItems.filter { it.product.id in offer.productIds }.sumOf { it.product.price.toLong() * it.quantity } * offer.couponPercent / 100).coerceIn(0L, total.toLong()).toInt() } ?: 0
    val payable = total + deliveryFee - couponDiscount
    if (codPreviousTotal != null) {
        CodPriceReview(codPreviousTotal, payable, coupon.isNotBlank() && couponDiscount == 0, onReviewPrices)
    }
    val savedStore = remember(context) { SavedCheckoutDetails(context.applicationContext) }
    val owner = customerUid.takeIf { isCustomerAuthenticated }
    var saved by remember(owner) { mutableStateOf(savedStore.load(owner)) }
    var editingDetails by remember(owner) { mutableStateOf(saved == null) }
    var name by remember(owner) { mutableStateOf(saved?.name ?: defaultName) }
    var phone by remember(owner) { mutableStateOf(saved?.phone ?: defaultPhone) }
    var address by remember(owner) { mutableStateOf(saved?.address ?: defaultAddress.takeUnless { it == "Near Nagar Parishad Office, Station Road" }.orEmpty()) }
    var city by remember(owner) { mutableStateOf(saved?.city ?: "Udgir") }
    var state by remember(owner) { mutableStateOf(saved?.state ?: "Maharashtra") }
    var pinCode by remember(owner) { mutableStateOf(saved?.pinCode ?: shopInfo.pincode.ifBlank { "413517" }) }
    var detailsError by remember(owner) { mutableStateOf<String?>(null) }

    fun details() = CheckoutDetails(name, phone, address, city, state, pinCode).normalized()
    fun saveDetails(): Boolean {
        val d = details()
        if (!d.isValid()) {
            detailsError = "Enter name, 10-digit mobile number, complete address, city, state and 6-digit PIN."
            return false
        }
        if (owner != null && !savedStore.save(owner, d)) {
            detailsError = "Could not save address on this device. Please retry."
            return false
        }
        saved = d
        editingDetails = false
        detailsError = null
        return true
    }

    val deliveryOptions = deliveryChoices(shopInfo.homeDeliveryAvailable, shopInfo.pickupAvailable,
        shopInfo.shopName, shopInfo.fullAddressWithPincode)
    var requestedDelivery by remember(owner) { mutableStateOf(deliveryOptions.firstOrNull()?.first.orEmpty()) }
    val selectedDeliveryOption = selectedDelivery(deliveryOptions, requestedDelivery)
    var codRetry by remember(owner) { mutableStateOf(0) }
    var codAllowed by remember(owner, shopInfo.codEnabled, codRetry) { mutableStateOf<Boolean?>(null) }
    var codError by remember(owner, shopInfo.codEnabled, codRetry) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(owner, shopInfo.codEnabled, codRetry) {
        if (owner != null && shopInfo.codEnabled) {
            try {
                codAllowed = kotlinx.coroutines.withTimeoutOrNull(12_000L) { checkCod(owner) }
                codError = codAllowed == null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                codError = true
            }
        }
    }
    val checkingCod = owner != null && shopInfo.codEnabled && codAllowed == null && !codError
    val paymentMethods = buildList {
        if (showCashOnDelivery(shopInfo.codEnabled, owner, codAllowed)) add(Triple("Cash on Delivery",
            if (shopInfo.upiEnabled) "Pay cash or scan UPI QR at delivery" else "Pay cash at delivery",
            Icons.Default.Money))
        if (shopInfo.onlinePaymentEnabled && onTestPayment != null) add(Triple(onlinePaymentLabel,
            if (com.example.BuildConfig.STAGING_ORDER_API.isNotBlank()) "Test checkout - no real money" else "Secure online payment",
            Icons.Default.CreditCard))
    }
    var preferredPayment by remember(owner) { mutableStateOf("Cash on Delivery") }
    val selectedPaymentMethod = if (checkingCod) "" else selectedCheckoutMethod(paymentMethods.map { it.first }, preferredPayment)

    // Invalidate an in-flight Pay Order if the customer edits or leaves this checkout.
    val activeQuote = remember(owner, cartItems, payable, coupon, details(), selectedDeliveryOption, selectedPaymentMethod) {
        mutableStateOf(true)
    }
    androidx.compose.runtime.DisposableEffect(activeQuote) {
        onDispose { activeQuote.value = false }
    }

    var nameError by remember { mutableStateOf(false) }
    var phoneError by remember { mutableStateOf(false) }
    var addressError by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BlackBackground)
            .testTag("checkout_screen")
    ) {
        // Header
        Surface(
            color = BlackSurface,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextMain
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Checkout & Delivery",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            val savedDetails = saved
            if (!editingDetails && savedDetails != null) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("checkout_saved_details"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BlackSurface),
                        border = BorderStroke(1.dp, BlackBorder)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Saved Delivery Address", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = TextMain)
                                TextButton(onClick = { editingDetails = true }, enabled = !isSubmitting) { Text("Edit") }
                            }
                            Text(savedDetails.name, fontWeight = FontWeight.SemiBold, color = TextMain)
                            Text(savedDetails.phone, color = TextSecondary)
                            Text(savedDetails.address, color = TextMain)
                            Text(listOf(savedDetails.city, savedDetails.state, savedDetails.pinCode).joinToString(", "), color = TextSecondary)
                            TextButton(onClick = {
                                if (owner == null || savedStore.remove(owner)) {
                                    saved = null
                                    name = defaultName
                                    phone = ""
                                    address = ""
                                    city = "Udgir"
                                    state = "Maharashtra"
                                    pinCode = shopInfo.pincode.ifBlank { "413517" }
                                    editingDetails = true
                                } else detailsError = "Could not remove saved details. Please retry."
                            }, enabled = !isSubmitting) { Text("Remove saved address") }
                            detailsError?.let { Text(it, color = Color.Red, fontSize = 12.sp) }
                        }
                    }
                }
            } else {
            // Step 1: Customer Contact Info
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "1. Customer Information",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                nameError = it.isBlank()
                            },
                            label = { Text("Customer Name *") },
                            isError = nameError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("checkout_name_input"),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = phone,
                            onValueChange = {
                                phone = it
                                phoneError = it.isBlank()
                            },
                            label = { Text("Mobile Number (10 digits) *") },
                            isError = phoneError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("checkout_phone_input"),
                            singleLine = true
                        )
                    }
                }
            }

            // Step 2: Complete Delivery Address
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "2. Complete Delivery Address",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = address,
                            onValueChange = {
                                address = it
                                addressError = it.isBlank()
                            },
                            label = { Text("House / Street / Landmark Address *") },
                            placeholder = { Text("Near Nagar Parishad Office, Station Road...") },
                            isError = addressError,
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("checkout_address_input"),
                            minLines = 2
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = city,
                                onValueChange = { city = it },
                                label = { Text("City") },
                                colors = darkOutlinedTextFieldColors(),
                                modifier = Modifier.weight(1f).testTag("checkout_city_input"),
                                singleLine = true
                            )

                            OutlinedTextField(
                                value = state,
                                onValueChange = { state = it },
                                label = { Text("State") },
                                colors = darkOutlinedTextFieldColors(),
                                modifier = Modifier.weight(1f).testTag("checkout_state_input"),
                                singleLine = true
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = pinCode,
                            onValueChange = { pinCode = it },
                            label = { Text("PIN Code (e.g. 413517)") },
                            colors = darkOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().testTag("checkout_pin_input"),
                            singleLine = true
                        )
                    }
                }
            }

            item {
                detailsError?.let { Text(it, color = Color.Red, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)) }
                if (owner != null) {
                    Button(onClick = { saveDetails() }, enabled = !isSubmitting, modifier = Modifier.fillMaxWidth()) { Text("Save delivery details") }
                }
            }
            }
            // Step 3: Delivery Option
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "3. Delivery Option",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        if (selectedDeliveryOption.isEmpty()) {
                            Text(if (deliveryOptions.isEmpty()) "Delivery and pickup are currently unavailable."
                                else "Select an available delivery or pickup option.", color = Color.White)
                        }
                        deliveryOptions.forEach { (title, subtitle) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { requestedDelivery = title }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedDeliveryOption == title,
                                    onClick = { requestedDelivery = title },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = LightBlueAccentOnDark,
                                        unselectedColor = TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(text = title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                                    Text(text = subtitle, fontSize = 11.sp, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // Step 4: Payment Method Selection UI
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "4. Payment Method",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextMain
                        )

                        Text(
                            text = when {
                                owner == null -> "Sign in to check payment options."
                                checkingCod -> "Checking payment options…"
                                codError -> "Could not check payment on delivery. Retry or use an available online option."
                                codAllowed == false && paymentMethods.isEmpty() -> "This account needs online payment after a cancellation. Online payment is currently off."
                                codAllowed == false -> "After a pay-on-delivery cancellation, this account can only pay online."
                                paymentMethods.isEmpty() -> "Orders are paused. Please try again later."
                                paymentMethods.size == 1 -> "Available payment method"
                                else -> "Select payment method"
                            },
                            fontSize = 11.sp,
                            color = TextSecondary
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        if (codError) TextButton(onClick = { codRetry++ }, enabled = !isSubmitting) {
                            Text("Retry payment options")
                        }
                        paymentMethods.forEach { (name, note, icon) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { preferredPayment = name }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedPaymentMethod == name,
                                    onClick = { preferredPayment = name },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = LightBlueAccentOnDark,
                                        unselectedColor = TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = icon,
                                    contentDescription = name,
                                    tint = LightBlueAccentOnDark,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(text = name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                                    Text(text = note, fontSize = 11.sp, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            if (onPlaceOfferOrder != null) item {
                OutlinedTextField(value = coupon, onValueChange = { coupon = it.take(40) }, label = { Text("Offer coupon code") }, singleLine = true, enabled = !isSubmitting, modifier = Modifier.fillMaxWidth(), colors = darkOutlinedTextFieldColors())
                if (coupon.isNotBlank()) Text(if (couponDiscount > 0) "Coupon savings: " + formatInr(couponDiscount) else "Coupon unavailable for this cart", color = if (couponDiscount > 0) LightBlueAccentOnDark else ColorError)
            }
            // Step 5: Order Summary
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BlackSurface),
                    border = BorderStroke(1.dp, BlackBorder),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "5. Order Summary (${cartItems.sumOf { it.quantity }} items)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextMain
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        cartItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${item.quantity}x ${item.product.name.take(28)}...",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = formatInr(item.product.price * item.quantity),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMain
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Delivery / Pickup", fontSize = 12.sp, color = TextSecondary)
                            Text(if (deliveryFee == 0) "FREE" else formatInr(deliveryFee), fontSize = 12.sp, color = TextMain)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = BlackBorder)
                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Total Payable Amount", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextMain)
                            Text(
                                text = formatInr(payable),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = LightBlueAccentOnDark
                            )
                        }
                    }
                }
            }
        }

        // Bottom Place Order Bar
        Surface(
            color = BlackSurface,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                if (!isCustomerAuthenticated) {
                    Surface(
                        color = BlackSurfaceSecondary,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Sign in with Google required to place order",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = ColorError,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onSignInRequired,
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = BlackBackground),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.testTag("checkout_signin_google_btn")
                            ) {
                                Text("Sign In", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BlackBackground)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = formatInr(payable),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextMain
                        )
                        Text(
                            text = selectedPaymentMethod.ifEmpty { if (checkingCod) "Checking…" else "No payment methods available" },
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }

                    Button(
                        onClick = {
                            if (selectedDeliveryOption.isEmpty() || isSubmitting || codPreviousTotal != null || selectedPaymentMethod.isEmpty()) return@Button
                            if (!isCustomerAuthenticated) {
                                onSignInRequired()
                                return@Button
                            }
                            val isNameValid = name.isNotBlank()
                            val isPhoneValid = phone.trim().matches(Regex("[0-9]{10}"))
                            val isAddressValid = address.isNotBlank()

                        nameError = !isNameValid
                        phoneError = !isPhoneValid
                        addressError = !isAddressValid

                        if (isNameValid && isPhoneValid && isAddressValid && saveDetails()) {
                            if (selectedPaymentMethod == onlinePaymentLabel) {
                                val items = org.json.JSONArray()
                                cartItems.forEach { item -> items.put(org.json.JSONObject().put("id", item.product.id).put("quantity", item.quantity).put("color", item.selectedColor)) }
                                val payload = org.json.JSONObject().put("customerName", name.trim()).put("phone", phone.trim()).put("address", address.trim()).put("city", city.trim()).put("state", state.trim()).put("pinCode", pinCode.trim()).put("deliveryMethod", selectedDeliveryOption).put("items", items).put("expectedAmountPaise", payable.toLong() * 100L)
                                if (coupon.isNotBlank()) payload.put("couponCode", coupon.trim()).put("offerExpectedTotal", payable)
                                onTestPayment?.invoke(payload, payable.toLong() * 100L) { activeQuote.value }
                            } else if (coupon.isNotBlank() && couponDiscount > 0 && onPlaceOfferOrder != null) {
                                onPlaceOfferOrder(name, phone, address, city, state, pinCode, selectedDeliveryOption, selectedPaymentMethod, coupon.trim(), payable)
                            } else if (coupon.isBlank()) onPlaceOrder(
                                name,
                                phone,
                                address,
                                city,
                                state,
                                pinCode,
                                selectedDeliveryOption,
                                selectedPaymentMethod,
                                payable
                            )
                        }
                    },
                    enabled = selectedDeliveryOption.isNotEmpty() && codPreviousTotal == null && selectedPaymentMethod.isNotEmpty() && !isSubmitting && (coupon.isBlank() || couponDiscount > 0),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShopPrimaryBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("place_order_button")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            color = Color.White,
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Placing Order...", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                    } else {
                        Text(when (selectedPaymentMethod) {
                            "" -> if (checkingCod) "Checking…" else "Orders paused"
                            onlinePaymentLabel -> "Pay Order"
                            else -> "Place Order"
                        }, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                    }
                }
            }
        }
    }
}
}

@Composable
internal fun CodPriceReview(previous: Int, updated: Int, invalidCoupon: Boolean, onReview: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onReview,
        containerColor = BlackSurface,
        title = { Text("Review updated prices", color = TextMain) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("No order was placed.", color = TextMain)
                Text("Previous total  " + formatInr(previous), color = TextSecondary)
                Text("Updated total  " + formatInr(updated), color = GoldPrimary, fontWeight = FontWeight.Bold)
                Text(if (invalidCoupon) "Check your coupon or remove it to continue."
                    else "Check the item prices and tap Place Order again to confirm.", color = TextMain)
            }
        },
        confirmButton = { TextButton(onClick = onReview) { Text("Review order", color = GoldPrimary) } }
    )
}

internal fun showCashOnDelivery(storeEnabled: Boolean, uid: String?, allowed: Boolean?): Boolean =
    storeEnabled && !uid.isNullOrBlank() && allowed == true

internal fun selectedCheckoutMethod(available: List<String>, preferred: String): String =
    available.firstOrNull { it == preferred } ?: available.firstOrNull().orEmpty()
