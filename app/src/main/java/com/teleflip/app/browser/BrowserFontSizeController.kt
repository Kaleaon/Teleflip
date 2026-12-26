package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser font size controller (Via-browser parity),
 * owned outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (defaulting to [policy]'s platform default)
 * is applied to this session's [WebView] at construction — before
 * any page loads — and each menu tap cycles to the next step,
 * persists it, and reloads the page so text is re-laid-out at the
 * new size.
 *
 * A mini-app session ([allowFontSizeChoice] false) always keeps the
 * default and never shows the entry, so a mini app keeps the exact
 * behaviour it shipped with whatever the stored choice says.
 */
class BrowserFontSizeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val policy: BrowserFontSizePolicy,
    private val readStoredSize: (Context) -> Int,
    private val writeStoredSize: (Context, Int) -> Unit,
    private val applyWebSettingsSize: (WebSettings, Int) -> Unit,
    private val allowFontSizeChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Int =
        policy.effective(
            readStoredSize(context),
            allowFontSizeChoice,
        )

    fun cycle() {
        if (!allowFontSizeChoice) return
        val size = policy.next(current())
        writeStoredSize(context, size)
        apply(size)
        webView.reload()
        announce(policy.announcement(size))
    }

    /** The font size entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFontSizeChoice) return
        options.add(MenuOption(options.size + 1, policy.menuLabel(current())) { cycle() })
    }

    private fun apply(size: Int) {
        applyWebSettingsSize(webView.settings, size)
    }
}
