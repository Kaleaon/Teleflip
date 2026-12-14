package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoundedCacheTest {
    @Test
    fun `inserting past the cap evicts the least recently used entry`() {
        val cache = BoundedCache<Long, String>(3)
        cache[1L] = "a"
        cache[2L] = "b"
        cache[3L] = "c"
        cache[4L] = "d"
        assertEquals(3, cache.size())
        assertNull(cache[1L])
        assertEquals("d", cache[4L])
    }

    @Test
    fun `reading an entry protects it from eviction`() {
        val cache = BoundedCache<Long, String>(3)
        cache[1L] = "a"
        cache[2L] = "b"
        cache[3L] = "c"
        assertEquals("a", cache[1L])
        cache[4L] = "d"
        assertEquals("a", cache[1L])
        assertNull(cache[2L])
    }

    @Test
    fun `rewriting an existing key replaces without growing`() {
        val cache = BoundedCache<Long, String>(2)
        cache[1L] = "a"
        cache[2L] = "b"
        cache[1L] = "a2"
        assertEquals(2, cache.size())
        assertEquals("a2", cache[1L])
        cache[3L] = "c"
        assertNull(cache[2L])
    }

    @Test
    fun `clear empties the cache`() {
        val cache = BoundedCache<Long, String>(2)
        cache[1L] = "a"
        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache[1L])
    }

    @Test
    fun `remove and containsKey track entries`() {
        val cache = BoundedCache<Long, String>(2)
        cache[1L] = "a"
        org.junit.Assert.assertTrue(cache.containsKey(1L))
        assertEquals("a", cache.remove(1L))
        org.junit.Assert.assertFalse(cache.containsKey(1L))
        assertNull(cache.remove(1L))
        assertEquals(0, cache.size())
    }

    @Test
    fun `add reports first insert and refreshes existing keys`() {
        val cache = BoundedCache<Long, Boolean>(2)
        org.junit.Assert.assertTrue(cache.add(1L, true))
        org.junit.Assert.assertTrue(cache.add(2L, true))
        org.junit.Assert.assertFalse(cache.add(1L, true))
        cache.add(3L, true)
        org.junit.Assert.assertTrue(cache.containsKey(1L))
        org.junit.Assert.assertFalse(cache.containsKey(2L))
        assertEquals(2, cache.size())
    }

    @Test
    fun `replaceAll rewrites values without changing LRU order`() {
        val cache = BoundedCache<Long, String>(2)
        cache[1L] = "a"
        cache[2L] = "b"
        cache.replaceAll { key, value -> if (key == 1L) "a2" else value }
        assertEquals("a2", cache[1L])
        assertEquals("b", cache[2L])
        // Reading 1 above made it most-recent; insert past the cap
        // in a fresh cache to prove replaceAll alone keeps order.
        val ordered = BoundedCache<Long, String>(2)
        ordered[1L] = "a"
        ordered[2L] = "b"
        ordered.replaceAll { _, value -> value + "!" }
        ordered[3L] = "c"
        assertNull(ordered[1L])
        assertEquals("b!", ordered[2L])
        assertEquals("c", ordered[3L])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non-positive cap is rejected`() {
        BoundedCache<Long, String>(0)
    }

    @Test
    fun `bounded set add reports first insert and evicts least recently used`() {
        val set = BoundedSet<Long>(2)
        org.junit.Assert.assertTrue(set.add(1L))
        org.junit.Assert.assertTrue(set.add(2L))
        org.junit.Assert.assertFalse(set.add(1L))
        org.junit.Assert.assertTrue(set.add(3L))
        org.junit.Assert.assertTrue(1L in set)
        org.junit.Assert.assertFalse(2L in set)
        org.junit.Assert.assertTrue(3L in set)
        assertEquals(2, set.size())
    }

    @Test
    fun `bounded set clear empties all entries`() {
        val set = BoundedSet<Long>(2)
        set.add(1L)
        set.add(2L)
        set.clear()
        assertEquals(0, set.size())
        org.junit.Assert.assertFalse(1L in set)
        org.junit.Assert.assertTrue(set.add(1L))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `bounded set rejects non-positive cap`() {
        BoundedSet<Long>(0)
    }
}
