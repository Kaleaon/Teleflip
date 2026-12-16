package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.browser.BrowserEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserStorageTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BrowserStorage.clearCache()
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        BrowserStorage.clearCache()
    }

    @Test
    fun testJavaScriptEnabledDefaultsTrue() {
        assertTrue(BrowserStorage.isJavaScriptEnabled(context))
    }

    @Test
    fun testJavaScriptEnabledRoundTrip() {
        BrowserStorage.setJavaScriptEnabled(context, false)
        BrowserStorage.clearCache()
        assertFalse(BrowserStorage.isJavaScriptEnabled(context))
        BrowserStorage.setJavaScriptEnabled(context, true)
        BrowserStorage.clearCache()
        assertTrue(BrowserStorage.isJavaScriptEnabled(context))
    }

    @Test
    fun testAdBlockEnabledDefaultsTrueAndPersistsAcrossCacheClear() {
        assertTrue(BrowserStorage.isAdBlockEnabled(context))
        BrowserStorage.setAdBlockEnabled(context, false)
        assertFalse(BrowserStorage.isAdBlockEnabled(context))
        BrowserStorage.clearCache()
        assertFalse(BrowserStorage.isAdBlockEnabled(context))
        BrowserStorage.setAdBlockEnabled(context, true)
        assertTrue(BrowserStorage.isAdBlockEnabled(context))
        BrowserStorage.clearCache()
        assertTrue(BrowserStorage.isAdBlockEnabled(context))
    }

    @Test
    fun testAdBlockEnabledUsesCacheUntilCleared() {
        assertTrue(BrowserStorage.isAdBlockEnabled(context))
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("pref_browser_ad_block_enabled", false).commit()
        // Cached value is returned without re-reading SharedPreferences.
        assertTrue(BrowserStorage.isAdBlockEnabled(context))
        BrowserStorage.clearCache()
        // After clearCache, the updated SharedPreferences value is observed.
        assertFalse(BrowserStorage.isAdBlockEnabled(context))
    }

    @Test
    fun testBookmarkRoundTrip() {
        BrowserStorage.addBookmark(context, BrowserEntry("example.com", "Example"))
        assertEquals(
            listOf(BrowserEntry("https://example.com", "Example")),
            BrowserStorage.getBookmarks(context),
        )
    }

    @Test
    fun testBookmarksPersistAcrossCacheClear() {
        BrowserStorage.addBookmark(context, BrowserEntry("https://example.com", "Example"))
        BrowserStorage.clearCache()
        assertEquals(
            listOf(BrowserEntry("https://example.com", "Example")),
            BrowserStorage.getBookmarks(context),
        )
    }

    @Test
    fun testBookmarkCacheReturnsSameInstance() {
        BrowserStorage.addBookmark(context, BrowserEntry("https://example.com", "Example"))
        val first = BrowserStorage.getBookmarks(context)
        val second = BrowserStorage.getBookmarks(context)
        assertSame(first, second)
    }

    @Test
    fun testRemoveBookmark() {
        BrowserStorage.addBookmark(context, BrowserEntry("https://example.com", "Example"))
        BrowserStorage.addBookmark(context, BrowserEntry("https://other.example", "Other"))
        BrowserStorage.removeBookmark(context, "example.com")
        assertEquals(
            listOf(BrowserEntry("https://other.example", "Other")),
            BrowserStorage.getBookmarks(context),
        )
    }

    @Test
    fun testIsBookmarkedMatchesNormalizedUrl() {
        BrowserStorage.addBookmark(context, BrowserEntry("https://example.com/", "Example"))
        assertTrue(BrowserStorage.isBookmarked(context, "example.com"))
        assertFalse(BrowserStorage.isBookmarked(context, "https://other.example"))
    }

    @Test
    fun testBookmarksCappedAtThirty() {
        for (i in 1..31) {
            BrowserStorage.addBookmark(context, BrowserEntry("https://example.com/$i", "Page $i"))
        }
        val bookmarks = BrowserStorage.getBookmarks(context)
        assertEquals(BrowserStorage.MAX_BOOKMARKS, bookmarks.size)
        assertEquals("https://example.com/31", bookmarks[0].url)
    }

    @Test
    fun testHistoryRoundTripAndRevisitMovesToFront() {
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/a", "A"))
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/b", "B"))
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/a", "A again"))
        assertEquals(
            listOf(
                BrowserEntry("https://example.com/a", "A again"),
                BrowserEntry("https://example.com/b", "B"),
            ),
            BrowserStorage.getHistory(context),
        )
    }

    @Test
    fun testHistorySkipsConsecutiveDuplicates() {
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com", "Example"))
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com", "Example"))
        assertEquals(
            listOf(BrowserEntry("https://example.com", "Example")),
            BrowserStorage.getHistory(context),
        )
    }

    @Test
    fun testRefreshHistoryTitleUpdatesHeadOnly() {
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/a", ""))
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/b", ""))
        BrowserStorage.refreshHistoryTitle(context, "https://example.com/b", "Bee")
        assertEquals(
            listOf(
                BrowserEntry("https://example.com/b", "Bee"),
                BrowserEntry("https://example.com/a", ""),
            ),
            BrowserStorage.getHistory(context),
        )
    }

    @Test
    fun testRefreshHistoryTitleIgnoresNonHeadUrl() {
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/a", ""))
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com/b", ""))
        BrowserStorage.refreshHistoryTitle(context, "https://example.com/a", "Ay")
        assertEquals(
            listOf(
                BrowserEntry("https://example.com/b", ""),
                BrowserEntry("https://example.com/a", ""),
            ),
            BrowserStorage.getHistory(context),
        )
    }

    @Test
    fun testClearHistory() {
        BrowserStorage.addHistory(context, BrowserEntry("https://example.com", "Example"))
        BrowserStorage.clearHistory(context)
        assertTrue(BrowserStorage.getHistory(context).isEmpty())
    }

    @Test
    fun testCorruptJsonReturnsEmptyListWithoutCrashing() {
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("pref_browser_bookmarks", "not json{{{").commit()
        prefs.edit().putString("pref_browser_history", "").commit()
        BrowserStorage.clearCache()
        assertTrue(BrowserStorage.getBookmarks(context).isEmpty())
        assertTrue(BrowserStorage.getHistory(context).isEmpty())
    }

    @Test
    fun testBlankUrlEntriesAreSkippedOnRead() {
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putString(
                "pref_browser_bookmarks",
                "[{\"url\": \"\", \"title\": \"Blank\"}, {\"url\": \"https://example.com\", \"title\": \"Kept\"}]",
            ).commit()
        BrowserStorage.clearCache()
        assertEquals(
            listOf(BrowserEntry("https://example.com", "Kept")),
            BrowserStorage.getBookmarks(context),
        )
    }
}
