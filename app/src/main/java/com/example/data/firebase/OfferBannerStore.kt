package com.example.data.firebase

import android.content.Context
import android.net.Uri
import com.example.model.OfferAction
import com.example.model.OfferBanner
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.tasks.await
import java.util.UUID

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

    suspend fun upload(uri: Uri): String {
        val type = context.contentResolver.getType(uri) ?: error("Choose an image")
        require(type in setOf("image/jpeg", "image/png", "image/webp")) { "Choose JPG, PNG or WebP" }
        val ref = FirebaseStorage.getInstance().reference.child("products/offer-banners/" + UUID.randomUUID())
        ref.putFile(uri, StorageMetadata.Builder().setContentType(type).build()).await()
        return ref.downloadUrl.await().toString()
    }

    suspend fun save(banner: OfferBanner) {
        require(banner.validationError() == null) { banner.validationError() ?: "Invalid banner" }
        require(banner.id.isNotBlank() && banner.title.length <= 120 && banner.target.length <= 2000 &&
            banner.productIds.size <= 50 && banner.couponCode.length <= 40)
        db.runTransaction { tx ->
            val others = decode(tx.get(document).get("banners")).filterNot { it.id == banner.id }
            require(banner.couponPercent == 0 || others.none { it.couponPercent > 0 && it.couponCode.equals(banner.couponCode, true) }) { "Coupon code already exists" }
            val items = others + banner
            require(items.size <= 30) { "Maximum 30 campaigns" }
            tx.set(document, mapOf("banners" to items.map(::encode)))
            null
        }.await()
    }

    suspend fun delete(id: String) {
        db.runTransaction { tx ->
            val items = decode(tx.get(document).get("banners")).filterNot { it.id == id }
            tx.set(document, mapOf("banners" to items.map(::encode)))
            null
        }.await()
    }
}
