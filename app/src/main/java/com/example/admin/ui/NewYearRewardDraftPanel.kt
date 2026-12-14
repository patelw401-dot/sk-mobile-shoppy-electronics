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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class RewardDraftTier(
    val label: String,
    val minimum: String,
    val productId: String = "",
    val stockLimit: String = ""
)

private fun midnightIst(year: Int, month: Int, day: Int): Long =
    Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
        clear()
        set(year, month - 1, day, 0, 0, 0)
    }.timeInMillis

private data class NewYearDraft(
    val planned: Boolean = false,
    val start: Long = midnightIst(2026, 12, 25),
    val end: Long = midnightIst(2027, 1, 6),
    val tiers: List<RewardDraftTier> = listOf(
        RewardDraftTier("Mystery Gift", "499"),
        RewardDraftTier("₹27 Add-on", "999"),
        RewardDraftTier("Accessories Gift", "2027"),
        RewardDraftTier("Premium Gift Box", "5027")
    )
)

internal fun rewardDraftError(
    start: Long, end: Long, tiers: List<RewardDraftTier>,
    availableStock: Map<String, Int>, planned: Boolean
): String? {
    if (start <= 0 || end <= start) return "Choose valid start and end dates."
    if (tiers.size != 4) return "Four reward levels are required."
    val amounts = tiers.map { it.minimum.toIntOrNull() ?: 0 }
    if (amounts.any { it !in 1..10000000 } || amounts.zipWithNext().any { (a, b) -> a >= b })
        return "Enter positive, increasing shopping thresholds."
    val allocations = mutableMapOf<String, Long>()
    for (tier in tiers) {
        if (planned && (tier.productId.isBlank() || tier.stockLimit.isBlank()))
            return "Select a product and stock limit for every planned reward."
        if (tier.stockLimit.isNotBlank()) {
            val quantity = tier.stockLimit.toIntOrNull()
            if (quantity == null || quantity !in 1..1000000) return "Enter valid positive stock limits."
            if (tier.productId.isBlank()) return "Select a product for each stock limit."
            val stock = availableStock[tier.productId] ?: return "A selected reward product is unavailable."
            val allocated = (allocations[tier.productId] ?: 0L) + quantity
            if (allocated > stock) return "Combined reward limits exceed current product stock."
            allocations[tier.productId] = allocated
        } else if (tier.productId.isNotBlank() && tier.productId !in availableStock) {
            return "A selected reward product is unavailable."
        }
    }
    return null
}

private fun NewYearDraft.encode(): String = JSONObject().apply {
    put("planned", planned)
    put("start", start)
    put("end", end)
    put("tiers", JSONArray().apply {
        tiers.forEach { tier ->
            put(JSONObject().apply {
                put("minimum", tier.minimum)
                put("productId", tier.productId)
                put("stockLimit", tier.stockLimit)
            })
        }
    })
}.toString()

private fun decodeDraft(raw: String?): NewYearDraft {
    val defaults = NewYearDraft()
    if (raw == null) return defaults
    val json = JSONObject(raw)
    val rows = json.getJSONArray("tiers")
    require(rows.length() == defaults.tiers.size)
    return defaults.copy(
        planned = json.optBoolean("planned"),
        start = json.getLong("start"),
        end = json.getLong("end"),
        tiers = defaults.tiers.mapIndexed { index, tier ->
            val row = rows.getJSONObject(index)
            tier.copy(
                minimum = row.getString("minimum"),
                productId = row.optString("productId"),
                stockLimit = row.optString("stockLimit")
            )
        }
    )
}

