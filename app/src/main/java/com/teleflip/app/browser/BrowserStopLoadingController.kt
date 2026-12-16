// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption

/**
 * Stopping a page load, owned outside
 * [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers.
 *
 * The LSK entry exists only while a load is
 * actually in progress (see
 * [BrowserStopLoading]), and Back stops the
 * load before it navigates: what already
 * loaded stays on screen to read, and a second
 * Back goes back as usual. Mini-app sessions
 * get both too, like the page-errors entry
 * rather than the mode toggles — a hung mini
 * app is just as stuck as a hung site, and
 * stopping changes no setting and stores
 * nothing.
 */
class BrowserStopLoadingController(
    private val webView: WebView,
    private val activity: Activity,
    private val announce: (String) -> Unit,
) {
    private var pageStarted = false
    private var lastProgress = 0

    /** A new page started loading. */
    fun onPageStarted() {
        pageStarted = true
        lastProgress = 0
    }

    /** The page finished: nothing left to stop. */
    fun onPageFinished() {
        pageStarted = false
    }

    /**
     * Load progress arrived; returns the
     * title-bar label for it.
     */
    fun onProgressChanged(progress: Int): String {
        lastProgress = progress
        return BrowserStopLoading.progressLabel(progress)
    }

    /** The stop entry, only while a load is in progress. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!BrowserStopLoading.isLoading(pageStarted, lastProgress)) return
        val label = activity.getString(R.string.browser_stop_loading_menu)
        options.add(MenuOption(options.size + 1, label) { stop() })
    }

    /**
     * Back while loading stops the load and
     * keeps the page; true when it did, so the
     * caller does not also navigate.
     */
    fun stopForBack(): Boolean {
        if (!BrowserStopLoading.isLoading(pageStarted, lastProgress)) return false
        stop()
        return true
    }

    private fun stop() {
        webView.stopLoading()
        pageStarted = false
        announce(activity.getString(R.string.browser_loading_stopped))
    }
}
