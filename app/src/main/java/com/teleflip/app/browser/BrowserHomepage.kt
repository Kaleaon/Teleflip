package com.teleflip.app.browser

/**
 * Homepage URL rules (Via-browser parity), kept pure so the
 * accept/reject mapping is unit-testable without a WebView.
 *
 * Only real web pages qualify: an http/https URL with a host.
 * The blank page, the built-in test page's about: scheme, and
 * any other scheme can never become the homepage, and a stale
 * or hand-edited stored value sanitizes to null (no homepage)
 * instead of loading something unexpected.
 */
object BrowserHomepage {
    /** The URL if it can be a homepage, else null. */
    fun sanitize(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        val host =
            when {
                text.startsWith("https://") -> text.removePrefix("https://")
                text.startsWith("http://") -> text.removePrefix("http://")
                else -> return null
            }.substringBefore('/').substringBefore('?').substringBefore('#')
        return if (host.isBlank() || host.contains(' ')) null else text
    }

    /** Whether [currentUrl] already is the stored homepage. */
    fun isCurrentPage(
        currentUrl: String?,
        homepage: String?,
    ): Boolean {
        val current = sanitize(currentUrl) ?: return false
        val home = sanitize(homepage) ?: return false
        return current.removeSuffix("/") == home.removeSuffix("/")
    }
}
