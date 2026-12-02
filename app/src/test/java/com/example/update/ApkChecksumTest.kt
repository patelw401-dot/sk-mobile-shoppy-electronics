package com.example.update

import java.security.MessageDigest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkChecksumTest {
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    private val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun validContentAccepted() {
        assertTrue(AppUpdateChecker.checksumMatches(expected, hash("abc".toByteArray())))
    }

    @Test fun modifiedContentRejected() {
        assertFalse(AppUpdateChecker.checksumMatches(expected, hash("abd".toByteArray())))
    }

    @Test fun truncatedAndEmptyContentRejected() {
        assertFalse(AppUpdateChecker.checksumMatches(expected, hash("ab".toByteArray())))
        assertFalse(AppUpdateChecker.checksumMatches(expected, hash(byteArrayOf())))
    }

    @Test fun incorrectChecksumRejected() {
        assertFalse(AppUpdateChecker.checksumMatches("0".repeat(64), hash("abc".toByteArray())))
    }

    @Test fun malformedChecksumsRejected() {
        for (value in listOf("", "a".repeat(63), "a".repeat(65), "g".repeat(64), expected + " ")) {
            assertFalse(AppUpdateChecker.checksumMatches(value, hash("abc".toByteArray())))
        }
    }
}
