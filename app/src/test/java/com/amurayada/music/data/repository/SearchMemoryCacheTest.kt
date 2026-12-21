package com.amurayada.music.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMemoryCacheTest {

    @Test
    fun `put and get return cached value within ttl`() {
        var now = 1_000L
        val cache = SearchMemoryCache<String>(ttlMs = 60_000L, maxSize = 10, clock = { now })
        cache.put("rock", "results_rock")
        assertEquals("results_rock", cache.get("rock"))
        assertNull(cache.get("missing"))
    }

    @Test
    fun `entry expires after ttl elapses`() {
        var now = 1_000L
        val cache = SearchMemoryCache<String>(ttlMs = 500L, maxSize = 10, clock = { now })
        cache.put("temp", "value")
        now = 1_499L
        assertEquals("value", cache.get("temp"))
        now = 1_500L
        assertNull(cache.get("temp"))
    }

    @Test
    fun `evicts oldest entry by timestamp when exceeding maxSize`() {
        var now = 100L
        val cache = SearchMemoryCache<Int>(ttlMs = 60_000L, maxSize = 2, clock = { now })
        cache.put("first", 1)
        now = 200L
        cache.put("second", 2)
        now = 300L
        cache.put("third", 3)

        assertNull(cache.get("first"))
        assertEquals(2, cache.get("second"))
        assertEquals(3, cache.get("third"))
    }

    @Test
    fun `clear removes all entries`() {
        val cache = SearchMemoryCache<String>(ttlMs = 60_000L, maxSize = 5)
        cache.put("a", "1")
        cache.put("b", "2")
        cache.clear()
        assertNull(cache.get("a"))
        assertNull(cache.get("b"))
    }
}
