// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Fullscreen-video rules, kept pure so the decision is
 * unit-testable without a WebView.
 *
 * A page asking for fullscreen (an HTML5 video's
 * fullscreen button) hands the browser a custom view
 * to show. There is one page area and one Back key,
 * so one fullscreen view at a time: a second request
 * while one is showing is refused at once instead of
 * stacking a view Joe cannot get out of, and Back
 * leaves fullscreen before it does anything else —
 * the page behind it is never navigated away from
 * by the keypress that only meant to shrink the
 * video. Hiding when nothing is showing is a no-op,
 * because the platform may report the hide twice
 * (once from Back, once from the page itself).
 */
object BrowserFullscreenVideo {
    /** What the browser does with a fullscreen request. */
    enum class ShowAction {
        /** Show the custom view over the page area. */
        SHOW,

        /** One is already showing; refuse this one at once. */
        REFUSE_ALREADY_SHOWING,
    }

    /** The decision for one fullscreen request. */
    fun showAction(isShowing: Boolean): ShowAction = if (isShowing) ShowAction.REFUSE_ALREADY_SHOWING else ShowAction.SHOW

    /** Whether a hide report has a view to take down. */
    fun shouldHide(isShowing: Boolean): Boolean = isShowing

    /** Whether Back leaves fullscreen instead of the page. */
    fun backExitsFullscreen(isShowing: Boolean): Boolean = isShowing
}
