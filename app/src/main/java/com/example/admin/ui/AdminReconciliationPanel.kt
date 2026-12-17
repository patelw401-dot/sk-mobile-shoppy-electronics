package com.example.admin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.example.admin.model.NetResultAccounting
import com.example.admin.model.PurchaseProfit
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
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun reconciliationDateFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("Asia/Kolkata"); isLenient = false
}
private fun reconciliationStart(filter: String): Date? {
    val days = when (filter) { "Today" -> 0; "7 Days" -> 6; "30 Days" -> 29; else -> return null }
    return Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -days)
    }.time
}
private data class ReconciliationRow(val id: String, val adjustment: NetResultAccounting.Adjustment,
    val reference: String, val date: Date, val voidReason: String)
private data class ReconciliationResult(val rows: List<ReconciliationRow>, val truncated: Boolean)

@Composable
fun AdminReconciliationPanel(filter: String, grossPaise: Long?, expensesPaise: Long?) {
    val context = LocalContext.current
    val db = remember(context) { FirebaseConfig.getFirestore(context) }
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf("Repair income") }
    var amount by rememberSaveable { mutableStateOf("") }
    var reference by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf(reconciliationDateFormat().format(Date())) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var result by remember(filter) { mutableStateOf<ReconciliationResult?>(null) }
    var voidTarget by remember { mutableStateOf<ReconciliationRow?>(null) }
    var voidReason by remember { mutableStateOf("") }
    fun owner(): String {
        val u = FirebaseConfig.getAuth().currentUser ?: error("Owner login required")
        check(u.isEmailVerified && u.email == "skmobileshoppyandelectronics@gmail.com")
        return u.uid
    }
    val paise = PurchaseProfit.parsePaise(amount)?.takeIf { it > 0 }
    val day = remember(date) {
        if (!date.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) null
        else runCatching { reconciliationDateFormat().parse(date) }.getOrNull()?.takeIf { !it.after(Date()) }
    }
    fun refresh() {
        if (busy) return
        busy = true; result = null; message = ""
        scope.launch {
            try {
                val uid = owner()
                val docs = withTimeout(30000) {
                    var q: Query = db.collection("shopAccountingAdjustments")
                    reconciliationStart(filter)?.let { q = q.whereGreaterThanOrEqualTo("entryAt", Timestamp(it)) }
                    q.orderBy("entryAt", Query.Direction.DESCENDING).limit(501).get(Source.SERVER).await().documents
                }
                check(owner() == uid)
                val rows = docs.take(500).map { d ->
                    val type = d.getString("kind") ?: error("Missing kind")
                    val value = d.getLong("amountPaise") ?: error("Missing amount")
                    check(type in NetResultAccounting.kinds && value in 1..PurchaseProfit.MAX_PAISE)
                    ReconciliationRow(d.id, NetResultAccounting.Adjustment(type, value, d.getTimestamp("voidedAt") != null),
                        d.getString("sourceRef") ?: error("Missing reference"),
                        d.getTimestamp("entryAt")?.toDate() ?: error("Missing date"), d.getString("voidReason").orEmpty())
                }
                result = ReconciliationResult(rows, docs.size > 500)
            } catch (e: TimeoutCancellationException) { message = "Refresh timed out. Retry." }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = "Reconciliation data unavailable. Check access and retry." }
            finally { busy = false }
        }
    }
    voidTarget?.let { row ->
        AlertDialog(onDismissRequest = { if (!busy) voidTarget = null }, title = { Text("Void adjustment?") },
            text = { Column {
                Text("Original record will remain; amount is excluded from the result.")
                OutlinedTextField(voidReason, { voidReason = it.take(200) }, label = { Text("Reason") }, enabled = !busy)
            } },
            confirmButton = { TextButton(enabled = !busy && voidReason.isNotBlank(), onClick = {
                val reason = voidReason.trim()
                busy = true
                scope.launch {
                    try {
                        val uid = owner()
                        val ref = db.collection("shopAccountingAdjustments").document(row.id)
                        withTimeout(30000) {
                            db.runTransaction { tx ->
                                check(owner() == uid)
                                val old = tx.get(ref)
                                check(old.exists())
                                if (old.getTimestamp("voidedAt") == null) tx.update(ref, mapOf(
                                    "voidedAt" to FieldValue.serverTimestamp(), "voidedBy" to uid, "voidReason" to reason))
                                Unit
                            }.await()
                        }
                        check(owner() == uid)
                        voidTarget = null; voidReason = ""; result = null
                        message = "Correction confirmed. Refresh results."
                    } catch (e: TimeoutCancellationException) { message = "Correction unconfirmed. Refresh and retry." }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = "Correction not confirmed." }
                    finally { busy = false }
                }
            }) { Text("Confirm void") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { voidTarget = null }) { Text("Cancel") } })
    }
    Column(Modifier.fillMaxWidth().testTag("admin_reconciliation_panel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val ink = Color(0xFF0F172A)
        val muted = Color(0xFF475569)
        HorizontalDivider()
        Text("Net Result Reconciliation", color = ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("Enter only verified amounts not already included in sales, purchase costs or expenses. A refund of an excluded sale is not a second loss. Use actual invoices, repair receipts and bank statements.", color = muted, fontSize = 12.sp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(NetResultAccounting.kinds) { type ->
                FilterChip(selected = kind == type, onClick = { kind = type; checked = false }, enabled = !busy, label = { Text(type) })
            }
        }
        OutlinedTextField(amount, { amount = it.take(15); checked = false }, enabled = !busy,
            label = { Text("Actual amount (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(reference, { reference = it.take(120); checked = false }, enabled = !busy,
            label = { Text("Unique invoice / transaction reference") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(date, { date = it.take(10); checked = false }, enabled = !busy,
            label = { Text("Date (YYYY-MM-DD, IST)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(checked, { checked = it }, enabled = !busy)
            Text("Verified against source; not already counted.", color = ink, fontSize = 12.sp)
        }
        Button(enabled = !busy && checked && paise != null && day != null && reference.isNotBlank(), onClick = {
            val value = paise ?: return@Button
            val whenPaid = day ?: return@Button
            val type = kind
            val source = reference.trim()
            val id = MessageDigest.getInstance("SHA-256")
                .digest((type + "|" + source.lowercase(Locale.ROOT)).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
            busy = true
            scope.launch {
                try {
                    val uid = owner()
                    val ref = db.collection("shopAccountingAdjustments").document(id)
                    withTimeout(30000) {
                        db.runTransaction { tx ->
                            check(owner() == uid)
                            val old = tx.get(ref)
                            if (old.exists()) {
                                check(old.getTimestamp("voidedAt") == null && old.getLong("amountPaise") == value &&
                                    old.getString("kind") == type && old.getString("sourceRef") == source &&
                                    old.getTimestamp("entryAt")?.toDate() == whenPaid)
                            } else tx.set(ref, mapOf("amountPaise" to value, "kind" to type, "sourceRef" to source,
                                "entryAt" to Timestamp(whenPaid), "recordedAt" to FieldValue.serverTimestamp(), "recordedBy" to uid))
                            Unit
                        }.await()
                    }
                    check(owner() == uid)
                    amount = ""; reference = ""; checked = false; result = null
                    message = "Adjustment saved. Refresh totals."
                } catch (e: TimeoutCancellationException) { message = "Save unconfirmed. Retry the same reference and amount." }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { message = "Not confirmed. Reference may already exist with different details. Check ledger." }
                finally { busy = false }
            }
        }) { Text("Save verified adjustment") }
        TextButton(enabled = !busy, onClick = { refresh() }) { Text("Refresh adjustments") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message, color = muted, fontSize = 12.sp)
        val current = result
        if (current != null) {
            if (current.truncated) Text("More than 500 records. Select a shorter period.", color = muted)
            else {
                val rows = current.rows.map { it.adjustment }
                Text("Recorded adjustments: " + PurchaseProfit.money(NetResultAccounting.signedTotal(rows)), color = ink)
                if (grossPaise != null && expensesPaise != null) {
                    Text("Recorded net result: " + PurchaseProfit.money(NetResultAccounting.recordedResult(grossPaise, expensesPaise, rows)),
                        color = ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                } else Text("Load complete verified purchase costs and expense totals above.", color = muted, fontSize = 12.sp)
            }
            current.rows.take(15).forEach { row ->
                Text(reconciliationDateFormat().format(row.date) + " • " + row.adjustment.kind + " • " +
                    PurchaseProfit.money(row.adjustment.amountPaise) + if (row.adjustment.voided) " (Voided)" else "", color = ink, fontSize = 12.sp)
                Text(row.reference, color = muted, fontSize = 11.sp)
                if (row.adjustment.voided) Text("Correction: " + row.voidReason, color = muted, fontSize = 11.sp)
                else TextButton(enabled = !busy, onClick = { voidTarget = row; voidReason = "" }) { Text("Void adjustment") }
            }
        }
        Text("This is a recorded result, not automatically reconciled net profit. Missing or unverified entries and accounting adjustments may change it.", color = muted, fontSize = 11.sp)
    }
}
