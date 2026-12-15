package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Browser user-agent presets (Via-browser parity), owned
 * outside [BrowserActivity] so the Activity stays under the
 * LargeClass threshold — the same split as
 * [BrowserLightModeController]. This controller began as the
 * desktop-mode toggle; the preset picker generalizes it, with
 * [BrowserUserAgent.DESKTOP] as the old desktop mode.
 *
 * The LSK menu entry opens a picker over [BrowserUserAgent]
 * (checkmark on the current preset, the same pattern as
 * [BrowserSearchEnginePicker]); choosing one persists it in
 * [BrowserStorage], applies its agent and wide-viewport
 * choice, and reloads, since the agent only takes effect on
 * the next load. The WebView's own default agent is captured
 * at construction, before anything is applied, so returning
 * to [BrowserUserAgent.DEFAULT] restores exactly what the
 * phone would have sent. Installs from before presets
 * existed migrate through [BrowserUserAgent.fromId]: the old
 * desktop-mode boolean reads as the desktop preset, and
 * writing a preset keeps that boolean in sync.
 *
 * Mini-app sessions never get a preset: a mini app expects
 * the phone's real agent, so the menu entry is hidden and
 * the persisted value is not applied ([allowDesktopMode]
 * false).
 */
class BrowserDesktopModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowDesktopMode: Boolean = true,
) {
    private val defaultUserAgent: String = webView.settings.userAgentString ?: ""

    init {
        if (allowDesktopMode) apply(currentChoice())
    }

    fun isDesktopMode(): Boolean = allowDesktopMode && currentChoice() == BrowserUserAgent.DESKTOP

    /** The user-agent entry for the LSK menu, dynamic label carrying the current preset. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowDesktopMode) return
        options.add(
            MenuOption(options.size + 1, "🖥 User agent: ${currentChoice().label}") {
                showPicker()
            },
        )
    }

    private fun currentChoice(): BrowserUserAgent = BrowserStorage.getUserAgentChoice(context)

    private fun showPicker() {
        val current = currentChoice()
        val options =
            BrowserUserAgent.entries.mapIndexed { index, choice ->
                MenuOption(index + 1, if (choice == current) "✓ ${choice.label}" else choice.label) {
                    choose(choice)
                }
            }
        OptionsMenuDialog(context, "User agent", options).show()
    }

    private fun choose(choice: BrowserUserAgent) {
        BrowserStorage.setUserAgentChoice(context, choice)
        apply(choice)
        webView.reload()
        announce("User agent: ${choice.label}")
    }

    private fun apply(choice: BrowserUserAgent) {
        webView.settings.userAgentString = choice.userAgentFor(defaultUserAgent)
        webView.settings.useWideViewPort = choice.wideViewport
        webView.settings.loadWithOverviewMode = choice.wideViewport
    }
}
