package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserEntriesTest {
    @Test
    fun testUpsertInsertsAtFront() {
        val result = BrowserEntries.upsert(emptyList(), BrowserEntry("example.com", "Example"), 30)
        assertEquals(listOf(BrowserEntry("https://example.com", "Example")), result)
    }

    @Test
    fun testUpsertDedupesByNormalizedUrlAndMovesToFront() {
        val entries =
            listOf(
                BrowserEntry("https://example.com/a", "A"),
                BrowserEntry("https://example.com", "Old title"),
                BrowserEntry("https://example.com/b", "B"),
            )
        val result = BrowserEntries.upsert(entries, BrowserEntry("example.com", "New title"), 30)
        assertEquals(
            listOf(
                BrowserEntry("https://example.com", "New title"),
                BrowserEntry("https://example.com/a", "A"),
                BrowserEntry("https://example.com/b", "B"),
            ),
            result,
        )
    }

    @Test
    fun testUpsertTreatsBareHostAndSlashedUrlAsSameEntry() {
        val entries = listOf(BrowserEntry("https://example.com/", "Slashed"))
        val result = BrowserEntries.upsert(entries, BrowserEntry("example.com", "Bare"), 30)
        assertEquals(listOf(BrowserEntry("https://example.com", "Bare")), result)
    }

    @Test
    fun testTrailingSlashIgnoredOnlyOnBareHost() {
        // The root slash is no path: with a query or fragment
        // after it, the slashed and unslashed spellings are
        // still the same entry.
        val rootQuery = listOf(BrowserEntry("https://example.com/?q=1", "Query"))
        assertTrue(BrowserEntries.contains(rootQuery, "https://example.com?q=1"))
        val rootFragment = listOf(BrowserEntry("https://example.com/#frag", "Fragment"))
        assertTrue(BrowserEntries.contains(rootFragment, "https://example.com#frag"))
        // A slash ending a real path is part of that path:
        // /page/ and /page can be different pages, so neither
        // dedupes, contains, or removes the other.
        val page = listOf(BrowserEntry("https://example.com/page", "Page"))
        assertFalse(BrowserEntries.contains(page, "https://example.com/page/"))
        assertEquals(
            2,
            BrowserEntries.upsert(page, BrowserEntry("https://example.com/page/", "Slashed"), 30).size,
        )
        assertEquals(page, BrowserEntries.remove(page, "https://example.com/page/"))
        // A slash inside a query is content, not the root path.
        val querySlash = listOf(BrowserEntry("https://example.com?q=/?a", "Query slash"))
        assertFalse(BrowserEntries.contains(querySlash, "https://example.com?q=?a"))
    }

    @Test
    fun testUpsertEnforcesCap() {
        val entries =
            (1..3).map { BrowserEntry("https://example.com/$it", "Page $it") }
        val result = BrowserEntries.upsert(entries, BrowserEntry("https://example.com/new", "New"), 3)
        assertEquals(3, result.size)
        assertEquals("https://example.com/new", result[0].url)
        assertEquals("https://example.com/1", result[1].url)
        assertEquals("https://example.com/2", result[2].url)
    }

    @Test
    fun testUpsertIgnoresBlankUrl() {
        val entries = listOf(BrowserEntry("https://example.com", "Kept"))
        assertEquals(entries, BrowserEntries.upsert(entries, BrowserEntry("   ", "Blank"), 30))
    }

    @Test
    fun testRemoveByNormalizedUrl() {
        val entries =
            listOf(
                BrowserEntry("https://example.com/a", "A"),
                BrowserEntry("https://example.com", "Root"),
            )
        assertEquals(
            listOf(BrowserEntry("https://example.com/a", "A")),
            BrowserEntries.remove(entries, "example.com/"),
        )
    }

    @Test
    fun testRemoveMissingUrlIsNoOp() {
        val entries = listOf(BrowserEntry("https://example.com", "Root"))
        assertEquals(entries, BrowserEntries.remove(entries, "https://other.example"))
    }

    @Test
    fun testContainsMatchesNormalizedUrl() {
        val entries = listOf(BrowserEntry("https://example.com/", "Root"))
        assertTrue(BrowserEntries.contains(entries, "example.com"))
        assertFalse(BrowserEntries.contains(entries, "https://other.example"))
        assertFalse(BrowserEntries.contains(entries, "   "))
    }

    @Test
    fun testUpdateTitleRefreshesOnlyMatchingEntryAndKeepsOrder() {
        val entries =
            listOf(
                BrowserEntry("https://example.com/a", "A"),
                BrowserEntry("https://example.com", "Old"),
                BrowserEntry("https://example.com/b", "B"),
            )
        val result = BrowserEntries.updateTitle(entries, "example.com/", "New")
        assertEquals(
            listOf(
                BrowserEntry("https://example.com/a", "A"),
                BrowserEntry("https://example.com", "New"),
                BrowserEntry("https://example.com/b", "B"),
            ),
            result,
        )
    }

    @Test
    fun testUpdateTitleMissingUrlIsNoOp() {
        val entries = listOf(BrowserEntry("https://example.com", "Root"))
        assertEquals(entries, BrowserEntries.updateTitle(entries, "https://other.example", "New"))
    }
}
