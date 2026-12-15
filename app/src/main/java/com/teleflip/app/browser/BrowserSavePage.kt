package com.teleflip.app.browser

import java.net.URI

/**
 * Save-page filename rules (Via-browser parity): a saved page is a
 * WebView web archive (`.mht`) in the downloads folder, named after
 * the page title when it has a usable one and after its host
 * otherwise. Only http/https pages with a host can be saved — the
 * same qualification as the homepage ([BrowserHomepage]) — so
 * `about:blank`, the test page, and mini-app internals never land
 * in Downloads as empty archives.
 *
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BrowserSavePage {
    /** Longest base name handed to the filesystem (extension excluded). */
    const val MAX_BASE_LENGTH = 80

    /**
     * The archive filename for the page showing, or null when the
     * page cannot be saved. Illegal filename characters in the
     * title are replaced, whitespace is collapsed, and the base is
     * capped, so a hostile title can never smuggle a path or an
     * over-long name through.
     */
    fun fileName(
        title: String?,
        url: String?,
    ): String? {
        val qualified = BrowserHomepage.sanitize(url) ?: return null
        val fromTitle = title?.let { sanitizeBase(it) }.orEmpty()
        val base =
            fromTitle.ifBlank {
                sanitizeBase(runCatching { URI(qualified).host }.getOrNull().orEmpty())
            }
        return base.ifBlank { "page" } + ".mht"
    }

    /**
     * [fileName] itself when it is free in the folder, else the
     * first free `<name> (n).mht` — saving the same page twice
     * keeps both archives instead of overwriting the first.
     */
    fun uniqueFileName(
        fileName: String,
        existingNames: Set<String>,
    ): String {
        if (fileName !in existingNames) return fileName
        val base = fileName.removeSuffix(".mht")
        var attempt = 1
        while ("$base ($attempt).mht" in existingNames) attempt++
        return "$base ($attempt).mht"
    }

    private fun sanitizeBase(raw: String): String {
        val replaced =
            raw.map { ch ->
                if (ch.isISOControl() || ch in "\\/:*?\"<>|") ' ' else ch
            }.joinToString("")
        return replaced
            .replace(WHITESPACE, " ")
            .trim()
            .trim('.')
            .take(MAX_BASE_LENGTH)
            .trim()
            .trim('.')
    }

    private val WHITESPACE = Regex("\\s+")
}
