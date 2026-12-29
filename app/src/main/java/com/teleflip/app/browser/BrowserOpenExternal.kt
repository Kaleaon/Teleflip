package com.teleflip.app.browser

/**
 * Open-in-other-app rules (Via-browser parity), kept pure
 * so the qualifying and labelling rules are unit-testable
 * without a WebView.
 *
 * Only a real web page can be handed to another app: the
 * same http/https-with-a-host rule as sharing
 * ([BrowserSharePage.shareableUrl]), so an internal or
 * half-loaded address never leaves the browser as a dead
 * link. The chooser title names the site being opened, so
 * on a small screen it is clear what is being handed over
 * before an app is picked.
 */
object BrowserOpenExternal {
    /** The hand-over form of [raw], or null if it is not a web page. */
    fun openableUrl(raw: String?): String? = BrowserSharePage.shareableUrl(raw)

    /** Chooser title naming the site, e.g. "Open example.com in". */
    fun chooserTitle(url: String): String {
        val host =
            url.substringAfter("://").substringBefore('/').substringBefore('?')
                .substringBefore('#').substringBefore(':')
        return if (host.isBlank()) "Open page in" else "Open $host in"
    }

    /**
     * Filters candidate handler package names to only non-browser native apps
     * (used on Android 8.1 through 10 where `FLAG_ACTIVITY_REQUIRE_NON_BROWSER`
     * is unavailable).
     */
    fun filterNonBrowserPackages(
        urlHandlerPackages: List<String>,
        genericBrowserPackages: Set<String>,
        selfPackage: String,
    ): List<String> =
        urlHandlerPackages
            .filter { pkg ->
                pkg.isNotBlank() &&
                    pkg != selfPackage &&
                    pkg != ANDROID_RESOLVER_PACKAGE &&
                    pkg !in genericBrowserPackages
            }
            .distinct()

    private const val ANDROID_RESOLVER_PACKAGE = "android"
}
