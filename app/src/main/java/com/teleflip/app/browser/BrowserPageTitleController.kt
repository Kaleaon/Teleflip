// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.widget.TextView

/**
 * The current page's title, owned outside
 * [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers: the title bar text
 * and the title history and bookmarks are
 * written under move together, so they can
 * no longer disagree about which page is
 * showing.
 *
 * Whether a title survives a page start,
 * and what the bar shows meanwhile, is
 * [BrowserPageTitle]'s call: a different
 * address drops the old title and names
 * the new site, a reload keeps its own.
 * Mini-app and private-mode sessions get
 * the same display rule; the title itself
 * is held in memory only, as before, and
 * whether it may reach history stays the
 * caller's existing gate.
 */
class BrowserPageTitleController(
    private val titleView: TextView,
) {
    /** The current page's sanitized title, or empty while it has none. */
    var currentTitle: String = ""
        private set

    private var titleUrl: String? = null

    init {
        // A rebuilt session starts unnamed:
        // whatever the bar showed belonged
        // to the page that went away.
        titleView.text = ""
    }

    /** A page started loading: keep its title only on a same-address reload. */
    fun onPageStarted(url: String?) {
        if (BrowserPageTitle.keepOnPageStart(titleUrl, url)) return
        currentTitle = ""
        titleUrl = url?.trim()?.takeIf { it.isNotEmpty() }
        titleView.text = BrowserPageTitle.displayText("", url)
    }

    /** The page reported its title: show and hold it, sanitized. */
    fun onReceivedTitle(
        url: String?,
        title: String?,
    ): String {
        currentTitle = BrowserPageTitle.sanitize(title)
        titleUrl = url?.trim()?.takeIf { it.isNotEmpty() }
        titleView.text = BrowserPageTitle.displayText(currentTitle, url)
        return currentTitle
    }
}
