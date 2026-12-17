package com.example.admin.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test

class BackupCipherTest {
    private val password = "test-only-long-password".toCharArray()
    private val payload = """{"format":1,"documents":[]}""".toByteArray()

    private fun encrypted(): ByteArray = ByteArrayOutputStream().also { out ->
        BackupCipher.encrypt(out, password) { it.write(payload) }
    }.toByteArray()

    private fun rejects(block: () -> Unit) {
        var rejected = false
        try { block() } catch (_: Exception) { rejected = true }
        assertTrue("Expected rejection", rejected)
    }

    @Test fun roundTrip() {
        assertArrayEquals(payload, BackupCipher.decryptVerified(ByteArrayInputStream(encrypted()), password))
    }

    @Test fun wrongPasswordRejected() {
        val file = encrypted()
        rejects { BackupCipher.decryptVerified(ByteArrayInputStream(file), "incorrect-password".toCharArray()) }
    }

    @Test fun alteredCiphertextRejected() {
        val file = encrypted()
        file[file.lastIndex] = (file.last().toInt() xor 1).toByte()
        rejects { BackupCipher.decryptVerified(ByteArrayInputStream(file), password) }
    }

    @Test fun truncatedFileRejected() {
        val file = encrypted()
        rejects { BackupCipher.decryptVerified(ByteArrayInputStream(file.copyOf(file.size - 1)), password) }
    }

    @Test fun freshSaltAndIv() {
        assertFalse(encrypted().contentEquals(encrypted()))
    }

    @Test fun sizeLimitEnforced() {
        val file = encrypted()
        rejects { BackupCipher.decryptVerified(ByteArrayInputStream(file), password, 1) }
    }

    @Test fun protectedRecordsExcludedFromRecoveryPlan() {
        val plan = BackupRecoveryPlan.from(BackupSummary(7, 0L, mapOf("products" to 2, "categories" to 1, "orders" to 4)))
        assertEquals(3, plan.catalogRecords)
        assertEquals(4, plan.protectedRecords)
        assertEquals(7, plan.total)
    }

    @Test fun expenseRecordsAreProtectedFromCatalogRestore() {
        val plan = BackupRecoveryPlan.from(BackupSummary(5, 0L, mapOf("products" to 1, "shopExpenses" to 4)))
        assertEquals(1, plan.catalogRecords)
        assertEquals(4, plan.protectedRecords)
        assertEquals(5, plan.total)
    }

    @Test fun invalidCountsRejected() {
        rejects { BackupRecoveryPlan.from(BackupSummary(2, 0L, mapOf("products" to 3))) }
    }
}
