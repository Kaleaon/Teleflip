package com.teleflip.app.browser

/**
 * Media-autoplay rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Autoplay is where a page starts audio or video on its
 * own, so the choice defaults off — the platform default
 * TeleFlip has always shipped, where media waits for a
 * key press. Turning it on lets sites play media without
 * that press, at the cost of surprise sound and data use
 * on a metered flip-phone connection. A mini-app session
 * never enables it whatever the stored choice says:
 * media there still waits for a press, so opening a mini
 * app cannot start sound Joe did not ask for.
 */
object BrowserMediaAutoplay {
    /** Whether media may autoplay. */
    fun effective(
        storedEnabled: Boolean,
        allowMediaAutoplayToggle: Boolean,
    ): Boolean = allowMediaAutoplayToggle && storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "▶️ Media autoplay: on" else "▶️ Media autoplay: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Media autoplay on — sites can play audio and video on their own"
        } else {
            "Media autoplay off — audio and video wait for a key press"
        }
}
