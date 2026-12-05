package com.example

import com.example.model.*
import org.junit.Assert.*
import org.junit.Test

class HomeSectionCodecTest {
    @Test fun manualIdsAndOrderSurviveFirestoreRoundTrip() {
        val base = HomeSectionConfig()
        val edited = base.copy(sections = base.sections.map {
            if (it.section == HomeSection.DEALS || it.section == HomeSection.BEST_SELLERS)
                it.copy(manual = true, selected = listOf(HomeProductSelection("second"), HomeProductSelection("first", 10, 20)))
            else it
        })
        val decoded = HomeSectionCodec.decode(HomeSectionCodec.encode(edited))
        assertEquals(edited, decoded)
        val products = listOf("first", "second", "automatic").map { id ->
            Product(id = id, name = id, brand = "Test", category = ProductCategory.CHARGERS,
                price = 100, originalPrice = 200, rating = 4f, reviewCount = 0, description = "",
                specifications = emptyMap(), isBestSeller = true)
        }
        for (kind in listOf(HomeSection.DEALS, HomeSection.BEST_SELLERS)) {
            val setting = decoded.sections.first { it.section == kind }
            assertEquals(listOf("second", "first"), setting.select(products, emptyList(), listOf("automatic"), 15).map { it.id })
            assertTrue(setting.copy(selected = emptyList()).select(products, emptyList(), listOf("automatic"), 15).isEmpty())
        }
    }

    @Test fun legacyManualFieldAndExplicitAutomaticModeDecodeCorrectly() {
        val legacy = mapOf("sections" to listOf(mapOf("id" to "DEALS", "manual" to true,
            "selected" to listOf(mapOf("productId" to "chosen")))))
        assertTrue(HomeSectionCodec.decode(legacy).sections.first { it.section == HomeSection.DEALS }.isManual)
        val switched = mapOf("sections" to listOf(mapOf("id" to "DEALS", "manual" to true, "mode" to "AUTOMATIC")))
        assertFalse(HomeSectionCodec.decode(switched).sections.first { it.section == HomeSection.DEALS }.isManual)
    }
}
