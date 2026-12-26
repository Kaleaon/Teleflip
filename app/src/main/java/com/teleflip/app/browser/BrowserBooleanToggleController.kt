package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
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
