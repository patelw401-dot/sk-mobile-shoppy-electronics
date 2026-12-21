package com.example.data.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CataloguePagesTest {
    @Test fun coverAndLegacyGallery() {
        assertEquals(listOf("a","b"), gallery(" a ",listOf("a","b","b","")))
        assertEquals(listOf("a","b"), gallery("a",listOf("b")))
        assertEquals(listOf("b"), gallery("",listOf("b")))
    }

    @Test fun pagesAndEmptyTail() = runBlocking {
        for (count in listOf(0,1,39,40,41,80,125)) {
            val calls = mutableListOf<String?>()
            val rows = readCataloguePages<Int>(40) { cursor, limit ->
                calls.add(cursor)
                val start = cursor?.toInt() ?: 0
                (start + 1..minOf(count,start + limit)).map { it.toString() to it }
            }
            assertEquals((1..count).toList(), rows)
            assertEquals(1 + count / 40, calls.size)
        }
    }

    @Test(expected = IllegalStateException::class)
    fun interruptedSyncDoesNotReturnPartialData() {
        runBlocking { readCataloguePages<Int>(1) { cursor, _ ->
            if (cursor != null) error("offline")
            listOf("a" to 1)
        } }
    }

    @Test(expected = IllegalStateException::class)
    fun duplicatePageFails() {
        runBlocking { readCataloguePages<Int>(1) { _, _ -> listOf("a" to 1) } }
    }
}
