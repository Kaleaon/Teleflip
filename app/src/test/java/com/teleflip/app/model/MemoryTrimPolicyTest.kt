package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryTrimPolicyTest {
    @Test
    fun `shouldClearHeavyCaches returns false below level 10 and true at 10 or above`() {
        assertFalse(MemoryTrimPolicy.shouldClearHeavyCaches(0))
        assertFalse(MemoryTrimPolicy.shouldClearHeavyCaches(5))
        assertFalse(MemoryTrimPolicy.shouldClearHeavyCaches(9))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(10))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(15))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(20))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(40))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(60))
        assertTrue(MemoryTrimPolicy.shouldClearHeavyCaches(80))
    }

    @Test
    fun `shouldClearLookupCaches returns false below level 15 and true at 15 or above`() {
        assertFalse(MemoryTrimPolicy.shouldClearLookupCaches(0))
        assertFalse(MemoryTrimPolicy.shouldClearLookupCaches(5))
        assertFalse(MemoryTrimPolicy.shouldClearLookupCaches(10))
        assertFalse(MemoryTrimPolicy.shouldClearLookupCaches(14))
        assertTrue(MemoryTrimPolicy.shouldClearLookupCaches(15))
        assertTrue(MemoryTrimPolicy.shouldClearLookupCaches(20))
        assertTrue(MemoryTrimPolicy.shouldClearLookupCaches(40))
        assertTrue(MemoryTrimPolicy.shouldClearLookupCaches(60))
        assertTrue(MemoryTrimPolicy.shouldClearLookupCaches(80))
    }
}
