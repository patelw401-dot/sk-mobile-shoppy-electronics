package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.PrivateCostStore
import com.example.admin.model.PurchaseProfit
import com.example.admin.model.SalesAccounting
import com.example.admin.viewmodel.AdminUiState
import com.example.data.firebase.FirebaseConfig
import com.example.model.Product
import com.example.model.ShopOrder
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

@Composable
fun AdminPurchaseCostPanel(uiState: AdminUiState) {
    if (!uiState.isAuthenticated) return
    val context = LocalContext.current
    val store = remember(context) { PrivateCostStore(FirebaseConfig.getFirestore(context)) }
    val scope = rememberCoroutineScope()
    var ledger by remember { mutableStateOf<PrivateCostStore.Ledger?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var orderQuery by remember { mutableStateOf("") }
    var editProduct by remember { mutableStateOf<Product?>(null) }
    var editOrder by remember { mutableStateOf<ShopOrder?>(null) }
    var input by remember { mutableStateOf("") }
    suspend fun refresh() {
        busy = true
        message = null
        try { ledger = store.load() }
        catch (e: TimeoutCancellationException) { ledger = null; message = "Cost sync timed out. Retry." }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { ledger = null; message = "Cost sync failed: ${e.message}" }
        finally { busy = false }
    }
    LaunchedEffect(store) { refresh() }
    val data = ledger
    val paid = uiState.orders.filter(SalesAccounting::isReceived)
    val filteredPaid = SalesAccounting.receiptOrders(uiState.orders, uiState.selectedReportFilter)
    val summary = data?.let { PurchaseProfit.summarize(filteredPaid, it.orders) }
    val allTimeSummary = if (uiState.ordersSyncError == null) data?.let { PurchaseProfit.summarize(paid, it.orders) } else null
    AdminFinanceJournalPanel(allTimeSummary?.grossPaise, allTimeSummary?.recorded ?: 0, allTimeSummary?.missing ?: 0)
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Private Purchase Costs & Gross Profit", color = Color(0xFF0F172A), fontSize = 16.sp)
            Text("Owner only. Profit is product revenue after discount minus confirmed purchase cost; excludes delivery charges, expenses and repair receipts.", color = Color(0xFF475569), fontSize = 12.sp)
            if (summary != null && uiState.ordersSyncError == null) {
                Text("Recorded merchandise sales: ${PurchaseProfit.money(summary.salesPaise)}", color = Color(0xFF0F172A))
                Text("Recorded purchase cost: ${PurchaseProfit.money(summary.costPaise)}", color = Color(0xFF0F172A))
                Text("Gross profit: ${if(summary.recorded == 0) "Not recorded" else PurchaseProfit.money(summary.grossPaise)}", color = Color(0xFF166534))
                Text("Orders with actual cost: ${summary.recorded}; missing cost: ${summary.missing}", color = Color(0xFF475569), fontSize = 12.sp)
            }
            if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            message?.let { Text(it, color = Color(0xFF475569), fontSize = 12.sp) }
            TextButton(onClick = { scope.launch { refresh() } }, enabled = !busy) { Text("Refresh private costs") }
            if (data != null) {
                HorizontalDivider()
                Text("Product purchase cost (per unit)", color = Color(0xFF0F172A))
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search product / SKU") })
                val products = uiState.products.filter { query.isBlank() || it.name.contains(query,true) || it.sku.contains(query,true) }
                products.take(8).forEach { product ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${product.name}\n${data.products[product.id]?.let(PurchaseProfit::money) ?: "Cost not recorded"}",
                            modifier = Modifier.weight(1f), color = Color(0xFF0F172A), fontSize = 12.sp)
                        TextButton(onClick = { editProduct = product; input = data.products[product.id]?.let(PurchaseProfit::input).orEmpty() }, enabled = !busy) { Text("Edit") }
                    }
                }
                if (products.size > 8) Text("Search to find more products", color = Color(0xFF475569), fontSize = 11.sp)
                HorizontalDivider()
                Text("Actual purchase cost for paid orders", color = Color(0xFF0F172A))
                Text("Verify historical cost using your purchase invoice. Current product costs are suggestions only. Confirmed order cost cannot be edited here.", color = Color(0xFF475569), fontSize = 12.sp)
                OutlinedTextField(orderQuery, { orderQuery = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search order ID / customer") })
                val orders = paid.filter { orderQuery.isBlank() || it.orderId.contains(orderQuery,true) || it.customerName.contains(orderQuery,true) }
                if (orders.isEmpty()) Text("No matching paid delivered orders", color = Color(0xFF475569))
                orders.take(8).forEach { order ->
                    val cost = data.orders[order.orderId]
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${order.orderId}\n${order.customerName} · ${cost?.let(PurchaseProfit::money) ?: "Actual cost missing"}",
                            modifier = Modifier.weight(1f), color = Color(0xFF0F172A), fontSize = 12.sp)
                        if (cost == null) TextButton(onClick = { editOrder = order; input = PurchaseProfit.suggestedCost(order,data.products)?.let(PurchaseProfit::input).orEmpty() },
                            enabled = !busy && uiState.ordersSyncError == null) { Text("Record") }
                        else Text("Saved", color = Color(0xFF166534), fontSize = 12.sp)
                    }
                }
                if (orders.size > 8) Text("Search to find more orders", color = Color(0xFF475569), fontSize = 11.sp)
            }
        }
    }
    val product = editProduct
    val order = editOrder
    if (product != null || order != null) {
        val amount = PurchaseProfit.parsePaise(input)
        AlertDialog(onDismissRequest = { editProduct = null; editOrder = null },
            title = { Text(if(product != null) "Unit purchase cost" else "Confirm actual order purchase cost") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(product?.name ?: order?.orderId.orEmpty())
                    if (order != null) Text("Enter total actual historical cost of all units in the order. Verify before saving; this record is permanent.")
                    OutlinedTextField(input, { input = it }, label = { Text("Cost (₹)") }, singleLine = true,
                        isError = input.isNotEmpty() && amount == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = { TextButton(enabled = amount != null && !busy, onClick = {
                val value = amount ?: return@TextButton
                editProduct = null; editOrder = null
                scope.launch {
                    busy = true
                    message = null
                    try {
                        if (product != null) {
                            store.saveProduct(product.id,value)
                            ledger = ledger?.let { it.copy(products = it.products + (product.id to value)) }
                        } else if (order != null) {
                            store.recordOrder(order,value)
                            ledger = ledger?.let { it.copy(orders = it.orders + (order.orderId to value)) }
                        }
                        if (ledger != null) message = "Cost saved and verified."
                    } catch (e: TimeoutCancellationException) { message = "Save confirmation timed out. Refresh before retrying." }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = "Cost not confirmed: ${e.message}" }
                    finally { busy = false }
                }
            }) { Text(if(order != null) "Confirm actual cost" else "Save") } },
            dismissButton = { TextButton(onClick = { editProduct = null; editOrder = null }) { Text("Cancel") } })
    }
}
