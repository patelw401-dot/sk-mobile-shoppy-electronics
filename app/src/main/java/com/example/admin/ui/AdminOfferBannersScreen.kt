package com.example.admin.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.ui.components.OfferBannerPhoto
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import java.util.Calendar
import java.util.TimeZone
import com.example.data.firebase.OfferBannerStore
import com.example.model.OfferAction
import com.example.model.OfferBanner
import com.example.model.Product
import com.example.admin.model.CategoryRecord
import kotlinx.coroutines.launch
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun AdminOfferBannersScreen(products: List<Product>, categories: List<CategoryRecord>, orders: List<com.example.model.ShopOrder> = emptyList()) {
    val context = LocalContext.current
    val store = remember(context) { OfferBannerStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val engagement = remember(context) { com.example.data.firebase.OfferEngagement(context) }
    var metrics by remember { mutableStateOf(emptyMap<String, Pair<Long, Long>>()) }
    var banners by remember { mutableStateOf(emptyList<OfferBanner>()) }
    var draft by remember { mutableStateOf<OfferBanner?>(null) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<OfferBanner?>(null) }
    DisposableEffect(store) {
        val registration = runCatching { store.listen({ banners = it }, { error = it }) }
            .onFailure { error = it.message ?: "Unable to load campaigns" }.getOrNull()
        onDispose { registration?.remove() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                try { val url = store.upload(uri); draft = draft?.copy(imageUrl = url); error = "" }
                catch (e: Exception) { error = e.message ?: "Upload failed" }
                finally { busy = false }
            }
        }
    }
    var importedReward by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var importedSpin by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var importVersion by remember { mutableStateOf(0) }
    val current = draft
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Offer & Marketing Manager", style = MaterialTheme.typography.titleLarge)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (current == null) Button(onClick = {
                draft = OfferBanner(id = UUID.randomUUID().toString())
                error = ""
            }, enabled = !busy) { Text("Create banner") }
        }
        if (current == null) {
            item { key(importVersion) { NewYearRewardDraftPanel(products, enabled = !busy, imported = importedReward, onSaved = { importedReward = null }) } }
            item { key(importVersion) { NewYearSpinDraftPanel(products, enabled = !busy, imported = importedSpin, onSaved = { importedSpin = null }) } }
            item { SharedRewardDraftPanel(enabled = !busy, onImport = { value -> importedReward = value; importedSpin = value; importVersion++ }) }
            item { com.example.ui.components.NewYearRewardHistory(products, admin = true) }
            items(banners.sortedByDescending { it.priority }, key = { it.id }) { banner ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        OfferBannerPhoto(source = banner.imageUrl, contentDescription = banner.title, modifier = Modifier.fillMaxWidth().height(120.dp))
                        Text(banner.title)
                        val attributed = orders.filter { it.offerCampaignId == banner.id && !it.isCancelled }
                        Text("Coupon orders: " + attributed.size)
                        Text("Delivered coupon order value: ₹" + attributed.filter { it.isDelivered }.sumOf { it.totalAmount.toLong() })
                        metrics[banner.id]?.let { Text("Unique signed-in views: ${it.first} • clicks: ${it.second}") }
                        TextButton(onClick = { scope.launch {
                            try { metrics = metrics + (banner.id to (engagement.count(banner.id, "views") to engagement.count(banner.id, "clicks"))); error = "" }
                            catch (e: Exception) { error = e.message ?: "Analytics unavailable" }
                        } }) { Text("Refresh analytics") }
                        Text(if (banner.isVisible(System.currentTimeMillis())) "Live" else "Inactive / scheduled / expired")
                        Row {
                            TextButton(onClick = { draft = banner; error = "" }, enabled = !busy) { Text("Edit") }
                            TextButton(onClick = { confirmDelete = banner }, enabled = !busy) { Text("Delete") }
                            TextButton(onClick = {
                                busy = true
                                scope.launch {
                                    try { store.save(banner.copy(active = !banner.active)); error = "" }
                                    catch (e: Exception) { error = e.message ?: "Save failed" }
                                    finally { busy = false }
                                }
                            }, enabled = !busy) { Text(if (banner.active) "Deactivate" else "Activate") }
                        }
                    }
                }
            }
        } else {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(current.title, { draft = current.copy(title = it.take(120)) }, label = { Text("Banner title") }, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                    Button(onClick = { picker.launch("image/*") }, enabled = !busy) { Text(if (current.imageUrl.isBlank()) "Upload banner photo" else "Replace banner photo") }
                    if (current.imageUrl.isNotBlank()) OfferBannerPhoto(source = current.imageUrl, contentDescription = "Banner preview", modifier = Modifier.fillMaxWidth().height(160.dp))
                    Text("Banner action")
                    OfferAction.values().forEach { action ->
                        Row(Modifier.fillMaxWidth().selectable(current.action == action, enabled = !busy, onClick = {
                            draft = current.copy(action = action, productIds = emptyList(), target = "")
                        })) {
                            RadioButton(current.action == action, onClick = null)
                            Text(action.name.replace('_', ' '), modifier = Modifier.padding(8.dp))
                        }
                    }
                    if (current.action in listOf(OfferAction.EXTERNAL, OfferAction.WHATSAPP)) {
                        OutlinedTextField(current.target, { draft = current.copy(target = it.trim()) }, label = {
                            Text(if (current.action == OfferAction.EXTERNAL) "HTTPS product link" else "WhatsApp number with country code")
                        }, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                    }
                    if (current.action == OfferAction.CATEGORY) {
                        categories.filter { it.isActive }.forEach { category ->
                            TextButton(onClick = { draft = current.copy(target = category.slug) }, enabled = !busy) {
                                Text((if (current.target == category.slug) "✓ " else "") + category.name)
                            }
                        }
                    }
                    if (current.action == OfferAction.PRODUCT || current.action == OfferAction.PRODUCTS) {
                        var search by remember(current.id) { mutableStateOf("") }
                        OutlinedTextField(search, { search = it }, label = { Text("Search products") }, modifier = Modifier.fillMaxWidth())
                        Text("Selected: " + products.filter { it.id in current.productIds }.joinToString { it.name })
                        products.filter { it.active && (it.name.contains(search, true) || it.id.contains(search, true)) }.take(30).forEach { p ->
                            Row(Modifier.fillMaxWidth()) {
                                Checkbox(p.id in current.productIds, onCheckedChange = { checked ->
                                    draft = current.copy(productIds = if (current.action == OfferAction.PRODUCT) {
                                        if (checked) listOf(p.id) else emptyList()
                                    } else if (checked) (current.productIds + p.id).distinct().take(50)
                                    else current.productIds - p.id)
                                }, enabled = !busy)
                                Text(p.name, Modifier.padding(top = 12.dp))
                            }
                        }
                    }
                    OfferDateField("Offer start", "Start now", current.startsAt, System.currentTimeMillis(), !busy) { value ->
                        draft = draft?.copy(startsAt = value)
                        error = ""
                    }
                    OfferDateField("Offer end", "No expiry", current.endsAt, maxOf(System.currentTimeMillis(), current.startsAt) + 86400000L, !busy) { value ->
                        draft = draft?.copy(endsAt = value)
                        error = ""
                    }
                    if (current.endsAt != 0L && current.endsAt <= maxOf(current.startsAt, if (current.active) System.currentTimeMillis() else 0L)) {
                        Text("End must be after the start (and in the future for an active offer).", color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(current.priority.toString(), { draft = current.copy(priority = it.toIntOrNull() ?: 0) }, label = { Text("Priority") }, enabled = !busy)
                    OutlinedTextField(current.couponCode, { draft = current.copy(couponCode = it.take(40)) }, label = { Text("Coupon code") }, enabled = !busy)
                    OutlinedTextField(current.couponPercent.toString(), { draft = current.copy(couponPercent = it.toIntOrNull() ?: 0) }, label = { Text("Product coupon discount % (0–90)") }, enabled = !busy)
                    OfferToggle("Notify opted-in customers in app", current.notifyCustomers, !busy) { draft = current.copy(notifyCustomers = it) }
                    OfferToggle("Active", current.active, !busy) { draft = current.copy(active = it) }
                    OfferToggle("Countdown", current.countdown, !busy) { draft = current.copy(countdown = it) }
                    OfferToggle("Full screen offer", current.fullScreen, !busy) { draft = current.copy(fullScreen = it) }
                    OfferToggle("Hide if linked product unavailable", current.hideWhenOutOfStock, !busy) { draft = current.copy(hideWhenOutOfStock = it) }
                    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    Row {
                        Button(enabled = !busy, onClick = {
                            val validation = current.validationError() ?: if (current.active && current.endsAt != 0L && current.endsAt <= System.currentTimeMillis()) "Choose a future end date for an active offer" else null
                            if (validation != null) error = validation
                            else {
                                busy = true
                                scope.launch {
                                    try { store.save(current); draft = null; error = "" }
                                    catch (e: Exception) { error = e.message ?: "Save failed" }
                                    finally { busy = false }
                                }
                            }
                        }) { Text("Save banner") }
                        TextButton(onClick = { draft = null; error = "" }, enabled = !busy) { Text("Cancel") }
                    }
                }
            }
        }
    }
    confirmDelete?.let { banner ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, title = { Text("Delete banner?") },
            text = { Text(banner.title) },
            confirmButton = { TextButton(onClick = {
                confirmDelete = null; busy = true
                scope.launch {
                    try { store.delete(banner.id); error = "" }
                    catch (e: Exception) { error = e.message ?: "Delete failed" }
                    finally { busy = false }
                }
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } })
    }
}

