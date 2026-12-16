// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * HTTP sign-in prompts (a page answering 401 and
 * asking for a username and password), kept pure so
 * the wording rules are unit-testable without a
 * WebView.
 *
 * No onReceivedHttpAuthRequest handler was
 * installed, so the platform default cancelled
 * every such request: a password-protected page
 * (a router, a NAS, a members-only site) simply
 * never loaded, with nothing on screen saying
 * why. Now the site is named first, the realm the
 * server sent is trimmed, stripped of control
 * characters, and capped so it cannot bury the
 * question, and a missing host or realm still
 * reads as a plain sign-in ask.
 *
 * Nothing typed here is stored: the answer goes
 * to the one request that asked, and the next
 * visit asks again. Saving website passwords is
 * a bigger decision than this prompt.
 */
object BrowserHttpAuth {
    /** Longest realm shown; the rest is cut. */
    const val MAX_REALM_LENGTH = 80

    /**
     * The site named in the prompt title: the host
     * the request came from, trimmed, or empty when
     * the platform sent none usable (the caller then
     * shows its own plain wording).
     */
    fun hostLabel(host: String?): String = host?.trim().orEmpty()

    /**
     * The server's realm as shown: control
     * characters removed, trimmed, capped at
     * [MAX_REALM_LENGTH] with an ellipsis when cut,
     * and empty when the server sent nothing usable.
     */
    fun realmText(realm: String?): String {
        val cleaned =
            realm
                .orEmpty()
                .filterNot { it.isISOControl() }
                .trim()
        if (cleaned.length <= MAX_REALM_LENGTH) return cleaned
        return cleaned.take(MAX_REALM_LENGTH).trimEnd() + "…"
    }
}
