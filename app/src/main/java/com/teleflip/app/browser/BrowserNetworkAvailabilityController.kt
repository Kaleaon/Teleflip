// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.WebView

/**
 * Handing the phone's real network state to the
 * WebView, owned outside [BrowserActivity]
 * behind [BrowserModeControllers]. See
 * [BrowserNetworkAvailability] for the decision
 * rules.
 *
 * Applied once when the WebView is built (this
 * controller is constructed with it, renderer-death
 * rebuilds included) and refreshed from the
 * Activity's onResume, so toggling airplane mode
 * or joining a network while the browser was in
 * the background reaches the page as the matching
 * offline/online event. Mini-app sessions get the
 * same truth: a mini app is a web page too.
 *
 * ACCESS_NETWORK_STATE is already declared in
 * the manifest, so no new permission is needed.
 * A failed read fails open to the shipped
 * "online" answer instead of crashing the
 * browser or lying to every page.
 */
class BrowserNetworkAvailabilityController(
    private val webView: WebView,
    private val context: Context,
) {
    private var lastApplied: Boolean? = null

    init {
        refresh()
    }

    /** Re-read the network state and hand over any change. */
    fun refresh() {
        val next = readAvailability()
        if (!BrowserNetworkAvailability.shouldApply(lastApplied, next)) return
        lastApplied = next
        webView.setNetworkAvailable(next)
    }

    private fun readAvailability(): Boolean =
        try {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            val capabilities = network?.let { manager.getNetworkCapabilities(it) }
            BrowserNetworkAvailability.isAvailable(
                networkPresent = network != null,
                internetCapable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            )
        } catch (ignored: RuntimeException) {
            BrowserNetworkAvailability.isAvailable(networkPresent = true, internetCapable = null)
        }
}
