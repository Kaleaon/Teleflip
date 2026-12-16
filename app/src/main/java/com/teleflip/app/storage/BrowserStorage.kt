package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.browser.BrowserCursiveFontFamily
import com.teleflip.app.browser.BrowserDefaultFontSize
import com.teleflip.app.browser.BrowserEntries
import com.teleflip.app.browser.BrowserEntry
import com.teleflip.app.browser.BrowserFantasyFontFamily
import com.teleflip.app.browser.BrowserFixedFontFamily
import com.teleflip.app.browser.BrowserFixedFontSize
import com.teleflip.app.browser.BrowserHomepage
import com.teleflip.app.browser.BrowserLayoutAlgorithm
import com.teleflip.app.browser.BrowserMinFontSize
import com.teleflip.app.browser.BrowserMinLogicalFontSize
import com.teleflip.app.browser.BrowserSansSerifFontFamily
import com.teleflip.app.browser.BrowserScrollBarSide
import com.teleflip.app.browser.BrowserScrollBarStyle
import com.teleflip.app.browser.BrowserSearchEngine
import com.teleflip.app.browser.BrowserSerifFontFamily
import com.teleflip.app.browser.BrowserStandardFontFamily
import com.teleflip.app.browser.BrowserTextEncoding
import com.teleflip.app.browser.BrowserUrl
import com.teleflip.app.browser.BrowserUserAgent
import com.teleflip.app.browser.BrowserZoomHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bookmarks and history for the in-app browser (Phase 2b).
 *
 * Modelled on [ProxyStorage]: one small JSON list per key in its own
 * SharedPreferences file, `@Synchronized` accessors, `@Volatile` cached
 * lists, [clearCache] for tests. Unlike [ProxyStorage] the JSON is stored
 * PLAIN — URLs and page titles are not secrets, so there is nothing to
 * encrypt; do not "fix" that.
 *
 * Pure list logic lives in [BrowserEntries]; this object is only the
 * prefs read/write + cache layer.
 *
 * Prefs facade: one accessor pair per stored key by design — the
 * text zoom and JavaScript pairs are the thirteenth and fourteenth
 * functions, over the detekt object threshold. Splitting the facade
 * would scatter one prefs file.
 */
@Suppress("TooManyFunctions")
object BrowserStorage {
    const val MAX_BOOKMARKS = 30
    const val MAX_HISTORY = 50

    @Volatile
    private var cachedBookmarks: List<BrowserEntry>? = null

    @Volatile
    private var cachedHistory: List<BrowserEntry>? = null

    @Volatile
    private var cachedAdBlockEnabled: Boolean? = null

    @Synchronized
    fun clearCache() {
        cachedBookmarks = null
        cachedHistory = null
        cachedAdBlockEnabled = null
    }

    @Synchronized
    fun getBookmarks(context: Context): List<BrowserEntry> {
        cachedBookmarks?.let { return it }
        val list = readEntries(getPrefs(context), PREF_BOOKMARKS)
        cachedBookmarks = list
        return list
    }

    @Synchronized
    fun getHistory(context: Context): List<BrowserEntry> {
        cachedHistory?.let { return it }
        val list = readEntries(getPrefs(context), PREF_HISTORY)
        cachedHistory = list
        return list
    }

    /**
     * Persisted browser text zoom (percent). Sanitized on read, so a
     * stale or hand-edited value can never produce a weird zoom.
     */
    @Synchronized
    fun getTextZoom(context: Context): Int {
        val stored = getPrefs(context).getInt(PREF_TEXT_ZOOM, BrowserZoomHelper.DEFAULT_ZOOM)
        return BrowserZoomHelper.sanitize(stored)
    }

