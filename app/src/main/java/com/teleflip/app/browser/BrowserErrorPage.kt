// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import java.util.Locale

/**
 * Keypad-friendly load-error / SSL-error page (standards gap WEB-01):
 * the stock WebView error page is a wall of small technical text with
 * no keypad action, so a failed load left Joe staring at chrome he
 * could not operate. This page is plain large text — what happened,
 * the address that failed, and the one key that retries — and the
 * activity drives the retry from the Center softkey, not from the
 * page: the HTML carries no script and no links.
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserErrorPage {
    private const val DEFAULT_LANG = "en"
    private const val UNDETERMINED_LANG = "und"

    /**
     * Whether an error page may be shown at all: a load, HTTP,
     * SSL, or redirect-loop failure that lands after Joe has
     * left the browser must paint nothing and arm no Retry
     * softkey on the gone screen.
     */
    fun shouldShow(activityGone: Boolean): Boolean = !activityGone

    /**
     * The error page for [url]: [title] and [detail] in large type,
     * the failed address, and [retryHint] telling Joe which key
     * retries. Every interpolated value is HTML-escaped, so a
     * hostile URL can never smuggle markup into the page.
     */
    fun htmlFor(
        url: String,
        title: String,
        detail: String,
        retryHint: String,
        lang: String = Locale.getDefault().toLanguageTag(),
    ): String {
        val resolvedLang = resolveLang(lang)
        val escapedTitle = escapeHtml(title)
        return """
            <!DOCTYPE html>
            <html lang="${escapeHtml(resolvedLang)}">
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta charset="utf-8">
            <title>$escapedTitle</title>
            <style>
            body { background: #101418; color: #f2f2f2; font-family: sans-serif; font-size: 22px; margin: 24px; }
            h1 { font-size: 30px; }
            .url { font-size: 18px; color: #9ecfff; word-break: break-all; }
            .hint { font-size: 20px; color: #ffd75e; }
            </style>
            </head>
            <body>
            <main role="main">
            <div role="alert">
            <h1>$escapedTitle</h1>
            <p>${escapeHtml(detail)}</p>
            </div>
            <p class="url">${escapeHtml(url)}</p>
            <p class="hint">${escapeHtml(retryHint)}</p>
            </main>
            </body>
            </html>
            """.trimIndent()
    }

    private fun resolveLang(lang: String): String {
        val trimmed = lang.trim()
        return if (trimmed.isEmpty() || trimmed.equals(UNDETERMINED_LANG, ignoreCase = true)) {
            DEFAULT_LANG
        } else {
            trimmed
        }
    }

    /** Minimal HTML escaping for text interpolated into the page. */
    fun escapeHtml(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&#39;")
                else -> out.append(ch)
            }
        }
        return out.toString()
    }
}
