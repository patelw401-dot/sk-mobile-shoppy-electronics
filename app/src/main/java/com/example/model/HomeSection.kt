package com.example.model

enum class HomeSection(val title: String, val subtitle: String) {
    DEALS("Today's Deals", "Current discounts on available products"),
    BEST_SELLERS("Best Sellers", "Popular products from our shop"),
    NEW_ARRIVALS("New Arrivals", "Recently added products"),
    UNDER_499("Under ₹499", "Budget-friendly picks"),
    UNDER_999("Under ₹999", "More value for your money"),
    RECENTLY_VIEWED("Recently Viewed", "Products you opened in this session"),
    CUSTOM("Custom section", "Selected by our shop");

    fun select(products: List<Product>, recentIds: List<String>, bestSellerIds: List<String>): List<Product> {
        val visible = products.filter { it.active && it.category !in listOf(ProductCategory.MOBILE_PHONES, ProductCategory.OLD_PHONES, ProductCategory.REPAIR_SERVICES) }.distinctBy { it.id }
        val available = visible.filter { it.inStock && it.stock > 0 && it.price > 0 }
        val byId = visible.associateBy { it.id }
        val availableById = available.associateBy { it.id }
        return when (this) {
            DEALS -> available.filter { it.originalPrice > it.price }.sortedByDescending { it.discountPercent }
            BEST_SELLERS -> if (bestSellerIds.isNotEmpty()) bestSellerIds.distinct().mapNotNull { availableById[it] }
                else available.filter { it.isBestSeller || it.highlightBadge.equals("Best Seller", true) }.sortedByDescending { it.reviewCount }
            NEW_ARRIVALS -> available.sortedWith(compareByDescending<Product> { it.createdAt }.thenByDescending { it.releaseOrder })
            UNDER_499 -> available.filter { it.price < 499 }.sortedBy { it.price }
            UNDER_999 -> available.filter { it.price < 999 }.sortedBy { it.price }
            RECENTLY_VIEWED -> recentIds.distinct().mapNotNull { byId[it] }
            CUSTOM -> emptyList()
        }
    }
}

const val MAX_HOME_SELECTION = 100
const val MAX_CUSTOM_HOME_SECTIONS = 10

data class HomeProductSelection(val productId: String, val startsAt: Long = 0L, val endsAt: Long = 0L) {
    fun isVisible(now: Long) = (startsAt == 0L || now >= startsAt) && (endsAt == 0L || now < endsAt)
    fun isValid() = productId.isNotBlank() && startsAt >= 0 && endsAt >= 0 &&
        (endsAt == 0L || startsAt == 0L || endsAt > startsAt)
}

data class HomeSectionSetting(
    val section: HomeSection,
    val enabled: Boolean = true,
    val limit: Int = 6,
    val customId: String = "",
    val customTitle: String = "",
    val manual: Boolean = false,
    val selected: List<HomeProductSelection> = emptyList(),
    val endsAt: Long = 0L
) {
    val id: String get() = if (section == HomeSection.CUSTOM) customId else section.name
    val title: String get() = if (section == HomeSection.CUSTOM) customTitle else section.title
    val subtitle: String get() = if (isManual) "Handpicked by our shop" else section.subtitle
    val canChoose: Boolean get() = section != HomeSection.RECENTLY_VIEWED
    val isManual: Boolean get() = section == HomeSection.CUSTOM || (canChoose && manual)

    fun accepts(product: Product): Boolean = product.active &&
        product.category !in listOf(ProductCategory.MOBILE_PHONES, ProductCategory.OLD_PHONES, ProductCategory.REPAIR_SERVICES) &&
        product.price > 0 && when (section) {
            HomeSection.UNDER_499 -> product.price < 499
            HomeSection.UNDER_999 -> product.price < 999
            else -> true
        }

    fun select(products: List<Product>, recentIds: List<String>, bestSellerIds: List<String>, now: Long): List<Product> {
        if (!enabled || (endsAt > 0L && now >= endsAt)) return emptyList()
        if (!isManual) return section.select(products, recentIds, bestSellerIds)
        val available = products.filter { accepts(it) && it.inStock && it.stock > 0 }.associateBy { it.id }
        return selected.asSequence().filter { it.isValid() && it.isVisible(now) }
            .distinctBy { it.productId }.mapNotNull { available[it.productId] }.toList()
    }
}

fun defaultHomeSections() = HomeSection.values().filter { it != HomeSection.CUSTOM }.map { HomeSectionSetting(it) }

data class HomeSectionConfig(
    val sections: List<HomeSectionSetting> = defaultHomeSections(),
    val bestSellerIds: List<String> = emptyList()
)
