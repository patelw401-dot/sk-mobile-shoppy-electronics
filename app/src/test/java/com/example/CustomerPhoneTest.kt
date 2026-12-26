package com.example

import com.example.auth.CustomerAuthService
import org.junit.Assert.*
import org.junit.Test

class CustomerPhoneTest {
    @Test fun indianNumbersUseE164() {
        for (value in listOf("9876543210", "+91 98765 43210", "09876543210")) {
            assertEquals("+919876543210", CustomerAuthService.sanitizeAndValidateIndianPhone(value))
        }
        for (value in listOf("", "1234567890", "987654321", "+449876543210")) {
            assertNull(CustomerAuthService.sanitizeAndValidateIndianPhone(value))
        }
    }
    @Test fun unavailableSmsOffersAlternativeLogin() {
        val message = CustomerAuthService.phoneError(Exception("not for display"))
        assertTrue(message.contains("Google"))
        assertFalse(message.contains("not for display"))
    }
}
