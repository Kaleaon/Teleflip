package com.teleflip.app.storage

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.browser.BrowserEntry
import com.teleflip.app.browser.BrowserSearchEngine
import com.teleflip.app.browser.BrowserTextEncoding
import com.teleflip.app.browser.BrowserUserAgent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class BrowserStorageTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BrowserStorage.resetWarmExecutorForTest()
        BrowserStorage.clearCache()
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        BrowserStorage.clearCache()
    }

    @After
    fun tearDown() {
        BrowserStorage.resetWarmExecutorForTest()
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

    @Test
    fun testAllScalarGettersUseSnapshotWithoutLockOrSharedPreferencesAfterFirstRead() {
        val prefsLookupCount = AtomicInteger(0)
        val commitCount = AtomicInteger(0)
        val trackingContext = trackingPrefsContext(context, prefsLookupCount, commitCount)

        // First read populates snapshot, bookmarks, and history caches.
        BrowserStorage.isJavaScriptEnabled(trackingContext)
        BrowserStorage.getBookmarks(trackingContext)
        BrowserStorage.getHistory(trackingContext)
        prefsLookupCount.set(0)

        // Hold BrowserStorage's monitor on the current thread while reading every getter on another thread.
        val readFinished = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        synchronized(BrowserStorage) {
            val reader =
                Thread {
                    try {
                        readAll44ScalarSettings(trackingContext)
                        BrowserStorage.getBookmarks(trackingContext)
                        BrowserStorage.getHistory(trackingContext)
                        BrowserStorage.isBookmarked(trackingContext, "https://example.com")
                    } catch (t: Throwable) {
                        failure.set(t)
                    } finally {
                        readFinished.countDown()
                    }
                }
            reader.start()
            assertTrue(
                "All 44 scalar getters and cached list readers must be lock-free after initial load",
                readFinished.await(2, TimeUnit.SECONDS),
            )
        }
        failure.get()?.let { throw it }
        assertEquals(
            "Cached reads must not re-query SharedPreferences after snapshot load",
            0,
            prefsLookupCount.get(),
        )
    }

    @Test
    fun testClearCacheReloadsSnapshotFromSharedPreferences() {
        assertEquals(100, BrowserStorage.getTextZoom(context))
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserStorage.getSearchEngine(context))
        assertNull(BrowserStorage.getHomepage(context))

        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        prefs
            .edit()
            .putInt("pref_browser_text_zoom", 150)
            .putString("pref_browser_search_engine", BrowserSearchEngine.GOOGLE.id)
            .putString("pref_browser_homepage", "https://example.com")
            .commit()

        // Snapshot still holds prior values until clearCache().
        assertEquals(100, BrowserStorage.getTextZoom(context))
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserStorage.getSearchEngine(context))
        assertNull(BrowserStorage.getHomepage(context))

        BrowserStorage.clearCache()

        assertEquals(150, BrowserStorage.getTextZoom(context))
        assertEquals(BrowserSearchEngine.GOOGLE, BrowserStorage.getSearchEngine(context))
        assertEquals("https://example.com", BrowserStorage.getHomepage(context))
    }

    @Test
    fun testSetUserAgentChoiceUpdatesBothUserAgentAndDesktopModeInSnapshotAndPrefs() {
        // Warm snapshot first so updates must keep snapshot in sync.
        assertEquals(BrowserUserAgent.DEFAULT, BrowserStorage.getUserAgentChoice(context))
        assertFalse(BrowserStorage.isDesktopModeEnabled(context))

        BrowserStorage.setUserAgentChoice(context, BrowserUserAgent.DESKTOP)
        assertEquals(BrowserUserAgent.DESKTOP, BrowserStorage.getUserAgentChoice(context))
        assertTrue(BrowserStorage.isDesktopModeEnabled(context))

        BrowserStorage.clearCache()
        assertEquals(BrowserUserAgent.DESKTOP, BrowserStorage.getUserAgentChoice(context))
        assertTrue(BrowserStorage.isDesktopModeEnabled(context))

        BrowserStorage.setUserAgentChoice(context, BrowserUserAgent.DEFAULT)
        assertEquals(BrowserUserAgent.DEFAULT, BrowserStorage.getUserAgentChoice(context))
        assertFalse(BrowserStorage.isDesktopModeEnabled(context))

        BrowserStorage.clearCache()
        assertEquals(BrowserUserAgent.DEFAULT, BrowserStorage.getUserAgentChoice(context))
        assertFalse(BrowserStorage.isDesktopModeEnabled(context))
    }

    @Test
    fun testSanitizedSettersUpdateSnapshotWithSanitizedValues() {
        // Load snapshot first.
        BrowserStorage.getTextZoom(context)

        BrowserStorage.setTextZoom(context, 9999)
        val cachedZoom = BrowserStorage.getTextZoom(context)
        BrowserStorage.setHomepage(context, "javascript:alert(1)")
        val cachedHomepage = BrowserStorage.getHomepage(context)
        BrowserStorage.setTextEncoding(context, BrowserTextEncoding.ISO_8859_1)
        val cachedEncoding = BrowserStorage.getTextEncoding(context)

        BrowserStorage.clearCache()
        assertEquals(BrowserStorage.getTextZoom(context), cachedZoom)
        assertEquals(BrowserStorage.getHomepage(context), cachedHomepage)
        assertEquals(BrowserStorage.getTextEncoding(context), cachedEncoding)
    }

    @Test
    fun testFlushWithoutWritesSkipsCommitAndReturnsTrue() {
        val prefsLookupCount = AtomicInteger(0)
        val commitCount = AtomicInteger(0)
        val trackingContext = trackingPrefsContext(context, prefsLookupCount, commitCount)

        assertFalse(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(0, commitCount.get())
        assertFalse(BrowserStorage.hasPendingWrites())
    }

    @Test
    fun testFlushAfterSettingBookmarkOrHistoryWriteCommitsOnceAndResetsDirty() {
        val prefsLookupCount = AtomicInteger(0)
        val commitCount = AtomicInteger(0)
        val trackingContext = trackingPrefsContext(context, prefsLookupCount, commitCount)

        // Setting write
        BrowserStorage.setJavaScriptEnabled(trackingContext, false)
        assertTrue(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(1, commitCount.get())
        assertFalse(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(1, commitCount.get())

        // Bookmark write
        BrowserStorage.addBookmark(trackingContext, BrowserEntry("https://example.com", "Example"))
        assertTrue(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(2, commitCount.get())
        assertFalse(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(2, commitCount.get())

        // History write
        BrowserStorage.addHistory(trackingContext, BrowserEntry("https://example.com/page", "Page"))
        assertTrue(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(3, commitCount.get())
        assertFalse(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(3, commitCount.get())

        // clearCache resets dirty flag
        BrowserStorage.clearHistory(trackingContext)
        assertTrue(BrowserStorage.hasPendingWrites())
        BrowserStorage.clearCache()
        assertFalse(BrowserStorage.hasPendingWrites())
        assertTrue(BrowserStorage.flush(trackingContext))
        assertEquals(3, commitCount.get())
    }

    @Test
    fun testWarmCacheAsyncLoadsSnapshotAndListsOffCallingThread() {
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-browser-warm") }
        val warmDone = CountDownLatch(1)
        val warmThread = AtomicReference<String?>()
        val callingThread = Thread.currentThread().name
        val prefsLookupCount = AtomicInteger(0)
        val commitCount = AtomicInteger(0)
        val trackingContext = trackingPrefsContext(context, prefsLookupCount, commitCount)

        BrowserStorage.warmExecutor =
            Executor { runnable ->
                executor.execute {
                    warmThread.set(Thread.currentThread().name)
                    runnable.run()
                    warmDone.countDown()
                }
            }

        try {
            BrowserStorage.warmCacheAsync(trackingContext)
            assertTrue("warmCacheAsync should complete on background thread", warmDone.await(5, TimeUnit.SECONDS))
            assertNotEquals(callingThread, warmThread.get())

            prefsLookupCount.set(0)
            readAll44ScalarSettings(trackingContext)
            BrowserStorage.getBookmarks(trackingContext)
            BrowserStorage.getHistory(trackingContext)
            assertEquals("Warmed reads must not re-query SharedPreferences", 0, prefsLookupCount.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun benchmarkSetupWebViewAndShowBrowserMenuReadsConfirmZeroLocksAndLowerLatency() {
        val prefs = context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE)
        val baselineLock = Any()
        val iterations = 2_000

        // Warm JIT and snapshot cache.
        BrowserStorage.isJavaScriptEnabled(context)
        BrowserStorage.getBookmarks(context)
        repeat(200) {
            runBaselineSetupWebViewAndMenuReads(prefs, baselineLock)
            runCachedSetupWebViewAndMenuReads(context)
        }

        // Best of several interleaved rounds: a single timed round on a
        // shared CI runner measures scheduler noise as much as the reads
        // (CI #1615 failed this assertion with no related change), while
        // the minimum round approximates each path's uncontended cost.
        val rounds = 5
        val baselineLocks = AtomicInteger(0)
        val cachedReadsCount = AtomicInteger(0)
        val cachedPrefsLookups = AtomicInteger(0)
        val trackingContext = trackingPrefsContext(context, cachedPrefsLookups, AtomicInteger(0))
        var beforeNanos = Long.MAX_VALUE
        var afterNanos = Long.MAX_VALUE
        repeat(rounds) {
            // BEFORE: 39 setupWebView() + 41 showBrowserMenu() synchronized SharedPreferences reads.
            val beforeStart = System.nanoTime()
            repeat(iterations) {
                baselineLocks.addAndGet(runBaselineSetupWebViewAndMenuReads(prefs, baselineLock))
            }
            beforeNanos = minOf(beforeNanos, System.nanoTime() - beforeStart)

            // AFTER: 39 setupWebView() + 41 showBrowserMenu() lock-free snapshot reads.
            val afterDone = CountDownLatch(1)
            var roundAfterNanos = 0L
            synchronized(BrowserStorage) {
                val worker =
                    Thread {
                        val start = System.nanoTime()
                        repeat(iterations) {
                            cachedReadsCount.addAndGet(runCachedSetupWebViewAndMenuReads(trackingContext))
                        }
                        roundAfterNanos = System.nanoTime() - start
                        afterDone.countDown()
                    }
                worker.start()
                assertTrue(
                    "Cached setupWebView + showBrowserMenu reads must complete with zero BrowserStorage monitor acquisitions",
                    afterDone.await(5, TimeUnit.SECONDS),
                )
            }
            afterNanos = minOf(afterNanos, roundAfterNanos)
        }

        assertEquals(iterations * 80 * rounds, baselineLocks.get())
        assertEquals(iterations * 80 * rounds, cachedReadsCount.get())
        assertEquals("Zero SharedPreferences lookups after warm-up", 0, cachedPrefsLookups.get())
        assertTrue(
            "Expected cached snapshot reads (${afterNanos}ns) to be faster than synchronized SharedPreferences reads (${beforeNanos}ns)",
            afterNanos < beforeNanos,
        )
    }

    private fun readAll44ScalarSettings(ctx: Context) {
        BrowserStorage.getTextZoom(ctx)
        BrowserStorage.isJavaScriptEnabled(ctx)
        BrowserStorage.getSearchEngine(ctx)
        BrowserStorage.isDesktopModeEnabled(ctx)
        BrowserStorage.getUserAgentChoice(ctx)
        BrowserStorage.isImagesEnabled(ctx)
        BrowserStorage.isAdBlockEnabled(ctx)
        BrowserStorage.isNightModeEnabled(ctx)
        BrowserStorage.isKeepScreenOnEnabled(ctx)
        BrowserStorage.isCookiesEnabled(ctx)
        BrowserStorage.isThirdPartyCookiesEnabled(ctx)
        BrowserStorage.isDomStorageEnabled(ctx)
        BrowserStorage.isMediaAutoplayEnabled(ctx)
        BrowserStorage.isSafeBrowsingEnabled(ctx)
        BrowserStorage.isMixedContentEnabled(ctx)
        BrowserStorage.isOfflineModeEnabled(ctx)
        BrowserStorage.isPopupsEnabled(ctx)
        BrowserStorage.isContentAccessEnabled(ctx)
        BrowserStorage.getTextEncoding(ctx)
        BrowserStorage.getMinFontSize(ctx)
        BrowserStorage.getDefaultFontSize(ctx)
        BrowserStorage.getFixedFontSize(ctx)
        BrowserStorage.getMinLogicalFontSize(ctx)
        BrowserStorage.getStandardFontFamily(ctx)
        BrowserStorage.getFixedFontFamily(ctx)
        BrowserStorage.getSerifFontFamily(ctx)
        BrowserStorage.getSansSerifFontFamily(ctx)
        BrowserStorage.getCursiveFontFamily(ctx)
        BrowserStorage.getFantasyFontFamily(ctx)
        BrowserStorage.getLayoutAlgorithm(ctx)
        BrowserStorage.isOffscreenPreRasterEnabled(ctx)
        BrowserStorage.isScrollBarsEnabled(ctx)
        BrowserStorage.isEdgeGlowEnabled(ctx)
        BrowserStorage.getScrollBarStyle(ctx)
        BrowserStorage.getScrollBarSide(ctx)
        BrowserStorage.isScrollBarFadingEnabled(ctx)
        BrowserStorage.scrollBarFadeDelayMs(ctx)
        BrowserStorage.scrollBarFadeDurationMs(ctx)
        BrowserStorage.scrollBarSizeDp(ctx)
        BrowserStorage.cacheMode(ctx)
        BrowserStorage.isFitPageWidthEnabled(ctx)
        BrowserStorage.isSoftwareRenderingEnabled(ctx)
        BrowserStorage.pageBackgroundColour(ctx)
        BrowserStorage.getHomepage(ctx)
    }

    private fun runBaselineSetupWebViewAndMenuReads(
        prefs: SharedPreferences,
        lock: Any,
    ): Int {
        var locks = 0
        // 39 setupWebView() + 41 showBrowserMenu() = 80 synchronized SharedPreferences reads.
        repeat(80) { i ->
            synchronized(lock) {
                locks++
                prefs.getBoolean("pref_browser_javascript_enabled", i % 2 == 0)
            }
        }
        return locks
    }

    private fun runCachedSetupWebViewAndMenuReads(ctx: Context): Int {
        // 39 setupWebView() reads + 41 showBrowserMenu() reads = 80 reads.
        var reads = 0
        // 39 setupWebView reads
        BrowserStorage.isJavaScriptEnabled(ctx)
        BrowserStorage.getTextZoom(ctx)
        BrowserStorage.getUserAgentChoice(ctx)
        BrowserStorage.isImagesEnabled(ctx)
        BrowserStorage.isAdBlockEnabled(ctx)
        BrowserStorage.isNightModeEnabled(ctx)
        BrowserStorage.isKeepScreenOnEnabled(ctx)
        BrowserStorage.isCookiesEnabled(ctx)
        BrowserStorage.isThirdPartyCookiesEnabled(ctx)
        BrowserStorage.isDomStorageEnabled(ctx)
        BrowserStorage.isMediaAutoplayEnabled(ctx)
        BrowserStorage.isSafeBrowsingEnabled(ctx)
        BrowserStorage.isMixedContentEnabled(ctx)
        BrowserStorage.isOfflineModeEnabled(ctx)
        BrowserStorage.isPopupsEnabled(ctx)
        BrowserStorage.isContentAccessEnabled(ctx)
        BrowserStorage.getTextEncoding(ctx)
        BrowserStorage.getMinFontSize(ctx)
        BrowserStorage.getDefaultFontSize(ctx)
        BrowserStorage.getFixedFontSize(ctx)
        BrowserStorage.getMinLogicalFontSize(ctx)
        BrowserStorage.getStandardFontFamily(ctx)
        BrowserStorage.getFixedFontFamily(ctx)
        BrowserStorage.getSerifFontFamily(ctx)
        BrowserStorage.getSansSerifFontFamily(ctx)
        BrowserStorage.getCursiveFontFamily(ctx)
        BrowserStorage.getFantasyFontFamily(ctx)
        BrowserStorage.getLayoutAlgorithm(ctx)
        BrowserStorage.isOffscreenPreRasterEnabled(ctx)
        BrowserStorage.isScrollBarsEnabled(ctx)
        BrowserStorage.isEdgeGlowEnabled(ctx)
        BrowserStorage.getScrollBarStyle(ctx)
        BrowserStorage.getScrollBarSide(ctx)
        BrowserStorage.isScrollBarFadingEnabled(ctx)
        BrowserStorage.scrollBarFadeDelayMs(ctx)
        BrowserStorage.scrollBarFadeDurationMs(ctx)
        BrowserStorage.scrollBarSizeDp(ctx)
        BrowserStorage.cacheMode(ctx)
        BrowserStorage.isFitPageWidthEnabled(ctx)
        reads += 39
        // 41 showBrowserMenu reads
        BrowserStorage.isJavaScriptEnabled(ctx)
        BrowserStorage.isBookmarked(ctx, "https://example.com")
        BrowserStorage.getSearchEngine(ctx)
        BrowserStorage.getUserAgentChoice(ctx)
        BrowserStorage.isImagesEnabled(ctx)
        BrowserStorage.getHomepage(ctx)
        BrowserStorage.isAdBlockEnabled(ctx)
        BrowserStorage.isNightModeEnabled(ctx)
        BrowserStorage.isKeepScreenOnEnabled(ctx)
        BrowserStorage.isCookiesEnabled(ctx)
        BrowserStorage.isThirdPartyCookiesEnabled(ctx)
        BrowserStorage.isDomStorageEnabled(ctx)
        BrowserStorage.isMediaAutoplayEnabled(ctx)
        BrowserStorage.isSafeBrowsingEnabled(ctx)
        BrowserStorage.isMixedContentEnabled(ctx)
        BrowserStorage.isOfflineModeEnabled(ctx)
        BrowserStorage.cacheMode(ctx)
        BrowserStorage.isPopupsEnabled(ctx)
        BrowserStorage.isContentAccessEnabled(ctx)
        BrowserStorage.getTextEncoding(ctx)
        BrowserStorage.getMinFontSize(ctx)
        BrowserStorage.getDefaultFontSize(ctx)
        BrowserStorage.getFixedFontSize(ctx)
        BrowserStorage.getMinLogicalFontSize(ctx)
        BrowserStorage.getStandardFontFamily(ctx)
        BrowserStorage.getFixedFontFamily(ctx)
        BrowserStorage.getSerifFontFamily(ctx)
        BrowserStorage.getSansSerifFontFamily(ctx)
        BrowserStorage.getCursiveFontFamily(ctx)
        BrowserStorage.getFantasyFontFamily(ctx)
        BrowserStorage.getLayoutAlgorithm(ctx)
        BrowserStorage.isOffscreenPreRasterEnabled(ctx)
        BrowserStorage.isScrollBarsEnabled(ctx)
        BrowserStorage.isEdgeGlowEnabled(ctx)
        BrowserStorage.getScrollBarStyle(ctx)
        BrowserStorage.getScrollBarSide(ctx)
        BrowserStorage.isScrollBarFadingEnabled(ctx)
        BrowserStorage.scrollBarFadeDelayMs(ctx)
        BrowserStorage.scrollBarFadeDurationMs(ctx)
        BrowserStorage.scrollBarSizeDp(ctx)
        BrowserStorage.isSoftwareRenderingEnabled(ctx)
        reads += 41
        return reads
    }

    private fun trackingPrefsContext(
        base: Context,
        prefsLookupCount: AtomicInteger,
        commitCount: AtomicInteger,
    ): Context =
        object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(
                name: String?,
                mode: Int,
            ): SharedPreferences {
                prefsLookupCount.incrementAndGet()
                val delegate = base.getSharedPreferences(name, mode)
                return object : SharedPreferences by delegate {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = delegate.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun commit(): Boolean {
                                commitCount.incrementAndGet()
                                return editor.commit()
                            }
                        }
                    }
                }
            }
        }
}
