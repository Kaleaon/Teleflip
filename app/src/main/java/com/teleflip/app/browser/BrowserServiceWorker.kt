// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Service-worker intercept rules, kept pure
 * so they are unit-testable without a
 * WebView.
 *
 * A page's service worker fetches on its
 * own, and those requests never pass
 * through the WebViewClient intercept the
 * ad-block sits in: no service-worker
 * client existed anywhere, so a tracker a
 * site routed through its worker loaded
 * even with ad-block on, while the same
 * request from the page itself was
 * blocked. Routing worker requests through
 * the same ad-block answer closes that
 * hole; the worker otherwise keeps
 * working, offline cache included.
 *
 * Only web requests are routed: http and
 * https with something after the scheme.
 * Anything else a worker might name —
 * data:, blob:, file:, a blank or missing
 * address — is left to the platform
 * untouched, exactly as the page path
 * leaves non-web links alone. Whether a
 * routed request is actually blocked is
 * the ad-block's own decision, toggle and
 * mini-app sessions included; this only
 * decides what reaches it.
 */
object BrowserServiceWorker {
    /**
     * Whether a service-worker request for
     * [url] goes through the ad-block
     * intercept: web schemes only.
     */
    fun shouldIntercept(url: String?): Boolean {
        val address = url?.trim().orEmpty()
        val scheme = address.substringBefore("://", missingDelimiterValue = "")
        val rest = address.substringAfter("://", missingDelimiterValue = "")
        return rest.isNotEmpty() && (scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true))
    }
}
