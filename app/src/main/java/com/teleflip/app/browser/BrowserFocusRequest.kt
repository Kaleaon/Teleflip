// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser page focus-request rules, kept
 * pure so they are unit-testable without a
 * WebView.
 *
 * No onRequestFocus handler was installed,
 * so a page asking the host for display
 * and focus — the platform's one signal
 * that the page, not the chrome around it,
 * should take the keys — was silently
 * dropped, and the D-pad kept driving
 * whatever had focus before. Now the page
 * gets focus and the softkeys follow it,
 * with two guards a keypad needs more
 * than a touchscreen does: a page never
 * steals the keys while Joe is typing an
 * address (retyping a T9 address is the
 * expensive mistake here), and never
 * during fullscreen video, where Back is
 * the only key that should act. Nothing
 * is stored or logged; private-mode and
 * mini-app sessions follow the same rule.
 */
object BrowserFocusRequest {
    /** What a page's focus request should do. */
    enum class Decision { FOCUS_PAGE, KEEP_ADDRESS_BAR, KEEP_FULLSCREEN, ALREADY_FOCUSED }

    /**
     * The decision for one request, from
     * whether Joe is typing in the address
     * bar, whether fullscreen video is
     * showing, and whether the page already
     * has focus. Fullscreen wins over
     * typing, and typing wins over an
     * already-focused page: the guards are
     * checked before the no-op, so a
     * request that must not move focus is
     * never mistaken for one that need not.
     */
    fun decision(
        addressBarFocused: Boolean,
        fullscreen: Boolean,
        pageFocused: Boolean,
    ): Decision =
        when {
            fullscreen -> Decision.KEEP_FULLSCREEN
            addressBarFocused -> Decision.KEEP_ADDRESS_BAR
            pageFocused -> Decision.ALREADY_FOCUSED
            else -> Decision.FOCUS_PAGE
        }

    /**
     * What to announce for [decision], or
     * null to stay silent: only a focus
     * move Joe did not ask for is worth
     * saying, so he knows where the D-pad
     * now goes. A refused request says
     * nothing — the page asking must not
     * interrupt typing or a video either.
     */
    fun announcement(decision: Decision): String? = if (decision == Decision.FOCUS_PAGE) "Page focused" else null
}
