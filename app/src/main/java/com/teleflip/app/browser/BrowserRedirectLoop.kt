// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Redirect-loop wording rules, kept pure so they
 * are unit-testable without a WebView.
 *
 * No onTooManyRedirects handler was installed, so
 * a site bouncing a page back and forth (a broken
 * sign-in loop is the usual cause) was answered by
 * the platform default: the load cancelled
 * silently, leaving Joe on a blank or half-loaded
 * page with nothing saying why and no way to try
 * again from the keypad. Now the load is still
 * cancelled — continuing would only loop again —
 * but the keypad error page names the site and
 * offers Center to retry, like every other failed
 * load.
 */
object BrowserRedirectLoop {
    /**
     * The looping site's host for the error page,
     * or null when the address has no usable one;
     * the caller then names "this site". Only
     * http/https addresses with a dotted host
     * qualify, matching the history and save-page
     * rules, and the label is capped so a hostile
     * host cannot push the retry hint off a small
     * screen.
     */
    fun hostLabel(url: String?): String? = hostOf(url)?.take(MAX_HOST_LENGTH)?.trimEnd('.')

    /**
     * The address the error page's Center retry
     * reloads, or null when there is nothing safe
     * to retry: only a clean http/https address
     * with a dotted host is ever handed back, so
     * the retry can never be aimed at a local or
     * internal address by a looping page.
     */
    fun retryUrl(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        return trimmed.takeIf { hostOf(it) != null }
    }

    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank() || url.any { it.isISOControl() || it == ' ' }) return null
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority =
            url.substring(schemeEnd + 3)
                .takeWhile { it != '/' && it != '?' && it != '#' }
                .substringAfterLast('@')
                .lowercase()
        val host = authority.substringBefore(':')
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        return host
    }

    private const val MAX_HOST_LENGTH = 80
}
