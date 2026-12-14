package com.example

import com.example.ui.components.calculateCartRewardProgress
import org.junit.Assert.*
import org.junit.Test

class NewYearCartRewardProgressTest {
    private val thresholds = listOf(499, 999, 2027, 5027)

    @Test fun reportsNextMilestoneAndRemainingAmount() {
        val p = requireNotNull(calculateCartRewardProgress(1499, thresholds))
        assertEquals(2, p.reached)
        assertEquals(2027, p.nextThreshold)
        assertEquals(528L, p.remaining)
        assertEquals(1499f / 5027f, p.fraction, 0.0001f)
    }

    @Test fun exactBoundariesReachEachTier() {
        thresholds.forEachIndexed { i, amount ->
            val p = requireNotNull(calculateCartRewardProgress(amount.toLong(), thresholds))
            assertEquals(i + 1, p.reached)
            assertEquals(thresholds.getOrNull(i + 1), p.nextThreshold)
            assertEquals((thresholds.getOrNull(i + 1)?.toLong()?.minus(amount) ?: 0L), p.remaining)
        }
    }

    @Test fun emptyNegativeAndLargeCartsStayWithinBounds() {
        for (amount in listOf(0L, -10L)) {
            val p = requireNotNull(calculateCartRewardProgress(amount, thresholds))
            assertEquals(0, p.reached)
            assertEquals(499L, p.remaining)
            assertEquals(0f, p.fraction, 0f)
        }
        val large = requireNotNull(calculateCartRewardProgress(Long.MAX_VALUE, thresholds))
        assertEquals(4, large.reached)
        assertNull(large.nextThreshold)
        assertEquals(0L, large.remaining)
        assertEquals(1f, large.fraction, 0f)
    }

    @Test fun removingItemsRecalculatesProgress() {
        assertEquals(4, calculateCartRewardProgress(6000, thresholds)?.reached)
        assertEquals(1, calculateCartRewardProgress(800, thresholds)?.reached)
    }

    @Test fun invalidConfigurationsFailClosed() {
        for (invalid in listOf(emptyList(), listOf(499, 999, 2027), listOf(499, 499, 2027, 5027),
            listOf(0, 999, 2027, 5027), listOf(999, 499, 2027, 5027), listOf(499, 999, 2027, Int.MAX_VALUE))) {
            assertNull(calculateCartRewardProgress(1000, invalid))
        }
    }
}
