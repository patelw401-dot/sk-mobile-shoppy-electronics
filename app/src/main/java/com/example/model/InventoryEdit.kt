package com.example.model

/** Only intentional changes to inventory may replace current server stock. */
object InventoryEdit {
    fun resolve(current: Product, edited: Product, original: Product?): Product {
        require(current.id == edited.id && (original == null || original.id == edited.id))
        require(edited.stock >= 0)
        val stockChanged = original != null && original.stock != edited.stock
        val activeChanged = original != null && original.active != edited.active
        if (stockChanged) check(current.stock == original?.stock) {
            "Stock changed since you opened this product. Reopen and try again."
        }
        if (activeChanged) check(current.active == original?.active) {
            "Product availability changed. Reopen and try again."
        }
        val stock = if (stockChanged) edited.stock else current.stock
        val active = if (activeChanged) edited.active else current.active
        val available = active && stock > 0 && (stockChanged || activeChanged || current.inStock)
        return edited.copy(stock = stock, active = active, inStock = available,
            stockStatus = if (!active) "Inactive" else if (!available) "Out of Stock" else "In Stock ($stock units)")
    }
}