@Composable
internal fun NewYearRewardDraftPanel(products: List<Product>, enabled: Boolean, imported: Triple<String, String, String>? = null, onSaved: () -> Unit = {}) {
    // Existing verified owner session only; no additional auth or database requests.
    val owner = FirebaseConfig.getAuth().currentUser
    if (owner == null || !owner.isEmailVerified ||
        owner.email != "skmobileshoppyandelectronics@gmail.com") return
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("new_year_reward_local_draft", Context.MODE_PRIVATE)
    }
    val key = "campaign_2027_" + owner.uid
    val importedRaw = imported?.takeIf { it.first == owner.uid }?.second
    val initial = remember(prefs, key, importedRaw) { runCatching { decodeDraft(importedRaw ?: prefs.getString(key, null)) } }
    var draft by remember(key) { mutableStateOf(initial.getOrDefault(NewYearDraft())) }
    var expanded by remember(key) { mutableStateOf(false) }
    var message by remember(key) { mutableStateOf(if (initial.isFailure) "Saved draft could not be read. Review before saving." else if (importedRaw != null) "Shared draft imported for editing. Save draft to keep changes." else "") }
    var failed by remember(key) { mutableStateOf(initial.isFailure) }
    var picker by remember(key) { mutableStateOf<Int?>(null) }
    var saving by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val activeProducts = products.filter { it.active && it.inStock && it.stock > 0 }
    val stock = activeProducts.associate { it.id to it.stock }
    val editable = enabled && !saving

    Card(Modifier.fillMaxWidth().testTag("new_year_reward_draft")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("SK NEW YEAR MEGA REWARD 2027", style = MaterialTheme.typography.titleMedium)
            Text("DRAFT ONLY • Not live", color = MaterialTheme.colorScheme.error)
            Text("Saved on this device only. No customer rewards, stock reservations, or price changes yet.")
            OutlinedButton(onClick = { expanded = !expanded }, enabled = !saving) {
                Text(if (expanded) "Hide reward setup" else "Configure rewards")
            }
            if (expanded) {
                Row {
                    Checkbox(draft.planned, { draft = draft.copy(planned = it); message = "" }, enabled = editable)
                    Text("Plan to enable after release approval", Modifier.padding(top = 12.dp))
                }
                OfferDateField("Campaign start", "Required", draft.start, midnightIst(2026, 12, 25), editable) {
                    draft = draft.copy(start = it); message = ""
                }
                OfferDateField("Campaign end (exclusive)", "Required", draft.end, midnightIst(2027, 1, 6), editable) {
                    draft = draft.copy(end = it); message = ""
                }
                Text("Default end: 6 Jan 2027, 12:00 AM IST (includes all of 5 Jan).")
                draft.tiers.forEachIndexed { index, tier ->
                    fun change(updated: RewardDraftTier) {
                        draft = draft.copy(tiers = draft.tiers.mapIndexed { i, old -> if (i == index) updated else old })
                        message = ""
                    }
                    HorizontalDivider()
                    Text(tier.label, style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(tier.minimum, { change(tier.copy(minimum = it.filter(Char::isDigit).take(8))) },
                        label = { Text("Minimum shopping (₹)") }, enabled = editable, modifier = Modifier.fillMaxWidth(),
                        singleLine = true)
                    OutlinedButton(onClick = { picker = index }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                        Text(products.firstOrNull { it.id == tier.productId }?.name
                            ?: if (tier.productId.isBlank()) "Select reward product" else "Unavailable product")
                    }
                    if (tier.productId.isNotBlank()) {
                        Text("Available stock: " + (stock[tier.productId] ?: 0))
                        TextButton(onClick = { change(tier.copy(productId = "", stockLimit = "")) }, enabled = editable) {
                            Text("Clear product")
                        }
                    }
                    OutlinedTextField(tier.stockLimit, { change(tier.copy(stockLimit = it.filter(Char::isDigit).take(7))) },
                        label = { Text("Planned stock limit") }, enabled = editable, modifier = Modifier.fillMaxWidth(),
                        singleLine = true)
                    if (index == 1) Text("Proposed add-on price: ₹27. Checkout pricing is not enabled.")
                }
                HorizontalDivider()
                Text("Cart progress preview", style = MaterialTheme.typography.titleSmall)
                var sampleSubtotal by remember(key) { mutableStateOf("1499") }
                OutlinedTextField(sampleSubtotal, { sampleSubtotal = it.filter(Char::isDigit).take(10) },
                    label = { Text("Example cart subtotal (₹)") }, modifier = Modifier.fillMaxWidth(),
                    enabled = editable, singleLine = true)
                com.example.ui.components.NewYearCartRewardProgress(
                    subtotal = sampleSubtotal.toLongOrNull() ?: 0L,
                    thresholds = draft.tiers.map { it.minimum.toIntOrNull() ?: 0 }
                )
                Button(enabled = editable, onClick = {
                    val error = rewardDraftError(draft.start, draft.end, draft.tiers, stock, draft.planned)
                    if (error != null) { message = error; failed = true }
                    else {
                        val encoded = draft.encode()
                        saving = true
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching { prefs.edit().putString(key, encoded).commit() }.getOrDefault(false)
                            }
                            saving = false
                            if (saved) onSaved()
                            failed = !saved
                            message = if (saved) "Draft saved locally. Offer remains inactive." else "Unable to save draft."
                        }
                    }
                }, modifier = Modifier.testTag("save_new_year_reward_draft")) { Text("Save draft") }
                if (message.isNotBlank()) Text(message, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }
    picker?.let { index ->
        var search by remember(index) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { picker = null }, title = { Text("Select reward product") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(search, { search = it }, label = { Text("Search products") }, singleLine = true)
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(activeProducts.filter { it.name.contains(search, true) || it.id.contains(search, true) }, key = { it.id }) { p ->
                            TextButton(onClick = {
                                draft = draft.copy(tiers = draft.tiers.mapIndexed { i, tier ->
                                    if (i == index) tier.copy(productId = p.id, stockLimit = "") else tier
                                })
                                message = ""
                                picker = null
                            }) { Text(p.name + " • Stock " + p.stock) }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { picker = null }) { Text("Close") } })
    }
}
