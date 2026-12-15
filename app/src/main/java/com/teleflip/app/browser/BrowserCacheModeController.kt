package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser cache-mode choice, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default
 * [BrowserCacheMode.DEFAULT_MODE], the behaviour
 * TeleFlip has always shipped) is applied to this
 * session's [WebView] at construction — before any
 * page loads — and each menu tap cycles it,
 * persists it, and reloads so the page being read
 * is re-decided under the new mode straight away.
 *
 * Private mode wins while it is on: it forces
 * LOAD_NO_CACHE, so cycling here only stores the
 * choice and neither applies nor reloads until
 * private mode is turned off, which restores the
 * stored choice (see [BrowserPrivateModeController]).
 * Offline mode is separate — it blocks network
 * loads outright, whatever the cache mode says.
 *
 * A mini-app session ([allowCacheChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app loads exactly as it
 * shipped whatever the stored choice says.
 */
class BrowserCacheModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val isPrivateModeOn: () -> Boolean = { false },
    private val allowCacheChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        BrowserCacheMode.effective(
            BrowserStorage.cacheMode(context),
            allowCacheChoice,
        )

    fun cycle() {
        if (!allowCacheChoice) return
        val mode = BrowserCacheMode.next(current())
        BrowserStorage.setCacheMode(context, mode)
        if (!isPrivateModeOn()) {
            apply(mode)
            webView.reload()
        }
        announce(BrowserCacheMode.announcement(mode, isPrivateModeOn()))
    }

    /** The cache entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowCacheChoice) return
        options.add(MenuOption(options.size + 1, BrowserCacheMode.menuLabel(current())) { cycle() })
    }

    private fun apply(mode: Int) {
        // The stored values are the WebSettings
        // constants themselves (see BrowserCacheMode);
        // the when keeps that mapping explicit and
        // anything unexpected on the shipped default.
        webView.settings.cacheMode =
            when (BrowserCacheMode.sanitize(mode)) {
                BrowserCacheMode.PREFER_SAVED_MODE -> WebSettings.LOAD_CACHE_ELSE_NETWORK
                BrowserCacheMode.ALWAYS_FRESH_MODE -> WebSettings.LOAD_NO_CACHE
                else -> WebSettings.LOAD_DEFAULT
            }
    }
}
