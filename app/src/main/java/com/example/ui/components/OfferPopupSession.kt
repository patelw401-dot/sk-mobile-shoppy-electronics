package com.example.ui.components

/** Survives Home navigation, recomposition and Activity recreation until process restart. */
internal class OfferPopupGate {
    private val shown = mutableSetOf<String>()

    @Synchronized
    fun claim(offerId: String): Boolean = offerId.isNotBlank() && shown.add(offerId)
}

internal object OfferPopupSession {
    private val gate = OfferPopupGate()
    fun claim(offerId: String): Boolean = gate.claim(offerId)
}
