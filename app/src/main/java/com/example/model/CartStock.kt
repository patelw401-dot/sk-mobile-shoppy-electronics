package com.example.model

// Both the order API and checkout verification accept at most 99 units per product.
internal fun Product?.cartLimit(): Int {
    if (this == null || !active || !inStock || price <= 0 ||
        category == ProductCategory.MOBILE_PHONES || category == ProductCategory.OLD_PHONES) return 0
    return stock.coerceIn(0, 99)
}

internal data class StockStatus(val quantity: Long, val limit: Int, val validRows: Boolean) {
    val canIncrease get() = validRows && quantity < limit
    val problem: String? get() = when {
        !validRows -> "Invalid quantity. Remove this item and add it again."
        limit == 0 -> "Unavailable. Remove this item or refresh stock."
        quantity > limit -> "Reduce quantity to $limit or less."
        else -> null
    }
    val limitMessage get() = problem ?: "Maximum $limit units per order for this product."
}

internal data class CartEdit(val items: List<CartItem>, val error: String? = null)

internal class CartStock(private val cart: List<CartItem>, catalogue: List<Product>) {
    private val products = catalogue.associateBy { it.id }
    private val rows = cart.groupBy { it.product.id }

    fun status(id: String): StockStatus {
        val items = rows[id].orEmpty()
        return StockStatus(items.sumOf { it.quantity.toLong() }, products[id].cartLimit(),
            items.all { it.quantity > 0 })
    }

    val canCheckout get() = cart.isNotEmpty() && rows.keys.all { status(it).problem == null }

    // The catalogue is authoritative even if a product detail screen or saved cart is stale.
    fun add(id: String, units: Int, buy: Boolean): CartEdit {
        if (units !in 1..99) return CartEdit(cart, "Choose a quantity from 1 to 99.")
        val current = status(id)
        if (current.problem != null) return CartEdit(cart, current.limitMessage)
        if (buy && rows.keys.any { it != id && status(it).problem != null }) {
            return CartEdit(cart, "Review unavailable items and quantities in your cart.")
        }
        if (buy && current.quantity > 0) return CartEdit(cart)
        if (current.quantity + units > current.limit) return CartEdit(cart, current.limitMessage)
        val index = cart.indexOfFirst { it.product.id == id }
        if (index < 0) return CartEdit(cart + CartItem(products.getValue(id), units))
        return replace(index, cart[index].quantity + units)
    }

    fun adjust(id: String, delta: Int): CartEdit {
        val index = cart.indexOfFirst { it.product.id == id }
        if (index < 0 || delta == 0) return CartEdit(cart)
        if (delta > 0) return add(id, delta, buy = false)
        // Always allow a reduction, including after stock dropped to zero.
        val next = cart[index].quantity.toLong() + delta
        return replace(index, next.coerceAtLeast(0).toInt())
    }

    private fun replace(index: Int, quantity: Int): CartEdit {
        val changed = cart.toMutableList()
        if (quantity == 0) changed.removeAt(index)
        else changed[index] = cart[index].copy(quantity = quantity)
        return CartEdit(changed)
    }
}
