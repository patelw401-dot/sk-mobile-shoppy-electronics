package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.firebase.HomeSectionStore
import com.example.model.HomeSectionConfig
import com.example.model.HomeSectionSetting
import com.example.model.ShopOrder
import com.example.ui.theme.TextMain
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun AdminHomeSectionsScreen(orders: List<ShopOrder>) {
    val context = LocalContext.current
    val store = remember(context) { HomeSectionStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(HomeSectionConfig()) }
    var loaded by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    DisposableEffect(store) {
        val registration = runCatching { store.listen({ value ->
            loaded = true
            if (!dirty) config = value
        }, { message = it }) }.onFailure { message = it.message ?: "Unable to load homepage settings" }.getOrNull()
        onDispose { registration?.remove() }
    }
    fun edit(list: List<HomeSectionSetting>) { config = config.copy(sections = list); dirty = true }
    fun move(index: Int, target: Int) {
        if (target !in config.sections.indices) return
        val list = config.sections.toMutableList()
        val value = list.removeAt(index)
        list.add(target, value)
        edit(list)
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Homepage Sections", style = MaterialTheme.typography.titleLarge, color = TextMain)
            Text("Enable sections, set preview quantity and arrange their order.", color = TextSecondary)
            if (!loaded) Text("Loading settings…", color = TextSecondary)
        }
        itemsIndexed(config.sections, key = { _, s -> s.section.name }) { index, setting ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(setting.section.title, Modifier.weight(1f))
                        Switch(setting.enabled, onCheckedChange = { enabled ->
                            edit(config.sections.map { if (it.section == setting.section) it.copy(enabled = enabled) else it })
                        }, enabled = loaded && !saving)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Preview: ${setting.limit}", Modifier.weight(1f))
                        TextButton(enabled = loaded && !saving && setting.limit > 2, onClick = {
                            edit(config.sections.map { if (it.section == setting.section) it.copy(limit = it.limit - 1) else it })
                        }) { Text("−") }
                        TextButton(enabled = loaded && !saving && setting.limit < 12, onClick = {
                            edit(config.sections.map { if (it.section == setting.section) it.copy(limit = it.limit + 1) else it })
                        }) { Text("+") }
                    }
                    Row {
                        TextButton(enabled = loaded && !saving && index > 0, onClick = { move(index, index - 1) }) { Text("↑ Move up") }
                        TextButton(enabled = loaded && !saving && index < config.sections.lastIndex, onClick = { move(index, index + 1) }) { Text("↓ Move down") }
                    }
                }
            }
        }
        item {
            Text("Best Sellers ranking updates from delivered orders when you refresh it here. Only product IDs are shared.", color = TextSecondary)
            TextButton(enabled = loaded && !saving, onClick = {
                val counts = mutableMapOf<String, Long>()
                orders.filter { it.isDelivered }.forEach { order ->
                    order.items.forEach { item ->
                        if (item.quantity > 0) counts[item.product.id] = (counts[item.product.id] ?: 0L) + item.quantity
                    }
                }
                if (counts.isNotEmpty()) {
                    config = config.copy(bestSellerIds = counts.entries.sortedByDescending { it.value }.map { it.key }.take(500))
                    dirty = true
                    message = "Best Sellers ranking prepared. Save to publish."
                } else message = "No delivered orders available; existing ranking retained."
            }) { Text("Refresh Best Sellers") }
            Button(enabled = loaded && !saving, onClick = {
                saving = true
                val snapshot = config
                scope.launch {
                    try { store.save(snapshot); dirty = false; message = "Homepage settings saved." }
                    catch (e: Exception) { message = e.message ?: "Save failed" }
                    finally { saving = false }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Saving…" else "Save Homepage") }
            if (message.isNotBlank()) Text(message, color = TextMain)
        }
    }
}
