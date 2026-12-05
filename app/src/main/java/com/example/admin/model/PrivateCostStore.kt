package com.example.admin.model

import com.example.data.firebase.FirebaseConfig
import com.example.model.ShopOrder
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class PrivateCostStore(private val db: FirebaseFirestore) {
    data class Ledger(val products: Map<String, Long>, val orders: Map<String, Long>)
    private fun owner(): String {
        val user = FirebaseConfig.getAuth().currentUser ?: error("Owner login required")
        check(user.isEmailVerified && user.email == "skmobileshoppyandelectronics@gmail.com") { "Owner login required" }
        return user.uid
    }
    suspend fun load(): Ledger = withTimeout(30000) {
        val uid = owner()
        fun map(docs: List<com.google.firebase.firestore.DocumentSnapshot>, field: String) =
            docs.mapNotNull { doc -> doc.getLong(field)?.takeIf { it in 0..PurchaseProfit.MAX_PAISE }?.let { doc.id to it } }.toMap()
        val products = db.collection("productCosts").get(Source.SERVER).await()
        val orders = db.collection("orderCosts").get(Source.SERVER).await()
        check(owner() == uid)
        Ledger(map(products.documents, "unitCostPaise"), map(orders.documents, "costPaise"))
    }
    suspend fun saveProduct(id: String, paise: Long) = withTimeout(30000) {
        val uid = owner()
        require(paise in 0..PurchaseProfit.MAX_PAISE)
        val ref = db.collection("productCosts").document(id)
        ref.set(mapOf("unitCostPaise" to paise, "updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to uid)).await()
        check(owner() == uid && ref.get(Source.SERVER).await().getLong("unitCostPaise") == paise) { "Cost confirmation failed" }
    }
    suspend fun recordOrder(order: ShopOrder, paise: Long) = withTimeout(30000) {
        val uid = owner()
        require(SalesAccounting.isReceived(order) && paise in 0..PurchaseProfit.MAX_PAISE)
        val ref = db.collection("orderCosts").document(order.orderId)
        val orderRef = db.collection("orders").document(order.orderId)
        db.runTransaction { tx ->
            check(owner() == uid)
            val current = tx.get(orderRef)
            val existing = tx.get(ref)
            check(current.getString("orderStatus") == "Delivered" && current.getString("paymentStatus") == "Paid" &&
                !current.getString("paymentCollectedBy").isNullOrBlank() && current.get("paymentCollectedAt") != null)
            if (existing.exists()) {
                check(existing.getLong("costPaise") == paise) { "Order cost is already recorded" }
            } else {
                tx.set(ref, mapOf("costPaise" to paise, "recordedAt" to FieldValue.serverTimestamp(), "recordedBy" to uid))
            }
            Unit
        }.await()
        check(owner() == uid && ref.get(Source.SERVER).await().getLong("costPaise") == paise)
    }
}
