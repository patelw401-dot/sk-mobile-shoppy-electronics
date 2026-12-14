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
import com.example.admin.model.FinanceEntry
import com.example.admin.model.FinanceJournal
import com.example.admin.model.FinanceTotals
import com.example.admin.model.PurchaseProfit
import com.example.data.firebase.FirebaseConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

@Composable
fun AdminFinanceJournalPanel(productGross: Long?, knownOrders: Int, missingOrders: Int, repairReference: String? = null) {
    val context = LocalContext.current
    val user = FirebaseConfig.getAuth().currentUser
    if (user?.isEmailVerified != true || user.email != "skmobileshoppyandelectronics@gmail.com") return
    key(user.uid, repairReference) {
        val store = remember(context) { FinanceJournal(FirebaseConfig.getFirestore(context)) }
        val scope = rememberCoroutineScope()
        var entries by remember { mutableStateOf<List<FinanceEntry>?>(null) }
        var kind by remember { mutableStateOf(if (repairReference == null) "EXPENSE" else "REPAIR") }
        var reference by remember { mutableStateOf(repairReference.orEmpty()) }
        var description by remember { mutableStateOf("") }
        var amount by remember { mutableStateOf("") }
        var cost by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var notice by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf<FinanceEntry?>(null) }

        suspend fun refresh() {
            busy = true
            try { entries = if (repairReference == null) store.load() else store.loadRepair(repairReference) }
            catch (e: TimeoutCancellationException) { entries = null; notice = "Journal sync timed out. Refresh." }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { entries = null; notice = "Journal unavailable. Owner access and deployed rules required." }
            finally { busy = false }
        }
        LaunchedEffect(store) { refresh() }
        val totals = entries?.let { runCatching { FinanceTotals.from(it) }.getOrNull() }
        val money = PurchaseProfit::money
        val candidate = FinanceEntry(kind, reference.trim(), description.trim(), PurchaseProfit.parsePaise(amount) ?: -1L,
            if (kind == "EXPENSE") 0L else PurchaseProfit.parsePaise(cost) ?: -1L)
        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (repairReference == null) "Expense Management & Repair Accounting — all time" else "Repair Payment & Parts Cost", color = Color(0xFF0F172A), fontSize = 16.sp)
                Text(if (repairReference == null) "Record actual expenses, full repair receipts and costs, and bank statement-confirmed settlements. No order or payment status is changed." else "Booking: $repairReference. Record the actual full payment and direct parts cost, not the estimate.", color = Color(0xFF475569), fontSize = 12.sp)
                if (totals != null) {
                    if (repairReference == null) Text("Operating expenses: " + money(totals.expenses))
                    Text("Repair receipts: " + money(totals.repairReceipts))
                    Text("Repair parts / direct costs: " + money(totals.repairCosts))
                    Text("Repair recorded margin: " + money(totals.repairReceipts - totals.repairCosts))
                    if (repairReference == null) Text("Manual bank deposits: " + money(totals.bankDeposits))
                    if (repairReference == null) Text("Recorded gateway fees: " + money(totals.gatewayFees))
                    if (productGross != null) {
                        Text("Recorded margin after journal costs: " + money(totals.recordedMargin(productGross)))
                        Text("Partial, not actual net profit. Product cost coverage: $knownOrders recorded / $missingOrders missing. Excludes unrecorded transactions and costs, tax and unreconciled adjustments. Settlement deposits are not counted again as revenue.", color = Color(0xFF475569), fontSize = 12.sp)
                    } else if (repairReference == null) Text("Product cost / order data unavailable. Net profit not available.")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = { scope.launch { refresh() } }, enabled = !busy) { Text("Refresh journal") }
                if (entries != null) {
                    if (repairReference == null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("EXPENSE" to "Expense", "REPAIR" to "Repair", "SETTLEMENT" to "Settlement").forEach { (k, label) ->
                            FilterChip(selected = kind == k, onClick = { kind = k; reference = ""; description = ""; amount = ""; cost = "" },
                                label = { Text(label, fontSize = 11.sp) }, enabled = !busy)
                        }
                    }
                    Text(when(kind) {
                        "REPAIR" -> "Enter exact delivered booking ID. One full receipt/cost record per booking; no partial payments."
                        "SETTLEMENT" -> "Enter unique Razorpay settlement ID after verifying actual bank credit. Include total fees for this batch, not in expenses again."
                        else -> "Enter a unique expense invoice/reference. Exclude repair parts and gateway fees already recorded elsewhere."
                    }, color = Color(0xFF475569), fontSize = 12.sp)
                    OutlinedTextField(reference, { reference = it.take(100) }, label = { Text("Unique reference / ID") }, singleLine = true, readOnly = repairReference != null, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(description, { description = it.take(200) }, label = { Text("Description / category") }, enabled = !busy, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(amount, { amount = it.take(18) }, label = { Text(when(kind) { "REPAIR" -> "Full receipt (₹)"; "SETTLEMENT" -> "Bank credit (₹)"; else -> "Expense (₹)" }) }, enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    if (kind != "EXPENSE") OutlinedTextField(cost, { cost = it.take(18) }, label = { Text(if(kind == "REPAIR") "Direct cost (₹)" else "Gateway fees (₹)") }, enabled = !busy, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                    if (repairReference != null && entries.orEmpty().isNotEmpty()) Text("Payment already recorded. This entry cannot be overwritten.", color = Color(0xFF166534))
                    Button(enabled = candidate.valid() && !busy && (repairReference == null || entries.orEmpty().isEmpty()), onClick = { confirm = candidate }) { Text("Record actual amount") }
                    val rows = entries.orEmpty()
                    Text("Recorded entries: " + rows.size)
                    rows.takeLast(10).forEach { e -> Text(e.kind + " · " + e.reference + " · " + money(e.amountPaise) + if(e.kind != "EXPENSE") " / cost " + money(e.costPaise) else "", fontSize = 12.sp) }
                    if (rows.size > 10) Text("Showing 10 entries; totals include all records.", fontSize = 11.sp)
                }
                if (notice.isNotBlank()) Text(notice, color = Color(0xFF475569), fontSize = 12.sp)
            }
        }
        confirm?.let { entry ->
            AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Confirm permanent record") },
                text = { Text("Confirm " + entry.id + ": " + money(entry.amountPaise) + ", cost " + money(entry.costPaise) + ". Verify receipt first. This entry is immutable; do not duplicate the reference.") },
                confirmButton = { TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        busy = true
                        try {
                            store.save(entry)
                            reference = repairReference.orEmpty(); description = ""; amount = ""; cost = ""
                            notice = "Record saved and server-confirmed."
                            refresh()
                        } catch (e: TimeoutCancellationException) { notice = "Confirmation timed out. Refresh and retry with the same reference." }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { notice = "Record not confirmed. Check reference, permissions and delivered repair status; refresh before retrying." }
                        finally { busy = false }
                    }
                }) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
        }
    }
}
