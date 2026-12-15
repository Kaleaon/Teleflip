package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser mixed content (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode entries.
 *
 * The persisted choice (default off, the platform
 * default TeleFlip has always shipped) is applied to
 * this session's [WebView] at construction — before any
 * page loads — and on toggle, then the page reloads so
 * its insecure parts are re-decided under the new
 * setting.
 *
 * A mini-app session ([allowMixedContentToggle] false)
 * never enables mixed content and never shows the
 * toggle, so a mini app's secure pages keep their
 * insecure parts blocked whatever the stored choice
 * says.
 */
class BrowserMixedContentController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowMixedContentToggle: Boolean = true,
) {
    init {
        apply(isEnabled())
    }

    fun isEnabled(): Boolean =
        BrowserMixedContent.effective(
            BrowserStorage.isMixedContentEnabled(context),
            allowMixedContentToggle,
        )

    fun toggle() {
        if (!allowMixedContentToggle) return
        val enabled = !isEnabled()
        BrowserStorage.setMixedContentEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(BrowserMixedContent.announcement(enabled))
    }

    /** The mixed content entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowMixedContentToggle) return
        options.add(MenuOption(options.size + 1, BrowserMixedContent.menuLabel(isEnabled())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.settings.mixedContentMode =
            if (enabled) {
                WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            } else {
                WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
    }
}
