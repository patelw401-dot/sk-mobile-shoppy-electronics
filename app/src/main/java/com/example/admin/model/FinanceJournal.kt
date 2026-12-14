package com.example.admin.model

import com.example.data.firebase.FirebaseConfig
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

data class FinanceEntry(val kind: String, val reference: String, val description: String,
    val amountPaise: Long, val costPaise: Long) {
    val id get() = "$kind-$reference"
    fun valid() = kind in listOf("EXPENSE", "REPAIR", "SETTLEMENT") &&
        reference.matches(Regex("[A-Za-z0-9_-]{1,100}")) && description.isNotBlank() && description.length <= 200 &&
        amountPaise in 0..PurchaseProfit.MAX_PAISE && costPaise in 0..PurchaseProfit.MAX_PAISE &&
        (kind != "EXPENSE" || (amountPaise > 0 && costPaise == 0L)) &&
        (kind != "SETTLEMENT" || amountPaise > 0)
}

data class FinanceTotals(val expenses: Long, val repairReceipts: Long, val repairCosts: Long,
    val bankDeposits: Long, val gatewayFees: Long) {
    // Recorded-only estimate, not audited net profit. Bank deposits are not revenue again.
    fun recordedMargin(productGross: Long) = productGross + repairReceipts - repairCosts - expenses - gatewayFees
    companion object {
        fun from(entries: List<FinanceEntry>): FinanceTotals {
            require(entries.all { it.valid() })
            require(entries.map { it.id }.distinct().size == entries.size)
            fun sum(kind: String, cost: Boolean = false) = entries.filter { it.kind == kind }
                .fold(0L) { total, e -> Math.addExact(total, if (cost) e.costPaise else e.amountPaise) }
            return FinanceTotals(sum("EXPENSE"), sum("REPAIR"), sum("REPAIR",true), sum("SETTLEMENT"), sum("SETTLEMENT",true))
        }
    }
}

class FinanceJournal(private val db: FirebaseFirestore) {
    private fun owner(): String {
        val user = FirebaseConfig.getAuth().currentUser ?: error("Owner login required")
        check(user.isEmailVerified && user.email == "skmobileshoppyandelectronics@gmail.com")
        return user.uid
    }
    suspend fun load(): List<FinanceEntry> = withTimeout(30000) {
        val uid = owner()
        val rows = db.collection("financeEntries").get(Source.SERVER).await().documents.map { d ->
            FinanceEntry(d.getString("kind").orEmpty(),d.getString("reference").orEmpty(),d.getString("description").orEmpty(),
                d.getLong("amountPaise") ?: -1L,d.getLong("costPaise") ?: -1L).also { check(it.valid() && it.id == d.id) }
        }
        check(owner() == uid)
        rows
    }
    suspend fun loadRepair(reference: String): List<FinanceEntry> = withTimeout(30000) {
        require(reference.matches(Regex("[A-Za-z0-9_-]{1,100}")))
        val uid = owner()
        val d = db.collection("financeEntries").document("REPAIR-$reference").get(Source.SERVER).await()
        check(owner() == uid)
        if (!d.exists()) emptyList() else listOf(
            FinanceEntry(d.getString("kind").orEmpty(), d.getString("reference").orEmpty(), d.getString("description").orEmpty(),
                d.getLong("amountPaise") ?: -1L, d.getLong("costPaise") ?: -1L).also {
                check(it.valid() && it.kind == "REPAIR" && it.reference == reference && it.id == d.id)
            }
        )
    }
    suspend fun save(entry: FinanceEntry) = withTimeout(30000) {
        require(entry.valid())
        val uid = owner()
        val ref = db.collection("financeEntries").document(entry.id)
        val data = mapOf("kind" to entry.kind,"reference" to entry.reference,"description" to entry.description,
            "amountPaise" to entry.amountPaise,"costPaise" to entry.costPaise)
        db.runTransaction { tx ->
            check(owner() == uid)
            val previous = tx.get(ref)
            if (previous.exists()) {
                check(data.all { (k,v) -> previous.get(k) == v }) { "Reference already recorded with different values." }
            } else {
                if (entry.kind == "REPAIR") check(tx.get(db.collection("repairBookings").document(entry.reference)).getString("repairStatus") == "Delivered") { "Delivered repair required." }
                tx.set(ref, data + mapOf("recordedAt" to FieldValue.serverTimestamp(),"recordedBy" to uid))
            }
            Unit
        }.await()
        val saved = ref.get(Source.SERVER).await()
        check(owner() == uid && saved.exists() && data.all { (k,v) -> saved.get(k) == v })
    }
}
