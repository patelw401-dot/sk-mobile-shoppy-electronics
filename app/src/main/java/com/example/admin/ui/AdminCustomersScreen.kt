package com.example.admin.ui

import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.admin.model.CustomerRecord
import com.example.admin.model.CustomerAnalytics
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.lazy.LazyRow
import com.example.ui.components.formatInr
import com.example.ui.theme.LightBlueBg
import com.example.ui.theme.LightBlueText
import com.example.ui.theme.LightInputBorder
import com.example.ui.theme.LightTextPrimary
import com.example.ui.theme.LightTextSecondary
import com.example.ui.theme.ShopPrimaryBlue

@Composable
fun AdminCustomersScreen(
    customers: List<CustomerRecord>,
    modifier: Modifier = Modifier
) {
    var selectedCustomerToView by remember { mutableStateOf<CustomerRecord?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val blocks = remember(context) { com.example.data.firebase.FirebaseConfig.getFirestore(context).collection("customerBlocks") }
    val owner = com.example.data.firebase.FirebaseConfig.getAuth().currentUser?.uid
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var blocked by remember { mutableStateOf<Set<String>?>(null) }
    var failure by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var change by remember { mutableStateOf<Pair<CustomerRecord, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    androidx.compose.runtime.DisposableEffect(blocks, owner, retry) {
        blocked = null
        failure = false
        val listener = blocks.addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) {
                failure = true
                blocked = null
            } else if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                blocked = snapshot.documents.map { it.id }.toSet()
            }
        }
        onDispose { listener.remove() }
    }
    change?.let { (target, shouldBlock) ->
        val action = if (shouldBlock) "Block" else "Unblock"
        AlertDialog(
            onDismissRequest = { if (!busy) change = null },
            title = { Text("$action customer?") },
            text = { Text("${target.name}\n${target.mobileNumber} ${target.email}\nAccount: ${target.id}\n\n" +
                if (shouldBlock) "Stop new orders, payments, repair requests and reviews. Keep existing orders and payment history."
                else "Allow new requests again. Other payment restrictions still apply.") },
            dismissButton = { androidx.compose.material3.TextButton(enabled = !busy, onClick = { change = null }) { Text("Cancel") } },
            confirmButton = {
                Button(enabled = !busy && blocked != null && owner != null && target.id != owner, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val ref = blocks.document(target.id)
                            ref.firestore.runTransaction { tx ->
                                check(owner == com.example.data.firebase.FirebaseConfig.getAuth().currentUser?.uid)
                                check(tx.get(ref).exists() != shouldBlock)
                                if (shouldBlock) tx.set(ref, mapOf("blockedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()))
                                else tx.delete(ref)
                                true
                            }.await()
                            message = if (shouldBlock) "Customer blocked." else "Customer unblocked."
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { message = "Change not confirmed. Check the current status and retry." }
                        finally { busy = false; change = null }
                    }
                }) { Text(if (busy) "Saving…" else action) }
            }
        )
    }
    var query by remember { mutableStateOf("") }
    var segment by remember { mutableStateOf("All") }
    val now = System.currentTimeMillis()
    val active = customers.count { CustomerAnalytics.active(it, now) }
    val recent = customers.count { CustomerAnalytics.newlyRegistered(it, now) }
    val repeat = customers.count(CustomerAnalytics::repeatBuyer)
    val known = customers.mapTo(mutableSetOf()) { it.id }
    val missing = blocked.orEmpty().filterNot { it in known }.map { id ->
        CustomerRecord(id, "Account $id", "", "", 0, 0, 0, "No profile", email = "", createdAt = 0L)
    }
    val directory = customers + missing
    val displayed = directory.filter { customer ->
        val matches = query.isBlank() || listOf(customer.name, customer.mobileNumber, customer.email, customer.id).any { it.contains(query.trim(), ignoreCase = true) }
        matches && when (segment) {
            "Active" -> CustomerAnalytics.active(customer, now)
            "New" -> CustomerAnalytics.newlyRegistered(customer, now)
            "Blocked" -> blocked?.contains(customer.id) == true
            "Repeat" -> CustomerAnalytics.repeatBuyer(customer)
            else -> true
        }
    }.sortedByDescending { it.lastLoginAt }


    if (selectedCustomerToView != null) {
        val c = customers.find { it.id == selectedCustomerToView?.id } ?: selectedCustomerToView!!
        AlertDialog(
            onDismissRequest = { selectedCustomerToView = null },
            containerColor = Color.White,
            title = {
                Text(text = "Customer Profile • ${c.name}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = LightTextPrimary)
            },
            text = {
                Column {
                    Text(text = "Mobile: ${c.mobileNumber.ifBlank { "Not provided" }}", fontSize = 13.sp, color = LightTextPrimary)
                    Text(text = "Address: ${c.address.ifBlank { "Not provided" }}", fontSize = 12.sp, color = LightTextSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "Order History: ${c.totalOrders} Completed Orders", fontSize = 13.sp, color = LightTextPrimary)
                    Text(text = "Repair History: ${c.totalRepairs} Phone Repairs", fontSize = 13.sp, color = LightTextPrimary)
                    Text(text = "Verified order payments: ${formatInr(c.totalSpending)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ShopPrimaryBlue)
                    Text(text = "Last recorded activity: ${c.lastActivity}", fontSize = 12.sp, color = LightTextSecondary)
                }
            },
            dismissButton = {
                val isBlocked = blocked?.contains(c.id)
                if (owner != null && c.id != owner && c.id.isNotBlank()) {
                    androidx.compose.material3.TextButton(enabled = isBlocked != null && !busy, onClick = {
                        selectedCustomerToView = null
                        change = c to (isBlocked == false)
                    }) {
                        Text(when (isBlocked) { true -> "Unblock"; false -> "Block"; null -> "Status unavailable" },
                            color = if (isBlocked == false) Color(0xFFB91C1C) else ShopPrimaryBlue)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { selectedCustomerToView = null },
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
            .testTag("admin_customers_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(text = "Registered Customers (${customers.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = LightTextPrimary)
                    Text(text = "Udgir store customer records, loyalty and spending", fontSize = 11.sp, color = LightTextSecondary)
                    Spacer(Modifier.height(10.dp))
                    Text("Active (30 days): $active • New (30 days): $recent", color = ShopPrimaryBlue, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("Repeat buyers (2+ completed orders): $repeat", color = LightTextPrimary, fontSize = 12.sp)
                    Text("Activity uses recorded login timestamps only.", color = LightTextSecondary, fontSize = 11.sp)
                    OutlinedTextField(query, { query = it }, label = { Text("Search name, phone or email") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("All", "Active", "New", "Repeat", "Blocked")) { value ->
                            FilterChip(selected = segment == value, onClick = { segment = value }, label = { Text(value) })
                        }
                    }
                    if (blocked == null) androidx.compose.material3.TextButton(onClick = { retry++ }) {
                        Text(if (failure) "Block status unavailable. Retry" else "Checking block status… Retry")
                    }
                    if (message.isNotEmpty()) Text(message, color = LightTextPrimary)
                    Text("Showing ${displayed.size} of ${directory.size}", color = LightTextSecondary, fontSize = 12.sp)
                }
            }
        }

        if (displayed.isEmpty()) item { Text("No matching customer records", color = LightTextSecondary) }
        items(displayed) { customer ->
            Card(
                modifier = Modifier.fillMaxWidth().testTag("customer_card_${customer.id}"),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(LightBlueBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(imageVector = Icons.Default.Person, contentDescription = "User", tint = LightBlueText, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = customer.name + if (blocked?.contains(customer.id) == true) " • Blocked" else "",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = LightTextPrimary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                                Text(text = customer.mobileNumber.ifBlank { "Not provided" }, fontSize = 12.sp, color = LightTextSecondary)
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        OutlinedButton(
                            onClick = { selectedCustomerToView = customer },
                            border = androidx.compose.foundation.BorderStroke(1.dp, LightInputBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LightTextPrimary),
                            modifier = Modifier.height(32.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text("Details", fontSize = 11.sp, color = LightTextPrimary, maxLines = 1, softWrap = false)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = "${customer.totalOrders} Orders • ${customer.totalRepairs} Repairs", fontSize = 11.sp, color = Color(0xFF334155))
                        Text(text = "Spent: ${formatInr(customer.totalSpending)}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ShopPrimaryBlue)
                    }
                }
            }
        }
    }
}
