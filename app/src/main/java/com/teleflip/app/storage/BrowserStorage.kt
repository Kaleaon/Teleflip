package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.browser.BrowserCyclePolicies
import com.teleflip.app.browser.BrowserEntries
import com.teleflip.app.browser.BrowserEntry
import com.teleflip.app.browser.BrowserFontFamilyPolicy
import com.teleflip.app.browser.BrowserFontSizePolicy
import com.teleflip.app.browser.BrowserHomepage
import com.teleflip.app.browser.BrowserSearchEngine
import com.teleflip.app.browser.BrowserTextEncoding
import com.teleflip.app.browser.BrowserUrl
import com.teleflip.app.browser.BrowserUserAgent
import com.teleflip.app.browser.BrowserZoomHelper
import com.teleflip.app.browser.LinkRoutingMode
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable snapshot of all 44 scalar browser preferences backed by
 * `teleflip_browser_prefs`, sanitized to their domain types and defaults.
 */
@Suppress("LongParameterList")
data class BrowserSettingsSnapshot(
    val textZoom: Int,
    val javaScriptEnabled: Boolean,
    val searchEngine: BrowserSearchEngine,
    val desktopModeEnabled: Boolean,
    val userAgentChoice: BrowserUserAgent,
    val imagesEnabled: Boolean,
    val adBlockEnabled: Boolean,
    val nightModeEnabled: Boolean,
    val keepScreenOnEnabled: Boolean,
    val cookiesEnabled: Boolean,
    val thirdPartyCookiesEnabled: Boolean,
    val domStorageEnabled: Boolean,
    val mediaAutoplayEnabled: Boolean,
    val safeBrowsingEnabled: Boolean,
    val mixedContentEnabled: Boolean,
    val offlineModeEnabled: Boolean,
    val popupsEnabled: Boolean,
    val contentAccessEnabled: Boolean,
    val textEncoding: BrowserTextEncoding,
    val minFontSize: Int,
    val defaultFontSize: Int,
    val fixedFontSize: Int,
    val minLogicalFontSize: Int,
    val standardFontFamily: String,
    val fixedFontFamily: String,
    val serifFontFamily: String,
    val sansSerifFontFamily: String,
    val cursiveFontFamily: String,
    val fantasyFontFamily: String,
    val layoutAlgorithm: String,
    val offscreenPreRasterEnabled: Boolean,
    val scrollBarsEnabled: Boolean,
    val edgeGlowEnabled: Boolean,
    val scrollBarStyle: String,
    val scrollBarSide: String,
    val scrollBarFadingEnabled: Boolean,
    val scrollBarFadeDelayMs: Int,
    val scrollBarFadeDurationMs: Int,
    val scrollBarSizeDp: Int,
    val cacheMode: Int,
    val fitPageWidthEnabled: Boolean,
    val softwareRenderingEnabled: Boolean,
    val pageBackgroundColour: Int,
    val homepage: String?,
    val linkRoutingMode: LinkRoutingMode,
)

/**
 * Bookmarks, history, and scalar settings for the in-app browser (Phase 2b).
 *
 * Modelled on [ProxyStorage]: one small JSON list per key in its own
 * SharedPreferences file, `@Volatile` immutable caches ([BrowserSettingsSnapshot],
 * bookmarks, history) for lock-free reads, `@Synchronized` mutators with
 * dirty-flag tracking for [flush], and [clearCache] for tests. Unlike
 * [ProxyStorage] the JSON is stored PLAIN — URLs and page titles are not
 * secrets, so there is nothing to encrypt; do not "fix" that.
 *
 * Pure list logic lives in [BrowserEntries]; this object is only the
 * prefs read/write + cache layer.
 *
 * Prefs facade: one accessor pair per stored key by design — the
 * text zoom and JavaScript pairs are the thirteenth and fourteenth
 * functions, over the detekt object threshold. Splitting the facade
 * would scatter one prefs file.
 */
@Suppress("TooManyFunctions", "LargeClass")
object BrowserStorage {
    const val MAX_BOOKMARKS = 30
    const val MAX_HISTORY = 50

