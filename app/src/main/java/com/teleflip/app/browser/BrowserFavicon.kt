// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Favicon rules, kept pure so the decision is
 * unit-testable without a WebView.
 *
 * No onReceivedIcon handler was installed, so the
 * site icon every page offers was thrown away and
 * the title bar showed text alone. The icon now
 * sits beside the page title — the one surface a
 * keypad browser always shows — held in memory
 * only: bookmarks and history are text menus, and
 * storing site icons would bloat them and leak
 * private-mode visits to disk. An icon belongs to
 * the host it arrived from, so navigating to a
 * different host clears it at once instead of
 * leaving the previous site's mark beside the new
 * page's title; moving within the same host keeps
 * it, so same-site pages do not flicker. Nothing
 * is fetched for the icon: only the bitmap the
 * WebView already decoded is shown, and the
 * touch-icon URL callback stays unimplemented so
 * no extra request ever leaves the phone for it.
 */
object BrowserFavicon {
    /** Largest source icon accepted, per side, in pixels. */
    const val MAX_ICON_PX = 2048

    /** A favicon's on-screen size, in pixels. */
    data class Size(
        val width: Int,
        val height: Int,
    )

    /**
     * The host an icon belongs to, normalised for
     * comparison (lowercase, no port, no leading
     * www.), or null for a URL with no host —
     * about:blank, data:, and the like.
     */
    fun hostOf(url: String?): String? {
        val authority = url?.trim()?.substringAfter("://", "")?.substringBefore('/')?.substringBefore('?')?.substringBefore('#') ?: return null
        val host = authority.substringAfterLast('@').substringBefore(':').trim().lowercase().removeSuffix(".").removePrefix("www.")
        return host.takeIf { it.isNotEmpty() && ' ' !in it }
    }

    /** Whether a decoded icon is sane to show at all. */
    fun shouldShow(
        width: Int,
        height: Int,
    ): Boolean = width in 1..MAX_ICON_PX && height in 1..MAX_ICON_PX

    /**
     * The size to draw an icon at: fitted inside a
     * [boxPx] square (the title's text size, so the
     * icon matches the line it sits on) with its
     * aspect kept, or null when it cannot be shown.
     */
    fun displaySize(
        width: Int,
        height: Int,
        boxPx: Int,
    ): Size? {
        if (!shouldShow(width, height) || boxPx <= 0) return null
        val scale = min(boxPx.toFloat() / width, boxPx.toFloat() / height)
        return Size(
            width = (width * scale).roundToInt().coerceAtLeast(1),
            height = (height * scale).roundToInt().coerceAtLeast(1),
        )
    }

    /** Gap between the icon and the title text, in pixels. */
    fun gapPx(boxPx: Int): Int = (boxPx / 4).coerceIn(2, 16)

    /**
     * Whether starting to load [newPageUrl] must take
     * the showing icon down: it stays only while the
     * new page is on the host the icon came from.
     */
    fun shouldClear(
        isShowing: Boolean,
        iconHost: String?,
        newPageUrl: String?,
    ): Boolean = isShowing && hostOf(newPageUrl) != iconHost
}
