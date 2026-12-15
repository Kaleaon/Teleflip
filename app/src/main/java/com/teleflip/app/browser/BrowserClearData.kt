package com.teleflip.app.browser

/**
 * Clear-browsing-data wording (Via-browser parity), kept pure
 * so what is cleared and what is kept stays unit-testable and
 * the confirm dialog can never promise less than the
 * controller actually deletes.
 *
 * Clearing removes the traces browsing leaves behind: history,
 * cookies (so sites sign Joe out), the page cache, site
 * storage, and saved form entries. It deliberately keeps
 * bookmarks and every browser setting (search engine, home
 * page, desktop/images/light modes) — those are choices Joe
 * made, not traces a site left.
 */
object BrowserClearData {
    /** Everything one clear removes, in the order the dialog lists it. */
    val CLEARED: List<String> =
        listOf(
            "history",
            "cookies (sites will sign you out)",
            "page cache",
            "site storage",
            "saved form entries",
        )

    /** What a clear never touches. */
    val KEPT: List<String> = listOf("bookmarks", "browser settings")

    /** Confirm-dialog text naming both sides before anything is deleted. */
    fun confirmText(): String =
        "Clear ${CLEARED.joinToString(", ")}? " +
            "Your ${KEPT.joinToString(" and ")} stay."
}
