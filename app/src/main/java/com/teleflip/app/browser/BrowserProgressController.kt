// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.widget.TextView

/**
 * The progress label beside the title,
 * owned outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers: the page load's
 * percent and a running download's label
 * are held together here, so neither
 * writer can overwrite or blank the other
 * by writing the view directly.
 *
 * Which of the two shows is
 * [BrowserProgressLabel]'s call. A page
 * start resets the percent at once, so the
 * last page's number never sits over the
 * new one; a finished or stopped load
 * drops its percent even below full
 * progress; and a download ending hands
 * the label back to a page still loading
 * underneath it. Mini-app and private-mode
 * sessions get the same rule; both labels
 * are held in memory only, as before.
 */
class BrowserProgressController(
    private val progressView: TextView,
) {
    private var pageProgress: Int? = null
    private var downloadLabel: String? = null

    init {
        // A rebuilt session starts blank:
        // whatever the label showed belonged
        // to the page that went away.
        progressView.text = ""
    }

    /** A page started loading: its percent starts over. */
    fun onPageStarted() {
        pageProgress = 0
        render()
    }

    /** Load progress arrived: hold it, shown unless a download owns the label. */
    fun onProgressChanged(progress: Int) {
        pageProgress = progress
        render()
    }

    /** The load finished or was stopped: no percent left to show. */
    fun onLoadEnded() {
        pageProgress = null
        render()
    }

    /** Download progress arrived: it owns the label while it runs. */
    fun onDownloadProgress(label: String) {
        downloadLabel = label
        render()
    }

    /** The download ended: the label returns to the page, if it is still loading. */
    fun onDownloadComplete() {
        downloadLabel = null
        render()
    }

    private fun render() {
        progressView.text = BrowserProgressLabel.displayText(pageProgress, downloadLabel)
    }
}
