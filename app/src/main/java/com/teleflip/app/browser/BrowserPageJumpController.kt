// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.WebView

/**
 * The 0 and # page-edge jump keys, owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers.
 *
 * The platform does the jump itself —
 * [WebView.pageUp] and [WebView.pageDown]
 * with their edge flag — so no scroll
 * arithmetic here can land short of the
 * real top or bottom; whether the page
 * could move at all is read first, only to
 * word the announcement (see
 * [BrowserPageJump]). Mini-app and
 * private-mode sessions get the same keys;
 * nothing is stored or logged.
 */
class BrowserPageJumpController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
) {
    /** Jump to [edge] and say where it landed; always handled. */
    fun jumpTo(edge: BrowserPageJump.Edge): Boolean {
        val toward = if (edge == BrowserPageJump.Edge.TOP) -1 else 1
        val canScrollTowardEdge = webView.canScrollVertically(toward)
        val canScrollAwayFromEdge = webView.canScrollVertically(-toward)
        if (canScrollTowardEdge) {
            if (edge == BrowserPageJump.Edge.TOP) webView.pageUp(true) else webView.pageDown(true)
        }
        announce(BrowserPageJump.announcement(edge, canScrollTowardEdge, canScrollAwayFromEdge))
        return true
    }
}
