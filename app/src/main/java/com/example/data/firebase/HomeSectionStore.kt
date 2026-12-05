package com.example.data.firebase

import android.content.Context
import com.example.model.HomeSection
import com.example.model.HomeSectionConfig
import com.example.model.HomeSectionSetting
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await

class HomeSectionStore(context: Context) {
    private val app = context.applicationContext
    private val doc get() = FirebaseConfig.getFirestore(app).collection("settings").document("home_sections")

    fun listen(onChange: (HomeSectionConfig) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        doc.addSnapshotListener { snapshot, error ->
            if (error != null) { onError(error.message ?: "Unable to load homepage settings"); return@addSnapshotListener }
            val raw = snapshot?.get("sections") as? List<*>
            val saved = raw.orEmpty().mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val section = runCatching { HomeSection.valueOf(map["id"] as? String ?: "") }.getOrNull() ?: return@mapNotNull null
                HomeSectionSetting(section, map["enabled"] != false, ((map["limit"] as? Number)?.toInt() ?: 6).coerceIn(2, 12))
            }.distinctBy { it.section }
            val missing = HomeSection.values().filter { item -> saved.none { it.section == item } }.map { HomeSectionSetting(it) }
            val best = (snapshot?.get("bestSellerIds") as? List<*>)?.filterIsInstance<String>()?.distinct()?.take(500).orEmpty()
            onChange(HomeSectionConfig(saved + missing, best))
        }

    suspend fun save(config: HomeSectionConfig) {
        require(config.sections.map { it.section }.toSet().size == HomeSection.values().size)
        doc.set(mapOf("sections" to config.sections.map { mapOf("id" to it.section.name, "enabled" to it.enabled, "limit" to it.limit.coerceIn(2, 12)) },
            "bestSellerIds" to config.bestSellerIds.distinct().take(500))).await()
    }
}
