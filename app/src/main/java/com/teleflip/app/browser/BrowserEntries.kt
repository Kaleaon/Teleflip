package com.teleflip.app.browser

/**
 * A browser bookmark or history entry. [url] is stored normalised through
 * [BrowserUrl.normalize]; [title] is display-only and never part of identity.
 */
data class BrowserEntry(
    val url: String,
    val title: String,
)

/**
 * Pure list logic for browser bookmarks and history (Phase 2b). No Android
 * imports, so this is plain-JUnit testable; [com.teleflip.app.storage.BrowserStorage]
 * is the thin Android wrapper around it.
 *
 * Identity is the normalised URL: entries compare equal when their URLs
 * normalise to the same address, ignoring a trailing slash on the bare host
 * (so `example.com` and `https://example.com/` are the same entry).
 * Most-recent-first ordering; re-visiting / re-bookmarking moves the entry
 * to the front and refreshes its title.
 */
object BrowserEntries {
    /** Normalised URL for comparison: [BrowserUrl.normalize] + no trailing slash. */
    private fun canonical(url: String): String? = BrowserUrl.normalize(url)?.removeSuffix("/")

    /** Insert at front, deduping by normalised URL; cap the list at [maxSize]. */
    fun upsert(
        entries: List<BrowserEntry>,
        entry: BrowserEntry,
        maxSize: Int,
    ): List<BrowserEntry> {
        val canonicalUrl = canonical(entry.url) ?: return entries
        val normalized = BrowserUrl.normalize(entry.url) ?: return entries
        val deduped = entries.filterNot { canonical(it.url) == canonicalUrl }
        return (listOf(BrowserEntry(normalized, entry.title)) + deduped).take(maxSize)
    }

    /** Remove the entry for [url] (normalised comparison); no-op when absent. */
    fun remove(
        entries: List<BrowserEntry>,
        url: String,
    ): List<BrowserEntry> {
        val canonicalUrl = canonical(url) ?: return entries
        return entries.filterNot { canonical(it.url) == canonicalUrl }
    }

    /** True when an entry for [url] (normalised comparison) is in the list. */
    fun contains(
        entries: List<BrowserEntry>,
        url: String,
    ): Boolean {
        val canonicalUrl = canonical(url) ?: return false
        return entries.any { canonical(it.url) == canonicalUrl }
    }

    /** Refresh the title of the entry for [url]; order and other entries untouched. */
    fun updateTitle(
        entries: List<BrowserEntry>,
        url: String,
        title: String,
    ): List<BrowserEntry> {
        val canonicalUrl = canonical(url) ?: return entries
        return entries.map { entry ->
            if (canonical(entry.url) == canonicalUrl) entry.copy(title = title) else entry
        }
    }
}
