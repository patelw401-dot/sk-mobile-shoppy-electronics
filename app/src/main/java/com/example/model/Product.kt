package com.example.model

enum class ProductCategory(val displayName: String, val iconName: String) {
    ALL("All Items", "all"),
    MOBILE_PHONES("Mobile Phones", "phone"),
    OLD_PHONES("Old Phones", "old_phone"),
    CHARGERS("Chargers", "charger"),
    DATA_CABLES("Data Cables", "cable"),
    HEADPHONES("Headphones", "headphones"),
    BLUETOOTH("Bluetooth", "bluetooth"),
    ACCESSORIES("Accessories", "accessories"),
    REPAIR_SERVICES("Mobile Repair", "repair");

    val slug: String
        get() = when (this) {
            MOBILE_PHONES -> "smartphones"
            OLD_PHONES -> "old-phones"
            CHARGERS -> "chargers"
            DATA_CABLES -> "data-cables"
            HEADPHONES -> "audio"
            BLUETOOTH -> "bluetooth"
            ACCESSORIES -> "accessories"
            REPAIR_SERVICES -> "repair"
            ALL -> "all"
        }

    companion object {
        // Only explicit legacy aliases are equivalent. Custom slugs stay distinct.
        fun canonicalSlug(slug: String?): String {
            val normalized = slug.orEmpty().trim().lowercase(java.util.Locale.ROOT)
                .replace('_', '-').replace(Regex("\\s+"), "-")
            return when (normalized) {
                "mobile-phones", "mobile-phone", "smartphone", "phones" -> "smartphones"
                "old-phone", "pre-owned" -> "old-phones"
                "charger" -> "chargers"
                "cables", "data-cable" -> "data-cables"
                "headphones" -> "audio"
                "repair-services", "mobile-repair" -> "repair"
                else -> normalized
            }
        }

        fun fromSlug(slug: String?): ProductCategory {
            return when (canonicalSlug(slug)) {
                "all" -> ALL
                "smartphones" -> MOBILE_PHONES
                "old-phones" -> OLD_PHONES
                "chargers" -> CHARGERS
                "data-cables" -> DATA_CABLES
                "audio" -> HEADPHONES
                "bluetooth" -> BLUETOOTH
                "repair" -> REPAIR_SERVICES
                else -> ACCESSORIES
            }
        }
    }
}

data class Product(
    val id: String,
    val name: String,
    val brand: String,
    val category: ProductCategory,
    val categorySlug: String = category.name.lowercase().replace("_", "-"),
    val price: Int,
    val originalPrice: Int,
    val rating: Float,
    val reviewCount: Int,
    val description: String,
    val specifications: Map<String, String>,
    val inStock: Boolean = true,
    val stockStatus: String = "In Stock", // "In Stock", "Only 3 left", "Available"
    val isFeatured: Boolean = false,
    val isBestSeller: Boolean = false,
    val isPreOwned: Boolean = false,
    val conditionGrade: String? = null,
    val batteryHealth: String? = null,
    val warranty: String = "1 Year Brand Warranty",
    val hasWarranty: Boolean = false,
    val warrantyDuration: String = "",
    val warrantyDescription: String = "",
    val hasReturnPolicy: Boolean = true,
    val returnTitle: String = "7-Day Return",
    val returnDescription: String = "Hassle-free replacement at Udgir counter",
    val deliveryInfo: String = "Free Delivery in Udgir (Same Day)",
    val highlightBadge: String? = null,
    val releaseOrder: Int = 100, // Higher number = newer
    val stock: Int = 12,
    val sku: String = "SKM-${id.uppercase()}",
    val imageUrl: String = "",
    val images: List<String> = emptyList(),
    val spinImages: List<String> = emptyList(),
    val featured: Boolean = isFeatured,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val showOriginalBadge: Boolean = false
) {
    val primaryImage: String
        get() = if (imageUrl.isNotBlank()) imageUrl else (images.firstOrNull() ?: "")

    val discount: Int
        get() = if (originalPrice > price) (((originalPrice - price).toDouble() / originalPrice) * 100).toInt() else 0

    val discountPercent: Int
        get() = discount

    val savingsAmount: Int
        get() = originalPrice - price

    fun categoryMatches(targetSlug: String): Boolean {
        val target = ProductCategory.canonicalSlug(targetSlug)
        if (target == "all") return true
        if (target.isBlank()) return false
        val assigned = ProductCategory.canonicalSlug(categorySlug)
        return assigned.isNotBlank() && assigned == target

    }
}

data class CartItem(
    val product: Product,
    val quantity: Int = 1,
    val selectedColor: String = "Default"
)

data class RepairService(
    val id: String,
    val title: String,
    val estimatedStartingPrice: Int,
    val priceText: String = "",
    val turnaroundTime: String,
    val warrantyDays: Int = 0,
    val description: String = "",
    val iconType: String = "repair"
) {
    val effectivePriceInput: String
        get() = priceText.trim().ifBlank { estimatedStartingPrice.toString() }

    val formattedPriceDisplay: String
        get() {
            val raw = priceText.trim()
            if (raw.isEmpty()) {
                val formatted = java.text.NumberFormat.getNumberInstance(java.util.Locale("en", "IN")).format(estimatedStartingPrice)
                return "From ₹$formatted"
            }
            if (raw.all { it.isDigit() }) {
                val num = raw.toIntOrNull()
                if (num != null) {
                    val formatted = java.text.NumberFormat.getNumberInstance(java.util.Locale("en", "IN")).format(num)
                    return "From ₹$formatted"
                }
            }
            return raw
        }

    companion object {
        fun extractNumericFallback(rawText: String, fallback: Int = 0): Int {
            val cleaned = rawText.replace(",", "").trim()
            val match = Regex("\\d+").find(cleaned)
            return match?.value?.toIntOrNull()?.coerceAtLeast(0) ?: fallback.coerceAtLeast(0)
        }
    }
}

