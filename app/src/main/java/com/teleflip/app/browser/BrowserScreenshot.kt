package com.teleflip.app.browser

/**
 * Page-screenshot filename rules (Via-browser parity): a
 * screenshot is a PNG of the visible page in the downloads
 * folder, named after the page title when it has a usable
 * one and after its host otherwise — exactly the naming
 * [BrowserSavePage] already applies to web archives, with a
 * `.png` extension, so a saved page and its screenshot sit
 * side by side under the same base name. Only http/https
 * pages with a host qualify, so `about:blank`, the test
 * page, and mini-app internals never land in Downloads as
 * blank pictures.
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserScreenshot {
    /**
     * The screenshot filename for the page showing, or null
     * when the page cannot be captured.
     */
    fun fileName(
        title: String?,
        url: String?,
    ): String? = BrowserSavePage.fileName(title, url)?.removeSuffix(".mht")?.plus(".png")

    /**
     * [fileName] itself when it is free in the folder, else
     * the first free `<name> (n).png` — capturing the same
     * page twice keeps both screenshots instead of
     * overwriting the first.
     */
    fun uniqueFileName(
        fileName: String,
        existingNames: Set<String>,
    ): String {
        if (fileName !in existingNames) return fileName
        val base = fileName.removeSuffix(".png")
        var attempt = 1
        while ("$base ($attempt).png" in existingNames) attempt++
        return "$base ($attempt).png"
    }
}
