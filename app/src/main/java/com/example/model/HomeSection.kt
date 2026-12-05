package com.example.model

enum class HomeSection(val title: String, val subtitle: String) {
    DEALS("Today's Deals", "Current discounts on available products"),
    BEST_SELLERS("Best Sellers", "Popular products from our shop"),
    NEW_ARRIVALS("New Arrivals", "Recently added products"),
    UNDER_499("Under ₹499", "Budget-friendly picks"),
    UNDER_999("Under ₹999", "More value for your money"),
    RECENTLY_VIEWED("Recently Viewed", "Products you opened in this session");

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
        }
    }
}

data class HomeSectionSetting(val section: HomeSection, val enabled: Boolean = true, val limit: Int = 6)

data class HomeSectionConfig(
    val sections: List<HomeSectionSetting> = HomeSection.values().map { HomeSectionSetting(it) },
    val bestSellerIds: List<String> = emptyList()
)
