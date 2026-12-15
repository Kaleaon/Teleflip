package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser desktop mode (Via-browser parity), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserLightModeController].
 *
 * Desktop mode presents [BrowserDesktopMode.DESKTOP_USER_AGENT]
 * and turns on the wide viewport, so sites serve their desktop
 * layout instead of the mobile one. The WebView's own default
 * agent is captured at construction, before anything is applied,
 * so turning desktop mode off restores exactly what the phone
 * would have sent. The choice persists in [BrowserStorage] and
 * is applied once per WebView at construction; toggling reloads,
 * since the agent only takes effect on the next load.
 *
 * Mini-app sessions never get desktop mode: a mini app expects
 * the phone's real agent, so the menu entry is hidden and the
 * persisted value is not applied ([allowDesktopMode] false).
 */
class BrowserDesktopModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowDesktopMode: Boolean = true,
) {
    private val defaultUserAgent: String = webView.settings.userAgentString ?: ""

    init {
        apply(isDesktopMode())
    }

    fun isDesktopMode(): Boolean = allowDesktopMode && BrowserStorage.isDesktopModeEnabled(context)

    fun toggle() {
        if (!allowDesktopMode) return
        val enabled = !isDesktopMode()
        BrowserStorage.setDesktopModeEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(if (enabled) "Desktop mode on" else "Desktop mode off")
    }

    /** The desktop-mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowDesktopMode) return
        options.add(
            MenuOption(options.size + 1, if (isDesktopMode()) "🖥 Desktop mode: on" else "🖥 Desktop mode: off") {
                toggle()
            },
        )
    }

    private fun apply(enabled: Boolean) {
        webView.settings.userAgentString = BrowserDesktopMode.userAgentFor(enabled, defaultUserAgent)
        webView.settings.useWideViewPort = enabled
        webView.settings.loadWithOverviewMode = enabled
    }
}
