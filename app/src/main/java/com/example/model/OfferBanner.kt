package com.example.model

enum class OfferAction { NONE, PRODUCT, PRODUCTS, CATEGORY, EXTERNAL, WHATSAPP, REPAIR }

data class OfferBanner(
    val id: String = "",
    val title: String = "",
    val imageUrl: String = "",
    val action: OfferAction = OfferAction.NONE,
    val productIds: List<String> = emptyList(),
    val target: String = "",
    val active: Boolean = false,
    val startsAt: Long = 0L,
    val endsAt: Long = 0L,
    val priority: Int = 0,
    val couponCode: String = "",
    val couponPercent: Int = 0,
    val notifyCustomers: Boolean = false,
    val countdown: Boolean = false,
    val fullScreen: Boolean = false,
    val hideWhenOutOfStock: Boolean = false
) {
    fun isVisible(now: Long): Boolean =
        active && now >= startsAt && (endsAt == 0L || now < endsAt)

    fun validationError(): String? = when {
        couponPercent !in 0..90 || (couponPercent > 0 && (!couponCode.matches(Regex("[A-Za-z0-9_-]{3,40}")) || action !in listOf(OfferAction.PRODUCT, OfferAction.PRODUCTS))) -> "Discount requires a valid code and linked products"
        title.isBlank() -> "Enter a banner title"
        !(isHttps(imageUrl) || isPhotoData(imageUrl) || photoDocumentId(imageUrl) != null) -> "Choose a valid banner photo"
        startsAt < 0 || endsAt < 0 || (endsAt != 0L && endsAt <= startsAt) -> "Invalid offer dates"
        action == OfferAction.PRODUCT && (productIds.size != 1 || productIds.any { it.isBlank() }) -> "Select one product"
        action == OfferAction.PRODUCTS && (productIds.isEmpty() || productIds.any { it.isBlank() }) -> "Select products"
        action == OfferAction.CATEGORY && target.isBlank() -> "Select a category"
        action == OfferAction.EXTERNAL && !isHttps(target) -> "Enter an HTTPS product link"
        action == OfferAction.WHATSAPP && !target.matches(Regex("[0-9]{10,15}")) -> "Enter a valid WhatsApp number"
        else -> null
    }

    companion object {
        const val MAX_PHOTO_DATA_LENGTH = 450_000

        fun isPhotoData(value: String): Boolean =
            value.startsWith("data:image/jpeg;base64,") &&
                value.length > "data:image/jpeg;base64,".length &&
                value.length <= MAX_PHOTO_DATA_LENGTH

        fun photoDocumentId(value: String): String? =
            value.removePrefix("offer-image:").takeIf {
                value.startsWith("offer-image:") &&
                    it.matches(Regex("offer_image_[a-f0-9-]{36}"))
            }
    }

    private fun isHttps(value: String): Boolean = runCatching {
        val uri = java.net.URI(value)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)
}
