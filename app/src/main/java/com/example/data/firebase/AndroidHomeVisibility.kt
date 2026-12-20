package com.example.data.firebase

internal enum class HomePhoneTile { NEW_MOBILE, EXCHANGE, SELLING }

data class AndroidHomeVisibility(
    val newMobile: Boolean = true,
    val exchange: Boolean = true,
    val selling: Boolean = true
) {
    fun toFields(): Map<String, Boolean> = mapOf("newMobile" to newMobile, "exchange" to exchange, "selling" to selling)
    companion object {
        fun decode(data: Map<String, Any?>?): AndroidHomeVisibility = AndroidHomeVisibility(
            data?.get("newMobile") as? Boolean ?: true,
            data?.get("exchange") as? Boolean ?: true,
            data?.get("selling") as? Boolean ?: true
        )
    }
}

// No cards until the server confirms the switches. A confirmed missing document
// still uses the original defaults from decode(null).
internal fun AndroidHomeVisibility?.visiblePhoneTiles(): List<HomePhoneTile> {
    val flags = this ?: return emptyList()
    return buildList {
        if (flags.newMobile) add(HomePhoneTile.NEW_MOBILE)
        if (flags.exchange) add(HomePhoneTile.EXCHANGE)
        if (flags.selling) add(HomePhoneTile.SELLING)
    }
}