    @Synchronized
    fun setTextZoom(
        context: Context,
        zoom: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_TEXT_ZOOM, zoom).apply()
    }

    /**
     * Persisted JavaScript setting (phase107 JS-off light mode).
     * Default on — current behavior preserved until Joe toggles it.
     */
    @Synchronized
    fun isJavaScriptEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_JAVASCRIPT_ENABLED, true)

    @Synchronized
    fun setJavaScriptEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_JAVASCRIPT_ENABLED, enabled).apply()
    }

    /**
     * Persisted address-bar search engine (Via parity).
     * Sanitized on read via [BrowserSearchEngine.fromId], so a
     * stale or hand-edited value falls back to DuckDuckGo.
     */
    @Synchronized
    fun getSearchEngine(context: Context): BrowserSearchEngine = BrowserSearchEngine.fromId(getPrefs(context).getString(PREF_SEARCH_ENGINE, null))

    @Synchronized
    fun setSearchEngine(
        context: Context,
        engine: BrowserSearchEngine,
    ) {
        getPrefs(context).edit().putString(PREF_SEARCH_ENGINE, engine.id).apply()
    }

    /**
     * Persisted desktop-mode setting (Via parity). Default off —
     * sites serve the mobile layout until Joe toggles it.
     */
    @Synchronized
    fun isDesktopModeEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_DESKTOP_MODE_ENABLED, false)

    @Synchronized
    fun setDesktopModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_DESKTOP_MODE_ENABLED, enabled).apply()
    }

    /**
     * Persisted user-agent preset (Via parity). Sanitized on
     * read via [BrowserUserAgent.fromId], which falls back to
     * the old desktop-mode boolean for installs from before
     * presets existed. Writing a preset also syncs that
     * boolean, so readers of the old setting stay consistent.
     */
    @Synchronized
    fun getUserAgentChoice(context: Context): BrowserUserAgent {
        return BrowserUserAgent.fromId(getPrefs(context).getString(PREF_USER_AGENT, null), isDesktopModeEnabled(context))
    }

    @Synchronized
    fun setUserAgentChoice(
        context: Context,
        choice: BrowserUserAgent,
    ) {
        getPrefs(context).edit()
            .putString(PREF_USER_AGENT, choice.id)
            .putBoolean(PREF_DESKTOP_MODE_ENABLED, choice == BrowserUserAgent.DESKTOP)
            .apply()
    }

    /**
     * Persisted images setting (Via parity). Default on —
     * pages load images until Joe turns them off to save data.
     */
    @Synchronized
    fun isImagesEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_IMAGES_ENABLED, true)

    @Synchronized
    fun setImagesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_IMAGES_ENABLED, enabled).apply()
    }

    /**
     * Persisted ad-block setting (Via parity). Default on —
     * known ad/tracker hosts are answered empty until Joe
     * turns it off for a page that needs them.
     *
     * Fast path reads a `@Volatile` cache without acquiring the
     * [BrowserStorage] lock so WebView's IO thread never contends
     * with UI-thread history writes.
     */
    fun isAdBlockEnabled(context: Context): Boolean =
        cachedAdBlockEnabled ?: synchronized(this) {
            cachedAdBlockEnabled ?: getPrefs(context).getBoolean(PREF_AD_BLOCK_ENABLED, true).also {
                cachedAdBlockEnabled = it
            }
        }

    @Synchronized
    fun setAdBlockEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        cachedAdBlockEnabled = enabled
        getPrefs(context).edit().putBoolean(PREF_AD_BLOCK_ENABLED, enabled).apply()
    }

    /**
     * Persisted night-mode setting (Via parity). Default
     * off — pages keep their own colors until Joe turns
     * night mode on.
     */
    @Synchronized
    fun isNightModeEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_NIGHT_MODE_ENABLED, false)

    @Synchronized
    fun setNightModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_NIGHT_MODE_ENABLED, enabled).apply()
    }

    /**
     * Persisted keep-screen-on setting (Via parity).
     * Default off — the phone's screen timeout applies
     * until Joe turns it on for long reads.
     */
    @Synchronized
    fun isKeepScreenOnEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_KEEP_SCREEN_ON_ENABLED, false)

    @Synchronized
    fun setKeepScreenOnEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_KEEP_SCREEN_ON_ENABLED, enabled).apply()
    }

    /**
     * Persisted allow-cookies setting (Via parity).
     * Default on — cookies keep Joe signed in to sites
     * until he turns them off for private browsing.
     */
    @Synchronized
    fun isCookiesEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_COOKIES_ENABLED, true)

    @Synchronized
    fun setCookiesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_COOKIES_ENABLED, enabled).apply()
    }

    /**
     * Persisted third-party-cookies setting (Via parity).
     * Default off — the platform default; embedded content
     * only gets its own cookies when Joe turns this on.
     */
    @Synchronized
    fun isThirdPartyCookiesEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_THIRD_PARTY_COOKIES_ENABLED, false)

    @Synchronized
    fun setThirdPartyCookiesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_THIRD_PARTY_COOKIES_ENABLED, enabled).apply()
    }

    /**
     * Persisted DOM-storage setting (Via parity).
     * Default on — sites keep sign-in tokens and app
     * state there; Joe turns it off only for browsing
     * that should leave no site data behind.
     */
    @Synchronized
    fun isDomStorageEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_DOM_STORAGE_ENABLED, true)

    @Synchronized
    fun setDomStorageEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_DOM_STORAGE_ENABLED, enabled).apply()
    }

    /**
     * Persisted media-autoplay setting (Via parity).
     * Default off — the platform default; audio and
     * video wait for a key press unless Joe turns
     * autoplay on.
     */
    @Synchronized
    fun isMediaAutoplayEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_MEDIA_AUTOPLAY_ENABLED, false)

    @Synchronized
    fun setMediaAutoplayEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_MEDIA_AUTOPLAY_ENABLED, enabled).apply()
    }

    /**
     * Persisted safe-browsing setting (Via parity).
     * Default on — the platform default; known
     * dangerous sites stay blocked unless Joe turns
     * the checks off.
     */
    @Synchronized
    fun isSafeBrowsingEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_SAFE_BROWSING_ENABLED, true)

    @Synchronized
    fun setSafeBrowsingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SAFE_BROWSING_ENABLED, enabled).apply()
    }

    /**
     * Persisted mixed-content setting (Via parity).
     * Default off — the platform default; insecure
     * parts of secure pages stay blocked unless Joe
     * turns mixed content on.
     */
    @Synchronized
    fun isMixedContentEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_MIXED_CONTENT_ENABLED, false)

    @Synchronized
    fun setMixedContentEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_MIXED_CONTENT_ENABLED, enabled).apply()
    }

    /**
     * Persisted offline-mode setting (Via parity).
     * Default off — pages load from the network unless
     * Joe turns offline mode on to read from cache only.
     */
    @Synchronized
    fun isOfflineModeEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_OFFLINE_MODE_ENABLED, false)

    @Synchronized
    fun setOfflineModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_OFFLINE_MODE_ENABLED, enabled).apply()
    }

    /**
     * Persisted pop-up windows setting (Via parity).
     * Default off — page scripts cannot open windows by
     * themselves unless Joe turns pop-ups on.
     */
    @Synchronized
    fun isPopupsEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_POPUPS_ENABLED, false)

    @Synchronized
    fun setPopupsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_POPUPS_ENABLED, enabled).apply()
    }

    /**
     * Persisted content access setting (Via parity).
     * Default on — the platform default TeleFlip has
     * always shipped; turning it off stops pages loading
     * data other apps publish.
     */
    @Synchronized
    fun isContentAccessEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_CONTENT_ACCESS_ENABLED, true)

    @Synchronized
    fun setContentAccessEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_CONTENT_ACCESS_ENABLED, enabled).apply()
    }

    /**
     * Persisted text encoding (Via parity). Sanitized on
     * read via [BrowserTextEncoding.fromId], so a stale or
     * hand-edited value falls back to UTF-8.
     */
    @Synchronized
    fun getTextEncoding(context: Context): BrowserTextEncoding = BrowserTextEncoding.fromId(getPrefs(context).getString(PREF_TEXT_ENCODING, null))

    @Synchronized
    fun setTextEncoding(
        context: Context,
        choice: BrowserTextEncoding,
    ) {
        getPrefs(context).edit().putString(PREF_TEXT_ENCODING, choice.id).apply()
    }

    /**
     * Persisted minimum font size (Via parity). Sanitized
     * on read via [BrowserMinFontSize.sanitize], so a stale
     * or hand-edited value falls back to a ladder step.
     */
    @Synchronized
    fun getMinFontSize(context: Context): Int {
        val stored = getPrefs(context).getInt(PREF_MIN_FONT_SIZE, BrowserMinFontSize.DEFAULT_SIZE)
        return BrowserMinFontSize.sanitize(stored)
    }

    @Synchronized
    fun setMinFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_MIN_FONT_SIZE, size).apply()
    }

    /**
     * Persisted default font size (Via parity). Sanitized
     * on read via [BrowserDefaultFontSize.sanitize], so a
     * stale or hand-edited value falls back to a ladder
     * step.
     */
    @Synchronized
    fun getDefaultFontSize(context: Context): Int {
        val stored = getPrefs(context).getInt(PREF_DEFAULT_FONT_SIZE, BrowserDefaultFontSize.DEFAULT_SIZE)
        return BrowserDefaultFontSize.sanitize(stored)
    }

    @Synchronized
    fun setDefaultFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_DEFAULT_FONT_SIZE, size).apply()
    }

    /**
     * Persisted fixed font size (Via parity). Sanitized
     * on read via [BrowserFixedFontSize.sanitize], so a
     * stale or hand-edited value falls back to a ladder
     * step.
     */
    @Synchronized
    fun getFixedFontSize(context: Context): Int {
        val stored = getPrefs(context).getInt(PREF_FIXED_FONT_SIZE, BrowserFixedFontSize.DEFAULT_SIZE)
        return BrowserFixedFontSize.sanitize(stored)
    }

    @Synchronized
    fun setFixedFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_FIXED_FONT_SIZE, size).apply()
    }

    /**
     * Persisted minimum logical font size (Via parity).
     * Sanitized on read via
     * [BrowserMinLogicalFontSize.sanitize], so a stale
     * or hand-edited value falls back to a ladder step.
     */
    @Synchronized
    fun getMinLogicalFontSize(context: Context): Int {
        val stored = getPrefs(context).getInt(PREF_MIN_LOGICAL_FONT_SIZE, BrowserMinLogicalFontSize.DEFAULT_SIZE)
        return BrowserMinLogicalFontSize.sanitize(stored)
    }

    @Synchronized
    fun setMinLogicalFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_MIN_LOGICAL_FONT_SIZE, size).apply()
    }

    /**
     * Persisted standard font family (Via parity).
     * Sanitized on read via
     * [BrowserStandardFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getStandardFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_STANDARD_FONT_FAMILY, BrowserStandardFontFamily.DEFAULT_FAMILY)
        return BrowserStandardFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setStandardFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_STANDARD_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted fixed font family (Via parity).
     * Sanitized on read via
     * [BrowserFixedFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getFixedFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_FIXED_FONT_FAMILY, BrowserFixedFontFamily.DEFAULT_FAMILY)
        return BrowserFixedFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setFixedFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_FIXED_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted serif font family (Via parity).
     * Sanitized on read via
     * [BrowserSerifFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getSerifFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_SERIF_FONT_FAMILY, BrowserSerifFontFamily.DEFAULT_FAMILY)
        return BrowserSerifFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setSerifFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_SERIF_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted sans-serif font family (Via parity).
     * Sanitized on read via
     * [BrowserSansSerifFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getSansSerifFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_SANS_SERIF_FONT_FAMILY, BrowserSansSerifFontFamily.DEFAULT_FAMILY)
        return BrowserSansSerifFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setSansSerifFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_SANS_SERIF_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted cursive font family (Via parity).
     * Sanitized on read via
     * [BrowserCursiveFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getCursiveFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_CURSIVE_FONT_FAMILY, BrowserCursiveFontFamily.DEFAULT_FAMILY)
        return BrowserCursiveFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setCursiveFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_CURSIVE_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted fantasy font family (Via parity).
     * Sanitized on read via
     * [BrowserFantasyFontFamily.sanitize], so a stale
     * or hand-edited value falls back to the default.
     */
    @Synchronized
    fun getFantasyFontFamily(context: Context): String {
        val stored = getPrefs(context).getString(PREF_FANTASY_FONT_FAMILY, BrowserFantasyFontFamily.DEFAULT_FAMILY)
        return BrowserFantasyFontFamily.sanitize(stored)
    }

    @Synchronized
    fun setFantasyFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_FANTASY_FONT_FAMILY, family).apply()
    }

    /**
     * Persisted page layout (Via parity). Sanitized
     * on read via [BrowserLayoutAlgorithm.sanitize],
     * so a stale or hand-edited value falls back to
     * the default.
     */
    @Synchronized
    fun getLayoutAlgorithm(context: Context): String {
        val stored = getPrefs(context).getString(PREF_LAYOUT_ALGORITHM, BrowserLayoutAlgorithm.DEFAULT_LAYOUT)
        return BrowserLayoutAlgorithm.sanitize(stored)
    }

    @Synchronized
    fun setLayoutAlgorithm(
        context: Context,
        layout: String,
    ) {
        getPrefs(context).edit().putString(PREF_LAYOUT_ALGORITHM, layout).apply()
    }

    /**
     * Persisted offscreen pre-raster setting.
     * Default off — the platform default; pages
     * draw as Joe scrolls unless he turns
     * pre-rendering on for smoother scrolling at
     * the cost of more memory.
     */
    @Synchronized
    fun isOffscreenPreRasterEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_OFFSCREEN_PRE_RASTER_ENABLED, false)

    @Synchronized
    fun setOffscreenPreRasterEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_OFFSCREEN_PRE_RASTER_ENABLED, enabled).apply()
    }

    /**
     * Persisted scroll-bars setting.
     * Default on — the platform default; the
     * position indicators show while Joe scrolls
     * unless he turns them off for the full
     * screen width.
     */
    @Synchronized
    fun isScrollBarsEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_SCROLL_BARS_ENABLED, true)

    @Synchronized
    fun setScrollBarsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SCROLL_BARS_ENABLED, enabled).apply()
    }

    /**
     * Persisted edge-glow setting.
     * Default on — the platform default; page
     * ends glow when scrolled past unless Joe
     * turns the effect off.
     */
    @Synchronized
    fun isEdgeGlowEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_EDGE_GLOW_ENABLED, true)

    @Synchronized
    fun setEdgeGlowEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_EDGE_GLOW_ENABLED, enabled).apply()
    }

    /**
     * Persisted scroll-bar style. Default
     * inside-overlay — the platform default;
     * sanitized on read via [BrowserScrollBarStyle],
     * so a stale value reads as the default.
     */
    @Synchronized
    fun getScrollBarStyle(context: Context): String {
        val stored = getPrefs(context).getString(PREF_SCROLL_BAR_STYLE, BrowserScrollBarStyle.DEFAULT_STYLE)
        return BrowserScrollBarStyle.sanitize(stored)
    }

    @Synchronized
    fun setScrollBarStyle(
        context: Context,
        style: String,
    ) {
        getPrefs(context).edit().putString(PREF_SCROLL_BAR_STYLE, style).apply()
    }

    /**
     * Persisted scroll-bar side. Default right —
     * the platform default; sanitized on read via
     * [BrowserScrollBarSide], so a stale value
     * reads as the default.
     */
    @Synchronized
    fun getScrollBarSide(context: Context): String {
        val stored = getPrefs(context).getString(PREF_SCROLL_BAR_SIDE, BrowserScrollBarSide.DEFAULT_SIDE)
        return BrowserScrollBarSide.sanitize(stored)
    }

    @Synchronized
    fun setScrollBarSide(
        context: Context,
        side: String,
    ) {
        getPrefs(context).edit().putString(PREF_SCROLL_BAR_SIDE, side).apply()
    }

    /**
     * Persisted scroll-bar fading setting.
     * Default on — the platform default; bars
     * fade when not scrolling unless Joe turns
     * fading off to keep them always visible.
     */
    @Synchronized
    fun isScrollBarFadingEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_SCROLL_BAR_FADING_ENABLED, true)

    @Synchronized
    fun setScrollBarFadingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SCROLL_BAR_FADING_ENABLED, enabled).apply()
    }

    /**
     * Persisted scroll-bar fade delay in
     * milliseconds. Default 300 — the platform
     * default; longer delays keep the bars up
     * after scrolling so the reading position
     * stays glanceable.
     */
    @Synchronized
    fun scrollBarFadeDelayMs(context: Context): Int = getPrefs(context).getInt(PREF_SCROLL_BAR_FADE_DELAY_MS, 300)

    @Synchronized
    fun setScrollBarFadeDelayMs(
        context: Context,
        delayMs: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_FADE_DELAY_MS, delayMs).apply()
    }

    /**
     * Persisted scroll-bar fade duration in
     * milliseconds. Default 250 — the platform
     * default; longer durations dissolve the bars
     * slowly enough that the reading position is
     * still catchable as they leave.
     */
    @Synchronized
    fun scrollBarFadeDurationMs(context: Context): Int = getPrefs(context).getInt(PREF_SCROLL_BAR_FADE_DURATION_MS, 250)

    @Synchronized
    fun setScrollBarFadeDurationMs(
        context: Context,
        durationMs: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_FADE_DURATION_MS, durationMs).apply()
    }

    /**
     * Persisted scroll-bar size in dp. Default 0 —
     * the size the WebView shipped with, captured
     * and restored exactly by the controller; the
     * wider steps make the thumb easier to spot on
     * a narrow flip-phone screen.
     */
    @Synchronized
    fun scrollBarSizeDp(context: Context): Int = getPrefs(context).getInt(PREF_SCROLL_BAR_SIZE_DP, 0)

    @Synchronized
    fun setScrollBarSizeDp(
        context: Context,
        sizeDp: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_SIZE_DP, sizeDp).apply()
    }

    /**
     * Persisted cache mode (the WebSettings constant
     * itself). Default -1 — LOAD_DEFAULT, the
     * behaviour TeleFlip has always shipped; the
     * prefer-saved step keeps pages readable on a
     * slow or flaky signal.
     */
    @Synchronized
    fun cacheMode(context: Context): Int = getPrefs(context).getInt(PREF_CACHE_MODE, -1)

    @Synchronized
    fun setCacheMode(
        context: Context,
        mode: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_CACHE_MODE, mode).apply()
    }

    /**
     * Persisted fit-page-width setting. Default off
     * — the platform default TeleFlip has always
     * shipped; on zooms wide pages out to fit the
     * flip-phone screen instead of cutting off
     * their right-hand side.
     */
    @Synchronized
    fun isFitPageWidthEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_FIT_PAGE_WIDTH_ENABLED, false)

    @Synchronized
    fun setFitPageWidthEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_FIT_PAGE_WIDTH_ENABLED, enabled).apply()
    }

    /**
     * Persisted software-rendering setting. Default
     * off — the platform default TeleFlip has always
     * shipped; on draws pages in software instead of
     * with the graphics hardware, the escape hatch
     * for pages that draw blank or garbled.
     */
    @Synchronized
    fun isSoftwareRenderingEnabled(context: Context): Boolean = getPrefs(context).getBoolean(PREF_SOFTWARE_RENDERING_ENABLED, false)

    @Synchronized
    fun setSoftwareRenderingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SOFTWARE_RENDERING_ENABLED, enabled).apply()
    }

    /**
     * Persisted page-background colour. Default
     * opaque white (-1) — the platform background
     * TeleFlip has always shipped; black and dark
     * grey kill the white flash while a page loads
     * and sit behind pages that paint no background
     * of their own.
     */
    @Synchronized
    fun pageBackgroundColour(context: Context): Int = getPrefs(context).getInt(PREF_PAGE_BACKGROUND_COLOUR, -1)

    @Synchronized
    fun setPageBackgroundColour(
        context: Context,
        colour: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_PAGE_BACKGROUND_COLOUR, colour).apply()
    }

    /**
     * Persisted homepage (Via parity). Sanitized on read via
     * [BrowserHomepage], so a stale or hand-edited value reads
     * as no homepage instead of loading something unexpected.
     */
    @Synchronized
    fun getHomepage(context: Context): String? = BrowserHomepage.sanitize(getPrefs(context).getString(PREF_HOMEPAGE, null))

    @Synchronized
    fun setHomepage(
        context: Context,
        url: String,
    ) {
        getPrefs(context).edit().putString(PREF_HOMEPAGE, url).apply()
    }

    @Synchronized
    fun addBookmark(
        context: Context,
        entry: BrowserEntry,
    ) {
        save(context, PREF_BOOKMARKS, BrowserEntries.upsert(getBookmarks(context), entry, MAX_BOOKMARKS)) { cachedBookmarks = it }
    }

    @Synchronized
    fun removeBookmark(
        context: Context,
        url: String,
    ) {
        save(context, PREF_BOOKMARKS, BrowserEntries.remove(getBookmarks(context), url)) { cachedBookmarks = it }
    }

    @Synchronized
    fun isBookmarked(
        context: Context,
        url: String,
    ): Boolean = BrowserEntries.contains(getBookmarks(context), url)

    /**
     * Record a visit. Consecutive duplicates (reloads) are skipped — the
     * caller is responsible for not recording the test page or blank URLs.
     */
    @Synchronized
    fun addHistory(
        context: Context,
        entry: BrowserEntry,
    ) {
        val normalized = BrowserUrl.normalize(entry.url) ?: return
        val current = getHistory(context)
        if (current.firstOrNull()?.url == normalized) return
        save(context, PREF_HISTORY, BrowserEntries.upsert(current, BrowserEntry(normalized, entry.title), MAX_HISTORY)) { cachedHistory = it }
    }

    /** Refresh the title of the history head when it is [url]; never re-orders. */
    @Synchronized
    fun refreshHistoryTitle(
        context: Context,
        url: String,
        title: String,
    ) {
        val normalized = BrowserUrl.normalize(url) ?: return
        val current = getHistory(context)
        if (current.firstOrNull()?.url != normalized) return
        save(context, PREF_HISTORY, BrowserEntries.updateTitle(current, normalized, title)) { cachedHistory = it }
    }

    @Synchronized
    fun clearHistory(context: Context) {
        save(context, PREF_HISTORY, emptyList()) { cachedHistory = it }
    }

    /** Synchronously flushes any pending asynchronous SharedPreferences edits to disk. */
    @Synchronized
    fun flush(context: Context): Boolean = getPrefs(context).edit().commit()

    /**
     * The one save path for both lists: snapshot the entries, refresh the
     * in-memory cache, then write the JSON to prefs.
     */
    private fun save(
        context: Context,
        key: String,
        entries: List<BrowserEntry>,
        cache: (List<BrowserEntry>) -> Unit,
    ) {
        val snapshot = entries.toList()
        cache(snapshot)
        writeEntries(getPrefs(context), key, snapshot)
    }
}

