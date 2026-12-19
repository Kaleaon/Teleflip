package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * Browser generic font family controller (Via-browser parity),
 * owned outside [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (defaulting to [policy]'s platform default)
 * is applied to this session's [WebView] at construction — before
 * any page loads — and each menu tap cycles to the next family,
 * persists it, and reloads the page so text is re-laid-out in the
 * new family.
 *
 * A mini-app session ([allowFamilyChoice] false) always keeps the
 * default and never shows the entry, so a mini app keeps the exact
 * behaviour it shipped with whatever the stored choice says.
 */
class BrowserFontFamilyController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val policy: BrowserFontFamilyPolicy,
    private val readStoredFamily: (Context) -> String,
    private val writeStoredFamily: (Context, String) -> Unit,
    private val applyWebSettingsFamily: (WebSettings, String) -> Unit,
    private val allowFamilyChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        policy.effective(
            readStoredFamily(context),
            allowFamilyChoice,
        )

    fun cycle() {
        if (!allowFamilyChoice) return
        val family = policy.next(current())
        writeStoredFamily(context, family)
        apply(family)
        webView.reload()
        announce(policy.announcement(family))
    }

    /** The font family entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowFamilyChoice) return
        options.add(MenuOption(options.size + 1, policy.menuLabel(current())) { cycle() })
    }

    private fun apply(family: String) {
        applyWebSettingsFamily(webView.settings, family)
    }
}
