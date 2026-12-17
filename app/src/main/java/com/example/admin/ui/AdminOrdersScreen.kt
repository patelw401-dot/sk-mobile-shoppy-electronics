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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.OrderTrackingStage
import com.example.model.Product
import com.example.model.ShopOrder
import com.example.admin.model.SalesAccounting
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.LazyRow
import com.example.ui.components.OrderItemThumbnail
import com.example.ui.components.formatInr
import com.example.ui.components.resolveOrderItemImageUrl
import com.example.ui.theme.LightInputBorder
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue
import com.example.ui.theme.lightOutlinedTextFieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminOrdersScreen(
    orders: List<ShopOrder>,
    ordersSyncError: String? = null,
    products: List<Product> = emptyList(),
    onUpdateOrderStatus: (orderId: String, newStatus: String, note: String) -> Unit,
    modifier: Modifier = Modifier,
    onRetryOrdersSync: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var selectedOrderToView by remember { mutableStateOf<ShopOrder?>(null) }
    var orderToUpdateStatus by remember { mutableStateOf<ShopOrder?>(null) }

    var orderFilter by remember { mutableStateOf("All") }
    fun matchesFilter(order: ShopOrder, filter: String): Boolean = when (filter) {
        "Pending" -> !order.isDelivered && !order.isCancelled
        "Delivered" -> order.isDelivered && !order.isCancelled
        "Cancelled" -> order.isCancelled
        "Verified paid" -> SalesAccounting.isReceived(order)
        "Payment due" -> order.isDelivered && !order.isCancelled && SalesAccounting.paymentLabel(order) == "Pending"
        else -> true
    }
    val orderFilters = listOf("All", "Pending", "Delivered", "Cancelled", "Verified paid", "Payment due")
    val filteredOrders = orders.filter {
        (searchQuery.isBlank() ||
                it.orderId.contains(searchQuery.trim(), ignoreCase = true) ||
                it.customerName.contains(searchQuery.trim(), ignoreCase = true) ||
                it.mobileNumber.contains(searchQuery.trim())) && matchesFilter(it, orderFilter)
    }

    // Status Transition & Audit Note Dialog
    if (orderToUpdateStatus != null) {
        val selectedOrder = orderToUpdateStatus!!
        val targetOrder = orders.firstOrNull { it.orderId == selectedOrder.orderId } ?: selectedOrder
        val current = OrderTrackingStage.fromStatus(targetOrder.status)
        val permittedStatuses = OrderTrackingStage.getPermittedNextStatuses(targetOrder.status).filter {
            com.example.BuildConfig.ORDER_API.isBlank() || it == "Cancelled" ||
                OrderTrackingStage.fromStatus(it).stageIndex == current.stageIndex + 1
        }
        val visibleStatuses = OrderTrackingStage.entries
            .filter { it != OrderTrackingStage.ORDER_PLACED }
            .map { it.title }
        var selectedNextStatus by remember(targetOrder.orderId, targetOrder.status) {
            mutableStateOf(permittedStatuses.firstOrNull() ?: "")
        }
        var updateNote by remember(targetOrder.orderId, targetOrder.status) { mutableStateOf("") }
        var errorText by remember(targetOrder.orderId, targetOrder.status) { mutableStateOf<String?>(null) }
        var savingDelivery by remember(targetOrder.orderId) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!savingDelivery) orderToUpdateStatus = null },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Update Status • ${targetOrder.orderId}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = LightTextPrimary
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Current Status: ${targetOrder.status}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = Color(0xFF475569)
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    AdminDeliverySchedule(targetOrder, onBusy = { savingDelivery = it })
                    Spacer(modifier = Modifier.height(10.dp))

                    if (permittedStatuses.isEmpty()) {
                        Text(
                            text = "This order is in a final state (${targetOrder.status}) and cannot be transitioned further.",
                            fontSize = 13.sp,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Medium
                        )
                    } else {
                        Text(
                            text = "Order Status Options",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1E293B)
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Choose the next delivery stage or cancel the order.",
                            fontSize = 12.sp,
                            color = Color(0xFF475569),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        visibleStatuses.forEach { statusOption ->
                            val isAvailable = statusOption in permittedStatuses
                            val isSelected = selectedNextStatus == statusOption
                            Surface(
                                color = if (isSelected) ShopPrimaryBlue.copy(alpha = 0.1f) else Color(0xFFF8FAFC),
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isSelected) ShopPrimaryBlue else Color(0xFFE2E8F0)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable(enabled = isAvailable) { selectedNextStatus = statusOption }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .background(
                                                if (isSelected) ShopPrimaryBlue else Color(0xFFCBD5E1),
                                                shape = CircleShape
                                            )
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            isAvailable -> statusOption
                                            OrderTrackingStage.fromStatus(statusOption) == current -> "$statusOption (current)"
                                            OrderTrackingStage.fromStatus(statusOption).stageIndex < current.stageIndex -> "$statusOption (completed)"
                                            else -> "$statusOption (later stage)"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            isSelected -> ShopPrimaryBlue
                                            isAvailable -> Color(0xFF1E293B)
                                            else -> Color(0xFF64748B)
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = updateNote,
                            onValueChange = { updateNote = it },
                            label = { Text("Audit Note / Delivery Details (Optional)", fontSize = 11.sp) },
                            placeholder = { Text("e.g., Dispatched with delivery partner / tracking #...", fontSize = 11.sp) },
                            colors = lightOutlinedTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            maxLines = 3
                        )

                        if (errorText != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = errorText!!, color = Color(0xFFDC2626), fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {
                if (permittedStatuses.isNotEmpty()) {
                    Button(
                        enabled = !savingDelivery,
                        onClick = {
                            if (selectedNextStatus.isBlank()) {
                                errorText = "Please select a status."
                                return@Button
                            }
                            if (!OrderTrackingStage.canTransition(targetOrder.status, selectedNextStatus)) {
                                errorText = "Invalid transition from ${targetOrder.status} to $selectedNextStatus."
                                return@Button
                            }
                            onUpdateOrderStatus(targetOrder.orderId, selectedNextStatus, updateNote)
                            orderToUpdateStatus = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White)
                    ) {
                        Text("Apply Update", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { orderToUpdateStatus = null },
                    enabled = !savingDelivery,
                    border = androidx.compose.foundation.BorderStroke(1.dp, LightInputBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LightTextPrimary)
                ) {
                    Text("Cancel", color = LightTextPrimary)
                }
            }
        )
    }

    // Order Details Modal
    if (selectedOrderToView != null) {
        val selected = selectedOrderToView!!
        val o = orders.firstOrNull { it.orderId == selected.orderId } ?: selected
        var savingSchedule by remember(o.orderId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!savingSchedule) selectedOrderToView = null },
            containerColor = Color.White,
            title = {
                Text(text = "Order Details • ${o.orderId}", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = LightTextPrimary)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(text = "Customer: ${o.customerName} (+91 ${o.mobileNumber})", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Text(text = "Delivery Address: ${o.address}, ${o.city} - ${o.pinCode}", fontSize = 12.sp, color = LightTextSecondary)
                    Text(text = "Option: ${o.deliveryOption}", fontSize = 12.sp, color = LightTextSecondary)
                    AdminDeliverySchedule(o, onBusy = { savingSchedule = it })
                    Text(text = "Payment: ${o.paymentMethod} (${o.paymentStatus})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LightTextPrimary)
                    if (o.paymentGatewayRef.startsWith("pay_")) {
                        Text("Transaction: " + o.paymentGatewayRef, fontSize = 11.sp, color = LightTextSecondary)
                        val prefix = if (com.example.BuildConfig.STAGING_ORDER_API.isNotBlank()) "TEST-RZP-" else "RZP-"
                        if (o.orderId.startsWith(prefix) && o.isCancelled && com.example.BuildConfig.ORDER_API.isNotBlank()) {
                            var refundBusy by remember(o.orderId) { mutableStateOf(false) }
                            var refundInfo by remember(o.orderId) { mutableStateOf("") }
                            var refundAttempted by remember(o.orderId) { mutableStateOf(false) }
                            val refundComplete = o.paymentStatus.equals("Refunded", ignoreCase = true)
                            val canRequestRefund = o.paymentStatus.equals("Refund Required", ignoreCase = true) && !refundAttempted
                            val sessionId = o.orderId.removePrefix(prefix)
                            fun refundAction(action: String) {
                                if (refundBusy || (action == "refund" && !canRequestRefund)) return
                                if (action == "refund") refundAttempted = true
                                refundBusy = true
                                scope.launch {
                                    try {
                                        val client = com.example.payment.service.RazorpayTestClient(context)
                                        val result = client.call(action, org.json.JSONObject().put("sessionId", sessionId))
                                        refundInfo = "Refund: " + result.getString("status") + " " + result.optString("refundId")
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (e: Exception) { refundInfo = "Refund not confirmed. Check status before retrying." }
                                    finally { refundBusy = false }
                                }
                            }
                            OutlinedButton(enabled = !refundBusy && canRequestRefund, onClick = {
                                android.app.AlertDialog.Builder(context).setTitle("Full refund")
                                    .setMessage("Return the verified payment to its original payment method? " + formatInr(o.totalAmount))
                                    .setNegativeButton("Cancel", null).setPositiveButton("Request refund") { _, _ -> refundAction("refund") }.show()
                            }) { Text("Request Full Refund") }
                            OutlinedButton(enabled = !refundBusy, onClick = { refundAction("refund-status") }) { Text("Check Refund Status") }
                            if (refundComplete) Text("Refund processed. Confirm credit to the original payment method.", fontSize = 11.sp, color = LightTextPrimary)
                            else if (refundInfo.isNotBlank()) Text(refundInfo, fontSize = 11.sp, color = LightTextPrimary)
                        }
                    }
                    Text(text = "Current Status: ${o.status}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ShopPrimaryBlue)

                    if (!o.cancellationReason.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Cancellation Reason: ${o.cancellationReason}",
                            fontSize = 12.sp,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                    Spacer(modifier = Modifier.height(8.dp))

                    Text(text = "Items Ordered (${o.items.size}):", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Spacer(modifier = Modifier.height(6.dp))
                    o.items.forEach { item ->
                        val thumbUrl = resolveOrderItemImageUrl(item, products)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OrderItemThumbnail(
                                imageSrc = thumbUrl,
                                contentDescription = item.product.name,
                                size = 44.dp,
                                cornerRadius = 8.dp,
                                containerColor = Color(0xFFF1F5F9),
                                fallbackIconTint = ShopPrimaryBlue
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.product.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = LightTextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Qty: ${item.quantity} × ${formatInr(item.product.price)}",
                                    fontSize = 11.sp,
                                    color = LightTextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatInr(item.product.price * item.quantity),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = LightTextPrimary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "Total Amount: ${formatInr(o.totalAmount)}", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = LightTextPrimary)

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                    Spacer(modifier = Modifier.height(8.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Default.History, contentDescription = "History", tint = ShopPrimaryBlue, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Status History Audit Log:", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    }
                    Spacer(modifier = Modifier.height(6.dp))

                    if (o.statusHistory.isEmpty()) {
                        Text(text = "No recorded transitions yet.", fontSize = 11.sp, color = LightTextSecondary)
                    } else {
                        val dateFormat = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
                        o.statusHistory.forEach { entry ->
                            Surface(
                                color = Color(0xFFF8FAFC),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(text = entry.status, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ShopPrimaryBlue)
                                        Text(text = dateFormat.format(Date(entry.timestamp)), fontSize = 10.sp, color = LightTextSecondary)
                                    }
                                    if (entry.note.isNotBlank()) {
                                        Text(text = entry.note, fontSize = 11.sp, color = Color(0xFF334155))
                                    }
                                    Text(text = "By: ${entry.updatedBy}", fontSize = 10.sp, color = LightTextSecondary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { selectedOrderToView = null },
                    colors = ButtonDefaults.buttonColors(containerColor = ShopPrimaryBlue, contentColor = Color.White)
                ) {
                    Text("Close", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF1F5F9))
            .testTag("admin_orders_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Scrollable Header Search Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (ordersSyncError != null) "Customer Orders (unavailable)" else "Customer Orders (${orders.size})",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A)
                    )
                    Text(
                        text = "Track, pack and manage store deliveries in Udgir",
                        fontSize = 11.sp,
                        color = Color(0xFF64748B)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search by Order ID, customer or phone...", fontSize = 12.sp) },
                        leadingIcon = { Icon(imageVector = Icons.Default.Search, contentDescription = "Search", tint = LightTextSecondary, modifier = Modifier.size(18.dp)) },
                        colors = lightOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        singleLine = true
                    )
                    Spacer(Modifier.height(8.dp))
                    if (ordersSyncError == null) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(orderFilters) { value ->
                                val count = orders.count { matchesFilter(it, value) }
                                FilterChip(selected = orderFilter == value, onClick = { orderFilter = value },
                                    label = { Text("$value ($count)", fontSize = 11.sp) })
                            }
                        }
                        Text("Showing ${filteredOrders.size} of ${orders.size} orders", color = LightTextSecondary, fontSize = 12.sp)
                        Text("Payment and delivery filters may overlap.", color = LightTextSecondary, fontSize = 11.sp)
                    }
                }
            }
        }

        // Never mislabel a failed Firestore sync as an empty shop.
        if (ordersSyncError != null) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1F2))) {
                    Text(
                        text = ordersSyncError,
                        color = Color(0xFF9F1239),
                        modifier = Modifier.fillMaxWidth().padding(14.dp)
                    )
                    androidx.compose.material3.TextButton(onClick = onRetryOrdersSync) {
                        Text("Retry")
                    }
                }
            }
        }

        // Orders Table List
        if (ordersSyncError == null && filteredOrders.isEmpty()) {
            item {
                com.example.ui.components.EmptyStateView(
                    icon = Icons.Default.ReceiptLong,
                    title = "No Orders Found",
                    message = if (searchQuery.isNotBlank() || orderFilter != "All") "No orders match the current filters." else "No customer orders have been placed yet.",
                    isDarkSurface = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp)
                )
            }
        } else if (ordersSyncError == null) {
            items(filteredOrders) { order ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_order_card_${order.orderId}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = order.orderId,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ShopPrimaryBlue,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            Spacer(modifier = Modifier.width(8.dp))

                            // Clickable status pill opens validated transition dialog
                            Surface(
                                color = when (order.status) {
                                    "Delivered" -> Color(0xFFDCFCE7)
                                    "Cancelled" -> Color(0xFFFEE2E2)
                                    "Out for Delivery", "Shipped / Out for Delivery" -> Color(0xFFE0E7FF)
                                    else -> Color(0xFFFEF3C7)
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.clickable { orderToUpdateStatus = order }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    val statusTextColor = when (order.status) {
                                        "Delivered" -> Color(0xFF166534)
                                        "Cancelled" -> Color(0xFF991B1B)
                                        "Out for Delivery", "Shipped / Out for Delivery" -> Color(0xFF3730A3)
                                        else -> Color(0xFF92400E)
                                    }
                                    Text(
                                        text = order.status,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        color = statusTextColor
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Edit Status",
                                        tint = statusTextColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Customer: ${order.customerName} • +91 ${order.mobileNumber}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "${order.items.size} item(s) • ${order.orderDate} • ${order.paymentMethod}",
                            fontSize = 11.sp,
                            color = Color(0xFF64748B)
                        )

                        if (!order.isCancelled && !order.isDelivered) {
                            Text("Expected delivery: " + (order.estimatedDeliveryDate?.takeIf { it.isNotBlank() } ?: "Not scheduled"),
                                fontSize = 12.sp, color = ShopPrimaryBlue, modifier = Modifier.padding(top = 4.dp))
                        }

                        if (order.items.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFF8FAFC))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                order.items.take(3).forEach { item ->
                                    val thumbUrl = resolveOrderItemImageUrl(item, products)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OrderItemThumbnail(
                                            imageSrc = thumbUrl,
                                            contentDescription = item.product.name,
                                            size = 40.dp,
                                            cornerRadius = 8.dp,
                                            containerColor = Color(0xFFE2E8F0),
                                            fallbackIconTint = ShopPrimaryBlue
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.product.name,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFF0F172A),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "Qty: ${item.quantity} × ${formatInr(item.product.price)}",
                                                fontSize = 11.sp,
                                                color = Color(0xFF64748B)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = formatInr(item.product.price * item.quantity),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF0F172A)
                                        )
                                    }
                                }
                                if (order.items.size > 3) {
                                    Text(
                                        text = "+${order.items.size - 3} more item(s) • Tap Details to view all",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = ShopPrimaryBlue
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = Color(0xFFF1F5F9))
                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Amount: ${formatInr(order.totalAmount)}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A),
                                modifier = Modifier.weight(1f)
                            )

                            Row {
                                OutlinedButton(
                                    onClick = { orderToUpdateStatus = order },
                                    modifier = Modifier.height(32.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, LightInputBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LightTextPrimary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Edit, contentDescription = "Update", tint = LightTextPrimary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Update", fontSize = 11.sp, color = LightTextPrimary, maxLines = 1, softWrap = false)
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                OutlinedButton(
                                    onClick = { selectedOrderToView = order },
                                    modifier = Modifier.height(32.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, LightInputBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LightTextPrimary),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Visibility, contentDescription = "View", tint = LightTextPrimary, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Details", fontSize = 11.sp, color = LightTextPrimary, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


/** Save only the existing admin-writable delivery field, independently of status transitions. */
@Composable
private fun AdminDeliverySchedule(order: ShopOrder, onBusy: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember(order.id) { mutableStateOf(false) }
    var message by remember(order.id) { mutableStateOf("") }
    var success by remember(order.id) { mutableStateOf(false) }
    var verifiedSchedule by remember(order.id, order.estimatedDeliveryDate) {
        mutableStateOf(order.estimatedDeliveryDate.orEmpty())
    }
    Text("Expected delivery (IST)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
    Text(verifiedSchedule.ifBlank { "Not scheduled" }, fontSize = 12.sp, color = LightTextSecondary)
    if (!order.isCancelled && !order.isDelivered) {
        OutlinedButton(
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val zone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
                val cal = java.util.Calendar.getInstance(zone)
                val picker = android.app.DatePickerDialog(context, { _, year, month, day ->
                    android.app.TimePickerDialog(context, { _, hour, minute ->
                        cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
                        cal.set(year, month, day, hour, minute, 0)
                        cal.set(java.util.Calendar.MILLISECOND, 0)
                        if (cal.timeInMillis <= System.currentTimeMillis()) {
                            success = false
                            message = "Choose a future delivery time."
                        } else {
                            val formatter = SimpleDateFormat("dd MMM yyyy, hh:mm a 'IST'", Locale.ENGLISH)
                            formatter.timeZone = zone
                            val schedule = formatter.format(cal.time)
                            android.app.AlertDialog.Builder(context)
                                .setMessage("Save expected delivery: $schedule?")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Save") { _, _ ->
                                    saving = true
                                    onBusy(true)
                                    message = ""
                                    success = false
                                    scope.launch {
                                        try {
                                            val ref = com.example.data.firebase.FirebaseConfig.getFirestore(context)
                                                .collection("orders").document(order.id)
                                            kotlinx.coroutines.withTimeout(30_000L) {
                                                ref.update("estimatedDeliveryDate", schedule).await()
                                                val snapshot = ref.get(com.google.firebase.firestore.Source.SERVER).await()
                                                check(snapshot.getString("estimatedDeliveryDate") == schedule) { "Schedule not confirmed" }
                                            }
                                            verifiedSchedule = schedule
                                            success = true
                                            message = "Delivery schedule saved and verified."
                                        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                            message = "Save not confirmed. Check internet and retry."
                                        } catch (e: kotlinx.coroutines.CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            message = "Unable to save delivery schedule: " + (e.message ?: "Check permissions or connection.")
                                        } finally {
                                            saving = false
                                            onBusy(false)
                                        }
                                    }
                                }.show()
                        }
                    }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), false).show()
                }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH))
                picker.datePicker.minDate = System.currentTimeMillis()
                picker.show()
            }
        ) { Text(if (saving) "Saving..." else "Set / Edit delivery date & time", color = ShopPrimaryBlue) }
        if (message.isNotBlank()) Text(message, fontSize = 11.sp, color = if (success) Color(0xFF15803D) else Color(0xFFDC2626))
    }
}
