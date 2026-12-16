package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser ad block on/off (Via-browser parity), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserImagesModeController].
 *
 * The choice persists in [BrowserStorage] (default on: ads and
 * trackers cost data and time on the flip); toggling reloads so
 * the current page re-renders under the new setting. Blocked
 * subresources get an empty response via [BrowserAdBlock].
 *
 * Mini-app sessions never get the toggle and nothing is blocked
 * there: a mini app expects its own network to work untouched
 * ([allowAdBlock] false).
 */
class BrowserAdBlockController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowAdBlock: Boolean = true,
) {
    @Volatile
    private var currentPageHost: String? = null

    fun isAdBlockEnabled(): Boolean = allowAdBlock && BrowserStorage.isAdBlockEnabled(context)

    fun toggle() {
        if (!allowAdBlock) return
        val enabled = !isAdBlockEnabled()
        BrowserStorage.setAdBlockEnabled(context, enabled)
        webView.reload()
        announce(if (enabled) "Ad block on" else "Ad block off")
    }

    /** Refreshes the tracked page host for loads that bypass main-frame interception (e.g. loadDataWithBaseURL). */
    fun onPageUrlChanged(url: String?) {
        currentPageHost = url?.let(BrowserAdBlock::hostOf)
    }

    /** Empty response for a blocked ad/tracker request, else null to load normally. */
    fun adBlockResponse(
        host: String?,
        isForMainFrame: Boolean,
    ): WebResourceResponse? {
        if (isForMainFrame) {
            currentPageHost = host
            return null
        }
        val shouldBlock =
            !host.isNullOrEmpty() &&
                isAdBlockEnabled() &&
                BrowserAdBlock.shouldBlockHost(host, currentPageHost, enabled = true, isForMainFrame = false)
        return if (shouldBlock) WebResourceResponse("text/plain", "utf-8", null) else null
    }

    /** Empty response for a blocked ad/tracker request, else null to load normally. */
    fun adBlockResponse(
        url: String,
        pageUrl: String?,
        isForMainFrame: Boolean,
    ): WebResourceResponse? {
        if (isForMainFrame) {
            currentPageHost = BrowserAdBlock.hostOf(url)
            return null
        }
        val shouldBlock =
            isAdBlockEnabled() &&
                BrowserAdBlock.shouldBlock(url, pageUrl, enabled = true, isForMainFrame = false)
        return if (shouldBlock) WebResourceResponse("text/plain", "utf-8", null) else null
    }

    /** The ad-block entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowAdBlock) return
        options.add(
            MenuOption(options.size + 1, if (isAdBlockEnabled()) "🛡 Ad block: on" else "🛡 Ad block: off") {
                toggle()
            },
        )
    }
}
