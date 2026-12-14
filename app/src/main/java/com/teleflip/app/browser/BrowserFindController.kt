package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.MenuOption

/**
 * Pure find-in-page state math, split out so the match labelling is
 * unit-testable without a WebView.
 */
object BrowserFindState {
    /**
     * 1-based match position for display, or 0 when there is nothing
     * to show. The WebView reports a 0-based ordinal and may report
     * an ordinal past the end while a recount is in flight.
     */
    fun displayOrdinal(
        activeMatchOrdinal: Int,
        matchCount: Int,
    ): Int =
        when {
            matchCount <= 0 -> 0
            activeMatchOrdinal < 0 -> 1
            activeMatchOrdinal >= matchCount -> matchCount
            else -> activeMatchOrdinal + 1
        }
}

/**
 * Find in page for the keypad browser, owned outside
 * [BrowserActivity] like [BrowserZoomController].
 *
 * The LSK menu opens a T9 text dialog; submitting highlights every
 * match via [WebView.findAllAsync] and announces the position.
 * Keys `4`/`6` step to the previous/next match (wrapping, as the
 * WebView does), `9` clears the highlights, and the Center softkey
 * steps forward while a find is active. A fresh page load clears
 * the find so stale highlights never linger on a new page.
 */
class BrowserFindController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val onStateChanged: () -> Unit,
) {
    var query: String = ""
        private set
    private var matchCount = 0
    private var activeOrdinal = 0

    val isActive: Boolean get() = query.isNotEmpty()

    init {
        webView.setFindListener { ordinal, count, doneCounting ->
            matchCount = count
            activeOrdinal = ordinal
            if (doneCounting && isActive) announcePosition()
            onStateChanged()
        }
    }

    fun addMenuEntry(options: MutableList<MenuOption>) {
        val label =
            if (isActive) {
                "🔍 Find: $query (${BrowserFindState.displayOrdinal(activeOrdinal, matchCount)}/$matchCount)"
            } else {
                "🔍 Find in page"
            }
        options.add(
            MenuOption(options.size + 1, label) {
                prompt()
            },
        )
    }

    /** T9 dialog for the search text, prefilled with the last query. */
    fun prompt() {
        KeypadTextDialog(
            context,
            context.getString(R.string.browser_find_title),
            initial = query,
            submitLabel = "Find",
        ) { value ->
            find(value.trim())
        }.show()
    }

    fun find(text: String) {
        if (text.isEmpty()) {
            clear()
            return
        }
        query = text
        matchCount = 0
        activeOrdinal = 0
        webView.findAllAsync(text)
        onStateChanged()
    }

    fun next() = step(forward = true)

    fun previous() = step(forward = false)

    private fun step(forward: Boolean) {
        if (!isActive) {
            prompt()
            return
        }
        webView.findNext(forward)
    }

    fun clear() {
        if (!isActive) return
        query = ""
        matchCount = 0
        activeOrdinal = 0
        webView.clearMatches()
        announce(context.getString(R.string.browser_find_cleared))
        onStateChanged()
    }

    /** Page navigated away: drop highlights without announcing. */
    fun onPageLoad() {
        if (!isActive) return
        query = ""
        matchCount = 0
        activeOrdinal = 0
        webView.clearMatches()
        onStateChanged()
    }

    private fun announcePosition() {
        if (matchCount <= 0) {
            announce(context.getString(R.string.browser_find_no_matches, query))
        } else {
            announce(
                context.getString(
                    R.string.browser_find_position,
                    BrowserFindState.displayOrdinal(activeOrdinal, matchCount),
                    matchCount,
                ),
            )
        }
    }
}
