// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser navigation menu rules, kept pure
 * so they are unit-testable without a
 * WebView.
 *
 * The LSK menu always offered Back and
 * Forward, even on the first page where
 * neither goes anywhere: the first two
 * rows a keypad user steps through did
 * nothing at all when chosen, with no
 * word why. The other state-bound entries
 * (stop loading, page errors) already
 * exist only while they can act; the
 * navigation rows now follow the same
 * rule, and when they do exist they name
 * where they go — the destination page's
 * title, or its site when it has none —
 * so Back is never a guess on a small
 * screen. Reload always acts, so it is
 * always offered.
 *
 * Naming a destination stores nothing:
 * the title is read from the session's
 * own back/forward list for the menu
 * label alone, private-mode and mini-app
 * sessions included, exactly as those
 * rows were already offered there.
 */
object BrowserNavMenu {
    /** One navigation row the menu can offer. */
    enum class Entry { BACK, FORWARD, RELOAD }

    /**
     * The rows worth offering, in menu
     * order: Back only with a page behind,
     * Forward only with a page ahead, and
     * Reload always.
     */
    fun entries(
        canGoBack: Boolean,
        canGoForward: Boolean,
    ): List<Entry> =
        buildList {
            if (canGoBack) add(Entry.BACK)
            if (canGoForward) add(Entry.FORWARD)
            add(Entry.RELOAD)
        }

    /**
     * A row's label: the plain wording the
     * menu already used, plus the
     * destination when [entry] has one
     * worth naming. The destination title
     * is flattened and capped for a small
     * screen; a page with no usable title
     * is named by its site, and a page
     * with neither keeps the plain label.
     */
    fun label(
        entry: Entry,
        destinationTitle: String? = null,
        destinationUrl: String? = null,
    ): String {
        val plain =
            when (entry) {
                Entry.BACK -> "◀ Back"
                Entry.FORWARD -> "▶ Forward"
                Entry.RELOAD -> "↻ Reload"
            }
        if (entry == Entry.RELOAD) return plain
        val destination = destinationName(destinationTitle, destinationUrl) ?: return plain
        return "$plain: $destination"
    }

    private fun destinationName(
        title: String?,
        url: String?,
    ): String? {
        val flatTitle =
            title
                ?.map { if (it.isISOControl()) ' ' else it }
                ?.joinToString("")
                ?.replace(WHITESPACE, " ")
                ?.trim()
                .orEmpty()
        if (flatTitle.isNotEmpty()) return flatTitle.take(MAX_DESTINATION_LENGTH).trimEnd()
        return hostOf(url)
    }

    /**
     * The site a destination address names:
     * http/https only, a dotted host, no
     * credentials or port — the same bar
     * other browser labels set before
     * naming a site from an address.
     */
    private fun hostOf(url: String?): String? {
        val address = url?.trim().orEmpty()
        val scheme = address.substringBefore("://", missingDelimiterValue = "")
        if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return null
        val authority = address.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfter('@').substringBefore(':').lowercase()
        if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return null
        if (host.any { it.isWhitespace() || it.isISOControl() }) return null
        return host.take(MAX_DESTINATION_LENGTH)
    }

    private val WHITESPACE = Regex("\\s+")
    private const val MAX_DESTINATION_LENGTH = 40
}
