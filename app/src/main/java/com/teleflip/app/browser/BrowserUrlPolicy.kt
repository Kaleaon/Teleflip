// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * URL-scheme allow-list for the in-app browser (standards gap WEB-02).
 *
 * [BrowserActivity]'s `shouldOverrideUrlLoading` used to feed every tapped
 * link straight to `WebView.loadUrl`, whatever its scheme — `tel:`,
 * `file:`, `intent:`, `javascript:`, `data:` and anything else a page
 * links to. A `file:` link could probe local files, an `intent:` link
 * could fire an arbitrary component, and a `javascript:`/`data:` link is
 * a spoofing vector. This policy is the gate: only `http`/`https` (plus
 * the empty `about:blank` page) load in the WebView; `tel:`/`mailto:`/
 * `sms:` go to the phone's own apps and `tg:` goes to the OS handler
 * (TeleFlip's own in-app tg:// routing lands with the t.me deep-link
 * item); everything else is blocked with the same "Unsupported link
 * type" message the chat link router already uses ([LinkRouter]).
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserUrlPolicy {
    /** What the WebView client does with a tapped link. */
    enum class UrlAction {
        /** http/https (or about:blank): load it in the WebView. */
        LOAD_IN_WEBVIEW,

        /** tel:/mailto:/sms:/smsto:/tg:/geo:/market:: hand it to the OS via ACTION_VIEW. */
        OPEN_EXTERNALLY,

        /** intent:: parse, sanitize, and launch via Intent.URI_INTENT_SCHEME with web fallback. */
        OPEN_INTENT_URI,

        /** Anything else: do not load, tell Joe the link type is unsupported. */
        BLOCK,
    }

    /** Schemes handed to the OS instead of the WebView. */
    private val EXTERNAL_SCHEMES = setOf("tel", "mailto", "sms", "smsto", "tg", "geo", "market")

    fun actionFor(rawUrl: String): UrlAction {
        val url = rawUrl.trim()
        if (url.isEmpty()) return UrlAction.BLOCK
        if (url.equals("about:blank", ignoreCase = true)) return UrlAction.LOAD_IN_WEBVIEW
        val colon = url.indexOf(':')
        if (colon <= 0) return UrlAction.BLOCK
        return when (url.substring(0, colon).lowercase()) {
            "http", "https" -> UrlAction.LOAD_IN_WEBVIEW
            "intent" -> UrlAction.OPEN_INTENT_URI
            in EXTERNAL_SCHEMES -> UrlAction.OPEN_EXTERNALLY
            else -> UrlAction.BLOCK
        }
    }
}
