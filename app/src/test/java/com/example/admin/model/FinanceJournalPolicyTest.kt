package com.example.admin.model

import org.junit.Assert.*
import org.junit.Test

class FinanceJournalPolicyTest {
    @Test fun validatesReferenceAndAmountsAndDoesNotDoubleCountDeposits() {
        val expenses = FinanceEntry("EXPENSE","bill1","Rent",20000L,0L)
        val repair = FinanceEntry("REPAIR","booking1","Full repair",100000L,30000L)
        val settlement = FinanceEntry("SETTLEMENT","sett1","Bank statement verified",95000L,5000L)
        assertFalse(expenses.copy(amountPaise = -1L).valid())
        assertFalse(expenses.copy(costPaise = 1L).valid())
        assertFalse(repair.copy(reference = "../bad").valid())
        val t = FinanceTotals.from(listOf(expenses,repair,settlement))
        assertEquals(20000L,t.expenses)
        assertEquals(100000L,t.repairReceipts)
        assertEquals(30000L,t.repairCosts)
        assertEquals(95000L,t.bankDeposits)
        assertEquals(5000L,t.gatewayFees)
        assertEquals(145000L,t.recordedMargin(100000L))
        assertTrue(runCatching { FinanceTotals.from(listOf(expenses,expenses)) }.isFailure)
    }
}
