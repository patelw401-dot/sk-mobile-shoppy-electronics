package com.example.admin.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.firebase.FirebaseConfig
import com.example.model.Product
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal data class SpinDraftPrize(val productId: String = "", val limit: String = "")
internal data class SpinDraftWheel(val prizes: List<SpinDraftPrize> = List(7) { SpinDraftPrize() })

internal fun spinDraftError(wheels: List<SpinDraftWheel>, stock: Map<String, Int>): String? {
    if (wheels.size != 4 || wheels.any { it.prizes.size != 7 }) return "Four wheels with seven prizes are required."
    val allocated = mutableMapOf<String, Long>()
    for (wheel in wheels) {
        val ids = wheel.prizes.map { it.productId }.filter { it.isNotBlank() }
        if (ids.distinct().size != ids.size) return "Select seven distinct products per wheel."
        for (prize in wheel.prizes) {
            if (prize.productId.isBlank() && prize.limit.isBlank()) continue
            val available = stock[prize.productId] ?: return "Select an available product."
            val limit = prize.limit.toIntOrNull()
            if (limit == null || limit !in 1..1000000) return "Enter a positive stock limit for every selected prize."
            val total = (allocated[prize.productId] ?: 0L) + limit
            if (total > available) return "Combined prize limits exceed available stock."
            allocated[prize.productId] = total
        }
    }
    return null
}

private fun encodeWheels(wheels: List<SpinDraftWheel>) = JSONArray().apply {
    wheels.forEach { wheel -> put(JSONArray().apply {
        wheel.prizes.forEach { prize -> put(JSONArray().put(prize.productId).put(prize.limit)) }
    }) }
}.toString()

private fun decodeWheels(raw: String?): List<SpinDraftWheel> {
    if (raw == null) return List(4) { SpinDraftWheel() }
    val array = JSONArray(raw)
    require(array.length() == 4)
    return List(4) { i ->
        val wheel = array.getJSONArray(i)
        require(wheel.length() == 7)
        SpinDraftWheel(List(7) { j ->
            val prize = wheel.getJSONArray(j)
            SpinDraftPrize(prize.getString(0), prize.getString(1))
        })
    }
}

@Composable
internal fun NewYearSpinDraftPanel(products: List<Product>, enabled: Boolean, imported: Triple<String, String, String>? = null, onSaved: () -> Unit = {}) {
    val owner = FirebaseConfig.getAuth().currentUser
    if (owner == null || !owner.isEmailVerified || owner.email != "skmobileshoppyandelectronics@gmail.com") return
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("new_year_spin_draft", Context.MODE_PRIVATE) }
    val key = "wheels_2027_" + owner.uid
    val importedRaw = imported?.takeIf { it.first == owner.uid }?.third
    val initial = remember(prefs, key, importedRaw) { runCatching { decodeWheels(importedRaw ?: prefs.getString(key, null)) } }
    var wheels by remember(key) { mutableStateOf(initial.getOrDefault(List(4) { SpinDraftWheel() })) }
    var expanded by remember(key) { mutableStateOf(false) }
    var wheelIndex by remember(key) { mutableStateOf(0) }
    var pick by remember(key) { mutableStateOf<Pair<Int, Int>?>(null) }
    var message by remember(key) { mutableStateOf(if (initial.isFailure) "Saved draft could not be read." else if (importedRaw != null) "Shared wheels imported for editing. Save wheel draft to keep changes." else "") }
    var saving by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val stock = products.filter { it.active && it.inStock && it.stock > 0 }.associateBy { it.id }
    val editable = enabled && !saving
    fun update(w: Int, p: Int, prize: SpinDraftPrize) {
        wheels = wheels.mapIndexed { i, old ->
            if (i == w) old.copy(prizes = old.prizes.mapIndexed { j, current -> if (j == p) prize else current }) else old
        }
        message = ""
    }
    Card(Modifier.fillMaxWidth().testTag("new_year_spin_draft")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("SK 2027 • Lucky Spin setup", style = MaterialTheme.typography.titleMedium)
            Text("ADMIN DRAFT ONLY — no live spins", color = MaterialTheme.colorScheme.error)
            Text("Four wheels, seven distinct products each. Slot 1 is the premium prize. Planned selection: one premium per completed batch of 100 per wheel.")
            Text("Purchase-linked entry is not enabled. Legal review and server-side stock/claim validation are required before any promotion.")
            OutlinedButton(onClick = { expanded = !expanded }, enabled = !saving) {
                Text(if (expanded) "Hide wheel setup" else "Configure spin wheels")
            }
            if (expanded) {
                Text("Select wheel (reward level reference only)")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (0..3).forEach { i ->
                        TextButton(onClick = { wheelIndex = i }, enabled = editable) {
                            Text(if (i == wheelIndex) "✓ ${i + 1}" else "${i + 1}")
                        }
                    }
                }
                Text("Wheel ${wheelIndex + 1} • ${wheels[wheelIndex].prizes.count { it.productId.isNotBlank() }}/7 selected")
                com.example.ui.components.NewYearSpinPreview(
                    prizeNames = wheels[wheelIndex].prizes.mapIndexed { i, prize ->
                        products.firstOrNull { it.id == prize.productId }?.name
                            ?: if (i == 0) "Premium product" else "Product ${i + 1}"
                    },
                    enabled = editable
                )
                wheels[wheelIndex].prizes.forEachIndexed { index, prize ->
                    HorizontalDivider()
                    Text(if (index == 0) "Premium product" else "Normal product $index")
                    OutlinedButton(onClick = { pick = wheelIndex to index }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                        Text(products.firstOrNull { it.id == prize.productId }?.name ?: "Select product")
                    }
                    OutlinedTextField(prize.limit, { update(wheelIndex, index, prize.copy(limit = it.filter(Char::isDigit).take(7))) },
                        label = { Text("Planned stock limit") }, enabled = editable, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (prize.productId.isNotBlank()) {
                        Text("Available stock: ${stock[prize.productId]?.stock ?: 0}")
                        TextButton(onClick = { update(wheelIndex, index, SpinDraftPrize()) }, enabled = editable) { Text("Clear") }
                    }
                }
                Button(onClick = {
                    val error = spinDraftError(wheels, stock.mapValues { it.value.stock })
                    if (error != null) message = error
                    else {
                        val encoded = encodeWheels(wheels)
                        saving = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { prefs.edit().putString(key, encoded).commit() }.getOrDefault(false)
                            }
                            saving = false
                            if (ok) onSaved()
                            message = if (ok) "Saved local wheel draft. No live activation." else "Save failed."
                        }
                    }
                }, enabled = editable) { Text("Save wheel draft") }
                if (message.isNotBlank()) Text(message)
            }
        }
    }
    pick?.let { (w, p) ->
        var search by remember(w, p) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pick = null }, title = { Text("Select prize") }, text = {
            Column {
                OutlinedTextField(search, { search = it }, label = { Text("Search products") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(stock.values.filter { it.name.contains(search, true) || it.id.contains(search, true) }.sortedBy { it.name }, key = { it.id }) { product ->
                        TextButton(onClick = { update(w, p, SpinDraftPrize(product.id)); pick = null }) {
                            Text("${product.name} • Stock ${product.stock}")
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { pick = null }) { Text("Close") } })
    }
}
