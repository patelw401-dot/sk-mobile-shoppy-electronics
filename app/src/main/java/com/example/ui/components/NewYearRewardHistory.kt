package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.firebase.FirebaseConfig
import com.example.model.Product
import com.google.firebase.firestore.Source
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// No customer-facing reward advertisement until release review is complete.
internal const val NEW_YEAR_REWARDS_CUSTOMER_VISIBLE = false

@Composable
internal fun NewYearRewardHistory(products: List<Product>, admin: Boolean = false) {
    val user = FirebaseConfig.getAuth().currentUser ?: return
    val uid = user.uid
    if (admin && (!user.isEmailVerified || user.email != "skmobileshoppyandelectronics@gmail.com")) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rows by remember(uid, admin) { mutableStateOf<List<Map<String, Any>>>(emptyList()) }
    var message by remember(uid, admin) { mutableStateOf("") }
    var busy by remember(uid, admin) { mutableStateOf(false) }
    fun allowed(): Boolean {
        val current = FirebaseConfig.getAuth().currentUser ?: return false
        return current.uid == uid && (!admin || current.isEmailVerified &&
            current.email == "skmobileshoppyandelectronics@gmail.com")
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (admin) "New Year Winner History" else "My Rewards", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(enabled = !busy, onClick = {
                busy = true
                rows = emptyList()
                scope.launch {
                    try {
                        check(allowed())
                        val base = FirebaseConfig.getFirestore(context).collection("customerRewards")
                        val query = if (admin) base.limit(50) else base.whereEqualTo("customerId", uid).limit(50)
                        val result = query.get(Source.SERVER).await()
                        check(allowed())
                        rows = result.documents.mapNotNull { it.data }.filter {
                            it["campaignId"] == "sk-new-year-2027" && (admin || it["customerId"] == uid)
                        }.sortedByDescending { (it["createdAt"] as? Number)?.toLong() ?: 0L }
                        message = if (result.size() == 50) "Showing up to 50 records." else if (rows.isEmpty()) "No reward records." else "History loaded."
                    } catch (_: Exception) { rows = emptyList(); message = "History unavailable." }
                    finally { busy = false }
                }
            }) { Text("Load reward history") }
            if (message.isNotBlank()) Text(message)
            rows.forEach { r ->
                val productId = r["productId"] as? String ?: ""
                val name = products.firstOrNull { it.id == productId }?.name ?: productId
                HorizontalDivider()
                Text((if (r["premium"] == true) "Premium • " else "") + name)
                Text("Wheel " + r["wheel"] + " • " + r["status"])
                if (admin) Text("Claim: " + r["claimId"])
            }
        }
    }
}
