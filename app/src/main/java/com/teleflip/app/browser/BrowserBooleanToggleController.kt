package com.teleflip.app.browser

import android.content.Context
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Shared browser boolean toggle controller (Via-browser parity),
 * owned outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice is applied to this session's [WebView] at
 * construction — before any page loads — and each menu tap flips
 * it, persists it, applies it, reloads the page when
 * [BrowserBooleanTogglePolicy.reloadOnToggle] is true, and
 * announces the new state.
 *
 * A mini-app session ([allowToggle] false) always keeps [policy]'s
 * [BrowserBooleanTogglePolicy.miniAppDefault] and never shows the
 * entry, so a mini app keeps the exact behaviour it shipped with
 * whatever the stored choice says.
 */
class BrowserBooleanToggleController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val policy: BrowserBooleanTogglePolicy,
    private val readStored: (Context) -> Boolean,
    private val writeStored: (Context, Boolean) -> Unit,
    private val applySetting: (WebView, Boolean) -> Unit,
    private val allowToggle: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Boolean =
        policy.effective(
            readStored(context),
            allowToggle,
        )

    fun toggle() {
        if (!allowToggle) return
        val enabled = !current()
        writeStored(context, enabled)
        apply(enabled)
        if (policy.reloadOnToggle) {
            webView.reload()
        }
        announce(policy.announcement(enabled))
    }

    /** The toggle entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowToggle) return
        options.add(MenuOption(options.size + 1, policy.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        applySetting(webView, enabled)
    }
}

internal fun createBrowserBooleanToggleControllers(
    webView: WebView,
    context: Context,
    announce: (String) -> Unit,
    allowToggle: Boolean,
): Map<BrowserBooleanTogglePolicy, BrowserBooleanToggleController> {
    fun entry(
        policy: BrowserBooleanTogglePolicy,
        read: (Context) -> Boolean,
        write: (Context, Boolean) -> Unit,
        apply: (WebView, Boolean) -> Unit,
    ) = policy to BrowserBooleanToggleController(webView, context, announce, policy, read, write, apply, allowToggle)

    return mapOf(
        entry(
            BrowserBooleanTogglePolicy.KEEP_SCREEN_ON,
            BrowserStorage::isKeepScreenOnEnabled,
            BrowserStorage::setKeepScreenOnEnabled,
        ) { w, on -> w.keepScreenOn = on },
        entry(
            BrowserBooleanTogglePolicy.COOKIES,
            BrowserStorage::isCookiesEnabled,
            BrowserStorage::setCookiesEnabled,
        ) { _, on -> CookieManager.getInstance().setAcceptCookie(on) },
        entry(
            BrowserBooleanTogglePolicy.THIRD_PARTY_COOKIES,
            BrowserStorage::isThirdPartyCookiesEnabled,
            BrowserStorage::setThirdPartyCookiesEnabled,
        ) { w, on -> CookieManager.getInstance().setAcceptThirdPartyCookies(w, on) },
        entry(
            BrowserBooleanTogglePolicy.DOM_STORAGE,
            BrowserStorage::isDomStorageEnabled,
            BrowserStorage::setDomStorageEnabled,
        ) { w, on -> w.settings.domStorageEnabled = on },
        entry(
            BrowserBooleanTogglePolicy.MEDIA_AUTOPLAY,
            BrowserStorage::isMediaAutoplayEnabled,
            BrowserStorage::setMediaAutoplayEnabled,
        ) { w, on -> w.settings.mediaPlaybackRequiresUserGesture = !on },
        entry(
            BrowserBooleanTogglePolicy.SAFE_BROWSING,
            BrowserStorage::isSafeBrowsingEnabled,
            BrowserStorage::setSafeBrowsingEnabled,
        ) { w, on -> w.settings.safeBrowsingEnabled = on },
        entry(
            BrowserBooleanTogglePolicy.MIXED_CONTENT,
            BrowserStorage::isMixedContentEnabled,
            BrowserStorage::setMixedContentEnabled,
        ) { w, on ->
            w.settings.mixedContentMode =
                if (on) WebSettings.MIXED_CONTENT_ALWAYS_ALLOW else WebSettings.MIXED_CONTENT_NEVER_ALLOW
        },
        entry(
            BrowserBooleanTogglePolicy.OFFLINE_MODE,
            BrowserStorage::isOfflineModeEnabled,
            BrowserStorage::setOfflineModeEnabled,
        ) { w, on -> w.settings.blockNetworkLoads = on },
        entry(
            BrowserBooleanTogglePolicy.POPUPS,
            BrowserStorage::isPopupsEnabled,
            BrowserStorage::setPopupsEnabled,
        ) { w, on -> w.settings.javaScriptCanOpenWindowsAutomatically = on },
        entry(
            BrowserBooleanTogglePolicy.CONTENT_ACCESS,
            BrowserStorage::isContentAccessEnabled,
            BrowserStorage::setContentAccessEnabled,
        ) { w, on -> w.settings.allowContentAccess = on },
        entry(
            BrowserBooleanTogglePolicy.SCROLL_BARS,
            BrowserStorage::isScrollBarsEnabled,
            BrowserStorage::setScrollBarsEnabled,
        ) { w, on ->
            w.isVerticalScrollBarEnabled = on
            w.isHorizontalScrollBarEnabled = on
        },
        entry(
            BrowserBooleanTogglePolicy.EDGE_GLOW,
            BrowserStorage::isEdgeGlowEnabled,
            BrowserStorage::setEdgeGlowEnabled,
        ) { w, on -> w.overScrollMode = if (on) View.OVER_SCROLL_ALWAYS else View.OVER_SCROLL_NEVER },
        entry(
            BrowserBooleanTogglePolicy.SCROLL_BAR_FADING,
            BrowserStorage::isScrollBarFadingEnabled,
            BrowserStorage::setScrollBarFadingEnabled,
        ) { w, on -> w.isScrollbarFadingEnabled = on },
        entry(
            BrowserBooleanTogglePolicy.FIT_PAGE_WIDTH,
            BrowserStorage::isFitPageWidthEnabled,
            BrowserStorage::setFitPageWidthEnabled,
        ) { w, on ->
            w.settings.useWideViewPort = on
            w.settings.loadWithOverviewMode = on
        },
    )
}
