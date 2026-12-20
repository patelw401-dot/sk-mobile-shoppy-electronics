package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.components.formatInr
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class CodPriceReviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun priceChangeRequiresReviewAndShowsBothAmounts() {
        var reviews = 0
        compose.setContent { CodPriceReview(799, 999, false) { reviews++ } }
        compose.onNodeWithText("No order was placed.").assertIsDisplayed()
        compose.onNodeWithText("Previous total  " + formatInr(799)).assertIsDisplayed()
        compose.onNodeWithText("Updated total  " + formatInr(999)).assertIsDisplayed()
        assertEquals(0, reviews)
        compose.onNodeWithText("Review order").performClick()
        assertEquals(1, reviews)
    }
}
