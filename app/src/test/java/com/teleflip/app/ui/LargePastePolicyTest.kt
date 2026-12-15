package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class LargePastePolicyTest {
    @Test
    fun testAtLimitIsNotTooLarge() {
        assertFalse(LargePastePolicy.isTooLarge("a".repeat(LargePastePolicy.MAX_TEXT_CHARS)))
    }

    @Test
    fun testOneOverLimitIsTooLarge() {
        assertTrue(LargePastePolicy.isTooLarge("a".repeat(LargePastePolicy.MAX_TEXT_CHARS + 1)))
    }

    @Test
    fun testEmptyAndShortAreNotTooLarge() {
        assertFalse(LargePastePolicy.isTooLarge(""))
        assertFalse(LargePastePolicy.isTooLarge("hello"))
    }

    @Test
    fun testFileNameIsTimestampedTxt() {
        // 2026-12-15T20:25:30Z
        val name = LargePastePolicy.fileName(1797366330000L, TimeZone.getTimeZone("UTC"))
        assertEquals("paste-20261215-202530.txt", name)
    }

    @Test
    fun testFileNameHonoursTimeZone() {
        val name = LargePastePolicy.fileName(1797366330000L, TimeZone.getTimeZone("America/Chicago"))
        assertEquals("paste-20261215-142530.txt", name)
    }
}
