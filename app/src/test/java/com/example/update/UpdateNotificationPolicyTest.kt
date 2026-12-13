package com.example.update

import org.junit.Assert.*
import org.junit.Test

class UpdateNotificationPolicyTest {
    @Test fun promptHiddenDuringDownloadAndAfterCompletionForSameVersion() {
        assertTrue(showUpdatePrompt(10, false, UpdateTransferState()))
        assertFalse(showUpdatePrompt(10, true, UpdateTransferState()))
        assertFalse(showUpdatePrompt(10, false, UpdateTransferState(10, true)))
        assertFalse(showUpdatePrompt(11, false, UpdateTransferState(10, true)))
        assertFalse(showUpdatePrompt(10, false, UpdateTransferState(10, false)))
        assertTrue(showUpdatePrompt(11, false, UpdateTransferState(10, false)))
    }

    @Test fun progressPercentHandlesUnknownSizeAndBounds() {
        assertNull(UpdateDownloadProgress(100, null).fraction)
        assertNull(UpdateDownloadProgress(100, 0).fraction)
        assertEquals(0.5f, UpdateDownloadProgress(50, 100).fraction!!, 0.001f)
        assertEquals(1f, UpdateDownloadProgress(200, 100).fraction!!, 0.001f)
        assertTrue(UpdateDownloadProgress(100, 100, verifying = true).verifying)
    }
}
