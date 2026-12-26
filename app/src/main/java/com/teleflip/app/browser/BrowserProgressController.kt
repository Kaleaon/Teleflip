// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.os.SystemClock
import android.view.View
import android.widget.TextView
import com.teleflip.app.R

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
 *
 * Live-region announcements are throttled
 * to coarse milestones (load start, 50%,
 * load completion, download start,
 * throttled download updates, and download
 * completion) so intermediate percentage
 * ticks do not flood TalkBack.
 */
class BrowserProgressController(
    private val progressView: TextView,
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private var pageProgress: Int? = null
    private var downloadLabel: String? = null
    private var midpointAnnounced = false
    private var lastDownloadAnnouncedLabel: String? = null
    private var lastDownloadAnnouncedAtMs: Long? = null

    private val isDownloadActive: Boolean
        get() = !downloadLabel.isNullOrBlank()

    init {
        // A rebuilt session starts blank:
        // whatever the label showed belonged
        // to the page that went away.
        progressView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_NONE
        progressView.text = ""
        progressView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    /** A page started loading: its percent starts over. */
    fun onPageStarted() {
        pageProgress = 0
        midpointAnnounced = false
        if (!isDownloadActive) {
            render(announce = true)
        }
    }

    /** Load progress arrived: hold it, shown unless a download owns the label. */
    fun onProgressChanged(progress: Int) {
        pageProgress = progress
        if (isDownloadActive) return
        val announce =
            BrowserProgressLabel.shouldAnnouncePageProgress(
                progress = progress,
                midpointAnnounced = midpointAnnounced,
                downloadActive = false,
            )
        if (announce) {
            midpointAnnounced = true
        }
        render(announce = announce)
    }

    /** The load finished or was stopped: no percent left to show. */
    fun onLoadEnded() {
        val wasPageLoading = pageProgress != null
        pageProgress = null
        midpointAnnounced = false
        if (isDownloadActive) return
        render(announce = true)
        if (BrowserProgressLabel.shouldAnnouncePageLoadEnded(wasPageLoading, downloadActive = false)) {
            progressView.announceForAccessibility(
                progressView.context.getString(R.string.browser_page_loaded),
            )
        }
    }

    /** Download progress arrived: it owns the label while it runs. */
    fun onDownloadProgress(label: String) {
        downloadLabel = label
        if (label.isBlank()) {
            lastDownloadAnnouncedLabel = null
            lastDownloadAnnouncedAtMs = null
            render(announce = false)
            return
        }
        val nowMs = clockMs()
        val announce =
            BrowserProgressLabel.shouldAnnounceDownloadProgress(
                label = label,
                lastAnnouncedLabel = lastDownloadAnnouncedLabel,
                lastAnnouncedAtMs = lastDownloadAnnouncedAtMs,
                nowMs = nowMs,
            )
        if (announce) {
            lastDownloadAnnouncedLabel = label
            lastDownloadAnnouncedAtMs = nowMs
        }
        render(announce = announce)
    }

    /** The download ended: the label returns to the page, if it is still loading. */
    fun onDownloadComplete() {
        val hadDownload = isDownloadActive
        downloadLabel = null
        lastDownloadAnnouncedLabel = null
        lastDownloadAnnouncedAtMs = null
        val text = BrowserProgressLabel.displayText(pageProgress, null)
        if (text.isNotEmpty() && (pageProgress ?: 0) >= BrowserProgressLabel.MIDPOINT_PROGRESS) {
            midpointAnnounced = true
        }
        render(announce = true)
        if (hadDownload && text.isEmpty()) {
            progressView.announceForAccessibility(
                progressView.context.getString(R.string.browser_download_complete),
            )
        }
    }

    private fun render(announce: Boolean) {
        progressView.accessibilityLiveRegion =
            if (announce) {
                View.ACCESSIBILITY_LIVE_REGION_POLITE
            } else {
                View.ACCESSIBILITY_LIVE_REGION_NONE
            }
        progressView.text = BrowserProgressLabel.displayText(pageProgress, downloadLabel)
    }
}
