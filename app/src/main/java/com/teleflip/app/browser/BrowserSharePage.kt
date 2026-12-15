package com.teleflip.app.browser

/**
 * Share/copy-page rules (Via-browser parity), kept pure so
 * the qualifying and formatting rules are unit-testable
 * without a WebView.
 *
 * Only real web pages can be shared or copied: an http/https
 * URL with a host. The blank page, internal schemes, and
 * half-loaded addresses are refused, so a share never sends
 * someone a link that only works inside this browser. The
 * shared text carries the page title above the link when
 * there is a useful one; a title that just repeats the URL
 * (or is blank) is dropped.
 */
object BrowserSharePage {
    /** The shareable form of [raw], or null if it is not a web page. */
    fun shareableUrl(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        val rest =
            when {
                text.startsWith("https://") -> text.removePrefix("https://")
                text.startsWith("http://") -> text.removePrefix("http://")
                else -> return null
            }
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (host.isBlank() || host.any { it in " @" }) return null
        return text
    }

    /** Text sent to the share target: title line (when useful), then the link. */
    fun shareText(
        title: String?,
        url: String,
    ): String {
        val cleanTitle = title?.trim().orEmpty()
        return if (cleanTitle.isEmpty() || cleanTitle == url) url else "$cleanTitle\n$url"
    }

    /** Subject line for targets that take one (mail), falling back to the link. */
    fun shareSubject(
        title: String?,
        url: String,
    ): String {
        val cleanTitle = title?.trim().orEmpty()
        return if (cleanTitle.isEmpty()) url else cleanTitle
    }
}
