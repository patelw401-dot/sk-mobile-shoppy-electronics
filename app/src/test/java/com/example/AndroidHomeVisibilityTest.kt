package com.example

import com.example.data.firebase.AndroidHomeVisibility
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
}
