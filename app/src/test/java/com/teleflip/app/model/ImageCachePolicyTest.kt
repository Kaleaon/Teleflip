package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCachePolicyTest {
    @Test
    fun `SC3218 48 MiB heap gets a 4 MiB memory cache, not Coil's 12 MiB default`() {
        assertEquals(4L * 1024 * 1024, ImageCachePolicy.memoryCacheBytes(48L * 1024 * 1024))
    }

    @Test
    fun `tiny heap still gets the 1 MiB floor`() {
        assertEquals(ImageCachePolicy.MIN_MEMORY_CACHE_BYTES, ImageCachePolicy.memoryCacheBytes(6L * 1024 * 1024))
        assertEquals(ImageCachePolicy.MIN_MEMORY_CACHE_BYTES, ImageCachePolicy.memoryCacheBytes(0L))
    }

    @Test
    fun `big heap is capped at 6 MiB`() {
        assertEquals(ImageCachePolicy.MAX_MEMORY_CACHE_BYTES, ImageCachePolicy.memoryCacheBytes(512L * 1024 * 1024))
    }

    @Test
    fun `disk cache is a flat 32 MiB`() {
        assertEquals(32L * 1024 * 1024, ImageCachePolicy.DISK_CACHE_BYTES)
    }

    @Test
    fun `trim clears at RUNNING_LOW and worse, not below`() {
        assertFalse(ImageCachePolicy.shouldClearOnTrim(5))
        assertTrue(ImageCachePolicy.shouldClearOnTrim(10))
        assertTrue(ImageCachePolicy.shouldClearOnTrim(15))
        assertTrue(ImageCachePolicy.shouldClearOnTrim(80))
    }
}
