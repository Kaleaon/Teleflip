// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Whether the browser tells pages the network is
 * up, kept pure so the decision is unit-testable
 * without a WebView.
 *
 * Nothing ever called WebView.setNetworkAvailable,
 * so the WebView kept its shipped assumption that
 * the network is always available: a page reading
 * navigator.onLine was told "online" with the
 * phone in airplane mode, and no offline/online
 * event ever fired when the connection dropped or
 * came back, so pages that queue work while
 * offline (mail, notes, chat web apps) never
 * queued and never retried. Now the real state
 * is handed over when the WebView is built and
 * again every time the browser comes back to the
 * front, which is when Joe may have toggled
 * airplane mode or moved between networks.
 *
 * The decision fails open: only a phone with no
 * active network at all, or one whose active
 * network plainly cannot reach the internet, is
 * reported offline. A network whose capabilities
 * could not be read keeps the shipped "online"
 * answer rather than telling every page it is
 * offline on a read failure, and a captive-portal
 * network (internet-capable but not validated)
 * still counts as online — that is what
 * navigator.onLine means, and the page's own
 * requests settle whether anything gets through.
 */
object BrowserNetworkAvailability {
    /**
     * Whether pages should be told the network is
     * available: [networkPresent] is whether the
     * phone has an active network, and
     * [internetCapable] whether that network can
     * reach the internet, or null when its
     * capabilities could not be read.
     */
    fun isAvailable(
        networkPresent: Boolean,
        internetCapable: Boolean?,
    ): Boolean = networkPresent && internetCapable != false

    /**
     * Whether [next] must be handed to the WebView:
     * the first answer always is, after that only a
     * change, so resuming the browser does not fire
     * a spurious online/offline event at the page.
     */
    fun shouldApply(
        lastApplied: Boolean?,
        next: Boolean,
    ): Boolean = lastApplied != next
}
