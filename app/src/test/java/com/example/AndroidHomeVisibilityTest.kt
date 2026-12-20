package com.example

import com.example.data.firebase.AndroidHomeVisibility
import com.example.data.firebase.HomePhoneTile
import com.example.data.firebase.visiblePhoneTiles
import org.junit.Assert.*
import org.junit.Test

class AndroidHomeVisibilityTest {
    @Test fun missingSettingsKeepAllComingSoonTilesVisible() {
        val value = AndroidHomeVisibility.decode(null)
        assertTrue(value.newMobile)
        assertTrue(value.exchange)
        assertTrue(value.selling)
    }

    @Test fun settingsRoundTripWithoutGrantingTransactionAccess() {
        val value = AndroidHomeVisibility(false, true, false)
        assertEquals(value, AndroidHomeVisibility.decode(value.toFields()))
        assertEquals(setOf("newMobile", "exchange", "selling"), value.toFields().keys)
    }

    @Test fun malformedFieldsKeepDefaultVisibility() {
        val value = AndroidHomeVisibility.decode(mapOf("newMobile" to "false", "exchange" to false))
        assertTrue(value.newMobile)
        assertFalse(value.exchange)
        assertTrue(value.selling)
    }

    @Test fun unconfirmedSettingsDoNotFlashDisabledTiles() {
        assertTrue(null.visiblePhoneTiles().isEmpty())
        assertEquals(HomePhoneTile.values().toList(), AndroidHomeVisibility.decode(null).visiblePhoneTiles())
    }

    @Test fun eachSwitchControlsOnlyItsOwnTile() {
        val tiles = listOf(HomePhoneTile.NEW_MOBILE, HomePhoneTile.EXCHANGE, HomePhoneTile.SELLING)
        for (mask in 0..7) {
            val flags = AndroidHomeVisibility.decode(mapOf(
                "newMobile" to (mask and 1 != 0),
                "exchange" to (mask and 2 != 0),
                "selling" to (mask and 4 != 0)
            ))
            assertEquals(tiles.filterIndexed { index, _ -> mask and (1 shl index) != 0 }, flags.visiblePhoneTiles())
        }
    }
}