private const val PREFS_NAME = "teleflip_browser_prefs"
private const val PREF_BOOKMARKS = "pref_browser_bookmarks"
private const val PREF_HISTORY = "pref_browser_history"
private const val PREF_TEXT_ZOOM = "pref_browser_text_zoom"
private const val PREF_JAVASCRIPT_ENABLED = "pref_browser_javascript_enabled"
private const val PREF_SEARCH_ENGINE = "pref_browser_search_engine"
private const val PREF_DESKTOP_MODE_ENABLED = "pref_browser_desktop_mode_enabled"
private const val PREF_USER_AGENT = "pref_browser_user_agent"
private const val PREF_IMAGES_ENABLED = "pref_browser_images_enabled"
private const val PREF_HOMEPAGE = "pref_browser_homepage"
private const val PREF_AD_BLOCK_ENABLED = "pref_browser_ad_block_enabled"
private const val PREF_NIGHT_MODE_ENABLED = "pref_browser_night_mode_enabled"
private const val PREF_KEEP_SCREEN_ON_ENABLED = "pref_browser_keep_screen_on_enabled"
private const val PREF_COOKIES_ENABLED = "pref_browser_cookies_enabled"
private const val PREF_THIRD_PARTY_COOKIES_ENABLED = "pref_browser_third_party_cookies_enabled"
private const val PREF_DOM_STORAGE_ENABLED = "pref_browser_dom_storage_enabled"
private const val PREF_MEDIA_AUTOPLAY_ENABLED = "pref_browser_media_autoplay_enabled"
private const val PREF_SAFE_BROWSING_ENABLED = "pref_browser_safe_browsing_enabled"
private const val PREF_MIXED_CONTENT_ENABLED = "pref_browser_mixed_content_enabled"
private const val PREF_OFFLINE_MODE_ENABLED = "pref_browser_offline_mode_enabled"
private const val PREF_POPUPS_ENABLED = "pref_browser_popups_enabled"
private const val PREF_CONTENT_ACCESS_ENABLED = "pref_browser_content_access_enabled"
private const val PREF_TEXT_ENCODING = "pref_browser_text_encoding"
private const val PREF_MIN_FONT_SIZE = "pref_browser_min_font_size"
private const val PREF_DEFAULT_FONT_SIZE = "pref_browser_default_font_size"
private const val PREF_FIXED_FONT_SIZE = "pref_browser_fixed_font_size"
private const val PREF_MIN_LOGICAL_FONT_SIZE = "pref_browser_min_logical_font_size"
private const val PREF_STANDARD_FONT_FAMILY = "pref_browser_standard_font_family"
private const val PREF_FIXED_FONT_FAMILY = "pref_browser_fixed_font_family"
private const val PREF_SERIF_FONT_FAMILY = "pref_browser_serif_font_family"
private const val PREF_SANS_SERIF_FONT_FAMILY = "pref_browser_sans_serif_font_family"
private const val PREF_CURSIVE_FONT_FAMILY = "pref_browser_cursive_font_family"
private const val PREF_FANTASY_FONT_FAMILY = "pref_browser_fantasy_font_family"
private const val PREF_LAYOUT_ALGORITHM = "pref_browser_layout_algorithm"
private const val PREF_OFFSCREEN_PRE_RASTER_ENABLED = "pref_browser_offscreen_pre_raster_enabled"
private const val PREF_SCROLL_BARS_ENABLED = "pref_browser_scroll_bars_enabled"
private const val PREF_EDGE_GLOW_ENABLED = "pref_browser_edge_glow_enabled"
private const val PREF_SCROLL_BAR_STYLE = "pref_browser_scroll_bar_style"
private const val PREF_SCROLL_BAR_SIDE = "pref_browser_scroll_bar_side"
private const val PREF_SCROLL_BAR_FADING_ENABLED = "pref_browser_scroll_bar_fading_enabled"
private const val PREF_SCROLL_BAR_FADE_DELAY_MS = "pref_browser_scroll_bar_fade_delay_ms"
private const val PREF_SCROLL_BAR_FADE_DURATION_MS = "pref_browser_scroll_bar_fade_duration_ms"
private const val PREF_SCROLL_BAR_SIZE_DP = "pref_browser_scroll_bar_size_dp"
private const val PREF_CACHE_MODE = "pref_browser_cache_mode"
private const val PREF_FIT_PAGE_WIDTH_ENABLED = "pref_browser_fit_page_width_enabled"
private const val PREF_SOFTWARE_RENDERING_ENABLED = "pref_browser_software_rendering_enabled"
private const val PREF_PAGE_BACKGROUND_COLOUR = "pref_browser_page_background_colour"

private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

private fun readEntries(
    prefs: SharedPreferences,
    key: String,
): List<BrowserEntry> {
    val raw = prefs.getString(key, null) ?: return emptyList()
    if (raw.isBlank()) return emptyList()
    val list = mutableListOf<BrowserEntry>()
    try {
        val jsonArray = JSONArray(raw)
        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            val url = obj.optString("url", "")
            if (url.isBlank()) continue
            list.add(BrowserEntry(url = url, title = obj.optString("title", "")))
        }
    } catch (ignored: Exception) {
    }
    return list.toList()
}

private fun writeEntries(
    prefs: SharedPreferences,
    key: String,
    entries: List<BrowserEntry>,
) {
    val jsonArray = JSONArray()
    for (entry in entries) {
        val obj = JSONObject()
        obj.put("url", entry.url)
        obj.put("title", entry.title)
        jsonArray.put(obj)
    }
    prefs.edit().putString(key, jsonArray.toString()).apply()
}
