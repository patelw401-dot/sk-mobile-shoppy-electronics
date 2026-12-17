package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.admin.model.PrivateCostStore
import com.example.admin.model.PurchaseProfit
import com.example.admin.model.SalesAccounting
import com.example.admin.viewmodel.AdminUiState
import com.example.data.firebase.FirebaseConfig
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

private val expenseCategories = listOf("Rent", "Salary", "Electricity", "Transport", "Marketing", "Other")
private fun expenseDateFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("Asia/Kolkata")
    isLenient = false
}
private fun expenseStart(filter: String): Date? {
    val days = when (filter) { "Today" -> 0; "7 Days" -> 6; "30 Days" -> 29; else -> return null }
    return Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -days)
    }.time
}
private data class ExpenseRow(val id: String, val amount: Long, val category: String, val note: String, val date: Date, val voided: Boolean, val voidReason: String)
private data class ExpenseResult(val rows: List<ExpenseRow>, val truncated: Boolean)

@Composable
fun AdminExpensePanel(uiState: AdminUiState) {
    if (!uiState.isAuthenticated || uiState.adminEmail != "skmobileshoppyandelectronics@gmail.com") return
    val context = LocalContext.current
    val db = remember(context) { FirebaseConfig.getFirestore(context) }
    val scope = rememberCoroutineScope()
    val filter = uiState.selectedReportFilter
    var amount by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Rent") }
    var date by rememberSaveable { mutableStateOf(expenseDateFormat().format(Date())) }
    var entryId by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var pending by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var voidTarget by remember { mutableStateOf<ExpenseRow?>(null) }
    var voidReason by remember { mutableStateOf("") }
    var result by remember(filter) { mutableStateOf<ExpenseResult?>(null) }
    var costs by remember(filter) { mutableStateOf<Map<String, Long>?>(null) }

    fun owner(): String {
        val u = FirebaseConfig.getAuth().currentUser ?: error("Owner login required")
        check(u.isEmailVerified && u.email == uiState.adminEmail)
        return u.uid
    }
    suspend fun refresh() {
        result = null
        costs = null
        val uid = owner()
        val rows = withTimeout(30000) {
            var q: Query = db.collection("shopExpenses")
            expenseStart(filter)?.let { q = q.whereGreaterThanOrEqualTo("expenseAt", Timestamp(it)) }
            q.orderBy("expenseAt", Query.Direction.DESCENDING).limit(501).get(Source.SERVER).await().documents
        }
        check(owner() == uid)
        val parsed = rows.take(500).map { d ->
            val value = d.getLong("amountPaise") ?: error("Invalid expense")
            check(value > 0 && value <= PurchaseProfit.MAX_PAISE)
            ExpenseRow(d.id, value, d.getString("category") ?: error("Invalid category"), d.getString("note").orEmpty(),
                d.getTimestamp("expenseAt")?.toDate() ?: error("Invalid date"),
                d.getTimestamp("voidedAt") != null, d.getString("voidReason").orEmpty())
        }
        result = ExpenseResult(parsed, rows.size > 500)
        costs = PrivateCostStore(db).load().orders
        check(owner() == uid)
    }
    fun runRefresh() {
        if (busy) return
        busy = true
        scope.launch {
            try { refresh(); message = "" }
            catch (e: TimeoutCancellationException) { message = "Sync timed out. Refresh to retry." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Expense or cost data unavailable. Check access and refresh." }
            finally { busy = false }
        }
    }
    val paise = PurchaseProfit.parsePaise(amount)?.takeIf { it > 0 }
    val day = remember(date) {
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) null
        else runCatching { expenseDateFormat().parse(date) }.getOrNull()?.takeIf { !it.after(Date()) }
    }
    voidTarget?.let { row ->
        AlertDialog(onDismissRequest = { if (!busy) voidTarget = null },
            title = { Text("Void expense?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("The original entry stays in the audit record. Its amount will be excluded from totals.")
                    Text(row.category + " • " + PurchaseProfit.money(row.amount))
                    OutlinedTextField(voidReason, { voidReason = it.take(200) }, label = { Text("Reason for correction") },
                        enabled = !busy, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && voidReason.isNotBlank(), onClick = {
                    val reason = voidReason.trim()
                    busy = true
                    scope.launch {
                        try {
                            val uid = owner()
                            val ref = db.collection("shopExpenses").document(row.id)
                            withTimeout(30000) {
                                db.runTransaction { tx ->
                                    check(owner() == uid)
                                    val old = tx.get(ref)
                                    check(old.exists())
                                    if (old.getTimestamp("voidedAt") == null) {
                                        tx.update(ref, mapOf("voidedAt" to FieldValue.serverTimestamp(), "voidedBy" to uid, "voidReason" to reason))
                                    }
                                    Unit
                                }.await()
                            }
                            check(owner() == uid)
                            result = null; costs = null
                            voidTarget = null; voidReason = ""
                            message = "Expense void confirmed. Refresh totals."
                        } catch (e: TimeoutCancellationException) { message = "Correction unconfirmed. Refresh ledger and retry if needed." }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = "Correction unconfirmed. Check access and retry." }
                        finally { busy = false }
                    }
                }) { Text("Confirm void") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { voidTarget = null }) { Text("Cancel") } })
    }
    Card(modifier = Modifier.fillMaxWidth().testTag("admin_expense_panel"),
        shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ink = Color(0xFF0F172A)
            val muted = Color(0xFF475569)
            Text("Expense Management", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ink)
            Text("Private operating expenses. Original entries are retained; corrections require a recorded reason.", fontSize = 12.sp, color = muted)
            Text("Category", color = ink)
            expenseCategories.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { value ->
                        FilterChip(selected = category == value, onClick = { category = value },
                            enabled = !busy && !pending, label = { Text(value, fontSize = 10.sp) })
                    }
                }
            }
            OutlinedTextField(amount, { amount = it.take(15) }, label = { Text("Expense amount (₹)") },
                enabled = !busy && !pending, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(date, { date = it.take(10) }, label = { Text("Date (YYYY-MM-DD, IST)") },
                enabled = !busy && !pending, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(note, { note = it.take(200) }, label = { Text("Note / invoice reference") },
                enabled = !busy && !pending, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy && paise != null && day != null, onClick = {
                val value = paise ?: return@Button
                val whenPaid = day ?: return@Button
                val id = entryId
                val cat = category
                val memo = note.trim()
                pending = true
                busy = true
                scope.launch {
                    try {
                        val uid = owner()
                        val ref = db.collection("shopExpenses").document(id)
                        withTimeout(30000) {
                            db.runTransaction { tx ->
                                check(owner() == uid)
                                val old = tx.get(ref)
                                if (old.exists()) {
                                    check(old.getLong("amountPaise") == value &&
                                        old.getString("category") == cat && old.getString("note") == memo &&
                                        old.getTimestamp("expenseAt")?.toDate() == whenPaid &&
                                        old.getString("recordedBy") == uid)
                                } else {
                                    tx.set(ref, mapOf("amountPaise" to value, "category" to cat, "note" to memo,
                                        "expenseAt" to Timestamp(whenPaid), "recordedAt" to FieldValue.serverTimestamp(), "recordedBy" to uid))
                                }
                                Unit
                            }.await()
                        }
                        check(owner() == uid)
                        pending = false
                        entryId = UUID.randomUUID().toString()
                        amount = ""; note = ""
                        result = null; costs = null
                        message = "Expense saved. Refresh ledger to view totals."
                    } catch (e: TimeoutCancellationException) { message = "Save unconfirmed. Retry the same entry to avoid duplicates." }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = "Save unconfirmed. Retry the same entry after checking access." }
                    finally { busy = false }
                }
            }) { Text(if (pending) "Retry same expense" else "Save expense") }
            TextButton(enabled = !busy, onClick = { runRefresh() }) { Text("Refresh expense and profit totals") }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = muted, fontSize = 12.sp)
            HorizontalDivider()
            Text("Expense ledger • " + filter, color = ink, fontWeight = FontWeight.Bold)
            val current = result
            if (current != null) {
                val total = current.rows.filterNot { it.voided }.sumOf { it.amount }
                Text(if (current.truncated) "More than 500 records. Select a shorter period." else "Recorded expenses: " + PurchaseProfit.money(total), color = ink)
                val gross = costs?.let { PurchaseProfit.summarize(SalesAccounting.receiptOrders(uiState.orders, filter), it) }
                if (!current.truncated && uiState.ordersSyncError == null && gross != null && gross.missing == 0 && gross.recorded > 0) {
                    Text("Recorded gross profit less expenses: " + PurchaseProfit.money(gross.grossPaise - total), color = ink, fontWeight = FontWeight.Bold)
                } else Text("Profit after expenses: unavailable until complete recorded costs and expenses are loaded.", color = muted, fontSize = 12.sp)
                Text("Not full net profit: repair income, refunds, unverified payments and other adjustments are excluded.", color = muted, fontSize = 11.sp)
                current.rows.take(15).forEach { row ->
                    Text(expenseDateFormat().format(row.date) + " • " + row.category + " • " + PurchaseProfit.money(row.amount) + if (row.voided) " (Voided)" else "", color = ink, fontSize = 12.sp)
                    if (row.note.isNotBlank()) Text(row.note, color = muted, fontSize = 11.sp)
                    if (row.voided) Text("Correction: " + row.voidReason, color = muted, fontSize = 11.sp)
                    else TextButton(enabled = !busy, onClick = { voidReason = ""; voidTarget = row }) { Text("Void incorrect entry") }
                }
                if (current.rows.size > 15) Text("Showing latest 15 entries.", color = muted, fontSize = 11.sp)
            } else Text("Refresh to load recorded expenses.", color = muted, fontSize = 12.sp)
            val completeExpenses = result?.takeUnless { it.truncated }?.rows?.filterNot { it.voided }?.sumOf { it.amount }
            val confirmedGross = costs?.let { PurchaseProfit.summarize(SalesAccounting.receiptOrders(uiState.orders, filter), it) }
                ?.takeIf { it.missing == 0 && uiState.ordersSyncError == null }?.grossPaise
            AdminReconciliationPanel(filter, confirmedGross, completeExpenses)

        }
    }
}
