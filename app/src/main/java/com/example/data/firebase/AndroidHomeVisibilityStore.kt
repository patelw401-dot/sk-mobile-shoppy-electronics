package com.example.data.firebase

import android.content.Context
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

data class AndroidHomeVisibility(
    val newMobile: Boolean = true,
    val exchange: Boolean = true,
    val selling: Boolean = true
) {
    fun toFields(): Map<String, Boolean> = mapOf("newMobile" to newMobile, "exchange" to exchange, "selling" to selling)
    companion object {
        fun decode(data: Map<String, Any?>?): AndroidHomeVisibility = AndroidHomeVisibility(
            data?.get("newMobile") as? Boolean ?: true,
            data?.get("exchange") as? Boolean ?: true,
            data?.get("selling") as? Boolean ?: true
        )
    }
}

/** Android-only public display preferences. Never grants order, exchange or sale access. */
class AndroidHomeVisibilityStore(context: Context) {
    private val app = context.applicationContext
    private val doc get() = FirebaseConfig.getFirestore(app).collection("settings").document("android_home_visibility")
    fun listen(onChange: (AndroidHomeVisibility) -> Unit, onError: () -> Unit): ListenerRegistration =
        doc.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) { onError(); return@addSnapshotListener }
            if (snapshot != null && !snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                onChange(AndroidHomeVisibility.decode(snapshot.data))
            }
        }

    suspend fun save(value: AndroidHomeVisibility): AndroidHomeVisibility = withTimeout(30000) {
        val owner = FirebaseConfig.getAuth().currentUser ?: error("Owner login required")
        check(owner.isEmailVerified && owner.email == "skmobileshoppyandelectronics@gmail.com")
        val uid = owner.uid
        doc.set(value.toFields()).await()
        val confirmed = doc.get(Source.SERVER).await()
        val current = FirebaseConfig.getAuth().currentUser
        check(current != null && current.uid == uid && current.isEmailVerified && current.email == owner.email)
        check(confirmed.exists() && !confirmed.metadata.hasPendingWrites() &&
            AndroidHomeVisibility.decode(confirmed.data) == value) { "Save not confirmed" }
        value
    }
}
