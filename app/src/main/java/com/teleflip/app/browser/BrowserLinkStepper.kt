package com.teleflip.app.browser

import android.webkit.WebView

/**
 * D-pad link stepping for the in-app browser: DOM-order steps, spatial
 * steps by rect geometry, number jumps, and opening the current link.
 *
 * Lives outside [BrowserActivity] so the Activity stays under detekt's
 * LargeClass limit: the Activity owns the mode and the announcements,
 * this class owns the stepping calls. [announcePosition] is the
 * Activity's "Link N of M" announcement, passed in as a callback.
 */
class BrowserLinkStepper(
    private val controller: DpadWebViewController,
    private val webView: WebView,
    private val announcePosition: (Int) -> Unit,
    private val formController: BrowserFormController? = null,
    private val onReindexed: ((Int) -> Unit)? = null,
    private val postClickRefreshDelayMs: Long = POST_CLICK_REFRESH_DELAY_MS,
    private val announcer: BrowserLinkAnnouncer? = null,
) {
    /**
     * Highlights the initial link on link-jump mode entry and emits a single
     * uninterrupted announcement combining `"Link mode"` with the first control.
     */
    fun highlightInitialLink() {
        val index = controller.currentIndex
        if (index < 0) return
        BrowserFocusIndexer.highlight(webView, index) { metadata ->
            if (controller.mode != BrowserMode.LINK_JUMP) return@highlight
            val linkAnnouncer = announcer
            if (linkAnnouncer != null) {
                linkAnnouncer.announceModeEntry(index, controller.linkCount, metadata)
            } else {
                announcePosition(index)
            }
        }
    }

    /** Steps to the next/previous link in DOM order (wraps around). */
    fun stepLink(previous: Boolean) {
        val index = if (previous) controller.previousLink() else controller.nextLink()
        if (index >= 0) {
            BrowserFocusIndexer.highlight(webView, index) { metadata ->
                announceFocused(index, metadata)
            }
        }
    }

    /**
     * Steps to the nearest link in [direction] inside WebView JS, falling
     * back to DOM-order stepping when JS returns -1 or an out-of-range index.
     * Staying put (nothing in that direction) stays silent.
     */
    fun stepSpatialLink(direction: SpatialDirection) {
        val before = controller.currentIndex
        val stepBackwards = direction == SpatialDirection.UP || direction == SpatialDirection.LEFT
        BrowserFocusIndexer.stepSpatialWithMetadata(webView, before, direction) { index, metadata ->
            if (index < 0 || !controller.selectIndex(index)) {
                stepLink(previous = stepBackwards)
            } else if (index != before) {
                announceFocused(index, metadata)
            }
            // else: nothing in that direction — stay put, stay silent.
        }
    }

    /** Jumps to the nth visible link (1-based, matching the `1`–`9` key idiom). */
    fun jumpToLink(number: Int) {
        val index = controller.jumpToLink(number) ?: return
        BrowserFocusIndexer.highlight(webView, index) { metadata ->
            announceFocused(index, metadata)
        }
    }

    private var pendingRefreshRunnable: Runnable? = null
    private var observerReindexedSinceClick: Boolean = false
    private var lastObserverCount: Int = 0
    private var lastObserverPreservedIndex: Int = -1

    /** Records that the DOM MutationObserver already reindexed the page after activation. */
    fun onObserverReindexed(
        count: Int,
        preservedIndex: Int,
    ) {
        observerReindexedSinceClick = true
        lastObserverCount = count
        lastObserverPreservedIndex = preservedIndex
    }

    /** Activates the currently highlighted element (form dialog or direct click) and schedules a post-click DOM refresh. */
    fun clickCurrentLink() {
        val index = controller.currentIndex
        if (index >= 0) {
            cancelPendingRefresh()
            val previousMetadata = announcer?.lastMetadata
            val forms = formController
            if (forms != null) {
                forms.activateElement(index) {
                    scheduleRefreshAfterClick(previousMetadata)
                }
            } else {
                BrowserFocusIndexer.click(webView, index)
                scheduleRefreshAfterClick(previousMetadata)
            }
        }
    }

    private fun cancelPendingRefresh() {
        pendingRefreshRunnable?.let(webView::removeCallbacks)
        pendingRefreshRunnable = null
    }

    private fun scheduleRefreshAfterClick(previousMetadata: BrowserFocusMetadata?) {
        cancelPendingRefresh()
        observerReindexedSinceClick = false
        lastObserverPreservedIndex = -1
        val runnable = Runnable { refreshAfterClick(previousMetadata) }
        pendingRefreshRunnable = runnable
        webView.postDelayed(runnable, postClickRefreshDelayMs)
    }

    private fun announceFocused(
        index: Int,
        metadata: BrowserFocusMetadata?,
    ) {
        val linkAnnouncer = announcer
        if (linkAnnouncer != null) {
            linkAnnouncer.announceFocus(index, controller.linkCount, metadata)
        } else {
            announcePosition(index)
        }
    }

    private fun announcePostClickStateChange(
        previousMetadata: BrowserFocusMetadata?,
        index: Int,
        preservedIndex: Int,
    ) {
        val linkAnnouncer = announcer ?: return
        if (controller.mode != BrowserMode.LINK_JUMP || index < 0 || preservedIndex < 0) return
        BrowserFocusIndexer.describe(webView, index) { current ->
            linkAnnouncer.announceStateChange(previousMetadata, current)
        }
    }

    private fun refreshAfterClick(previousMetadata: BrowserFocusMetadata?) {
        pendingRefreshRunnable = null
        if (!webView.settings.javaScriptEnabled) return
        if (observerReindexedSinceClick) {
            observerReindexedSinceClick = false
            announcePostClickStateChange(previousMetadata, controller.currentIndex, lastObserverPreservedIndex)
            onReindexed?.invoke(lastObserverCount)
            return
        }
        BrowserFocusIndexer.reindex(webView) { count, preservedIndex ->
            val updatedIndex = controller.onDomReindexed(count, preservedIndex)
            if (controller.mode == BrowserMode.LINK_JUMP && updatedIndex >= 0) {
                BrowserFocusIndexer.highlight(webView, updatedIndex, scrollIntoView = false)
                announcePostClickStateChange(previousMetadata, updatedIndex, preservedIndex)
            } else if (count == 0) {
                pauseBrowserDomObserver(webView)
                BrowserFocusIndexer.highlight(webView, -1, scrollIntoView = false)
            }
            onReindexed?.invoke(count)
        }
    }

    companion object {
        internal const val POST_CLICK_REFRESH_DELAY_MS = 200L
    }
}
