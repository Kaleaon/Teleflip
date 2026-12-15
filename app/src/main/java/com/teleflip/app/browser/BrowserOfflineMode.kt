package com.teleflip.app.browser

/**
 * Offline-mode rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Offline mode stops the browser loading anything from
 * the network: pages already in the cache still open,
 * everything else fails instead of fetching. The choice
 * defaults off — the behaviour TeleFlip has always
 * shipped, so pages load from the network as usual.
 * Turning it on is for reading saved pages without
 * spending data, or checking what is actually cached.
 * A mini-app session never enables it whatever the
 * stored choice says: a mini app is someone else's page
 * inside TeleFlip, and cutting its network would break
 * it for a choice Joe made for his own browsing.
 */
object BrowserOfflineMode {
    /** Whether network loads are blocked in this session. */
    fun effective(
        storedEnabled: Boolean,
        allowOfflineToggle: Boolean,
    ): Boolean = allowOfflineToggle && storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "📴 Offline mode: on" else "📴 Offline mode: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Offline mode on — only pages already saved on the phone will load"
        } else {
            "Offline mode off — pages load from the network again"
        }
}
