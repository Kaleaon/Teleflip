// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Print-page job-name rules: printing a page (or
 * saving it as PDF through the system print
 * spooler, which is how Android offers that)
 * names the job after the page title when it has
 * a usable one and after its host otherwise, so
 * the spooler list and the saved PDF are
 * recognisable. Only http/https pages with a
 * dotted host can be printed — the same
 * qualification as save page — so about:blank,
 * the test page, and mini-app internals never
 * reach the spooler as empty jobs.
 *
 * Pure JVM: no `android.*` imports, so it runs
 * in plain JUnit.
 */
object BrowserPrintPage {
    /** Longest job name handed to the spooler. */
    const val MAX_NAME_LENGTH = 80

    /**
     * The print job name for the page showing, or
     * null when the page cannot be printed.
     * Control characters and path separators in
     * the title are replaced, whitespace is
     * collapsed, and the name is capped, so a
     * hostile title can never smuggle a path or
     * an over-long name into the spooler.
     */
    fun jobName(
        title: String?,
        url: String?,
    ): String? {
        val host = hostOf(url) ?: return null
        val fromTitle = title?.let { sanitize(it) }.orEmpty()
        return fromTitle.ifBlank { sanitize(host) }.ifBlank { "page" }
    }

    /**
     * The lowercased host of an http/https [url],
     * or null for anything else. A host with no
     * dot is refused, matching the history and
     * save-page rules.
     */
    private fun hostOf(url: String?): String? {
        if (url.isNullOrBlank() || url.any { it.isISOControl() || it == ' ' }) return null
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = url.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority =
            url.substring(schemeEnd + 3)
                .takeWhile { it != '/' && it != '?' && it != '#' }
                .substringAfterLast('@')
                .lowercase()
        val host = authority.substringBefore(':')
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        return host
    }

    private fun sanitize(raw: String): String {
        val replaced =
            raw.map { ch ->
                if (ch.isISOControl() || ch in "\\/:*?\"<>|") ' ' else ch
            }.joinToString("")
        return replaced
            .replace(WHITESPACE, " ")
            .trim('.', ' ')
            .take(MAX_NAME_LENGTH)
            .trim('.', ' ')
    }

    private val WHITESPACE = Regex("\\s+")
}
