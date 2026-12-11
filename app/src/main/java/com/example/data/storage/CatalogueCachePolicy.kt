package com.example.data.storage

object CatalogueCachePolicy {
    const val FRESHNESS_MS = 6 * 60 * 60 * 1000L
    const val RETRY_INTERVAL_MS = 60 * 1000L

    fun isFresh(syncedAt: Long, now: Long): Boolean =
        syncedAt > 0 && now >= syncedAt && now - syncedAt < FRESHNESS_MS
}
