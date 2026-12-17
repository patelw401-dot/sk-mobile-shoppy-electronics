package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.CustomerReview
import com.example.model.Product
import com.example.model.ProductCategory
import com.example.model.RepairService
import com.example.admin.model.ShopSettings
import com.example.ui.theme.*
import com.example.ui.components.CategoryData
import com.example.ui.components.ExchangeComingSoonBanner
import com.example.ui.components.ExchangeComingSoonDialog
import com.example.ui.components.ProductCard
import com.example.ui.components.formatInr
import com.example.ui.theme.ShopAccentAmber
import com.example.ui.theme.ShopPrimaryBlue
import com.example.ui.theme.ShopSuccessGreen
import com.example.viewmodel.AppScreen
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import com.example.model.HomeSectionConfig
import com.example.data.firebase.HomeSectionStore
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.TextButton
import com.example.ui.components.ProductVisualBox

@Composable
fun HomeScreen(
    featuredProducts: List<Product>,
    repairServices: List<RepairService>,
    customerReviews: List<CustomerReview>,
    categories: List<com.example.admin.model.CategoryRecord> = emptyList(),
    shopInfo: ShopSettings = ShopSettings(),
    onSelectProduct: (Product) -> Unit,
    onAddToCart: (Product) -> Unit,
    onBuyNow: (Product) -> Unit,
    onCategoryClick: (ProductCategory) -> Unit,
    onCategoryRecordClick: ((com.example.admin.model.CategoryRecord) -> Unit)? = null,
    onNavigate: (AppScreen) -> Unit,
    onBookRepairProblem: (String) -> Unit,
    modifier: Modifier = Modifier,
    recentProductIds: List<String> = emptyList(),
    onViewSection: ((String, List<String>) -> Unit)? = null
) {
    val context = LocalContext.current
    val visibilityStore = remember(context) { com.example.data.firebase.AndroidHomeVisibilityStore(context.applicationContext) }
    var homeVisibility by remember { mutableStateOf(com.example.data.firebase.AndroidHomeVisibility()) }
    DisposableEffect(visibilityStore) {
        val registration = runCatching { visibilityStore.listen({ homeVisibility = it }, {}) }.getOrNull()
        onDispose { registration?.remove() }
    }
    val sectionStore = remember(context) { HomeSectionStore(context.applicationContext) }
    var sectionConfig by remember { mutableStateOf<HomeSectionConfig?>(null) }
    var sectionError by remember { mutableStateOf<String?>(null) }
    DisposableEffect(sectionStore) {
        val registration = runCatching {
            sectionStore.listen({ sectionConfig = it; sectionError = null }, { sectionError = "Unable to sync shopping sections. Check your connection." })
        }.onFailure { sectionError = "Unable to sync shopping sections. Check your connection." }.getOrNull()
        onDispose { registration?.remove() }
    }
    var sectionNow by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sectionConfig) {
        while (true) {
            sectionNow = System.currentTimeMillis()
            val next = sectionConfig?.sections.orEmpty().asSequence().flatMap { s ->
                sequenceOf(s.endsAt) + s.selected.asSequence().flatMap { sequenceOf(it.startsAt, it.endsAt) }
            }.filter { it > sectionNow }.minOrNull()
            delay(if (next == null) 60_000L else (next - sectionNow).coerceIn(1L, 60_000L))
        }
    }
    val sectionProducts = remember(featuredProducts, sectionConfig, recentProductIds, sectionNow) {
        val confirmed = sectionConfig
        confirmed?.sections.orEmpty().map { setting ->
            setting to setting.select(featuredProducts, recentProductIds, confirmed?.bestSellerIds.orEmpty(), sectionNow)
        }.filter { it.second.isNotEmpty() }
    }
    var showExchangeComingSoonDialog by remember { mutableStateOf(false) }

    if (showExchangeComingSoonDialog) {
        ExchangeComingSoonDialog(
            onDismiss = { showExchangeComingSoonDialog = false }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(com.example.ui.theme.BlackBackground)
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // Admin-managed offer banners remain visible.
        item {
            com.example.ui.components.OfferBannerCarousel(featuredProducts, categories, onSelectProduct, onCategoryClick, onCategoryRecordClick) { onNavigate(AppScreen.REPAIR_BOOKING) }
        }

        // 2. Categories Horizontal Scroll
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Shop by Category",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )

                    Text(
                        text = "View All",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LightBlueAccentOnDark,
                        modifier = Modifier
                            .clickable { onNavigate(AppScreen.PRODUCTS) }
                            .testTag("view_all_categories_btn")
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (categories.isNotEmpty()) {
                        items(categories, key = { it.id }) { cat ->
                            com.example.ui.components.DynamicCategoryCardItem(
                                category = cat,
                                onClick = {
                                    if (onCategoryRecordClick != null) {
                                        onCategoryRecordClick(cat)
                                    } else {
                                        onCategoryClick(cat.category)
                                    }
                                }
                            )
                        }
                    } else {
                        items(CategoryData.items, key = { it.category.name }) { meta ->
                            com.example.ui.components.CategoryCardItem(
                                categoryMeta = meta,
                                onClick = { onCategoryClick(meta.category) }
                            )
                        }
                    }
                }
            }
        }

        // Display controls do not enable any phone transactions.
        if (homeVisibility.newMobile || homeVisibility.exchange || homeVisibility.selling) {
            item {
                Spacer(Modifier.height(16.dp))
                PremiumComingSoonServices(homeVisibility)
            }
        }

        // SK Reels Showcase Banner
        item {
            Spacer(modifier = Modifier.height(18.dp))
            Surface(
                color = BlackSurface,
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, GoldBorder.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clickable { onNavigate(AppScreen.REELS) }
                    .testTag("home_reels_banner")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(GoldPrimary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayCircle,
                            contentDescription = "Watch Reels",
                            tint = Color.Black,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                color = GoldHighlight,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "NEW",
                                    color = Color.Black,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SK Reels & Video Showcase",
                                color = TextMain,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Swipe through unboxings, repair tutorials & smartphone camera tests!",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Open Reels",
                        tint = GoldPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Never substitute automatic defaults while awaiting published settings.
        if (sectionConfig == null || sectionError != null) {
            item(key = "home_section_sync") {
                Text(sectionError ?: "Loading shopping sections…", color = TextSecondary,
                    fontSize = 12.sp, modifier = Modifier.padding(16.dp))
            }
        }
        // Compact, admin-configurable shopping shelves.
        sectionProducts.forEach { (setting, matches) ->
            item(key = "home_section_" + setting.id) {
                Spacer(Modifier.height(20.dp))
                SectionHeader(
                    title = setting.title,
                    subtitle = setting.subtitle,
                    onSeeAll = {
                        if (onViewSection != null) onViewSection(setting.title, matches.map { it.id })
                        else onNavigate(AppScreen.PRODUCTS)
                    }
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(matches.take(setting.limit), key = { it.id }) { product ->
                        HomeCompactProductCard(product, { onSelectProduct(product) }, { onAddToCart(product) }, { onBuyNow(product) })
                    }
                }
            }
        }
        item {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                OutlinedButton(onClick = { onNavigate(AppScreen.PRODUCTS) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Explore All Products")
                }
            }
        }

        // 4. Dedicated "Need Mobile Repair?" Section
        item {
            Spacer(modifier = Modifier.height(24.dp))
            RepairSectionCard(
                services = repairServices,
                onServiceClick = { problemTitle -> onBookRepairProblem(problemTitle) },
                onBookRepairFull = { onNavigate(AppScreen.REPAIR_BOOKING) }
            )
        }

        // 7. Why Choose SK Mobile Section
        item {
            Spacer(modifier = Modifier.height(24.dp))
            WhyChooseUsSection(shopInfo = shopInfo)
        }

        // 8. Customer Reviews Section
        item {
            Spacer(modifier = Modifier.height(24.dp))
            CustomerReviewsSection(reviews = customerReviews)
        }

        // 9. Comprehensive Footer
        item {
            Spacer(modifier = Modifier.height(24.dp))
            ShopFooterSection(
                shopInfo = shopInfo,
                onNavigate = onNavigate,
                onCall = {
                    try {
                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${shopInfo.dialablePhone}"))
                        context.startActivity(intent)
                    } catch (_: Exception) {
                    }
                },
                onWhatsApp = {
                    try {
                        val url = "https://api.whatsapp.com/send?phone=${shopInfo.whatsappDigits}&text=${Uri.encode("Hello ${shopInfo.shopName}, I have an inquiry")}"
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        context.startActivity(intent)
                    } catch (_: Exception) {
                    }
                },
                onOpenMap = {
                    val mapUrl = shopInfo.googleMapsUrl.trim()
                    if (mapUrl.isNotBlank()) {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUrl)))
                        } catch (_: Exception) {
                            onNavigate(AppScreen.CONTACT)
                        }
                    } else {
                        onNavigate(AppScreen.CONTACT)
                    }
                }
            )
        }
    }
}

