package com.example.ui.screens

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.ui.components.ProductCard
import com.example.ui.components.ProductVisualBox
import com.example.ui.components.formatInr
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
    modifier: Modifier = Modifier
) {
    var selectedImageIndex by remember(product.id) { mutableIntStateOf(0) }
    var spinFrame by remember(product.id) { mutableIntStateOf(0) }
    var spinDrag by remember(product.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var showSpin by remember(product.id) { androidx.compose.runtime.mutableStateOf(false) }
    val galleryPhotos = remember(product.images, product.primaryImage) {
        (product.images + product.primaryImage).map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    var showPhotoViewer by remember(product.id) { mutableStateOf(false) }
    val galleryAngles = listOf("Front View", "Back View", "Side Angle", "Package Box")
    val validSpecifications = remember(product.id, product.specifications) {
        val specs = product.specifications.filter { (key, value) ->
            key.isNotBlank() && value.isNotBlank()
        }
        // Some seeded catalog products contain a copied generic dual-port charger
        // specification sheet (even on unrelated products). Never advertise it
        // as real product information. Genuine product-specific specs are retained.
        val chargerTemplateKeys = setOf(
            "port type", "input", "charging power", "output",
            "compatibility", "fast charging", "cable included"
        )
        val templateMatchCount = specs.keys.count {
            it.trim().lowercase(java.util.Locale.ROOT) in chargerTemplateKeys
        }
        val hasCopiedChargerTemplate = templateMatchCount >= 5 &&
            specs.values.any { it.contains("GaN III", ignoreCase = true) ||
                it.contains("65W Max Power Delivery", ignoreCase = true) }
        val seedPhrases = listOf(
            "rapid super fast charge", "high-efficiency multi-core chipset",
            "5g dual sim", "latest android with official updates",
            "ultra-clear high-resolution sensor", "120hz fluid amoled"
        )
        if (hasCopiedChargerTemplate) emptyMap() else specs.filterValues { value ->
            seedPhrases.none { value.contains(it, ignoreCase = true) }
        }
    }

    if (showPhotoViewer && galleryPhotos.isNotEmpty()) {
        FullScreenProductPhotos(
            photos = galleryPhotos,
            productName = product.name,
            initialIndex = selectedImageIndex.coerceIn(0, galleryPhotos.lastIndex),
            onClose = { index -> selectedImageIndex = index; showPhotoViewer = false }
        )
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
                        val currentProductView = if (selectedImageIndex in galleryPhotos.indices) {
                            product.copy(imageUrl = galleryPhotos[selectedImageIndex])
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
                                .clickable(enabled = !showSpin && galleryPhotos.isNotEmpty()) { showPhotoViewer = true }
                                .pointerInput(spinFrames, showSpin, galleryPhotos) {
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
                                    } else if (galleryPhotos.size > 1) {
                                        var drag = 0f
                                        detectHorizontalDragGestures(
                                            onDragStart = { drag = 0f },
                                            onDragEnd = {
                                                val threshold = 36.dp.toPx()
                                                val step = if (drag < -threshold) 1 else if (drag > threshold) -1 else 0
                                                selectedImageIndex = (selectedImageIndex + step).coerceIn(0, galleryPhotos.lastIndex)
                                            }
                                        ) { change, delta ->
                                            change.consume()
                                            drag += delta
                                        }
                                    }
                                }
                        )
                        if (galleryPhotos.isNotEmpty()) {
                            androidx.compose.material3.TextButton(onClick = { showSpin = false; showPhotoViewer = true }) {
                                Icon(Icons.Default.Fullscreen, contentDescription = null)
                                Text("View full screen", modifier = Modifier.padding(start = 6.dp))
                            }
                        }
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
                            galleryPhotos.take(4).forEachIndexed { index, _ ->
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

                        // Rating row
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = ShopSuccessGreen,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${product.rating}",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Star",
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Text(
                                text = "${product.reviewCount} Ratings & Reviews",
                                fontSize = 12.sp,
                                color = LightTextSecondary
                            )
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

            // Customer Reviews Card
            item {
                Spacer(modifier = Modifier.height(14.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        androidx.compose.runtime.key(product.id) { ProductReviewForm(product) }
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


@Composable
private fun ProductReviewForm(product: Product) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember { com.example.data.firebase.FirebaseConfig.getFirestore(context) }
    val reviews = remember { db.collection("reviews") }
    var entries by remember { androidx.compose.runtime.mutableStateOf(emptyList<com.google.firebase.firestore.DocumentSnapshot>()) }
    var message by remember { androidx.compose.runtime.mutableStateOf("") }
    var rating by remember { mutableIntStateOf(0) }
    var comment by remember { androidx.compose.runtime.mutableStateOf("") }
    var submitting by remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(product.id) {
        val listener = reviews.whereEqualTo("productId", product.id).whereEqualTo("isApproved", true)
            .addSnapshotListener { snapshot, error ->
                if (error != null) message = "Could not load product reviews."
                entries = snapshot?.documents.orEmpty()
            }
        onDispose { listener.remove() }
    }
    Text("Customer Reviews & Ratings", fontWeight = FontWeight.Bold)
    entries.forEach { entry ->
        val data = entry.data.orEmpty()
        Text("${data["author"] ?: "Customer"} · ${data["rating"] ?: ""} ★", fontWeight = FontWeight.SemiBold)
        Text(data["comment"] as? String ?: "")
    }
    Text("Your rating")
    Row {
        (1..5).forEach { stars ->
            IconButton(onClick = { rating = stars }, enabled = !submitting) {
                Icon(Icons.Default.Star, "$stars stars", tint = if (stars <= rating) Color(0xFFD97706) else Color.LightGray)
            }
        }
    }
    androidx.compose.material3.OutlinedTextField(value = comment,
        onValueChange = { if (it.length <= 1000) comment = it }, enabled = !submitting,
        label = { Text("Write your review") }, modifier = Modifier.fillMaxWidth())
    Button(enabled = !submitting && rating in 1..5 && comment.isNotBlank(), onClick = {
        val user = com.example.data.firebase.FirebaseConfig.getAuth().currentUser
        if (user == null) {
            message = "Sign in to submit your review."
        } else {
            submitting = true
            reviews.add(mapOf("productId" to product.id, "productName" to product.name,
                "author" to (user.displayName?.takeIf { it.isNotBlank() } ?: "Customer"),
                "customerId" to user.uid, "rating" to rating, "comment" to comment.trim(),
                "isApproved" to false, "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()))
                .addOnSuccessListener {
                    submitting = false
                    rating = 0
                    comment = ""
                    message = "Review submitted for approval."
                }.addOnFailureListener {
                    submitting = false
                    message = "Could not submit your review. Please try again."
                }
        }
    }) { Text(if (submitting) "Submitting…" else "Submit review") }
    if (message.isNotBlank()) Text(message)
}


/** Full-window photo viewer. At 1x a horizontal drag changes photo; zoomed drags pan. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FullScreenProductPhotos(
    photos: List<String>,
    productName: String,
    initialIndex: Int,
    onClose: (Int) -> Unit
) {
    val pager = rememberPagerState(initialPage = initialIndex) { photos.size }
    var scale by remember(pager.currentPage) { mutableFloatStateOf(1f) }
    var offset by remember(pager.currentPage) { mutableStateOf(Offset.Zero) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val transform = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        val maxX = viewport.width * (nextScale - 1f) / 2f
        val maxY = viewport.height * (nextScale - 1f) / 2f
        val nextOffset = offset * (nextScale / scale) + panChange
        offset = if (nextScale <= 1f) Offset.Zero else Offset(
            nextOffset.x.coerceIn(-maxX, maxX),
            nextOffset.y.coerceIn(-maxY, maxY)
        )
        scale = nextScale
    }
    Dialog(
        onDismissRequest = { onClose(pager.currentPage) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        Column(Modifier.fillMaxSize().background(Color.Black).testTag("product_fullscreen_gallery")) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${pager.currentPage + 1} / ${photos.size}", color = Color.White)
                IconButton(onClick = { onClose(pager.currentPage) }) {
                    Icon(Icons.Default.Close, contentDescription = "Close full screen photo", tint = Color.White)
                }
            }
            HorizontalPager(
                state = pager,
                userScrollEnabled = scale <= 1f,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("product_photo_pager")
            ) { page ->
                val source = photos[page]
                val model: Any = remember(source) {
                    if (source.startsWith("data:image/", ignoreCase = true) && source.contains("base64,", ignoreCase = true)) {
                        runCatching {
                            android.util.Base64.decode(source.substringAfter("base64,"), android.util.Base64.DEFAULT)
                        }.getOrElse { ByteArray(0) }
                    } else source
                }
                Box(
                    Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewport = it }
                        .transformable(
                            state = transform,
                            canPan = { scale > 1f },
                            lockRotationOnZoomPan = true
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = model,
                        contentDescription = "$productName photo ${page + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            if (page == pager.currentPage) {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                        }.testTag("product_zoom_photo")
                    )
                }
            }
            Text(
                if (scale > 1f) "Pinch inward to reset • drag to move" else if (photos.size > 1) "Pinch to zoom • swipe for more photos" else "Pinch to zoom",
                color = Color.White,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(16.dp),
                fontSize = 12.sp
            )
        }
    }
}
