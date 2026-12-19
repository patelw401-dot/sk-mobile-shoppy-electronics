package com.example.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.model.HomeSection
import com.example.model.HomeSectionSetting
import com.example.model.Product
import com.example.model.ProductCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class HomeProductGridTest {
    @get:Rule val compose = createComposeRule()

    private val products = (1..10).map { n ->
        Product(id = "p$n", name = "Product $n", brand = "SK", category = ProductCategory.CHARGERS,
            price = n * 90, originalPrice = 999, rating = 4f, reviewCount = 0,
            description = "", specifications = emptyMap(), stock = 2)
    }
    private val budget = HomeSectionSetting(HomeSection.UNDER_499) to products.take(5)
    private val value = HomeSectionSetting(HomeSection.UNDER_999) to products

    @Test fun overlappingRangesFillEightSlotsWithoutRepeatingOrInventingItems() {
        assertEquals(products.take(8), homeGridProducts(listOf(budget, value)))
        assertEquals(products.take(8), homeGridProducts(listOf(value)))
        assertEquals(products.take(5), homeGridProducts(listOf(budget, budget)))
        assertTrue(homeGridProducts(emptyList()).isEmpty())
    }

    @Test fun fullGridFitsAboveNavigationAndActionsUseTheTappedProduct() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HomeFeed(
                sections = listOf(budget, value),
                onOpen = { actions.add("open " + it.id) },
                onCart = { actions.add("cart " + it.id) },
                onBuy = { actions.add("buy " + it.id) },
                onSeeAll = { actions.add("all " + it?.second?.size) },
                modifier = Modifier.size(360.dp, 510.dp)
            ) { item { Spacer(Modifier.height(400.dp)) } }
        }

        val viewport = compose.onNodeWithTag("home_screen_list").fetchSemanticsNode().boundsInRoot
        val cards = (1..8).map { n ->
            compose.onNodeWithTag("home_product_p$n").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        assertEquals(2, cards.map { it.left }.distinct().size)
        assertEquals(4, cards.map { it.top }.distinct().size)
        for ((left, right) in cards.chunked(2)) {
            assertEquals(left.top, right.top, 0f)
            assertTrue(left.right < right.left)
            assertEquals(cards.first().height, right.height, 1f)
            assertTrue(right.bottom <= viewport.bottom)
        }
        compose.onNodeWithTag("home_product_p9").assertDoesNotExist()
        compose.onNodeWithTag("home_product_p8").performClick()
        compose.onNodeWithTag("home_cart_p8").assertIsDisplayed().performClick()
        compose.onNodeWithTag("home_buy_p8").assertIsDisplayed().performClick()
        compose.onNodeWithText("Under ₹499").performClick()
        compose.onNodeWithTag("home_product_p5").assertIsDisplayed()
        compose.onNodeWithTag("home_product_p6").assertDoesNotExist()
        compose.onNodeWithText("See All").performClick()
        compose.onNodeWithText("All").performClick()
        compose.onNodeWithTag("home_product_p8").assertIsDisplayed()
        assertEquals(listOf("open p8", "cart p8", "buy p8", "all 5"), actions)
    }
}
