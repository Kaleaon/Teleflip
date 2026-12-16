// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Browser progress-label rules, kept pure so
 * they are unit-testable without a WebView.
 *
 * One label beside the title carries two
 * unrelated progresses — the page load's
 * percent and a running download's name and
 * size — and each writer wrote the label
 * directly. A page reporting progress wiped
 * the download's label, full page progress
 * or a finished download blanked whichever
 * the other was showing, and a load that
 * finished or was stopped below full
 * progress left its last percent sitting
 * over the settled page. Now one owner
 * holds both progresses and this decides
 * what shows: a running download, the one
 * Joe started and Back cancels, keeps the
 * label while it runs, and the page's
 * percent — still tracked underneath —
 * returns when the download ends if the
 * page is still loading. Nothing new is
 * stored or logged; private-mode and
 * mini-app sessions follow the same rule.
 */
object BrowserProgressLabel {
    /**
     * The page load's label: its percent
     * while it loads, blank when no load is
     * running or it has reported full
     * progress. A report outside 0..100 is
     * clamped, never shown as-is.
     */
    fun pageLabel(progress: Int?): String {
        val clamped = progress?.coerceIn(0, FULL_PROGRESS) ?: return ""
        return if (clamped < FULL_PROGRESS) "$clamped%" else ""
    }

    /**
     * What the label shows: a running
     * download's label while there is one,
     * else the page load's percent. A blank
     * download label is no download.
     */
    fun displayText(
        pageProgress: Int?,
        downloadLabel: String?,
    ): String = downloadLabel?.takeIf { it.isNotBlank() } ?: pageLabel(pageProgress)

    private const val FULL_PROGRESS = 100
}