    private val defaultWarmExecutor: Executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "browser-storage-warm").apply { isDaemon = true }
        }

    internal var warmExecutor: Executor = defaultWarmExecutor

    @Volatile
    private var cachedBookmarks: List<BrowserEntry>? = null

    @Volatile
    private var cachedHistory: List<BrowserEntry>? = null

    @Volatile
    private var cachedSettings: BrowserSettingsSnapshot? = null

    private val dirty = AtomicBoolean(false)

    @Synchronized
    fun clearCache() {
        cachedBookmarks = null
        cachedHistory = null
        cachedSettings = null
        dirty.set(false)
    }

    internal fun resetWarmExecutorForTest() {
        warmExecutor = defaultWarmExecutor
    }

    /** Returns `true` if any preference, bookmark, or history write has not yet been flushed. */
    fun hasPendingWrites(): Boolean = dirty.get()

    /**
     * Pre-loads `teleflip_browser_prefs.xml` into the in-memory caches on a
     * background thread so subsequent main-thread reads hit `@Volatile` caches
     * without lock contention or disk I/O.
     */
    fun warmCacheAsync(context: Context) {
        if (cachedSettings != null && cachedBookmarks != null && cachedHistory != null) return
        val appContext = context.applicationContext ?: context
        warmExecutor.execute {
            runCatching {
                getOrLoadSettings(appContext)
                getBookmarks(appContext)
                getHistory(appContext)
            }
        }
    }

    private fun getOrLoadSettings(context: Context): BrowserSettingsSnapshot =
        cachedSettings ?: synchronized(this) {
            cachedSettings ?: loadSettingsSnapshot(getPrefs(context)).also {
                cachedSettings = it
            }
        }

    private inline fun updateSnapshotIfLoaded(transform: (BrowserSettingsSnapshot) -> BrowserSettingsSnapshot) {
        cachedSettings?.let { cachedSettings = transform(it) }
    }

    fun getBookmarks(context: Context): List<BrowserEntry> =
        cachedBookmarks ?: synchronized(this) {
            cachedBookmarks ?: readEntries(getPrefs(context), PREF_BOOKMARKS).also {
                cachedBookmarks = it
            }
        }

    fun getHistory(context: Context): List<BrowserEntry> =
        cachedHistory ?: synchronized(this) {
            cachedHistory ?: readEntries(getPrefs(context), PREF_HISTORY).also {
                cachedHistory = it
            }
        }

    /**
     * Persisted browser text zoom (percent). Sanitized on read, so a
     * stale or hand-edited value can never produce a weird zoom.
     */
    fun getTextZoom(context: Context): Int = getOrLoadSettings(context).textZoom

    /**
     * Persisted outbound link-routing preference (`in_app`, `native_first`, or `external_browser`).
     * Defaults to [LinkRoutingMode.IN_APP_BROWSER] so existing installs see no unexpected change.
     */
    fun getLinkRoutingMode(context: Context): LinkRoutingMode = getOrLoadSettings(context).linkRoutingMode

    @Synchronized
    fun setLinkRoutingMode(
        context: Context,
        mode: LinkRoutingMode,
    ) {
        getPrefs(context).edit().putString(PREF_LINK_ROUTING_MODE, mode.id).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(linkRoutingMode = mode) }
    }

    @Synchronized
    fun setTextZoom(
        context: Context,
        zoom: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_TEXT_ZOOM, zoom).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(textZoom = BrowserZoomHelper.sanitize(zoom)) }
    }

    /**
     * Persisted JavaScript setting (phase107 JS-off light mode).
     * Default on — current behavior preserved until Joe toggles it.
     */
    fun isJavaScriptEnabled(context: Context): Boolean = getOrLoadSettings(context).javaScriptEnabled

    @Synchronized
    fun setJavaScriptEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_JAVASCRIPT_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(javaScriptEnabled = enabled) }
    }

    /**
     * Persisted address-bar search engine (Via parity).
     * Sanitized on read via [BrowserSearchEngine.fromId], so a
     * stale or hand-edited value falls back to DuckDuckGo.
     */
    fun getSearchEngine(context: Context): BrowserSearchEngine = getOrLoadSettings(context).searchEngine

    @Synchronized
    fun setSearchEngine(
        context: Context,
        engine: BrowserSearchEngine,
    ) {
        getPrefs(context).edit().putString(PREF_SEARCH_ENGINE, engine.id).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(searchEngine = engine) }
    }

    /**
     * Persisted desktop-mode setting (Via parity). Default off —
     * sites serve the mobile layout until Joe toggles it.
     */
    fun isDesktopModeEnabled(context: Context): Boolean = getOrLoadSettings(context).desktopModeEnabled

    @Synchronized
    fun setDesktopModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        val prefs = getPrefs(context)
        prefs.edit().putBoolean(PREF_DESKTOP_MODE_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded {
            it.copy(
                desktopModeEnabled = enabled,
                userAgentChoice = BrowserUserAgent.fromId(prefs.getString(PREF_USER_AGENT, null), enabled),
            )
        }
    }

    /**
     * Persisted user-agent preset (Via parity). Sanitized on
     * read via [BrowserUserAgent.fromId], which falls back to
     * the old desktop-mode boolean for installs from before
     * presets existed. Writing a preset also syncs that
     * boolean, so readers of the old setting stay consistent.
     */
    fun getUserAgentChoice(context: Context): BrowserUserAgent = getOrLoadSettings(context).userAgentChoice

    @Synchronized
    fun setUserAgentChoice(
        context: Context,
        choice: BrowserUserAgent,
    ) {
        val isDesktop = choice == BrowserUserAgent.DESKTOP
        getPrefs(context)
            .edit()
            .putString(PREF_USER_AGENT, choice.id)
            .putBoolean(PREF_DESKTOP_MODE_ENABLED, isDesktop)
            .apply()
        dirty.set(true)
        updateSnapshotIfLoaded {
            it.copy(
                userAgentChoice = choice,
                desktopModeEnabled = isDesktop,
            )
        }
    }

    /**
     * Persisted images setting (Via parity). Default on —
     * pages load images until Joe turns them off to save data.
     */
    fun isImagesEnabled(context: Context): Boolean = getOrLoadSettings(context).imagesEnabled

    @Synchronized
    fun setImagesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_IMAGES_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(imagesEnabled = enabled) }
    }

    /**
     * Persisted ad-block setting (Via parity). Default on —
     * known ad/tracker hosts are answered empty until Joe
     * turns it off for a page that needs them.
     *
     * Fast path reads the `@Volatile` snapshot without acquiring the
     * [BrowserStorage] lock so WebView's IO thread never contends
     * with UI-thread history writes.
     */
    fun isAdBlockEnabled(context: Context): Boolean = getOrLoadSettings(context).adBlockEnabled

    @Synchronized
    fun setAdBlockEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_AD_BLOCK_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(adBlockEnabled = enabled) }
    }

    /**
     * Persisted night-mode setting (Via parity). Default
     * off — pages keep their own colors until Joe turns
     * night mode on.
     */
    fun isNightModeEnabled(context: Context): Boolean = getOrLoadSettings(context).nightModeEnabled

    @Synchronized
    fun setNightModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_NIGHT_MODE_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(nightModeEnabled = enabled) }
    }

    /**
     * Persisted keep-screen-on setting (Via parity).
     * Default off — the phone's screen timeout applies
     * until Joe turns it on for long reads.
     */
    fun isKeepScreenOnEnabled(context: Context): Boolean = getOrLoadSettings(context).keepScreenOnEnabled

    @Synchronized
    fun setKeepScreenOnEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_KEEP_SCREEN_ON_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(keepScreenOnEnabled = enabled) }
    }

    /**
     * Persisted allow-cookies setting (Via parity).
     * Default on — cookies keep Joe signed in to sites
     * until he turns them off for private browsing.
     */
    fun isCookiesEnabled(context: Context): Boolean = getOrLoadSettings(context).cookiesEnabled

    @Synchronized
    fun setCookiesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_COOKIES_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(cookiesEnabled = enabled) }
    }

    /**
     * Persisted third-party-cookies setting (Via parity).
     * Default off — the platform default; embedded content
     * only gets its own cookies when Joe turns this on.
     */
    fun isThirdPartyCookiesEnabled(context: Context): Boolean = getOrLoadSettings(context).thirdPartyCookiesEnabled

    @Synchronized
    fun setThirdPartyCookiesEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_THIRD_PARTY_COOKIES_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(thirdPartyCookiesEnabled = enabled) }
    }

    /**
     * Persisted DOM-storage setting (Via parity).
     * Default on — sites keep sign-in tokens and app
     * state there; Joe turns it off only for browsing
     * that should leave no site data behind.
     */
    fun isDomStorageEnabled(context: Context): Boolean = getOrLoadSettings(context).domStorageEnabled

    @Synchronized
    fun setDomStorageEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_DOM_STORAGE_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(domStorageEnabled = enabled) }
    }

    /**
     * Persisted media-autoplay setting (Via parity).
     * Default off — the platform default; audio and
     * video wait for a key press unless Joe turns
     * autoplay on.
     */
    fun isMediaAutoplayEnabled(context: Context): Boolean = getOrLoadSettings(context).mediaAutoplayEnabled

    @Synchronized
    fun setMediaAutoplayEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_MEDIA_AUTOPLAY_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(mediaAutoplayEnabled = enabled) }
    }

    /**
     * Persisted safe-browsing setting (Via parity).
     * Default on — the platform default; known
     * dangerous sites stay blocked unless Joe turns
     * the checks off.
     */
    fun isSafeBrowsingEnabled(context: Context): Boolean = getOrLoadSettings(context).safeBrowsingEnabled

    @Synchronized
    fun setSafeBrowsingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SAFE_BROWSING_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(safeBrowsingEnabled = enabled) }
    }

    /**
     * Persisted mixed-content setting (Via parity).
     * Default off — the platform default; insecure
     * parts of secure pages stay blocked unless Joe
     * turns mixed content on.
     */
    fun isMixedContentEnabled(context: Context): Boolean = getOrLoadSettings(context).mixedContentEnabled

    @Synchronized
    fun setMixedContentEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_MIXED_CONTENT_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(mixedContentEnabled = enabled) }
    }

    /**
     * Persisted offline-mode setting (Via parity).
     * Default off — pages load from the network unless
     * Joe turns offline mode on to read from cache only.
     */
    fun isOfflineModeEnabled(context: Context): Boolean = getOrLoadSettings(context).offlineModeEnabled

    @Synchronized
    fun setOfflineModeEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_OFFLINE_MODE_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(offlineModeEnabled = enabled) }
    }

    /**
     * Persisted pop-up windows setting (Via parity).
     * Default off — page scripts cannot open windows by
     * themselves unless Joe turns pop-ups on.
     */
    fun isPopupsEnabled(context: Context): Boolean = getOrLoadSettings(context).popupsEnabled

    @Synchronized
    fun setPopupsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_POPUPS_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(popupsEnabled = enabled) }
    }

    /**
     * Persisted content access setting (Via parity).
     * Default on — the platform default TeleFlip has
     * always shipped; turning it off stops pages loading
     * data other apps publish.
     */
    fun isContentAccessEnabled(context: Context): Boolean = getOrLoadSettings(context).contentAccessEnabled

    @Synchronized
    fun setContentAccessEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_CONTENT_ACCESS_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(contentAccessEnabled = enabled) }
    }

    /**
     * Persisted text encoding (Via parity). Sanitized on
     * read via [BrowserTextEncoding.fromId], so a stale or
     * hand-edited value falls back to UTF-8.
     */
    fun getTextEncoding(context: Context): BrowserTextEncoding = getOrLoadSettings(context).textEncoding

    @Synchronized
    fun setTextEncoding(
        context: Context,
        choice: BrowserTextEncoding,
    ) {
        getPrefs(context).edit().putString(PREF_TEXT_ENCODING, choice.id).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(textEncoding = choice) }
    }

    /**
     * Persisted minimum font size (Via parity). Sanitized
     * on read via [BrowserFontSizePolicy.MINIMUM], so a stale
     * or hand-edited value falls back to a ladder step.
     */
    fun getMinFontSize(context: Context): Int = getOrLoadSettings(context).minFontSize

    @Synchronized
    fun setMinFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_MIN_FONT_SIZE, size).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(minFontSize = BrowserFontSizePolicy.MINIMUM.sanitize(size)) }
    }

    /**
     * Persisted default font size (Via parity). Sanitized
     * on read via [BrowserFontSizePolicy.DEFAULT], so a
     * stale or hand-edited value falls back to a ladder
     * step.
     */
    fun getDefaultFontSize(context: Context): Int = getOrLoadSettings(context).defaultFontSize

    @Synchronized
    fun setDefaultFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_DEFAULT_FONT_SIZE, size).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(defaultFontSize = BrowserFontSizePolicy.DEFAULT.sanitize(size)) }
    }

    /**
     * Persisted fixed font size (Via parity). Sanitized
     * on read via [BrowserFontSizePolicy.FIXED], so a
     * stale or hand-edited value falls back to a ladder
     * step.
     */
    fun getFixedFontSize(context: Context): Int = getOrLoadSettings(context).fixedFontSize

    @Synchronized
    fun setFixedFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_FIXED_FONT_SIZE, size).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(fixedFontSize = BrowserFontSizePolicy.FIXED.sanitize(size)) }
    }

    /**
     * Persisted minimum logical font size (Via parity).
     * Sanitized on read via
     * [BrowserFontSizePolicy.MINIMUM_LOGICAL], so a stale
     * or hand-edited value falls back to a ladder step.
     */
    fun getMinLogicalFontSize(context: Context): Int = getOrLoadSettings(context).minLogicalFontSize

    @Synchronized
    fun setMinLogicalFontSize(
        context: Context,
        size: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_MIN_LOGICAL_FONT_SIZE, size).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(minLogicalFontSize = BrowserFontSizePolicy.MINIMUM_LOGICAL.sanitize(size)) }
    }

    /**
     * Persisted standard font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.STANDARD], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getStandardFontFamily(context: Context): String = getOrLoadSettings(context).standardFontFamily

    @Synchronized
    fun setStandardFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_STANDARD_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(standardFontFamily = BrowserFontFamilyPolicy.STANDARD.sanitize(family)) }
    }

    /**
     * Persisted fixed font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.FIXED], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getFixedFontFamily(context: Context): String = getOrLoadSettings(context).fixedFontFamily

    @Synchronized
    fun setFixedFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_FIXED_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(fixedFontFamily = BrowserFontFamilyPolicy.FIXED.sanitize(family)) }
    }

    /**
     * Persisted serif font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.SERIF], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getSerifFontFamily(context: Context): String = getOrLoadSettings(context).serifFontFamily

    @Synchronized
    fun setSerifFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_SERIF_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(serifFontFamily = BrowserFontFamilyPolicy.SERIF.sanitize(family)) }
    }

    /**
     * Persisted sans-serif font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.SANS_SERIF], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getSansSerifFontFamily(context: Context): String = getOrLoadSettings(context).sansSerifFontFamily

    @Synchronized
    fun setSansSerifFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_SANS_SERIF_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(sansSerifFontFamily = BrowserFontFamilyPolicy.SANS_SERIF.sanitize(family)) }
    }

    /**
     * Persisted cursive font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.CURSIVE], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getCursiveFontFamily(context: Context): String = getOrLoadSettings(context).cursiveFontFamily

    @Synchronized
    fun setCursiveFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_CURSIVE_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(cursiveFontFamily = BrowserFontFamilyPolicy.CURSIVE.sanitize(family)) }
    }

    /**
     * Persisted fantasy font family (Via parity).
     * Sanitized on read via
     * [BrowserFontFamilyPolicy.FANTASY], so a stale
     * or hand-edited value falls back to the default.
     */
    fun getFantasyFontFamily(context: Context): String = getOrLoadSettings(context).fantasyFontFamily

    @Synchronized
    fun setFantasyFontFamily(
        context: Context,
        family: String,
    ) {
        getPrefs(context).edit().putString(PREF_FANTASY_FONT_FAMILY, family).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(fantasyFontFamily = BrowserFontFamilyPolicy.FANTASY.sanitize(family)) }
    }

    /**
     * Persisted page layout (Via parity). Sanitized
     * on read via [BrowserCyclePolicies.LAYOUT_ALGORITHM],
     * so a stale or hand-edited value falls back to
     * the default.
     */
    fun getLayoutAlgorithm(context: Context): String = getOrLoadSettings(context).layoutAlgorithm

    @Synchronized
    fun setLayoutAlgorithm(
        context: Context,
        layout: String,
    ) {
        getPrefs(context).edit().putString(PREF_LAYOUT_ALGORITHM, layout).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(layoutAlgorithm = BrowserCyclePolicies.LAYOUT_ALGORITHM.sanitize(layout)) }
    }

    /**
     * Persisted offscreen pre-raster setting.
     * Default off — the platform default; pages
     * draw as Joe scrolls unless he turns
     * pre-rendering on for smoother scrolling at
     * the cost of more memory.
     */
    fun isOffscreenPreRasterEnabled(context: Context): Boolean = getOrLoadSettings(context).offscreenPreRasterEnabled

    @Synchronized
    fun setOffscreenPreRasterEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_OFFSCREEN_PRE_RASTER_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(offscreenPreRasterEnabled = enabled) }
    }

    /**
     * Persisted scroll-bars setting.
     * Default on — the platform default; the
     * position indicators show while Joe scrolls
     * unless he turns them off for the full
     * screen width.
     */
    fun isScrollBarsEnabled(context: Context): Boolean = getOrLoadSettings(context).scrollBarsEnabled

    @Synchronized
    fun setScrollBarsEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SCROLL_BARS_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarsEnabled = enabled) }
    }

    /**
     * Persisted edge-glow setting.
     * Default on — the platform default; page
     * ends glow when scrolled past unless Joe
     * turns the effect off.
     */
    fun isEdgeGlowEnabled(context: Context): Boolean = getOrLoadSettings(context).edgeGlowEnabled

    @Synchronized
    fun setEdgeGlowEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_EDGE_GLOW_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(edgeGlowEnabled = enabled) }
    }

    /**
     * Persisted scroll-bar style. Default
     * inside-overlay — the platform default;
     * sanitized on read via [BrowserCyclePolicies.SCROLL_BAR_STYLE],
     * so a stale value reads as the default.
     */
    fun getScrollBarStyle(context: Context): String = getOrLoadSettings(context).scrollBarStyle

    @Synchronized
    fun setScrollBarStyle(
        context: Context,
        style: String,
    ) {
        getPrefs(context).edit().putString(PREF_SCROLL_BAR_STYLE, style).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarStyle = BrowserCyclePolicies.SCROLL_BAR_STYLE.sanitize(style)) }
    }

    /**
     * Persisted scroll-bar side. Default right —
     * the platform default; sanitized on read via
     * [BrowserCyclePolicies.SCROLL_BAR_SIDE], so a stale value
     * reads as the default.
     */
    fun getScrollBarSide(context: Context): String = getOrLoadSettings(context).scrollBarSide

    @Synchronized
    fun setScrollBarSide(
        context: Context,
        side: String,
    ) {
        getPrefs(context).edit().putString(PREF_SCROLL_BAR_SIDE, side).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarSide = BrowserCyclePolicies.SCROLL_BAR_SIDE.sanitize(side)) }
    }

    /**
     * Persisted scroll-bar fading setting.
     * Default on — the platform default; bars
     * fade when not scrolling unless Joe turns
     * fading off to keep them always visible.
     */
    fun isScrollBarFadingEnabled(context: Context): Boolean = getOrLoadSettings(context).scrollBarFadingEnabled

    @Synchronized
    fun setScrollBarFadingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SCROLL_BAR_FADING_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarFadingEnabled = enabled) }
    }

    /**
     * Persisted scroll-bar fade delay in
     * milliseconds. Default 300 — the platform
     * default; longer delays keep the bars up
     * after scrolling so the reading position
     * stays glanceable.
     */
    fun scrollBarFadeDelayMs(context: Context): Int = getOrLoadSettings(context).scrollBarFadeDelayMs

    @Synchronized
    fun setScrollBarFadeDelayMs(
        context: Context,
        delayMs: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_FADE_DELAY_MS, delayMs).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarFadeDelayMs = delayMs) }
    }

    /**
     * Persisted scroll-bar fade duration in
     * milliseconds. Default 250 — the platform
     * default; longer durations dissolve the bars
     * slowly enough that the reading position is
     * still catchable as they leave.
     */
    fun scrollBarFadeDurationMs(context: Context): Int = getOrLoadSettings(context).scrollBarFadeDurationMs

    @Synchronized
    fun setScrollBarFadeDurationMs(
        context: Context,
        durationMs: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_FADE_DURATION_MS, durationMs).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarFadeDurationMs = durationMs) }
    }

    /**
     * Persisted scroll-bar size in dp. Default 0 —
     * the size the WebView shipped with, captured
     * and restored exactly by the controller; the
     * wider steps make the thumb easier to spot on
     * a narrow flip-phone screen.
     */
    fun scrollBarSizeDp(context: Context): Int = getOrLoadSettings(context).scrollBarSizeDp

    @Synchronized
    fun setScrollBarSizeDp(
        context: Context,
        sizeDp: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_SCROLL_BAR_SIZE_DP, sizeDp).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(scrollBarSizeDp = sizeDp) }
    }

    /**
     * Persisted cache mode (the WebSettings constant
     * itself). Default -1 — LOAD_DEFAULT, the
     * behaviour TeleFlip has always shipped; the
     * prefer-saved step keeps pages readable on a
     * slow or flaky signal.
     */
    fun cacheMode(context: Context): Int = getOrLoadSettings(context).cacheMode

    @Synchronized
    fun setCacheMode(
        context: Context,
        mode: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_CACHE_MODE, mode).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(cacheMode = mode) }
    }

    /**
     * Persisted fit-page-width setting. Default off
     * — the platform default TeleFlip has always
     * shipped; on zooms wide pages out to fit the
     * flip-phone screen instead of cutting off
     * their right-hand side.
     */
    fun isFitPageWidthEnabled(context: Context): Boolean = getOrLoadSettings(context).fitPageWidthEnabled

    @Synchronized
    fun setFitPageWidthEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_FIT_PAGE_WIDTH_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(fitPageWidthEnabled = enabled) }
    }

    /**
     * Persisted software-rendering setting. Default
     * off — the platform default TeleFlip has always
     * shipped; on draws pages in software instead of
     * with the graphics hardware, the escape hatch
     * for pages that draw blank or garbled.
     */
    fun isSoftwareRenderingEnabled(context: Context): Boolean = getOrLoadSettings(context).softwareRenderingEnabled

    @Synchronized
    fun setSoftwareRenderingEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        getPrefs(context).edit().putBoolean(PREF_SOFTWARE_RENDERING_ENABLED, enabled).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(softwareRenderingEnabled = enabled) }
    }

    /**
     * Persisted page-background colour. Default
     * opaque white (-1) — the platform background
     * TeleFlip has always shipped; black and dark
     * grey kill the white flash while a page loads
     * and sit behind pages that paint no background
     * of their own.
     */
    fun pageBackgroundColour(context: Context): Int = getOrLoadSettings(context).pageBackgroundColour

    @Synchronized
    fun setPageBackgroundColour(
        context: Context,
        colour: Int,
    ) {
        getPrefs(context).edit().putInt(PREF_PAGE_BACKGROUND_COLOUR, colour).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(pageBackgroundColour = colour) }
    }

    /**
     * Persisted homepage (Via parity). Sanitized on read via
     * [BrowserHomepage], so a stale or hand-edited value reads
     * as no homepage instead of loading something unexpected.
     */
    fun getHomepage(context: Context): String? = getOrLoadSettings(context).homepage

    @Synchronized
    fun setHomepage(
        context: Context,
        url: String,
    ) {
        getPrefs(context).edit().putString(PREF_HOMEPAGE, url).apply()
        dirty.set(true)
        updateSnapshotIfLoaded { it.copy(homepage = BrowserHomepage.sanitize(url)) }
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

    /**
     * Synchronously flushes any pending asynchronous SharedPreferences edits to disk.
     * Returns `true` immediately without disk I/O when no writes are pending.
     */
    @Synchronized
    fun flush(context: Context): Boolean {
        if (!dirty.get()) return true
        val committed = getPrefs(context).edit().commit()
        if (committed) {
            dirty.set(false)
        }
        return committed
    }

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
        dirty.set(true)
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
private const val PREF_LINK_ROUTING_MODE = "pref_browser_link_routing_mode"

private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

private fun loadSettingsSnapshot(prefs: SharedPreferences): BrowserSettingsSnapshot {
    val desktopModeEnabled = prefs.getBoolean(PREF_DESKTOP_MODE_ENABLED, false)
    return BrowserSettingsSnapshot(
        textZoom = BrowserZoomHelper.sanitize(prefs.getInt(PREF_TEXT_ZOOM, BrowserZoomHelper.DEFAULT_ZOOM)),
        javaScriptEnabled = prefs.getBoolean(PREF_JAVASCRIPT_ENABLED, true),
        searchEngine = BrowserSearchEngine.fromId(prefs.getString(PREF_SEARCH_ENGINE, null)),
        desktopModeEnabled = desktopModeEnabled,
        userAgentChoice = BrowserUserAgent.fromId(prefs.getString(PREF_USER_AGENT, null), desktopModeEnabled),
        imagesEnabled = prefs.getBoolean(PREF_IMAGES_ENABLED, true),
        adBlockEnabled = prefs.getBoolean(PREF_AD_BLOCK_ENABLED, true),
        nightModeEnabled = prefs.getBoolean(PREF_NIGHT_MODE_ENABLED, false),
        keepScreenOnEnabled = prefs.getBoolean(PREF_KEEP_SCREEN_ON_ENABLED, false),
        cookiesEnabled = prefs.getBoolean(PREF_COOKIES_ENABLED, true),
        thirdPartyCookiesEnabled = prefs.getBoolean(PREF_THIRD_PARTY_COOKIES_ENABLED, false),
        domStorageEnabled = prefs.getBoolean(PREF_DOM_STORAGE_ENABLED, true),
        mediaAutoplayEnabled = prefs.getBoolean(PREF_MEDIA_AUTOPLAY_ENABLED, false),
        safeBrowsingEnabled = prefs.getBoolean(PREF_SAFE_BROWSING_ENABLED, true),
        mixedContentEnabled = prefs.getBoolean(PREF_MIXED_CONTENT_ENABLED, false),
        offlineModeEnabled = prefs.getBoolean(PREF_OFFLINE_MODE_ENABLED, false),
        popupsEnabled = prefs.getBoolean(PREF_POPUPS_ENABLED, false),
        contentAccessEnabled = prefs.getBoolean(PREF_CONTENT_ACCESS_ENABLED, true),
        textEncoding = BrowserTextEncoding.fromId(prefs.getString(PREF_TEXT_ENCODING, null)),
        minFontSize =
            BrowserFontSizePolicy.MINIMUM.sanitize(
                prefs.getInt(PREF_MIN_FONT_SIZE, BrowserFontSizePolicy.MINIMUM.defaultSize),
            ),
        defaultFontSize =
            BrowserFontSizePolicy.DEFAULT.sanitize(
                prefs.getInt(PREF_DEFAULT_FONT_SIZE, BrowserFontSizePolicy.DEFAULT.defaultSize),
            ),
        fixedFontSize =
            BrowserFontSizePolicy.FIXED.sanitize(
                prefs.getInt(PREF_FIXED_FONT_SIZE, BrowserFontSizePolicy.FIXED.defaultSize),
            ),
        minLogicalFontSize =
            BrowserFontSizePolicy.MINIMUM_LOGICAL.sanitize(
                prefs.getInt(PREF_MIN_LOGICAL_FONT_SIZE, BrowserFontSizePolicy.MINIMUM_LOGICAL.defaultSize),
            ),
        standardFontFamily =
            BrowserFontFamilyPolicy.STANDARD.sanitize(
                prefs.getString(PREF_STANDARD_FONT_FAMILY, BrowserFontFamilyPolicy.STANDARD.defaultFamily),
            ),
        fixedFontFamily =
            BrowserFontFamilyPolicy.FIXED.sanitize(
                prefs.getString(PREF_FIXED_FONT_FAMILY, BrowserFontFamilyPolicy.FIXED.defaultFamily),
            ),
        serifFontFamily =
            BrowserFontFamilyPolicy.SERIF.sanitize(
                prefs.getString(PREF_SERIF_FONT_FAMILY, BrowserFontFamilyPolicy.SERIF.defaultFamily),
            ),
        sansSerifFontFamily =
            BrowserFontFamilyPolicy.SANS_SERIF.sanitize(
                prefs.getString(PREF_SANS_SERIF_FONT_FAMILY, BrowserFontFamilyPolicy.SANS_SERIF.defaultFamily),
            ),
        cursiveFontFamily =
            BrowserFontFamilyPolicy.CURSIVE.sanitize(
                prefs.getString(PREF_CURSIVE_FONT_FAMILY, BrowserFontFamilyPolicy.CURSIVE.defaultFamily),
            ),
        fantasyFontFamily =
            BrowserFontFamilyPolicy.FANTASY.sanitize(
                prefs.getString(PREF_FANTASY_FONT_FAMILY, BrowserFontFamilyPolicy.FANTASY.defaultFamily),
            ),
        layoutAlgorithm =
            BrowserCyclePolicies.LAYOUT_ALGORITHM.sanitize(
                prefs.getString(PREF_LAYOUT_ALGORITHM, BrowserCyclePolicies.LAYOUT_ALGORITHM.defaultValue),
            ),
        offscreenPreRasterEnabled = prefs.getBoolean(PREF_OFFSCREEN_PRE_RASTER_ENABLED, false),
        scrollBarsEnabled = prefs.getBoolean(PREF_SCROLL_BARS_ENABLED, true),
        edgeGlowEnabled = prefs.getBoolean(PREF_EDGE_GLOW_ENABLED, true),
        scrollBarStyle =
            BrowserCyclePolicies.SCROLL_BAR_STYLE.sanitize(
                prefs.getString(PREF_SCROLL_BAR_STYLE, BrowserCyclePolicies.SCROLL_BAR_STYLE.defaultValue),
            ),
        scrollBarSide =
            BrowserCyclePolicies.SCROLL_BAR_SIDE.sanitize(
                prefs.getString(PREF_SCROLL_BAR_SIDE, BrowserCyclePolicies.SCROLL_BAR_SIDE.defaultValue),
            ),
        scrollBarFadingEnabled = prefs.getBoolean(PREF_SCROLL_BAR_FADING_ENABLED, true),
        scrollBarFadeDelayMs = prefs.getInt(PREF_SCROLL_BAR_FADE_DELAY_MS, 300),
        scrollBarFadeDurationMs = prefs.getInt(PREF_SCROLL_BAR_FADE_DURATION_MS, 250),
        scrollBarSizeDp = prefs.getInt(PREF_SCROLL_BAR_SIZE_DP, 0),
        cacheMode = prefs.getInt(PREF_CACHE_MODE, -1),
        fitPageWidthEnabled = prefs.getBoolean(PREF_FIT_PAGE_WIDTH_ENABLED, false),
        softwareRenderingEnabled = prefs.getBoolean(PREF_SOFTWARE_RENDERING_ENABLED, false),
        pageBackgroundColour = prefs.getInt(PREF_PAGE_BACKGROUND_COLOUR, -1),
        homepage = BrowserHomepage.sanitize(prefs.getString(PREF_HOMEPAGE, null)),
        linkRoutingMode = LinkRoutingMode.fromId(prefs.getString(PREF_LINK_ROUTING_MODE, null)),
    )
}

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
