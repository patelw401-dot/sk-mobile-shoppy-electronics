package com.example.data.storage

import org.junit.Assert.*
import org.junit.Test

class CatalogueCachePolicyTest {
    @Test fun freshnessIsBounded() {
        val now = 100000000L
        assertTrue(CatalogueCachePolicy.isFresh(now, now))
        assertTrue(CatalogueCachePolicy.isFresh(now - CatalogueCachePolicy.FRESHNESS_MS + 1, now))
        assertFalse(CatalogueCachePolicy.isFresh(now - CatalogueCachePolicy.FRESHNESS_MS, now))
        assertFalse(CatalogueCachePolicy.isFresh(0, now))
        assertFalse(CatalogueCachePolicy.isFresh(now + 1, now))
    }
}
