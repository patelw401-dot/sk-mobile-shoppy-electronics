package com.example

import com.example.admin.ui.SpinDraftPrize
import com.example.admin.ui.SpinDraftWheel
import com.example.admin.ui.spinDraftError
import org.junit.Assert.*
import org.junit.Test

class NewYearSpinDraftTest {
    @Test fun emptyDraftIsAllowed() {
        assertNull(spinDraftError(List(4) { SpinDraftWheel() }, emptyMap()))
    }
    @Test fun repeatedProductInOneWheelIsRejected() {
        val wheel = SpinDraftWheel(List(7) { SpinDraftPrize("p", "1") })
        assertNotNull(spinDraftError(List(4) { wheel }, mapOf("p" to 100)))
    }
    @Test fun stockLimitsAcrossWheelsAreCombined() {
        val wheel = SpinDraftWheel(List(7) { SpinDraftPrize("p$it", "2") })
        assertNull(spinDraftError(List(4) { wheel }, (0..6).associate { "p$it" to 8 }))
        assertNotNull(spinDraftError(List(4) { wheel }, (0..6).associate { "p$it" to 7 }))
    }
    @Test fun rejectsMalformedWheel() {
        assertNotNull(spinDraftError(listOf(SpinDraftWheel()), emptyMap()))
    }
}
