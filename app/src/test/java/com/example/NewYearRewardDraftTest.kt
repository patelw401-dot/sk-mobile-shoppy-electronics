package com.example

import com.example.admin.ui.RewardDraftTier
import com.example.admin.ui.rewardDraftError
import org.junit.Assert.*
import org.junit.Test

class NewYearRewardDraftTest {
    private val tiers = listOf(
        RewardDraftTier("Gift", "499"),
        RewardDraftTier("Add-on", "999"),
        RewardDraftTier("Accessories", "2027"),
        RewardDraftTier("Premium", "5027")
    )
    @Test fun incompleteInactiveDraftIsAllowed() {
        assertNull(rewardDraftError(100, 200, tiers, emptyMap(), false))
    }
    @Test fun plannedCampaignRequiresEveryProductAndLimit() {
        assertNotNull(rewardDraftError(100, 200, tiers, emptyMap(), true))
    }
    @Test fun rejectsInvalidDatesAndThresholds() {
        assertNotNull(rewardDraftError(200, 100, tiers, emptyMap(), false))
        assertNotNull(rewardDraftError(100, 200, tiers.map { it.copy(minimum = "499") }, emptyMap(), false))
    }
    @Test fun rejectsCombinedAllocationAboveAvailableStock() {
        val selected = tiers.map { it.copy(productId = "p", stockLimit = "2") }
        assertNotNull(rewardDraftError(100, 200, selected, mapOf("p" to 7), true))
        assertNull(rewardDraftError(100, 200, selected, mapOf("p" to 8), true))
    }
    @Test fun rejectsUnavailableProductAndInvalidStock() {
        val selected = tiers.map { it.copy(productId = "p", stockLimit = "1") }
        assertNotNull(rewardDraftError(100, 200, selected, emptyMap(), true))
        assertNotNull(rewardDraftError(100, 200, selected.map { it.copy(stockLimit = "0") }, mapOf("p" to 10), true))
    }
}