@Composable
private fun PremiumComingSoonServices(visibility: com.example.data.firebase.AndroidHomeVisibility) {
    val services = listOfNotNull(
        if (visibility.newMobile) Triple(Icons.Default.Smartphone, "New Mobile", GoldPrimary) else null,
        if (visibility.exchange) Triple(Icons.Default.SwapHoriz, "Old Mobile Exchange", ShopSuccessGreen) else null,
        if (visibility.selling) Triple(Icons.Default.PhoneAndroid, "Old Mobile Selling", LightBlueAccentOnDark) else null
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .testTag("home_phone_coming_soon"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        services.forEach { (icon, label, accent) ->
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                color = BlackSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.12f), BlackSurface)))
                        .padding(horizontal = 5.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(6.dp))
                    Text(label, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.height(34.dp))
                    Surface(color = BlackSurfaceSecondary, shape = RoundedCornerShape(10.dp)) {
                        Text("Coming Soon", color = GoldHighlight, fontSize = 10.sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeCompactProductCard(product: Product, onOpen: () -> Unit, onCart: () -> Unit, onBuy: () -> Unit) {
    Card(
        modifier = Modifier.width(164.dp).clickable(onClick = onOpen),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GoldBorder.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(Modifier.padding(9.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(BlackSurfaceSecondary, GoldPrimary.copy(alpha = 0.10f))))) {
                ProductVisualBox(product, Modifier.fillMaxWidth().height(124.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(product.name, fontSize = 12.sp, color = TextMain, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp, modifier = Modifier.height(32.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatInr(product.price), color = GoldPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (product.discountPercent > 0) Text("  -${product.discountPercent}%", color = ShopSuccessGreen, fontSize = 10.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onCart, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("+ Cart", fontSize = 11.sp, color = LightBlueAccentOnDark)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onBuy, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("Buy", fontSize = 11.sp, color = GoldPrimary)
                }
            }
        }
    }
}

@Composable
fun PromoHeroBanner(
    pincode: String = "413517",
    onShopNow: () -> Unit,
    onBookRepair: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("promo_hero_banner"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.GoldPrimary.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF221E14), com.example.ui.theme.BlackBackground)
                    )
                )
        ) {
            // Background Artwork
            Image(
                painter = painterResource(id = R.drawable.img_hero_banner_1791267089819),
                contentDescription = "SK Mobile Shoppy and Electronics Banner Artwork",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.30f
            )

            // Content Overlay
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Surface(
                    color = ShopAccentAmber,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "UDGIR'S #1 TRUSTED STORE",
                        color = Color(0xFF0B0B0B),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        letterSpacing = 0.5.sp
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Mobile Repair • Accessories\nOld Phone Buy & Sell",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 25.sp
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Fast doorstep pickup & same-day delivery across Udgir (${pincode.ifBlank { "413517" }})",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onShopNow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ShopPrimaryBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("hero_shop_now_button")
                    ) {
                        Text(
                            text = "Shop Now",
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    }

                    OutlinedButton(
                        onClick = onBookRepair,
                        border = androidx.compose.foundation.BorderStroke(1.dp, LightBlueAccentOnDark),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = LightBlueAccentOnDark
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("hero_book_repair_button")
                    ) {
                        Text(
                            text = "Book Repair",
                            fontWeight = FontWeight.Bold,
                            color = LightBlueAccentOnDark,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String,
    onSeeAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextMain
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "See All",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = LightBlueAccentOnDark,
            modifier = Modifier.clickable(onClick = onSeeAll)
        )
    }
}

@Composable
fun RepairSectionCard(
    services: List<RepairService>,
    onServiceClick: (String) -> Unit,
    onBookRepairFull: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("need_mobile_repair_section"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFEF3C7)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Repair",
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column {
                        Text(
                            text = "Need Mobile Repair?",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = LightTextPrimary
                        )
                        Text(
                            text = "Quick diagnosis & doorstep service",
                            fontSize = 12.sp,
                            color = LightTextSecondary
                        )
                    }
                }

                Button(
                    onClick = onBookRepairFull,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ShopPrimaryBlue,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.padding(start = 8.dp).testTag("book_repair_quick_btn")
                ) {
                    Text(
                        text = "Book Repair",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Dynamic Repair service cards in 3-column grid layout (no item cap)
            if (services.isEmpty()) {
                Text(
                    text = "Contact store for instant repair diagnostics and custom quotes.",
                    fontSize = 12.sp,
                    color = LightTextSecondary
                )
            } else {
                val chunked = services.chunked(3)
                chunked.forEach { rowServices ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowServices.forEach { service ->
                            RepairGridItem(
                                service = service,
                                onClick = { onServiceClick(service.title) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowServices.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Doorstep pickup note
            Surface(
                color = Color(0xFF14241B),
                shape = RoundedCornerShape(10.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1F432B)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.DeliveryDining,
                        contentDescription = "Delivery",
                        tint = ShopSuccessGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Free home pickup & drop available across Udgir city",
                        fontSize = 12.sp,
                        color = Color(0xFF4ADE80),
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun RepairGridItem(
    service: RepairService,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon = when (service.iconType) {
        "display" -> Icons.Default.PhoneAndroid
        "battery" -> Icons.Default.BatteryAlert
        "charging" -> Icons.Default.Power
        "audio" -> Icons.Default.GraphicEq
        "software" -> Icons.Default.Smartphone
        "water" -> Icons.Default.WaterDrop
        else -> Icons.Default.Build
    }

    Card(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("repair_service_card_${service.id}"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.BlackSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp, horizontal = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(com.example.ui.theme.BlackSurfaceSecondary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = service.title,
                    tint = LightBlueAccentOnDark,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = service.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = TextMain,
                maxLines = 2,
                lineHeight = 13.sp
            )

        }
    }
}

@Composable
fun OldMobilesBannerSection(
    onBuyOld: () -> Unit,
    onSellOld: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("buy_sell_old_mobiles_section"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.BlackSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = Color(0xFFEA580C),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "UDGIR SPECIAL",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Buy & Sell Old Mobiles",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Upgrade your phone with maximum exchange value or choose certified pre-owned phones with 6 months shop warranty.",
                color = com.example.ui.theme.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onBuyOld,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("buy_old_phone_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Buy Old Phone", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }

                Button(
                    onClick = onSellOld,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sell_your_phone_btn"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C), contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Sell Your Phone", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }
        }
    }
}

@Composable
fun WhyChooseUsSection(shopInfo: ShopSettings = ShopSettings()) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("why_choose_sk_mobile_section")
    ) {
        Text(
            text = "Why Choose ${shopInfo.shopName}?",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = TextMain
        )
        Text(
            text = "${shopInfo.shortLocationLabel}'s most trusted smartphone destination",
            fontSize = 12.sp,
            color = TextSecondary
        )

        Spacer(modifier = Modifier.height(14.dp))

        val pillars = listOf(
            Triple(Icons.Default.Security, "Trusted Service", "10+ years serving thousands of happy mobile customers across Udgir & Latur region."),
            Triple(Icons.Default.ThumbUp, "Genuine Products", "100% authentic mobile accessories with brand warranty and guaranteed durability."),
            Triple(Icons.Default.Build, "Expert Technicians", "Chip-level motherboard & display specialists for Apple, Samsung, OnePlus & Android."),
            Triple(Icons.Default.LocalShipping, "Home Pickup & Delivery", "Doorstep repair pickup and delivery anywhere in Udgir municipal area."),
            Triple(Icons.Default.Check, "Easy Booking & Fair Prices", "Transparent repair estimates without hidden costs or sudden price hikes.")
        )

        pillars.forEach { (icon, title, desc) ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.BlackSurface),
                border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(com.example.ui.theme.BlackSurfaceSecondary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = LightBlueAccentOnDark,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Text(
                            text = title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )
                        Text(
                            text = desc,
                            fontSize = 11.sp,
                            color = TextSecondary,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerReviewsSection(reviews: List<CustomerReview>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("customer_reviews_section")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Customer Reviews",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain
                )
                Text(
                    text = "What Udgir locals say about SK Mobile Shoppy and Electronics",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "Rating",
                    tint = ShopAccentAmber,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "4.9 / 5.0",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = TextMain
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(reviews) { review ->
                Card(
                    modifier = Modifier
                        .width(260.dp)
                        .testTag("review_card_${review.id}"),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = com.example.ui.theme.BlackSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = review.customerName,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = TextMain
                            )

                            Row {
                                repeat(review.rating) {
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = "Star",
                                        tint = ShopAccentAmber,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = "${review.location} • ${review.date}",
                            fontSize = 10.sp,
                            color = TextMuted
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "\"${review.comment}\"",
                            fontSize = 11.sp,
                            color = com.example.ui.theme.TextSecondary,
                            lineHeight = 15.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            color = com.example.ui.theme.BlackSurfaceSecondary,
                            shape = RoundedCornerShape(4.dp)
                        ) {
                            Text(
                                text = "Service: ${review.serviceOrProduct}",
                                fontSize = 9.sp,
                                color = LightBlueAccentOnDark,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ShopFooterSection(
    shopInfo: ShopSettings = ShopSettings(),
    onNavigate: (AppScreen) -> Unit,
    onCall: () -> Unit,
    onWhatsApp: () -> Unit,
    onOpenMap: () -> Unit = {}
) {
    Surface(
        color = com.example.ui.theme.BlackSurface,
        border = androidx.compose.foundation.BorderStroke(1.dp, com.example.ui.theme.BlackBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_footer_section")
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            // Brand & Location
            Text(
                text = shopInfo.shopName,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = com.example.ui.theme.TextMain
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { onOpenMap() }
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = "Location",
                    tint = ShopAccentAmber,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = shopInfo.fullAddressWithPincode,
                    fontSize = 12.sp,
                    color = com.example.ui.theme.TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "Opening Hours: ${shopInfo.formattedHours}",
                fontSize = 11.sp,
                color = com.example.ui.theme.TextMuted
            )

            Spacer(modifier = Modifier.height(3.dp))

            Text(
                text = "Helpline: ${shopInfo.phoneNumber} • ${shopInfo.email}",
                fontSize = 11.sp,
                color = com.example.ui.theme.TextSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Quick Call & WhatsApp Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCall,
                    colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("footer_call_btn")
                ) {
                    Icon(imageVector = Icons.Default.Call, contentDescription = "Call", tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "Call Shop", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }

                Button(
                    onClick = onWhatsApp,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D), contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("footer_whatsapp_btn")
                ) {
                    Icon(imageVector = Icons.Default.PhoneAndroid, contentDescription = "WhatsApp", tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = "WhatsApp", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = com.example.ui.theme.BlackBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Business Services & Quick Links
            Text(
                text = "Business Services:",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Spacer(modifier = Modifier.height(6.dp))

            val businessServices = shopInfo.services.ifEmpty { ShopSettings.DEFAULT_SERVICES }
            businessServices.forEach { label ->
                val targetScreen = when {
                    label.contains("repair", ignoreCase = true) -> AppScreen.REPAIR_BOOKING
                    label.contains("old", ignoreCase = true) || label.contains("refurbished", ignoreCase = true) -> AppScreen.OLD_PHONE_BUY
                    label.contains("contact", ignoreCase = true) || label.contains("map", ignoreCase = true) -> AppScreen.CONTACT
                    else -> AppScreen.PRODUCTS
                }
                Text(
                    text = "• $label",
                    fontSize = 12.sp,
                    color = com.example.ui.theme.TextSecondary,
                    modifier = Modifier
                        .padding(vertical = 3.dp)
                        .clickable { onNavigate(targetScreen) }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "• Contact & Google Maps Directions",
                fontSize = 12.sp,
                color = LightBlueAccentOnDark,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(vertical = 3.dp)
                    .clickable { onOpenMap() }
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = com.example.ui.theme.BlackBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Legal & Copyright
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Terms & Conditions",
                    fontSize = 11.sp,
                    color = com.example.ui.theme.TextMuted
                )
                Text(
                    text = "Privacy Policy",
                    fontSize = 11.sp,
                    color = com.example.ui.theme.TextMuted
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "© 2026 ${shopInfo.shopName}. All Rights Reserved.",
                fontSize = 10.sp,
                color = com.example.ui.theme.TextMuted
            )
        }
    }
}

