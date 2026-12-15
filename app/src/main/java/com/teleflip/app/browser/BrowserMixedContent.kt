package com.teleflip.app.browser

/**
 * Mixed-content rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Mixed content is the insecure (http) parts of a secure
 * (https) page — images, scripts, frames loaded without
 * encryption inside an encrypted page. The choice
 * defaults off — the platform default TeleFlip has
 * always shipped, so those parts stay blocked. Turning
 * it on lets a secure page that still pulls pieces over
 * plain http render whole, at the cost of those pieces
 * travelling unencrypted. A mini-app session never
 * enables it whatever the stored choice says: a mini
 * app is someone else's page inside TeleFlip, so its
 * secure pages keep their insecure parts blocked.
 */
object BrowserMixedContent {
    /** Whether insecure parts of secure pages may load. */
    fun effective(
        storedEnabled: Boolean,
        allowMixedContentToggle: Boolean,
    ): Boolean = allowMixedContentToggle && storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🔓 Mixed content: on" else "🔓 Mixed content: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Mixed content on — insecure parts of secure pages can load"
        } else {
            "Mixed content off — insecure parts of secure pages are blocked"
        }
}
