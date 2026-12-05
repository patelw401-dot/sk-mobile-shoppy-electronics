package com.example.data.firebase

import android.content.Context
import com.example.model.OfferBanner
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FieldValue
import kotlinx.coroutines.tasks.await

class OfferEngagement(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("offer_engagement", Context.MODE_PRIVATE)
    private val db get() = FirebaseConfig.getFirestore(app)

    fun currentUid(): String? = runCatching { FirebaseConfig.getAuth().currentUser?.uid }.getOrNull()
    fun alertsEnabled(uid: String): Boolean = prefs.getBoolean("alerts_" + uid, false)
    fun setAlerts(uid: String, enabled: Boolean) { prefs.edit().putBoolean("alerts_" + uid, enabled).apply() }

    suspend fun record(banner: OfferBanner, event: String) {
        val uid = currentUid() ?: return
        if (event !in setOf("views", "clicks") || !banner.isVisible(System.currentTimeMillis())) return
        val key = "event_" + uid + "_" + banner.id + "_" + event
        if (prefs.getBoolean(key, false)) return
        val ref = db.collection("offerAnalytics").document(banner.id).collection(event).document(uid)
        db.runTransaction { tx ->
            if (!tx.get(ref).exists()) tx.set(ref, mapOf("createdAt" to FieldValue.serverTimestamp()))
            null
        }.await()
        prefs.edit().putBoolean(key, true).apply()
    }

    suspend fun count(id: String, event: String): Long {
        require(event in setOf("views", "clicks"))
        return db.collection("offerAnalytics").document(id).collection(event).count().get(AggregateSource.SERVER).await().count
    }

    suspend fun alert(banner: OfferBanner) {
        val uid = currentUid() ?: return
        if (!alertsEnabled(uid) || !banner.notifyCustomers || !banner.isVisible(System.currentTimeMillis())) return
        val id = "NOTIF_OFFER_" + banner.id
        val key = "alert_sent_" + uid + "_" + banner.id
        if (prefs.getBoolean(key, false)) return
        val ref = db.collection("customers").document(uid).collection("notifications").document(id)
        db.runTransaction { tx ->
            if (!tx.get(ref).exists()) tx.set(ref, mapOf(
                "id" to id, "customerId" to uid, "title" to "New offer",
                "message" to banner.title + " — Open Home to view the offer.",
                "type" to "SYSTEM", "referenceId" to banner.id, "status" to "",
                "timestamp" to System.currentTimeMillis(), "isRead" to false
            ))
            null
        }.await()
        prefs.edit().putBoolean(key, true).apply()
    }
}
