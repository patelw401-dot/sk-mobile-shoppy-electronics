package com.example

import com.example.model.OfferAction
import com.example.model.OfferBanner
import org.junit.Assert.*
import org.junit.Test

class OfferBannerTest {
    private val banner = OfferBanner(id = "test", title = "Offer", imageUrl = "https://example.com/banner.png", active = true, startsAt = 100, endsAt = 200)

    @Test fun scheduleIncludesStartAndExcludesEnd() {
        assertFalse(banner.isVisible(99))
        assertTrue(banner.isVisible(100))
        assertTrue(banner.isVisible(199))
        assertFalse(banner.isVisible(200))
        assertFalse(banner.copy(active = false).isVisible(150))
    }

    @Test fun productLinksRequireSelectedProduct() {
        assertNotNull(banner.copy(action = OfferAction.PRODUCT).validationError())
        assertNull(banner.copy(action = OfferAction.PRODUCT, productIds = listOf("p1")).validationError())
        assertNotNull(banner.copy(action = OfferAction.PRODUCT, productIds = listOf("p1", "p2")).validationError())
    }

    @Test fun externalLinksRequireHttps() {
        assertNotNull(banner.copy(action = OfferAction.EXTERNAL, target = "javascript:alert(1)").validationError())
        assertNull(banner.copy(action = OfferAction.EXTERNAL, target = "https://example.com/product").validationError())
        assertNotNull(banner.copy(endsAt = 99).validationError())
    }
}
