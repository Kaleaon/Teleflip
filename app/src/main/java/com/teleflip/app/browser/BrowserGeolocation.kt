// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Web-page location requests, kept pure so the origin
 * labelling and the ask/deny rule are unit-testable
 * without a WebView.
 *
 * A page calling the Geolocation API gets nothing today:
 * the API is off by default in a WebView and no prompt
 * handler answers it, so a maps or weather page just
 * fails. Turning it on without a prompt would be worse —
 * the app already holds location permission for Telegram
 * location sharing, and that grant must never silently
 * extend to every web page. So each request is decided
 * on its own: with the phone-level permission missing,
 * the request is refused at once (the page is told no
 * promptly instead of hanging); with it present, Joe is
 * asked, naming the site, and the answer is never
 * remembered for the origin — the next request asks
 * again.
 */
object BrowserGeolocation {
    /** What happens to one location request from a page. */
    enum class Action {
        /** Ask Joe, naming the site; share only on his yes. */
        ASK,

        /** No phone-level location permission: refuse now. */
        DENY_NO_PERMISSION,
    }

    fun decide(hasLocationPermission: Boolean): Action = if (hasLocationPermission) Action.ASK else Action.DENY_NO_PERMISSION

    /**
     * The site name shown in the prompt: the origin
     * without its scheme or trailing slash, so the
     * question reads "example.com wants your location".
     * A blank or unusable origin never becomes an empty
     * question — it falls back to naming no site at all.
     */
    fun originLabel(origin: String?): String {
        val trimmed = origin?.trim().orEmpty()
        val withoutScheme = trimmed.substringAfter("://", trimmed)
        val label = withoutScheme.trimEnd('/').trim()
        return label.ifEmpty { "This site" }
    }
}
