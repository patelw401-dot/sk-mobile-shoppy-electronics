package com.example.model

import java.net.URI

private val inlineHeader = Regex("data:image/[\\w.+-]+;base64", RegexOption.IGNORE_CASE)
private val inlinePayload = Regex("[A-Za-z0-9+/]+={0,2}")

// A legacy order can contain a full inline photo or one sliced to 2,000 characters.
// Detect the old truncation boundary and invalid base64 shape without decoding on the UI thread.
fun usableOrderPhoto(raw: String?): String {
    val src = raw.orEmpty().trim()
    if (src.startsWith("data:", ignoreCase = true)) {
        val comma = src.indexOf(',')
        if (comma < 0 || src.length == 2000 || !inlineHeader.matches(src.substring(0, comma))) return ""
        val payload = src.substring(comma + 1)
        return if (payload.length % 4 == 0 && inlinePayload.matches(payload)) src else ""
    }
    return try {
        val uri = URI(src)
        if ((uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null) src else ""
    } catch (_: Exception) { "" }
}

fun findOrderCatalogProduct(id: String, name: String, products: List<Product>): Product? {
    val key = id.trim()
    if (key.isNotEmpty() && key != "PROD-GEN") return products.find { it.id == key }
    val label = name.trim()
    if (label.isEmpty()) return null
    return products.singleOrNull { it.name.trim().equals(label, ignoreCase = true) }
}

fun orderProductPhoto(product: Product?): String =
    usableOrderPhoto(product?.imageUrl).ifBlank { usableOrderPhoto(product?.images?.firstOrNull()) }
