package com.example.data.firebase

import android.content.Context
import android.net.Uri
import com.example.model.OfferAction
import com.example.model.OfferBanner
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.tasks.await
import java.util.UUID
import com.example.ui.components.compressUriToDataUri

class OfferBannerStore(private val context: Context) {
    private val db get() = FirebaseConfig.getFirestore(context)
    private val document get() = db.collection("settings").document("offer_banners")
    private fun decode(value: Any?): List<OfferBanner> =
        (value as? List<*>)?.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"] as? String ?: return@mapNotNull null
            OfferBanner(
                id = id, title = m["title"] as? String ?: "",
                imageUrl = m["imageUrl"] as? String ?: "",
                action = runCatching { OfferAction.valueOf(m["action"] as? String ?: "NONE") }.getOrNull()
                    ?: return@mapNotNull null,
                productIds = (m["productIds"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                target = m["target"] as? String ?: "",
                active = m["active"] == true,
                startsAt = (m["startsAt"] as? Number)?.toLong() ?: 0L,
                endsAt = (m["endsAt"] as? Number)?.toLong() ?: 0L,
                priority = (m["priority"] as? Number)?.toInt() ?: 0,
                couponCode = m["couponCode"] as? String ?: "",
                couponPercent = (m["couponPercent"] as? Number)?.toInt() ?: 0,
                notifyCustomers = m["notifyCustomers"] == true,
                countdown = m["countdown"] == true,
                fullScreen = m["fullScreen"] == true,
                hideWhenOutOfStock = m["hideWhenOutOfStock"] == true
            ).takeIf { it.validationError() == null }
        }.orEmpty()

    private fun encode(b: OfferBanner): Map<String, Any> = mapOf(
        "id" to b.id, "title" to b.title, "imageUrl" to b.imageUrl,
        "action" to b.action.name, "productIds" to b.productIds, "target" to b.target,
        "active" to b.active, "startsAt" to b.startsAt, "endsAt" to b.endsAt,
        "priority" to b.priority, "couponCode" to b.couponCode, "countdown" to b.countdown,
        "couponPercent" to b.couponPercent, "notifyCustomers" to b.notifyCustomers,
        "fullScreen" to b.fullScreen, "hideWhenOutOfStock" to b.hideWhenOutOfStock
    )

    fun listen(onChange: (List<OfferBanner>) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        document.addSnapshotListener { snapshot, error ->
            if (error != null) onError(error.message ?: "Unable to load offers")
            else onChange(decode(snapshot?.get("banners")))
        }

    // Prepare a bounded image locally. The image is written only when Save is pressed.
    // Each photo gets its own document; the campaign list remains small.
    suspend fun upload(uri: Uri): String {
        val data = compressUriToDataUri(context, uri, maxDimension = 1100, jpegQuality = 82)
            ?: error("Unable to read the selected image. Please choose another photo.")
        require(OfferBanner.isPhotoData(data)) { "Image is too large. Choose a smaller photo." }
        return data
    }

    suspend fun loadPhoto(source: String): String {
        val id = OfferBanner.photoDocumentId(source) ?: return source
        val data = db.collection("settings").document(id).get().await().getString("dataUri")
            ?: error("Banner photo unavailable")
        require(OfferBanner.isPhotoData(data)) { "Invalid banner photo" }
        return data
    }

    suspend fun save(banner: OfferBanner) {
        require(banner.validationError() == null) { banner.validationError() ?: "Invalid banner" }
        require(banner.id.isNotBlank() && banner.title.length <= 120 && banner.target.length <= 2000 &&
            banner.productIds.size <= 50 && banner.couponCode.length <= 40)
        val photoData = banner.imageUrl.takeIf { OfferBanner.isPhotoData(it) }
        val newPhotoId = if (photoData != null) "offer_image_" + UUID.randomUUID() else null
        val persisted = if (newPhotoId != null) banner.copy(imageUrl = "offer-image:" + newPhotoId) else banner
        db.runTransaction { tx ->
            val existing = decode(tx.get(document).get("banners"))
            val previous = existing.firstOrNull { it.id == banner.id }
            val others = existing.filterNot { it.id == banner.id }
            require(banner.couponPercent == 0 || others.none { it.couponPercent > 0 && it.couponCode.equals(banner.couponCode, true) }) { "Coupon code already exists" }
            val items = others + persisted
            require(items.size <= 30) { "Maximum 30 campaigns" }
            if (newPhotoId != null && photoData != null) {
                tx.set(db.collection("settings").document(newPhotoId), mapOf("dataUri" to photoData))
            }
            val oldId = previous?.imageUrl?.let { OfferBanner.photoDocumentId(it) }
            if (oldId != null && previous?.imageUrl != persisted.imageUrl &&
                items.none { OfferBanner.photoDocumentId(it.imageUrl) == oldId }) {
                tx.delete(db.collection("settings").document(oldId))
            }
            tx.set(document, mapOf("banners" to items.map(::encode)))
            null
        }.await()
    }

    suspend fun delete(id: String) {
        db.runTransaction { tx ->
            val existing = decode(tx.get(document).get("banners"))
            val items = existing.filterNot { it.id == id }
            val oldId = existing.firstOrNull { it.id == id }?.imageUrl?.let { OfferBanner.photoDocumentId(it) }
            if (oldId != null && items.none { OfferBanner.photoDocumentId(it.imageUrl) == oldId }) {
                tx.delete(db.collection("settings").document(oldId))
            }
            tx.set(document, mapOf("banners" to items.map(::encode)))
            null
        }.await()
    }
}
