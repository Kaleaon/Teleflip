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
 * the empty `about:blank` page) load in the WebView; Telegram deep links
 * (`t.me`, `telegram.me`, and supported `tg://` links) go directly to
 * [com.teleflip.app.MainActivity]; `tel:`/`mailto:`/`sms:`/`smsto:` and
 * unrecognized `tg:` links go to the phone's own apps; everything else
 * is blocked with the same "Unsupported link type" message the chat link
 * router already uses ([LinkRouter]).
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserUrlPolicy {
    /** What the WebView client does with a tapped link. */
    enum class UrlAction {
        /** http/https (or about:blank): load it in the WebView. */
        LOAD_IN_WEBVIEW,

        /** Telegram deep links (t.me, telegram.me, supported tg://): hand directly to MainActivity. */
        OPEN_IN_TELEFLIP,

        /** tel:/mailto:/sms:/smsto:/geo:/market: and unrecognized tg:: hand to the OS via ACTION_VIEW. */
        OPEN_EXTERNALLY,

        /** intent:: parse, sanitize, and launch via Intent.URI_INTENT_SCHEME with web fallback. */
        OPEN_INTENT_URI,

        /** Anything else: do not load, tell Joe the link type is unsupported. */
        BLOCK,
    }

    /** Schemes handed to the OS instead of the WebView. */
    private val EXTERNAL_SCHEMES = setOf("tel", "mailto", "sms", "smsto", "geo", "market")

    fun actionFor(rawUrl: String): UrlAction {
        val url = rawUrl.trim()
        if (url.isEmpty()) return UrlAction.BLOCK
        if (url.equals("about:blank", ignoreCase = true)) return UrlAction.LOAD_IN_WEBVIEW
        val colon = url.indexOf(':')
        if (colon <= 0) return UrlAction.BLOCK
        return when (url.substring(0, colon).lowercase()) {
            "http", "https" -> {
                if (DeepLinkRouter.classify(url) != DeepLinkDestination.Other) {
                    UrlAction.OPEN_IN_TELEFLIP
                } else {
                    UrlAction.LOAD_IN_WEBVIEW
                }
            }
            "tg" -> {
                if (DeepLinkRouter.classify(url) != DeepLinkDestination.Other) {
                    UrlAction.OPEN_IN_TELEFLIP
                } else {
                    UrlAction.OPEN_EXTERNALLY
                }
            }
            "intent" -> UrlAction.OPEN_INTENT_URI
            in EXTERNAL_SCHEMES -> UrlAction.OPEN_EXTERNALLY
            else -> UrlAction.BLOCK
        }
    }
}
