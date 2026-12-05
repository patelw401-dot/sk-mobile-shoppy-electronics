package com.example.data.firebase

import android.content.Context
import com.example.model.HomeSectionCodec
import com.example.model.HomeSectionConfig
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class HomeSectionStore(context: Context) {
    private val app = context.applicationContext
    private val doc get() = FirebaseConfig.getFirestore(app).collection("settings").document("home_sections")

    // Only confirmed server snapshots may replace the customer shelves.
    // A cache miss is not evidence that the admin has never configured sections.
    fun listen(onChange: (HomeSectionConfig) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        doc.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) { onError(error.message ?: "Unable to load homepage settings"); return@addSnapshotListener }
            if (snapshot == null || snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()) return@addSnapshotListener
            onChange(HomeSectionCodec.decode(snapshot.data))
        }

    suspend fun save(config: HomeSectionConfig): HomeSectionConfig = withTimeout(30_000L) {
        val encoded = HomeSectionCodec.encode(config)
        val expected = HomeSectionCodec.decode(encoded)
        doc.set(encoded).await()
        val snapshot = doc.get(Source.SERVER).await()
        check(snapshot.exists() && !snapshot.metadata.hasPendingWrites()) { "Homepage save not confirmed. Try again online." }
        val confirmed = HomeSectionCodec.decode(snapshot.data)
        check(confirmed == expected) { "Homepage settings changed before verification. Save again." }
        confirmed
    }
}
