package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.OrderTrackingStage
import com.example.model.Product
import com.example.model.ShopOrder
import com.example.model.RepairBooking
import androidx.compose.ui.text.style.TextOverflow
import com.example.ui.components.EmptyStateView
import com.example.ui.components.OrderItemThumbnail
import com.example.ui.components.formatInr
import com.example.ui.components.resolveOrderItemImageUrl
import com.example.ui.theme.BlackBackground
import com.example.ui.theme.BlackBorder
import com.example.ui.theme.BlackSurface
import com.example.ui.theme.BlackSurfaceSecondary
import com.example.ui.theme.ColorError
import com.example.ui.theme.ColorSuccess
import com.example.ui.theme.GoldBorder
import com.example.ui.theme.GoldHighlight
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.LightBlueAccentOnDark
import com.example.ui.theme.TextMain
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class OrderFilter(val label: String) {
    ALL("All Orders"),
    ACTIVE("In Progress"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyOrdersScreen(
    orders: List<ShopOrder>,
    isLoading: Boolean,
    errorMessage: String?,
    onSelectOrder: (ShopOrder) -> Unit,
    onRefresh: () -> Unit,
    onBrowseShop: () -> Unit,
    onBack: () -> Unit,
    products: List<Product> = emptyList(),
    modifier: Modifier = Modifier,
    repairs: List<RepairBooking> = emptyList(),
    onTrackRepair: () -> Unit = onBrowseShop,
    onRecoverPayment: (() -> Unit)? = null
) {
    BackHandler(onBack = onBack)

    var selectedFilter by remember { mutableStateOf(OrderFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    val filteredRepairs = repairs.filter { repair ->
        val completed = repair.status.equals("Completed", true) || repair.status.equals("Delivered", true)
        val cancelled = repair.status.equals("Cancelled", true)
        val matches = when (selectedFilter) {
            OrderFilter.ALL -> true
            OrderFilter.ACTIVE -> !completed && !cancelled
            OrderFilter.DELIVERED -> completed
            OrderFilter.CANCELLED -> cancelled
        }
        matches && (searchQuery.isBlank() || listOf(repair.bookingId, repair.brand, repair.model, repair.problem).any { it.contains(searchQuery, true) })
    }

    val filteredOrders = orders.filter { order ->
        val matchesFilter = when (selectedFilter) {
            OrderFilter.ALL -> true
            OrderFilter.ACTIVE -> !order.isDelivered && !order.isCancelled
            OrderFilter.DELIVERED -> order.isDelivered
            OrderFilter.CANCELLED -> order.isCancelled
        }

        val matchesSearch = searchQuery.isBlank() ||
                order.orderId.contains(searchQuery, ignoreCase = true) ||
                order.items.any { it.product.name.contains(searchQuery, ignoreCase = true) } ||
                order.orderDate.contains(searchQuery, ignoreCase = true)

        matchesFilter && matchesSearch
    }

    val history = (filteredOrders.map { order ->
        HistoryEntry("order_${order.orderId}", order.statusHistory.minOfOrNull { it.timestamp }
            ?: runCatching { SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).parse(order.orderDate)?.time }.getOrNull() ?: 0L, order = order)
    } + filteredRepairs.map { repair ->
        HistoryEntry("repair_${repair.bookingId}", repair.bookingTimestamp, repair = repair)
    }).sortedWith(compareByDescending<HistoryEntry> { it.timestamp }.thenBy { it.key })

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("my_orders_screen"),
        containerColor = BlackBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "My Orders & Tracking",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain
                        )
                        Text(
                            text = "${orders.size + repairs.size} orders & repairs",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("my_orders_back_btn")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = GoldPrimary
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("my_orders_refresh_btn")) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Orders",
                            tint = GoldPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BlackSurface)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (com.example.ui.components.NEW_YEAR_REWARDS_CUSTOMER_VISIBLE) {
                com.example.ui.components.NewYearRewardHistory(products)
            }
            if (onRecoverPayment != null) {
                androidx.compose.material3.TextButton(onClick = onRecoverPayment, modifier = Modifier.fillMaxWidth()) { Text("Recover Online Payment", color = GoldPrimary) }
            }
            // Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search by Order ID or item name...", fontSize = 13.sp, color = TextMuted) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = GoldPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = TextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("orders_search_input"),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = BlackSurface,
                    unfocusedContainerColor = BlackSurfaceSecondary,
                    focusedBorderColor = GoldPrimary,
                    unfocusedBorderColor = BlackBorder,
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain,
                    cursorColor = GoldPrimary,
                    focusedPlaceholderColor = TextMuted,
                    unfocusedPlaceholderColor = TextMuted
                ),
                singleLine = true
            )

            // Filter Chips
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OrderFilter.entries) { filter ->
                    val isSelected = selectedFilter == filter
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedFilter = filter },
                        label = {
                            val count = when (filter) {
                                OrderFilter.ALL -> orders.size + repairs.size
                                OrderFilter.ACTIVE -> orders.count { !it.isDelivered && !it.isCancelled } + repairs.count { it.status.lowercase() !in listOf("completed", "delivered", "cancelled") }
                                OrderFilter.DELIVERED -> orders.count { it.isDelivered } + repairs.count { it.status.lowercase() in listOf("completed", "delivered") }
                                OrderFilter.CANCELLED -> orders.count { it.isCancelled } + repairs.count { it.status.equals("Cancelled", true) }
                            }
                            Text(
                                text = "${filter.label} ($count)",
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = BlackSurfaceSecondary,
                            labelColor = TextSecondary,
                            selectedContainerColor = GoldPrimary,
                            selectedLabelColor = Color.Black
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = BlackBorder,
                            selectedBorderColor = GoldHighlight
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Body Content based on state
            when {
                isLoading && orders.isEmpty() && repairs.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = GoldPrimary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(text = "Loading your orders...", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                }

                errorMessage != null && orders.isEmpty() && repairs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(text = errorMessage, color = ColorError, fontSize = 14.sp)
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onRefresh,
                                colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary)
                            ) {
                                Text("Retry", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                filteredOrders.isEmpty() && filteredRepairs.isEmpty() -> {
                    EmptyStateView(
                        icon = Icons.Default.LocalShipping,
                        title = if (searchQuery.isNotBlank()) "No Matching Orders" else "No Orders Yet",
                        message = if (searchQuery.isNotBlank()) {
                            "No orders matched your search '$searchQuery'."
                        } else when (selectedFilter) {
                            OrderFilter.ACTIVE -> "You have no active orders in transit."
                            OrderFilter.DELIVERED -> "No delivered orders found in your history."
                            OrderFilter.CANCELLED -> "No cancelled orders."
                            OrderFilter.ALL -> "You have not placed any orders yet with SK Mobile Udgir."
                        },
                        actionLabel = "Browse Shop & Accessories",
                        onAction = onBrowseShop,
                        modifier = Modifier.weight(1f)
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(history, key = { it.key }) { entry ->
                            val repair = entry.repair
                            val order = entry.order
                            if (repair != null) {
                            CustomerRepairCard(repair, onTrackRepair)
                            } else if (order != null) {
                            CustomerOrderCard(
                                order = order,
                                products = products,
                                onClick = { onSelectOrder(order) }
                            )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class HistoryEntry(
    val key: String,
    val timestamp: Long,
    val order: ShopOrder? = null,
    val repair: RepairBooking? = null
)

@Composable
private fun CustomerOrderCard(
    order: ShopOrder,
    products: List<Product>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val stage = order.trackingStage
    val statusColor = when {
        order.isCancelled -> ColorError
        order.isDelivered -> ColorSuccess
        stage == OrderTrackingStage.OUT_FOR_DELIVERY -> LightBlueAccentOnDark
        else -> GoldPrimary
    }

    val statusBg = when {
        order.isCancelled -> ColorError.copy(alpha = 0.15f)
        order.isDelivered -> ColorSuccess.copy(alpha = 0.15f)
        stage == OrderTrackingStage.OUT_FOR_DELIVERY -> LightBlueAccentOnDark.copy(alpha = 0.15f)
        else -> GoldPrimary.copy(alpha = 0.15f)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("order_card_${order.orderId}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = BlackSurface),
        border = BorderStroke(1.dp, if (order.isDelivered) BlackBorder else GoldBorder.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(order.status, color = statusColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            val first = order.items.firstOrNull()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OrderItemThumbnail(imageSrc = first?.let { resolveOrderItemImageUrl(it, products) }.orEmpty(),
                    contentDescription = first?.product?.name ?: "Order item", size = 52.dp,
                    cornerRadius = 8.dp, containerColor = BlackSurfaceSecondary, fallbackIconTint = GoldPrimary)
                Column(Modifier.weight(1f)) {
                    Text(first?.product?.name ?: "Order", color = TextMain, fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${order.items.sumOf { it.quantity }} item(s) • ${formatInr(order.totalAmount)}", color = TextSecondary, fontSize = 12.sp)
                    Text(order.orderDate, color = TextMuted, fontSize = 11.sp)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Track Order", tint = GoldPrimary, modifier = Modifier.size(18.dp))
            }
            if (!order.isCancelled && !order.isDelivered) {
                Text("Expected delivery: ${order.estimatedDeliveryDate?.takeIf { it.isNotBlank() } ?: "Awaiting schedule"}", color = GoldPrimary, fontSize = 12.sp)
            }
            Text(order.orderId, color = TextMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (order.isCancelled && !order.cancellationReason.isNullOrBlank()) {
                Text(order.cancellationReason.orEmpty(), color = ColorError, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun OrderMiniProgressBar(
    currentStage: OrderTrackingStage,
    modifier: Modifier = Modifier
) {
    val totalSteps = 5
    val currentStep = currentStage.stageIndex.coerceIn(0, totalSteps - 1)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = currentStage.title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (currentStage == OrderTrackingStage.DELIVERED) ColorSuccess else GoldHighlight
            )
            Text(
                text = "Step ${currentStep + 1} of $totalSteps",
                fontSize = 10.sp,
                color = TextSecondary
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (i in 0 until totalSteps) {
                val isCompleted = i <= currentStep
                val isFinal = currentStage == OrderTrackingStage.DELIVERED
                val barColor = when {
                    isFinal -> ColorSuccess
                    isCompleted -> GoldPrimary
                    else -> BlackSurfaceSecondary
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@Composable
private fun CustomerRepairCard(repair: RepairBooking, onTrackRepair: () -> Unit) {
    val rawCost = repair.estimatedCost.trim()
    val cost = rawCost.toLongOrNull()?.let { "₹" + java.text.NumberFormat.getIntegerInstance(Locale("en", "IN")).format(it) } ?: rawCost.ifBlank { "Estimate Pending" }
    val stage = when (repair.status.lowercase(Locale.ROOT)) {
        "requested" -> 0
        "pickup scheduled", "appointment booked" -> 1
        "received", "diagnosing", "estimate sent", "repairing", "in progress" -> 2
        "ready" -> 3
        "completed", "delivered" -> 4
        else -> -1
    }
    val statusColor = when {
        repair.status.equals("Cancelled", true) -> ColorError
        stage == 4 -> ColorSuccess
        else -> GoldPrimary
    }
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = BlackSurface), border = BorderStroke(1.dp, GoldBorder)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("REPAIR SERVICE", color = GoldPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text("${repair.brand} ${repair.model}", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(repair.problem, color = TextSecondary, fontSize = 13.sp)
            Text(repair.status, color = statusColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            HorizontalDivider(color = BlackBorder)
            Text("Estimated Repair Cost", color = TextSecondary, fontSize = 12.sp)
            Text(cost, color = GoldPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (stage >= 0) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Request", "Pickup", "Repair", "Ready", "Done").forEachIndexed { index, label ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.fillMaxWidth().height(4.dp).background(if (index <= stage) GoldPrimary else BlackBorder, RoundedCornerShape(3.dp)))
                            Text(label, color = if (index <= stage) GoldPrimary else TextSecondary, fontSize = 10.sp)
                        }
                    }
                }
            }
            Button(onClick = onTrackRepair, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black)) {
                Text("Track My Repair →", fontWeight = FontWeight.Bold)
            }
            Text("Repair ID: ${repair.bookingId}", color = TextSecondary, fontSize = 10.sp)
        }
    }
}