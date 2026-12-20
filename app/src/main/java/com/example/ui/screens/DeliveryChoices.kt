package com.example.ui.screens

internal fun deliveryChoices(home: Boolean, pickup: Boolean, shop: String, address: String) = buildList {
    if (home) {
        add("Standard Free Delivery in Udgir" to "Delivered to your doorstep within 4-6 hours (Free)")
        add("Express 2-Hour Delivery in Udgir" to "Priority dispatch from $shop (Free promo)")
    }
    if (pickup) add("Store Pickup at $shop" to "Collect directly from $address in 30 mins")
}

internal fun selectedDelivery(choices: List<Pair<String, String>>, selection: String) =
    choices.firstOrNull { it.first == selection }?.first.orEmpty()
