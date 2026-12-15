package com.teleflip.app.browser

import android.content.Context
import android.view.View
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser edge glow, owned outside
 * [BrowserActivity] behind [BrowserModeControllers]
 * like the other mode entries.
 *
 * The persisted choice (default on, the platform
 * default TeleFlip has always shipped) is applied
 * to this session's [WebView] at construction —
 * before any page loads — and each menu tap flips
 * it and persists it. No reload: over-scroll mode
 * is a view property, so the change shows on the
 * page being read straight away.
 *
 * A mini-app session ([allowEdgeGlowToggle]
 * false) always keeps it on and never shows the
 * entry, so a mini app keeps the exact appearance
 * it shipped with whatever the stored choice says.
 */
class BrowserEdgeGlowController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowEdgeGlowToggle: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): Boolean =
        BrowserEdgeGlow.effective(
            BrowserStorage.isEdgeGlowEnabled(context),
            allowEdgeGlowToggle,
        )

    fun toggle() {
        if (!allowEdgeGlowToggle) return
        val enabled = !current()
        BrowserStorage.setEdgeGlowEnabled(context, enabled)
        apply(enabled)
        announce(BrowserEdgeGlow.announcement(enabled))
    }

    /** The edge-glow entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowEdgeGlowToggle) return
        options.add(MenuOption(options.size + 1, BrowserEdgeGlow.menuLabel(current())) { toggle() })
    }

    private fun apply(enabled: Boolean) {
        webView.overScrollMode = if (enabled) View.OVER_SCROLL_ALWAYS else View.OVER_SCROLL_NEVER
    }
}
