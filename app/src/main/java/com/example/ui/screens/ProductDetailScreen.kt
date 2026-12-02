package com.example.ui.screens

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.ShopSettings
import com.example.data.service.DataServiceLocator
import com.example.model.CustomerReview
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.ui.components.ProductCard
import com.example.ui.components.ProductVisualBox
import com.example.ui.components.formatInr
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.BorderStroke
import com.example.ui.theme.LightBlueBg
import com.example.ui.theme.LightBlueText
import com.example.ui.theme.LightGreenBg
import com.example.ui.theme.LightGreenText
import com.example.ui.theme.LightOutline
import com.example.ui.theme.LightTextMuted
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue
import com.example.ui.theme.ShopSuccessGreen

@Composable
fun ProductDetailScreen(
    product: Product,
    relatedProducts: List<Product>,
    shopInfo: ShopSettings = ShopSettings(),
    onAddToCart: (Product) -> Unit,
    onBuyNow: (Product) -> Unit,
    onSelectRelatedProduct: (Product) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    isCustomerAuthenticated: Boolean = false,
    onLoginClick: () -> Unit = {}
) {
    var selectedImageIndex by remember(product.id) { mutableIntStateOf(0) }
    var spinFrame by remember(product.id) { mutableIntStateOf(0) }
    var spinDrag by remember(product.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var showSpin by remember(product.id) { androidx.compose.runtime.mutableStateOf(false) }
    val galleryAngles = listOf("Front View", "Back View", "Side Angle", "Package Box")

    // Reviews are never populated from demo data; listen only to published Firestore records.
    val reviewService = remember { runCatching { DataServiceLocator.getDataService() }.getOrNull() }
    var approvedReviews by remember(product.id) { mutableStateOf<List<CustomerReview>>(emptyList()) }
    var reviewRating by remember(product.id) { mutableIntStateOf(5) }
    var reviewComment by remember(product.id) { mutableStateOf("") }
    var reviewSubmitting by remember(product.id) { mutableStateOf(false) }
    var reviewMessage by remember(product.id) { mutableStateOf<String?>(null) }
    val reviewScope = rememberCoroutineScope()
    LaunchedEffect(product.id, reviewService) {
        reviewService?.observeProductReviews(product.id)?.collect { approvedReviews = it }
    }
    val approvedAverage = if (approvedReviews.isNotEmpty()) {
        String.format(Locale.US, "%.1f", approvedReviews.map { it.rating }.average())
    } else null

    // Never present seed/demo phone specifications as real specifications for a catalog item.
    // Keep genuine merchant-entered fields; this affects display, not stored product data.
    val validSpecifications = remember(product.id, product.specifications) {
        val knownDemoValues = listOf(
            "rapid super fast charge", "high-efficiency multi-core chipset",
            "5g dual sim", "latest android with official updates",
            "ultra-clear high-resolution sensor", "120hz fluid amoled"
        )
        product.specifications.filter { (key, value) ->
            key.isNotBlank() && value.isNotBlank() &&
                knownDemoValues.none { phrase -> value.lowercase(Locale.ROOT).contains(phrase) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF6F8FA))
            .testTag("product_detail_screen")
    ) {
        // Top Bar
        Surface(
            color = Color.White,
            shadowElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = LightTextPrimary
                    )
                }

                Text(
                    text = product.brand,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = LightTextPrimary
                )

                Box(modifier = Modifier.size(48.dp)) // balance layout
            }
        }

        // Scrollable Body
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp)
        ) {
            // Main Product Gallery View
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        val currentProductView = if (product.images.isNotEmpty() && selectedImageIndex in product.images.indices) {
                            product.copy(imageUrl = product.images[selectedImageIndex])
                        } else {
                            product
                        }
                        val spinFrames = product.spinImages
                        ProductVisualBox(
                            product = if (showSpin && spinFrames.size >= 12)
                                product.copy(imageUrl = spinFrames[spinFrame % spinFrames.size])
                            else currentProductView,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .pointerInput(spinFrames, showSpin) {
                                    if (showSpin && spinFrames.size >= 12) {
                                        detectHorizontalDragGestures { change, delta ->
                                            change.consume()
                                            spinDrag += delta
                                            if (kotlin.math.abs(spinDrag) >= 12f) {
                                                val steps = (spinDrag / 12f).toInt()
                                                spinFrame = ((spinFrame - steps) % spinFrames.size + spinFrames.size) % spinFrames.size
                                                spinDrag -= steps * 12f
                                            }
                                        }
                                    }
                                }
                        )
                        if (spinFrames.size >= 12) {
                            androidx.compose.material3.TextButton(onClick = { showSpin = !showSpin }) {
                                Text(if (showSpin) "360° ON • Swipe to rotate" else "View product in 360°")
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Gallery thumbnails
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            (product.images.ifEmpty { listOf(product.primaryImage) }).take(4).forEachIndexed { index, _ ->
                                val angle = galleryAngles.getOrElse(index) { "Photo ${index + 1}" }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { selectedImageIndex = index; showSpin = false }
                                        .border(
                                            width = if (selectedImageIndex == index) 2.dp else 1.dp,
                                            color = if (selectedImageIndex == index) ShopPrimaryBlue else LightOutline,
                                            shape = RoundedCornerShape(8.dp)
                                        ),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selectedImageIndex == index) LightBlueBg else Color(0xFFF8FAFC)
                                ) {
                                    Text(
                                        text = angle,
                                        fontSize = 9.sp,
                                        fontWeight = if (selectedImageIndex == index) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selectedImageIndex == index) LightBlueText else LightTextSecondary,
                                        modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Title, Rating & Pricing Card
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        // Brand and Badge
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = product.brand.uppercase(),
                                color = ShopPrimaryBlue,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )

                            if (product.highlightBadge != null) {
                                Surface(
                                    color = LightBlueBg,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = product.highlightBadge,
                                        color = LightBlueText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Name
                        Text(
                            text = product.name,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = LightTextPrimary,
                            lineHeight = 23.sp
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Show ratings only when real, approved customer reviews exist.
                        if (approvedAverage != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(color = ShopSuccessGreen, shape = RoundedCornerShape(4.dp)) {
                                    Text(
                                        text = approvedAverage + " ★",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = approvedReviews.size.toString() + " approved customer ratings",
                                    fontSize = 12.sp,
                                    color = LightTextSecondary
                                )
                            }
                        } else {
                            Text("No customer ratings yet", fontSize = 12.sp, color = LightTextSecondary)
                        }

                        // Category & Quality Badges
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = Color(0xFFF1F5F9),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "Category: ${product.category.displayName}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LightTextSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }

                            val qualityLabel = when {
                                product.conditionGrade != null -> product.conditionGrade
                                product.isPreOwned -> "SK Certified Pre-Owned"
                                product.category == ProductCategory.CHARGERS || product.category == ProductCategory.DATA_CABLES -> "100% Original OEM"
                                else -> "100% Original Brand New"
                            }
                            Surface(
                                color = Color(0xFFFEF3C7),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Verified,
                                        contentDescription = "Verified",
                                        tint = Color(0xFFD97706),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = qualityLabel,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF92400E)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = LightOutline)
                        Spacer(modifier = Modifier.height(12.dp))

                        // Price Row
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = formatInr(product.price),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 24.sp,
                                color = LightTextPrimary
                            )

                            if (product.originalPrice > product.price) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatInr(product.originalPrice),
                                    fontSize = 15.sp,
                                    color = LightTextMuted,
                                    textDecoration = TextDecoration.LineThrough
                                )

                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    color = LightGreenBg,
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "${product.discountPercent}% OFF",
                                        color = LightGreenText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (product.savingsAmount > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "You save ${formatInr(product.savingsAmount)} on this order!",
                                fontSize = 12.sp,
                                color = LightGreenText,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Availability / Stock Status
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Availability: ",
                                fontSize = 12.sp,
                                color = LightTextSecondary,
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                color = if (product.inStock) Color(0xFFDCFCE7) else Color(0xFFFEE2E2),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (product.inStock) ShopSuccessGreen else Color(0xFFEF4444))
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = product.stockStatus,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (product.inStock) Color(0xFF166534) else Color(0xFF991B1B)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Pre-owned condition badge card if applicable
            if (product.isPreOwned) {
                item {
                    Spacer(modifier = Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF7ED)),
                        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFFED7AA), Color(0xFFFED7AA)))),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Verified,
                                    contentDescription = "Verified Pre-Owned",
                                    tint = Color(0xFFEA580C),
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "SK Certified Pre-Owned Assurance",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF9A3412)
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "• Condition: ${product.conditionGrade ?: "Grade A"}",
                                fontSize = 12.sp,
                                color = Color(0xFF7C2D12)
                            )
                            if (product.batteryHealth != null) {
                                Text(
                                    text = "• Tested Battery Health: ${product.batteryHealth}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF7C2D12)
                                )
                            }
                            Text(
                                text = "• Warranty: ${product.warranty}",
                                fontSize = 12.sp,
                                color = Color(0xFF7C2D12)
                            )
                        }
                    }
                }
            }

            // Local Udgir Delivery Assurance Card
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDF4)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeliveryDining,
                            contentDescription = "Delivery",
                            tint = ShopSuccessGreen,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Fast Doorstep Delivery in ${shopInfo.shortLocationLabel}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF166534)
                            )
                            Text(
                                text = "Same-day delivery or pickup at ${shopInfo.shopName} (${shopInfo.fullAddressWithPincode})",
                                fontSize = 11.sp,
                                color = Color(0xFF15803D)
                            )
                        }
                    }
                }
            }

            // Description
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Product Overview",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = LightTextPrimary
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = product.description,
                            fontSize = 13.sp,
                            color = LightTextSecondary,
                            lineHeight = 19.sp
                        )
                    }
                }
            }

            // Specifications Table (shown only when real specifications exist from Firestore)
            if (validSpecifications.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(14.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Technical Specifications",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = LightTextPrimary
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            validSpecifications.entries.forEachIndexed { index, (key, value) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (index % 2 == 0) Color(0xFFF8FAFC) else Color.White)
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = key,
                                        fontSize = 12.sp,
                                        color = LightTextSecondary,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = value,
                                        fontSize = 12.sp,
                                        color = LightTextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1.3f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Warranty & Replacement Policy Card
            if (product.hasWarranty || product.hasReturnPolicy) {
                item {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (product.hasWarranty) {
                            Card(
                                modifier = Modifier.weight(1f),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Security,
                                            contentDescription = "Warranty",
                                            tint = Color(0xFFD97706),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Warranty",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = Color(0xFF92400E)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = product.warrantyDuration.ifBlank { product.warranty },
                                        fontSize = 11.sp,
                                        color = Color(0xFF78350F),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        if (product.hasReturnPolicy) {
                            Card(
                                modifier = Modifier.weight(1f),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDF4)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Return Policy",
                                            tint = ShopSuccessGreen,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = product.returnTitle.ifBlank { "7-Day Return" },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            color = Color(0xFF166534)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = product.returnDescription.ifBlank { "Hassle-free replacement at Udgir counter" },
                                        fontSize = 11.sp,
                                        color = Color(0xFF15803D),
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Customer Reviews: real reviews only, with owner approval before publishing.
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("product_reviews_card"),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Customer Reviews & Ratings",
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = LightTextPrimary
                            )
                            if (approvedAverage != null) {
                                Text(
                                    approvedAverage + " ★",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF92400E)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (!isCustomerAuthenticated) {
                            Text("Log in to write a review", fontSize = 12.sp, color = LightTextSecondary)
                            TextButton(onClick = onLoginClick) {
                                Text("Login to Review")
                            }
                        } else {
                            Text("Your rating", fontSize = 12.sp, color = LightTextPrimary)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                (1..5).forEach { star ->
                                    IconButton(
                                        onClick = { reviewRating = star },
                                        modifier = Modifier.size(42.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Rate " + star.toString() + " stars",
                                            tint = if (star <= reviewRating) Color(0xFFD97706) else LightOutline,
                                            modifier = Modifier.size(25.dp)
                                        )
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = reviewComment,
                                onValueChange = { reviewComment = it.take(1000); reviewMessage = null },
                                label = { Text("Write your review") },
                                minLines = 2,
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth().testTag("product_review_comment")
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    val service = reviewService
                                    if (service == null) {
                                        reviewMessage = "Reviews are unavailable. Please try again later."
                                    } else {
                                        reviewSubmitting = true
                                        reviewScope.launch {
                                            val result = service.submitProductReview(
                                                product.id, reviewRating, reviewComment.trim()
                                            )
                                            reviewSubmitting = false
                                            result.fold(
                                                onSuccess = {
                                                    reviewMessage = "Review submitted for admin approval."
                                                    reviewComment = ""
                                                },
                                                onFailure = { error ->
                                                    reviewMessage = "Review could not be submitted: " +
                                                        (error.message ?: "Please try again.")
                                                }
                                            )
                                        }
                                    }
                                },
                                enabled = !reviewSubmitting && reviewComment.isNotBlank(),
                                modifier = Modifier.testTag("submit_product_review")
                            ) {
                                Text(if (reviewSubmitting) "Submitting..." else "Submit Review")
                            }
                        }
                        reviewMessage?.let {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(it, fontSize = 12.sp, color = LightTextSecondary)
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        if (approvedReviews.isEmpty()) {
                            Text(
                                "No approved reviews yet. Be the first to review this product.",
                                fontSize = 12.sp,
                                color = LightTextSecondary
                            )
                        } else {
                            approvedReviews.take(20).forEach { review ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .background(Color(0xFFF8FAFC), RoundedCornerShape(8.dp))
                                        .padding(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            review.customerName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = LightTextPrimary
                                        )
                                        Text(
                                            review.rating.toString() + " ★",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFD97706)
                                        )
                                    }
                                    if (review.date.isNotBlank()) {
                                        Text(review.date, fontSize = 10.sp, color = LightTextMuted)
                                    }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(review.comment, fontSize = 12.sp, color = LightTextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // Related Products
            item {
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = "Related Products",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = LightTextPrimary
                )

                Spacer(modifier = Modifier.height(10.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val filteredRelated = relatedProducts.filter { it.id != product.id }.take(5)
                    items(filteredRelated) { item ->
                        Box(modifier = Modifier.width(180.dp)) {
                            ProductCard(
                                product = item,
                                onClick = { onSelectRelatedProduct(item) },
                                onAddToCart = { onAddToCart(item) },
                                onBuyNow = { onBuyNow(item) }
                            )
                        }
                    }
                }
            }
        }

        // Sticky Bottom Bar: Add to Cart and Buy Now
        Surface(
            color = Color.White,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onAddToCart(product) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("detail_add_to_cart_btn"),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ShopPrimaryBlue),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ShopPrimaryBlue)
                ) {
                    Icon(imageVector = Icons.Default.ShoppingCart, contentDescription = "Add to Cart", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add to Cart", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                Button(
                    onClick = { onBuyNow(product) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("detail_buy_now_btn"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShopPrimaryBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Buy Now", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                }
            }
        }
    }
}
