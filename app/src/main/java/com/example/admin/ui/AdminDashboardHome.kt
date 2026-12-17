package com.example.admin.ui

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
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalContext
import com.example.admin.model.PrivateCostStore
import com.example.admin.model.PurchaseProfit
import com.example.data.firebase.FirebaseConfig
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.AdminTab
import com.example.admin.model.SalesAccounting
import com.example.admin.viewmodel.AdminUiState
import com.example.ui.components.formatInr
import com.example.ui.theme.*

@Composable
fun AdminDashboardHome(
    uiState: AdminUiState,
    onNavigateTab: (AdminTab) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(BlackBackground)
            .testTag("admin_dashboard_home"),
        contentPadding = PaddingValues(16.dp)
    ) {
        // Top Welcome Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, BlackBorder)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${uiState.settings.shopName} Overview",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextMain
                            )
                            Text(
                                text = "${uiState.settings.shortLocationLabel} Store • Real-time Operations",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            color = BlackSurfaceSecondary,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, GoldPrimary)
                        ) {
                            Text(
                                text = "Store Open",
                                color = GoldPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        item {
            Text("Premium Business Overview", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    MetricItem("Payments Received", if (uiState.ordersSyncError != null) "Unavailable" else SalesAccounting.money(uiState.totalSalesAmount),
                        Icons.Default.AttachMoney, ColorSuccess, BlackSurfaceSecondary, AdminTab.REPORTS),
                    { onNavigateTab(AdminTab.REPORTS) }, Modifier.weight(1f))
                MetricCard(
                    MetricItem("Total Orders", "${uiState.totalOrdersCount}", Icons.Default.ShoppingBag, GoldPrimary, BlackSurfaceSecondary, AdminTab.ORDERS),
                    { onNavigateTab(AdminTab.ORDERS) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(
                    MetricItem("Registered Customers", "${uiState.totalCustomersCount}", Icons.Default.People, GoldHighlight, BlackSurfaceSecondary, AdminTab.CUSTOMERS),
                    { onNavigateTab(AdminTab.CUSTOMERS) }, Modifier.weight(1f))
                MetricCard(
                    MetricItem("Pending Orders", "${uiState.pendingOrdersCount}", Icons.Default.PendingActions, GoldHighlight, BlackSurfaceSecondary, AdminTab.ORDERS),
                    { onNavigateTab(AdminTab.ORDERS) }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))
            Text("Quick Actions", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            val actions = listOf(
                Triple("Products", Icons.Default.Inventory2, AdminTab.PRODUCTS),
                Triple("Orders", Icons.Default.ShoppingBag, AdminTab.ORDERS),
                Triple("Offers & Banners", Icons.Default.Category, AdminTab.OFFER_BANNERS),
                Triple("Home UI Manager", Icons.Default.Category, AdminTab.HOME_SECTIONS),
                Triple("Sales & Reports", Icons.Default.TrendingUp, AdminTab.REPORTS),
                Triple("Repairs", Icons.Default.Build, AdminTab.REPAIRS)
            )
            actions.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (label, icon, tab) ->
                        Surface(
                            modifier = Modifier.weight(1f).clickable { onNavigateTab(tab) },
                            color = BlackSurface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.35f))
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(icon, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(22.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(label, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth().testTag("admin_phone_coming_soon"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.45f))
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("Phone Feature Status", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    listOf("New Mobile", "Old Mobile Exchange", "Old Mobile Selling").forEach { label ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Surface(color = BlackSurfaceSecondary, shape = RoundedCornerShape(8.dp)) {
                                Text("Coming Soon", color = GoldHighlight, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = false, onCheckedChange = null, enabled = false)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        item {
            PremiumOperations(uiState, onNavigateTab)
            Spacer(Modifier.height(16.dp))
        }

        // Inventory warnings use the existing product stream, without additional queries.
        item {
            val low = uiState.products.count { it.active && it.inStock && it.stock in 1..5 }
            val out = uiState.products.count { it.active && (!it.inStock || it.stock <= 0) }
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onNavigateTab(AdminTab.PRODUCTS) }.testTag("admin_inventory_alerts"),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, if (out > 0) ColorError else if (low > 0) GoldHighlight else BlackBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Inventory Alerts", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Low stock (1–5): $low", color = GoldHighlight, fontSize = 13.sp)
                    Text("Out of stock / unavailable: $out", color = ColorError, fontSize = 13.sp)
                    Text("Based on loaded active products. Tap to manage inventory.", color = TextSecondary, fontSize = 11.sp)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        item {
            AdminBackupCard()
            Spacer(modifier = Modifier.height(14.dp))
        }

        // Summary Metric Cards in 2-Column Grid
        item {
            Text(
                text = "Key Business Metrics",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextMain
            )

            Spacer(modifier = Modifier.height(10.dp))

            val metrics = listOf(
                MetricItem("Repair Jobs", "${uiState.totalRepairsCount}", Icons.Default.Build, GoldPrimary, BlackSurfaceSecondary, AdminTab.REPAIRS),
                MetricItem("Completed Repairs", "${uiState.completedRepairsCount}", Icons.Default.CheckCircle, ColorSuccess, BlackSurfaceSecondary, AdminTab.REPAIRS),
                MetricItem("Old Phones Purchased", "${uiState.oldPhonesPurchasedCount}", Icons.Default.PhoneAndroid, GoldPrimary, BlackSurfaceSecondary, AdminTab.OLD_PHONE_BUY),
                MetricItem("Pending Requests", "${uiState.oldPhonesPendingCount}", Icons.Default.PhoneAndroid, GoldHighlight, BlackSurfaceSecondary, AdminTab.SELL_REQUESTS),
                MetricItem("Active Products", "${uiState.products.size}", Icons.Default.Inventory2, GoldPrimary, BlackSurfaceSecondary, AdminTab.PRODUCTS),
                MetricItem("Product Categories", "${uiState.categories.size}", Icons.Default.Category, GoldPrimary, BlackSurfaceSecondary, AdminTab.CATEGORIES),
                MetricItem("Delivered Payment Due", if (uiState.ordersSyncError != null) "Unavailable" else SalesAccounting.money(uiState.deliveredOutstanding), Icons.Default.TrendingUp, ColorSuccess, BlackSurfaceSecondary, AdminTab.REPORTS)
            )

            val chunkedMetrics = metrics.chunked(2)
            chunkedMetrics.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { metric ->
                        MetricCard(
                            metric = metric,
                            onClick = { onNavigateTab(metric.targetTab) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            Spacer(modifier = Modifier.height(14.dp))
        }

        // Visual Summary Charts Section
        item {
            Text(
                text = "Performance Charts & Visual Summaries",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextMain
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Daily Sales Visual Bar Chart
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, BlackBorder),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Daily Sales Trend (Last 7 Days)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )
                    Text(
                        text = if (uiState.ordersSyncError != null) "Orders unavailable" else "Recorded payments, last 7 days (IST)",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    val days = SalesAccounting.dailyReceipts(uiState.orders)
                    val maxVal = days.maxOf { it.second }.coerceAtLeast(1L).toFloat()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        days.forEach { (day, amount) ->
                            val heightRatio = amount / maxVal
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = if (amount >= 1000) "₹${amount / 1000}k" else "₹$amount",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GoldHighlight
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(22.dp)
                                        .height((90 * heightRatio).dp)
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(GoldPrimary)
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = day,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Orders vs Repairs Volume Comparison
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, BlackBorder),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Orders vs. Mobile Repairs Distribution",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextMain
                    )
                    Text(
                        text = "Share of recorded operations",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    val countTotal = (uiState.orders.size + uiState.repairs.size + uiState.sellRequests.size).coerceAtLeast(1).toFloat()
                    // Progress bar comparisons
                    DistributionBar(title = "Phone & Accessories Sales", count = "${uiState.orders.size} Orders", percentage = uiState.orders.size / countTotal, barColor = GoldPrimary)
                    Spacer(modifier = Modifier.height(10.dp))
                    DistributionBar(title = "Screen & Hardware Repairs", count = "${uiState.repairs.size} Jobs", percentage = uiState.repairs.size / countTotal, barColor = GoldHighlight)
                    Spacer(modifier = Modifier.height(10.dp))
                    DistributionBar(title = "Pre-Owned Buy / Sell Exchanges", count = "${uiState.sellRequests.size} Trades", percentage = uiState.sellRequests.size / countTotal, barColor = GoldDark)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // Recent Orders Table
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = BlackSurface),
                border = BorderStroke(1.dp, BlackBorder),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Store Orders",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )
                        Text(
                            text = "View All",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = GoldPrimary,
                            modifier = Modifier.clickable { onNavigateTab(AdminTab.ORDERS) }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    uiState.orders.take(3).forEach { order ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${order.orderId} • ${order.customerName}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextMain
                                )
                                Text(
                                    text = "${order.items.size} item(s) • ${order.orderDate}",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatInr(order.totalAmount),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = GoldPrimary
                                )
                                Text(
                                    text = order.status,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ColorSuccess
                                )
                            }
                        }
                        HorizontalDivider(color = BlackBorder)
                    }
                }
            }
        }
    }
}

@Composable
private fun PremiumOperations(uiState: AdminUiState, onNavigateTab: (AdminTab) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val owner = uiState.isAuthenticated && uiState.adminEmail == "skmobileshoppyandelectronics@gmail.com"
    var costs by remember(uiState.adminEmail) { mutableStateOf<Map<String, Long>?>(null) }
    var loading by remember(uiState.adminEmail) { mutableStateOf(false) }
    var loadError by remember(uiState.adminEmail) { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val cutoff = now - 30L * 24 * 60 * 60 * 1000
    val active = remember(uiState.customers, cutoff / 60000) {
        val fmt = java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", java.util.Locale.ENGLISH).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
            isLenient = false
        }
        uiState.customers.count { customer ->
            val login = runCatching { fmt.parse(customer.lastActivity)?.time }.getOrNull()
            login != null && login in cutoff..now
        }
    }
    val unavailable = uiState.ordersSyncError != null
    val today = SalesAccounting.receiptOrders(uiState.orders, "Today", now)
    val todaySummary = costs?.let { PurchaseProfit.summarize(today, it) }
    Card(
        modifier = Modifier.fillMaxWidth().testTag("admin_premium_operations"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface),
        border = BorderStroke(1.dp, GoldPrimary.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Today's Business & Customers", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard(MetricItem("Today's Receipts", if (unavailable) "Unavailable" else SalesAccounting.money(SalesAccounting.received(today)),
                    Icons.Default.AttachMoney, GoldPrimary, BlackSurfaceSecondary, AdminTab.REPORTS),
                    { onNavigateTab(AdminTab.REPORTS) }, Modifier.weight(1f))
                MetricCard(MetricItem("Active Customers (30d)", active.toString(),
                    Icons.Default.People, ColorSuccess, BlackSurfaceSecondary, AdminTab.CUSTOMERS),
                    { onNavigateTab(AdminTab.CUSTOMERS) }, Modifier.weight(1f))
            }
            Text("Active = recorded login in the past 30 days.", color = TextSecondary, fontSize = 11.sp)
            Text("Live Order Status", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            val statuses = listOf(
                "Pending fulfillment" to uiState.pendingOrdersCount,
                "Verified paid" to uiState.orders.count(SalesAccounting::isReceived),
                "Delivered" to uiState.orders.count { it.isDelivered && !it.isCancelled },
                "Cancelled" to uiState.orders.count { it.isCancelled }
            )
            statuses.forEach { (label, count) ->
                Row(Modifier.fillMaxWidth().clickable { onNavigateTab(AdminTab.ORDERS) }.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, color = TextSecondary, fontSize = 13.sp)
                    Text(if (unavailable) "Unavailable" else count.toString(), color = GoldPrimary, fontWeight = FontWeight.Bold)
                }
            }
            Text("Payment and fulfillment counts can overlap.", color = TextSecondary, fontSize = 11.sp)
            HorizontalDivider(color = BlackBorder)
            Text("Sales & Gross Profit (7 Days)", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text("Verified merchandise costs only; expenses, refunds and repair income are not included.", color = TextSecondary, fontSize = 11.sp)
            if (owner) {
                TextButton(enabled = !loading, onClick = {
                    scope.launch {
                        loading = true
                        costs = null
                        loadError = false
                        try { costs = PrivateCostStore(FirebaseConfig.getFirestore(context)).load().orders }
                        catch (e: TimeoutCancellationException) { loadError = true }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { loadError = true }
                        finally { loading = false }
                    }
                }) { Text(if (loading) "Loading private costs..." else "Refresh gross profit", color = GoldPrimary) }
                if (loadError) Text("Costs unavailable. Retry.", color = ColorError, fontSize = 12.sp)
                if (!unavailable && todaySummary != null) {
                    Text("Today's recorded gross profit: " + if (todaySummary.recorded == 0) "Not recorded" else PurchaseProfit.money(todaySummary.grossPaise),
                        color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Cost coverage: ${todaySummary.recorded} recorded / ${todaySummary.missing} missing", color = TextSecondary, fontSize = 11.sp)
                }
            } else Text("Private profit is available to the store owner only.", color = TextSecondary, fontSize = 11.sp)
            if (!unavailable) {
                val zone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                val fmt = java.text.SimpleDateFormat("dd MMM", java.util.Locale.ENGLISH).apply { timeZone = zone }
                fun boundary(ago: Int): Long = java.util.Calendar.getInstance(zone).apply {
                    timeInMillis = now
                    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                    add(java.util.Calendar.DAY_OF_YEAR, -ago)
                }.timeInMillis
                val days = (6 downTo 0).map { ago ->
                    val start = boundary(ago)
                    val end = if (ago == 0) now else boundary(ago - 1) - 1
                    val orders = uiState.orders.filter { (it.paymentCollectedAt ?: 0L) in start..end }
                    Triple(fmt.format(java.util.Date(start)), SalesAccounting.received(orders), costs?.let { PurchaseProfit.summarize(orders, it) })
                }
                val scale = days.maxOf { maxOf(it.second * 100, kotlin.math.abs(it.third?.grossPaise ?: 0L)) }.coerceAtLeast(1L).toFloat()
                days.forEach { (label, receipts, profit) ->
                    Text(label, color = TextSecondary, fontSize = 11.sp)
                    DistributionBar("Receipts", SalesAccounting.money(receipts), receipts * 100 / scale, GoldPrimary)
                    if (owner && profit != null && profit.recorded > 0) {
                        DistributionBar("Gross profit" + if (profit.missing > 0) " (partial)" else "", PurchaseProfit.money(profit.grossPaise),
                            kotlin.math.abs(profit.grossPaise) / scale, if (profit.grossPaise < 0) ColorError else ColorSuccess)
                    } else Text("Gross profit: not available", color = TextSecondary, fontSize = 11.sp)
                }
            } else Text("Orders unavailable", color = ColorError)
            Text("Net profit / expenses: not recorded", color = TextSecondary, fontSize = 12.sp)
            TextButton(onClick = { onNavigateTab(AdminTab.REPORTS) }) { Text("Open accounting reports", color = GoldPrimary) }
        }
    }
}

@Composable
private fun MetricCard(
    metric: MetricItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("metric_${metric.title}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface),
        border = BorderStroke(1.dp, metric.iconColor.copy(alpha = 0.40f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(modifier = Modifier.background(Brush.verticalGradient(listOf(metric.iconColor.copy(alpha = 0.12f), BlackSurface))).padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(metric.bgColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = metric.icon,
                        contentDescription = metric.title,
                        tint = metric.iconColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = metric.value,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = TextMain
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = metric.title,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun DistributionBar(
    title: String,
    count: String,
    percentage: Float,
    barColor: Color
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextSecondary)
            Text(text = count, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMain)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(BlackSurfaceSecondary)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(percentage)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor)
            )
        }
    }
}

private data class MetricItem(
    val title: String,
    val value: String,
    val icon: ImageVector,
    val iconColor: Color,
    val bgColor: Color,
    val targetTab: AdminTab
)
