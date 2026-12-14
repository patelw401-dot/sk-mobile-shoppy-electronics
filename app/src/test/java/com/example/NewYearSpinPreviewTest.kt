package com.example

import com.example.ui.components.spinPreviewTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NewYearSpinPreviewTest {
    @Test fun eachSegmentStopsAtPointer() {
        for (index in 0..6) {
            val rotation = spinPreviewTarget(index)
            assertTrue(rotation >= 1800f)
            val midpoint = -90f + (index + 0.5f) * (360f / 7f)
            val normalized = ((midpoint + rotation) % 360f + 360f) % 360f
            assertEquals(270f, normalized, 0.001f)
        }
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSegment() {
        spinPreviewTarget(7)
    }
}