@Composable
private fun OfferToggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row { Checkbox(checked, change, enabled = enabled); Text(label, Modifier.padding(top = 12.dp)) }
}

@Composable
internal fun OfferDateField(
    label: String,
    emptyLabel: String,
    millis: Long,
    defaultMillis: Long,
    enabled: Boolean,
    change: (Long) -> Unit
) {
    val context = LocalContext.current
    val zone = remember { TimeZone.getTimeZone("Asia/Kolkata") }
    val formatter = remember { SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).apply { timeZone = zone } }
    val latestChange by rememberUpdatedState(change)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label + " (IST)", style = MaterialTheme.typography.labelLarge)
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            onClick = {
                val selected = Calendar.getInstance(zone).apply {
                    timeInMillis = if (millis > 0L) millis else defaultMillis
                }
                DatePickerDialog(context, { _, year, month, day ->
                    selected.set(Calendar.YEAR, year)
                    selected.set(Calendar.DAY_OF_MONTH, 1)
                    selected.set(Calendar.MONTH, month)
                    selected.set(Calendar.DAY_OF_MONTH, day)
                    TimePickerDialog(context, { _, hour, minute ->
                        selected.set(Calendar.HOUR_OF_DAY, hour)
                        selected.set(Calendar.MINUTE, minute)
                        selected.set(Calendar.SECOND, 0)
                        selected.set(Calendar.MILLISECOND, 0)
                        latestChange(selected.timeInMillis)
                    }, selected.get(Calendar.HOUR_OF_DAY), selected.get(Calendar.MINUTE), false).show()
                }, selected.get(Calendar.YEAR), selected.get(Calendar.MONTH), selected.get(Calendar.DAY_OF_MONTH)).show()
            }
        ) {
            Text(if (millis > 0L) formatter.format(java.util.Date(millis)) else "Choose date & time")
        }
        TextButton(onClick = { change(0L) }, enabled = enabled) {
            Text(if (millis == 0L) "✓ " + emptyLabel else emptyLabel)
        }
    }
}
