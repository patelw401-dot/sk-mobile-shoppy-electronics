package com.example

import com.example.ui.components.OfferPopupGate
import org.junit.Assert.*
import org.junit.Test

class OfferPopupGateTest {
    @Test fun sameOfferIsShownOnlyOnceEvenAfterReturningHome() {
        val session = OfferPopupGate()
        assertTrue(session.claim("offer-one"))
        assertFalse(session.claim("offer-one"))
        assertTrue(session.claim("offer-two"))
        assertFalse(session.claim("offer-one"))
    }

    @Test fun newSessionCanShowOfferAgain() {
        val first = OfferPopupGate()
        assertTrue(first.claim("offer-one"))
        assertFalse(first.claim("offer-one"))
        assertTrue(OfferPopupGate().claim("offer-one"))
        assertFalse(first.claim(""))
    }
}