data class RepairBooking(
    val bookingId: String,
    val customerName: String,
    val mobileNumber: String,
    val brand: String,
    val model: String,
    val problem: String,
    val pickupRequired: Boolean,
    val address: String,
    val preferredDate: String,
    val additionalDetails: String = "",
    val status: String = "Submitted Successfully",
    val estimatedCost: String = "",
    val bookingTimestamp: Long = System.currentTimeMillis(),
    val customerUid: String = ""
) {
    val id: String get() = bookingId
    val customerId: String get() = if (customerUid.isNotBlank()) customerUid else "CUST-${customerName.hashCode().let { if (it < 0) -it else it }}"
    val phone: String get() = mobileNumber
    val repairStatus: String get() = status
    val notes: String get() = additionalDetails
    val createdAt: Long get() = bookingTimestamp
}

data class SellRequest(
    val requestId: String,
    val customerName: String,
    val mobileNumber: String,
    val brand: String,
    val model: String,
    val storage: String,
    val condition: String,
    val expectedPrice: String,
    val address: String,
    val estimatedQuoteMin: Int,
    val estimatedQuoteMax: Int,
    val status: String = "Valuation Generated",
    val timestamp: Long = System.currentTimeMillis(),
    val customerUid: String = ""
) {
    val id: String get() = requestId
    val customerId: String get() = if (customerUid.isNotBlank()) customerUid else "CUST-${customerName.hashCode().let { if (it < 0) -it else it }}"
    val phone: String get() = mobileNumber
    val offeredPrice: String get() = "₹${(estimatedQuoteMin + estimatedQuoteMax) / 2}"
    val requestType: String get() = "SELL"
    val createdAt: Long get() = timestamp
}

data class CustomerReview(
    val id: String,
    val customerName: String,
    val location: String,
    val rating: Int,
    val date: String,
    val comment: String,
    val verifiedPurchase: Boolean = true,
    val serviceOrProduct: String
)

data class ShopOrder(
    val orderId: String,
    val items: List<CartItem>,
    val subtotal: Int,
    val discount: Int,
    val deliveryFee: Int,
    val totalAmount: Int,
    val customerName: String,
    val mobileNumber: String,
    val address: String,
    val city: String = "Udgir",
    val state: String = "Maharashtra",
    val pinCode: String = "413517",
    val deliveryOption: String,
    val paymentMethod: String,
    val orderDate: String,
    val status: String = "Order Confirmed",
    val customerUid: String = "",
    val paymentGatewayRef: String = "",
    val transactionStatus: String = "",
    val bankSettlementStatus: String = "Unsettled",
    val idempotencyKey: String = "",
    val statusHistory: List<OrderStatusHistoryEntry> = emptyList(),
    val lastUpdated: Long = System.currentTimeMillis(),
    val cancellationReason: String? = null,
    val trackingNumber: String? = null,
    val estimatedDeliveryDate: String? = null,
    val couponCode: String = "",
    val offerExpectedTotal: Int? = null,
    val offerCampaignId: String = "",
    val recordedCreatedAt: Long? = null,
    val paymentCollectedAt: Long? = null,
    val paymentCollectedBy: String = ""
) {
    val id: String get() = orderId
    val customerId: String get() = if (customerUid.isNotBlank()) customerUid else "CUST-${customerName.hashCode().let { if (it < 0) -it else it }}"
    val phone: String get() = mobileNumber
    val deliveryMethod: String get() = deliveryOption
    val paymentStatus: String get() = transactionStatus.ifBlank { if (isCancelled) "Cancelled" else "Pending" }
    val orderStatus: String get() = status
    val deliveryCharge: Int get() = deliveryFee
    val total: Int get() = totalAmount
    val createdAt: Long get() = System.currentTimeMillis()
    val trackingStage: OrderTrackingStage get() = OrderTrackingStage.fromStatus(status)
    val isCancelled: Boolean get() = trackingStage == OrderTrackingStage.CANCELLED
    val isDelivered: Boolean get() = trackingStage == OrderTrackingStage.DELIVERED
    val requiresManualReturn: Boolean get() = trackingStage == OrderTrackingStage.OUT_FOR_DELIVERY &&
        ((paymentGatewayRef.isNotBlank() && !paymentGatewayRef.startsWith("COD-")) ||
            paymentMethod.contains("Razorpay", ignoreCase = true) ||
            orderId.startsWith("RZP-") || orderId.startsWith("TEST-RZP-"))
    val canCustomerCancel: Boolean get() = !isCancelled && !isDelivered && !requiresManualReturn

    // The detail screen may still hold the snapshot from when the customer tapped the row.
    fun refreshedFrom(orders: List<ShopOrder>): ShopOrder =
        orders.firstOrNull { it.orderId == orderId && it.customerUid == customerUid &&
            it.lastUpdated >= lastUpdated } ?: this
}
