package com.example.admin.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.firebase.HomeSectionStore
import com.example.model.*
import com.example.ui.components.formatInr
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

@Composable
fun AdminHomeSectionsScreen(orders: List<ShopOrder>, products: List<Product>) {
    val context = LocalContext.current
    val store = remember(context) { HomeSectionStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    var config by remember { mutableStateOf(HomeSectionConfig()) }
    var loaded by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deletingId by remember { mutableStateOf<String?>(null) }
    DisposableEffect(store) {
        val registration = runCatching { store.listen({ value ->
            loaded = true
            if (!dirty && !saving) config = value
        }, { message = it }) }.onFailure { message = it.message ?: "Unable to load homepage settings" }.getOrNull()
        onDispose { registration?.remove() }
    }
    fun edit(list: List<HomeSectionSetting>) { config = config.copy(sections = list); dirty = true }
    fun update(setting: HomeSectionSetting) = edit(config.sections.map { if (it.id == setting.id) setting else it })
    fun move(index: Int, target: Int) {
        if (target !in config.sections.indices) return
        val list = config.sections.toMutableList()
        val value = list.removeAt(index)
        list.add(target, value)
        edit(list)
    }
    val editable = loaded && !saving
    fun publish(snapshot: HomeSectionConfig) {
        config = snapshot
        dirty = true
        saving = true
        message = "Publishing homepage…"
        scope.launch {
            try {
                config = store.save(snapshot)
                dirty = false
                message = "Saved and verified on server. Customer homepage updated."
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                message = "Save not confirmed. Check internet and tap Save Homepage again."
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Save not confirmed. Try again."
            } finally { saving = false }
        }
    }
    editingId?.let { id ->
        config.sections.firstOrNull { it.id == id }?.let { setting ->
            HomeProductEditor(setting, products, config.bestSellerIds, onApply = { changed ->
                editingId = null
                publish(config.copy(sections = config.sections.map { if (it.id == changed.id) changed else it }))
            }, onDismiss = { editingId = null })
        }
    }
    if (creating) {
        var title by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { creating = false }, title = { Text("Create custom section") },
            text = { OutlinedTextField(title, { title = it.take(60) }, label = { Text("Section name") }, singleLine = true) },
            confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = {
                val setting = HomeSectionSetting(HomeSection.CUSTOM, customId = "custom_" + UUID.randomUUID(), customTitle = title.trim(), manual = true)
                edit(config.sections + setting); creating = false; editingId = setting.id
            }) { Text("Create") } }, dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } })
    }
    deletingId?.let { id ->
        AlertDialog(onDismissRequest = { deletingId = null }, title = { Text("Remove custom section?") },
            text = { Text("Products will remain in the shop catalog.") },
            confirmButton = { TextButton(onClick = { edit(config.sections.filterNot { it.id == id }); deletingId = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { deletingId = null }) { Text("Cancel") } })
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Homepage Sections", style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
        Text("Choose products, set preview quantity and arrange sections.", color = colors.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = editable && config.sections.count { it.section == HomeSection.CUSTOM } < MAX_CUSTOM_HOME_SECTIONS,
                onClick = { creating = true }) { Text("+ Custom section") }
            if (dirty) Text("Unsaved changes", color = colors.primary, style = MaterialTheme.typography.labelSmall)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!loaded) item { Text("Connecting to server for homepage settings…", color = colors.onSurfaceVariant) }
            itemsIndexed(config.sections, key = { _, s -> s.id }) { index, setting ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(setting.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Switch(setting.enabled, onCheckedChange = { update(setting.copy(enabled = it)) }, enabled = editable)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Preview: ${setting.limit}", Modifier.weight(1f))
                            TextButton(enabled = editable && setting.limit > 2, onClick = { update(setting.copy(limit = setting.limit - 1)) }) { Text("−") }
                            TextButton(enabled = editable && setting.limit < 12, onClick = { update(setting.copy(limit = setting.limit + 1)) }) { Text("+") }
                        }
                        if (setting.canChoose) {
                            Text(if (setting.isManual) "Manual • ${setting.selected.size} selected" else "Automatic",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(enabled = editable, onClick = { editingId = setting.id }, modifier = Modifier.fillMaxWidth()) {
                                Text("Manage products")
                            }
                        } else Text("Customer history • Automatic", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(enabled = editable && index > 0, onClick = { move(index, index - 1) }) { Text("↑ Move up") }
                            TextButton(enabled = editable && index < config.sections.lastIndex, onClick = { move(index, index + 1) }) { Text("↓ Move down") }
                        }
                        if (setting.section == HomeSection.CUSTOM) TextButton(enabled = editable, onClick = { deletingId = setting.id }) { Text("Remove section", color = colors.error) }
                    }
                }
            }
            item {
                Text("Automatic Best Sellers ranking uses delivered orders; refresh and save to publish.", color = colors.onSurfaceVariant)
                TextButton(enabled = editable, onClick = {
                    val counts = mutableMapOf<String, Long>()
                    orders.filter { it.isDelivered }.forEach { order ->
                        order.items.forEach { item ->
                            if (item.quantity > 0) counts[item.product.id] = (counts[item.product.id] ?: 0L) + item.quantity
                        }
                    }
                    if (counts.isNotEmpty()) {
                        config = config.copy(bestSellerIds = counts.entries.sortedByDescending { it.value }.map { it.key }.take(500))
                        dirty = true; message = "Ranking prepared. Save to publish."
                    } else message = "No delivered orders available; existing ranking retained."
                }) { Text("Refresh Best Sellers") }
            }
        }
        if (message.isNotBlank()) Text(message, color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
        Button(enabled = editable && dirty, onClick = {
            publish(config)
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Saving…" else "Save Homepage") }
    }
}

@Composable
private fun HomeProductEditor(initial: HomeSectionSetting, products: List<Product>, bestIds: List<String>,
                              onApply: (HomeSectionSetting) -> Unit, onDismiss: () -> Unit) {
    var draft by remember(initial.id) { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var categoriesOpen by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(0) }
    var scheduling by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    val available = remember(products, draft.section) { products.filter { draft.accepts(it) }.distinctBy { it.id } }
    val productMap = remember(products) { products.associateBy { it.id } }
    val categories = remember(available) { available.map { it.categorySlug }.distinct().sorted() }
    val filtered = remember(available, query, category) {
        available.filter { p ->
            (category == null || p.categorySlug == category) &&
                (query.isBlank() || listOf(p.name, p.brand, p.sku).any { it.contains(query.trim(), true) })
        }
    }
    val selectedIds = remember(draft.selected) { draft.selected.map { it.productId }.toSet() }
    fun toggle(id: String) {
        if (id in selectedIds) draft = draft.copy(selected = draft.selected.filterNot { it.productId == id })
        else if (draft.selected.size < MAX_HOME_SELECTION) draft = draft.copy(selected = draft.selected + HomeProductSelection(id))
        else error = "Maximum ${MAX_HOME_SELECTION} products per section."
    }
    fun move(id: String, target: Int) {
        val list = draft.selected.toMutableList()
        val from = list.indexOfFirst { it.productId == id }
        if (from < 0 || target !in list.indices) return
        val item = list.removeAt(from); list.add(target, item); draft = draft.copy(selected = list)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(10.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(draft.title, style = MaterialTheme.typography.titleLarge)
                if (draft.section == HomeSection.CUSTOM) {
                    OutlinedTextField(draft.customTitle, { draft = draft.copy(customTitle = it.take(60)) },
                        label = { Text("Section name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = draft.isManual, onClick = { draft = draft.copy(manual = true); tab = 0 }, label = { Text("Manual") })
                    FilterChip(selected = !draft.isManual, onClick = { draft = draft.copy(manual = false); tab = 2 }, label = { Text("Automatic") })
                }
                HomeDateButton("Section expiry", draft.endsAt) { draft = draft.copy(endsAt = it) }
                if (draft.isManual) {
                    Text("${draft.selected.size}/${MAX_HOME_SELECTION} selected • Out of stock products hidden",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Catalog") })
                        FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Selected") })
                        FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("Preview") })
                    }
                }
                if (draft.isManual && tab == 0) {
                    OutlinedTextField(query, { query = it }, label = { Text("Search name, brand or SKU") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Box {
                        TextButton(onClick = { categoriesOpen = true }) { Text(category ?: "All categories") }
                        DropdownMenu(expanded = categoriesOpen, onDismissRequest = { categoriesOpen = false }) {
                            DropdownMenuItem(text = { Text("All categories") }, onClick = { category = null; categoriesOpen = false })
                            categories.forEach { value ->
                                DropdownMenuItem(text = { Text(value) }, onClick = { category = value; categoriesOpen = false })
                            }
                        }
                    }
                    Row {
                        TextButton(onClick = {
                            val remaining = (MAX_HOME_SELECTION - draft.selected.size).coerceAtLeast(0)
                            val add = filtered.filterNot { it.id in selectedIds }
                            draft = draft.copy(selected = draft.selected + add.take(remaining).map { HomeProductSelection(it.id) })
                            error = if (add.size > remaining) "Selection limit reached." else ""
                        }) { Text("Add matching") }
                        TextButton(onClick = {
                            val remove = filtered.map { it.id }.toSet()
                            draft = draft.copy(selected = draft.selected.filterNot { it.productId in remove })
                        }) { Text("Remove matching") }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(filtered, key = { it.id }) { p ->
                            Row(Modifier.fillMaxWidth().clickable { toggle(p.id) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = p.id in selectedIds, onCheckedChange = { toggle(p.id) })
                                Column(Modifier.weight(1f)) {
                                    Text(p.name)
                                    Text(formatInr(p.price) + if (!p.inStock || p.stock <= 0) " • Out of stock" else "", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                } else if (draft.isManual && tab == 1) {
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(draft.selected, key = { _, entry -> entry.productId }) { i, entry ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text("${i + 1}. " + (productMap[entry.productId]?.name ?: "Unavailable product"))
                                if (entry.startsAt > 0L || entry.endsAt > 0L) Text("Scheduled", style = MaterialTheme.typography.labelSmall)
                                Row {
                                    TextButton(enabled = i > 0, onClick = { move(entry.productId, 0) }) { Text("Pin first") }
                                    TextButton(enabled = i > 0, onClick = { move(entry.productId, i - 1) }) { Text("↑") }
                                    TextButton(enabled = i < draft.selected.lastIndex, onClick = { move(entry.productId, i + 1) }) { Text("↓") }
                                    TextButton(onClick = { toggle(entry.productId) }) { Text("Remove") }
                                }
                                TextButton(onClick = { scheduling = entry.productId }) { Text("Schedule product") }
                            }
                            HorizontalDivider()
                        }
                    }
                } else {
                    val preview = draft.select(products, emptyList(), bestIds, System.currentTimeMillis()).take(draft.limit)
                    Text("Homepage preview • ${preview.size} products", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.weight(1f)) {
                        if (preview.isEmpty()) item { Text("No visible products. Select eligible products or check stock and schedule.") }
                        items(preview, key = { it.id }) { p ->
                            ListItem(headlineContent = { Text(p.name) }, supportingContent = { Text(formatInr(p.price)) })
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = draft.title.isNotBlank() && draft.selected.all { it.isValid() }, onClick = { onApply(draft.copy(customTitle = draft.customTitle.trim())) }) { Text("Apply & Save") }
                }
                Text("Publishes changes directly to the customer homepage.", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    scheduling?.let { id ->
        draft.selected.firstOrNull { it.productId == id }?.let { entry ->
            var start by remember(id) { mutableStateOf(entry.startsAt) }
            var end by remember(id) { mutableStateOf(entry.endsAt) }
            val valid = end == 0L || start == 0L || end > start
            AlertDialog(onDismissRequest = { scheduling = null }, title = { Text("Product schedule (IST)") },
                text = { Column {
                    HomeDateButton("Start", start) { start = it }
                    HomeDateButton("End", end) { end = it }
                    if (!valid) Text("End must be after start.", color = MaterialTheme.colorScheme.error)
                } }, confirmButton = { TextButton(enabled = valid, onClick = {
                    draft = draft.copy(selected = draft.selected.map { if (it.productId == id) it.copy(startsAt = start, endsAt = end) else it })
                    scheduling = null
                }) { Text("Apply") } }, dismissButton = { TextButton(onClick = { scheduling = null }) { Text("Cancel") } })
        }
    }
}

@Composable
private fun HomeDateButton(label: String, millis: Long, change: (Long) -> Unit) {
    val context = LocalContext.current
    val zone = remember { TimeZone.getTimeZone("Asia/Kolkata") }
    val format = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US).apply { timeZone = zone } }
    val latest by rememberUpdatedState(change)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(modifier = Modifier.weight(1f), onClick = {
            val cal = Calendar.getInstance(zone).apply { timeInMillis = if (millis > 0L) millis else System.currentTimeMillis() }
            DatePickerDialog(context, { _, y, m, d ->
                cal.set(Calendar.DAY_OF_MONTH, 1); cal.set(Calendar.YEAR, y); cal.set(Calendar.MONTH, m); cal.set(Calendar.DAY_OF_MONTH, d)
                TimePickerDialog(context, { _, h, min ->
                    cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, min); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    latest(cal.timeInMillis)
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }) { Text(label + ": " + if (millis > 0L) format.format(Date(millis)) else "Not set") }
        if (millis > 0L) TextButton(onClick = { change(0L) }) { Text("Clear") }
    }
}
