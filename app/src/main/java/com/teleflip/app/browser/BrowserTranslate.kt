package com.teleflip.app.browser

/**
 * Translate-page URL rules (Via-browser parity), kept pure so
 * the rewriting is unit-testable without a WebView.
 *
 * Translation goes through Google Translate's web-page proxy:
 * the page's host is folded into a translate.goog subdomain
 * (dots become dashes, existing dashes double), the path and
 * query ride along unchanged, and the _x_tr_* parameters ask
 * for auto-detected source language into English. Only real
 * web pages qualify: an http/https URL with a host, no
 * explicit port (the proxy cannot reach one), and not a page
 * that is already on translate.goog.
 */
object BrowserTranslate {
    private const val PROXY_SUFFIX = ".translate.goog"
    private const val PARAMS = "_x_tr_sl=auto&_x_tr_tl=en&_x_tr_hl=en"

    /** The translated-page URL for [raw], or null if it cannot be translated. */
    fun translatedUrl(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        val rest =
            when {
                text.startsWith("https://") -> text.removePrefix("https://")
                text.startsWith("http://") -> text.removePrefix("http://")
                else -> return null
            }
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isBlank() || host.any { it in " :@" }) return null
        if (host.endsWith(PROXY_SUFFIX) || host == "translate.goog") return null
        val tail = rest.removePrefix(host)
        val pathAndQuery = tail.substringBefore('#')
        val fragment = if (tail.contains('#')) "#" + tail.substringAfter('#') else ""
        val separator = if (pathAndQuery.contains('?')) "&" else "?"
        val proxyHost = host.replace("-", "--").replace('.', '-') + PROXY_SUFFIX
        val path = if (pathAndQuery.isEmpty()) "/" else pathAndQuery
        return "https://$proxyHost$path$separator$PARAMS$fragment"
    }
}
