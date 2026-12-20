package com.example.ui.screens

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.data.firebase.AndroidHomeVisibility
import com.example.data.firebase.visiblePhoneTiles
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class HomePhoneTilesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun confirmedChangesUpdateTheRowAndRemoveItWhenAllOff() {
        val flags = mutableStateOf<AndroidHomeVisibility?>(null)
        compose.setContent {
            val tiles = flags.value.visiblePhoneTiles()
            LazyColumn { phoneServiceRow(tiles) }
        }
        val row = compose.onNodeWithTag("home_phone_coming_soon")
        row.assertDoesNotExist()
        compose.runOnIdle { flags.value = AndroidHomeVisibility() }
        row.assertIsDisplayed()
        compose.onAllNodesWithText("Coming Soon").assertCountEquals(3)
        compose.runOnIdle { flags.value = AndroidHomeVisibility(false, true, false) }
        compose.onNodeWithText("New Mobile").assertDoesNotExist()
        compose.onNodeWithText("Old Mobile Exchange").assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText("Old Mobile Selling").assertDoesNotExist()
        compose.onAllNodesWithText("Coming Soon").assertCountEquals(1)
        compose.runOnIdle { flags.value = AndroidHomeVisibility(false, false, false) }
        row.assertDoesNotExist()
    }
}
