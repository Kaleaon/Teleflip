// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.os.Build
import android.webkit.SafeBrowsingResponse
import androidx.annotation.RequiresApi
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Safe Browsing hits, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * The warning is a keypad choice naming the site
 * and what it was flagged as: "Go back" is first
 * and focused, and Back/RSK goes back too, so a
 * flagged page can never be entered from a stray
 * keypress; only choosing "Visit anyway" loads
 * it. Mini-app sessions warn the same way: a
 * mini app is someone else's page, and a flagged
 * one is flagged whoever opened it.
 *
 * One warning at a time: a second hit while one
 * is up goes back to safety at once rather than
 * stacking dialogs or swapping the site named
 * in the question. Every hit is answered exactly
 * once — the load is blocked until it is. The
 * answer is never reported back: what Joe visits
 * is his business, not a data point. A hit that
 * arrives while the browser is finishing or
 * destroyed goes back to safety without asking,
 * and an answer that lands after Joe has left
 * the browser does not let the page load either:
 * a flagged page is never waved through from a
 * browser that is gone (see
 * [BrowserSafeBrowsingHit]).
 */
class BrowserSafeBrowsingHitController(
    private val activity: Activity,
) {
    private var showing = false
    private var activeDialog: OptionsMenuDialog? = null
    private var pendingCallback: SafeBrowsingResponse? = null

    /** A page was flagged by Safe Browsing (API 27+ only). */
    @RequiresApi(Build.VERSION_CODES.O_MR1)
    fun onSafeBrowsingHit(
        url: String?,
        threatType: Int,
        callback: SafeBrowsingResponse,
    ) {
        if (!BrowserSafeBrowsingHit.shouldAsk(activityGone())) {
            callback.backToSafety(false)
            return
        }
        if (!claim()) {
            callback.backToSafety(false)
            return
        }
        pendingCallback = callback
        val options =
            BrowserSafeBrowsingHit.choices.mapIndexed { index, choice ->
                MenuOption(index + 1, label(choice)) {
                    answer(choice, callback)
                }
            }
        activeDialog =
            OptionsMenuDialog(
                activity,
                title(url, threatType),
                options,
                onCancel = { answer(BrowserSafeBrowsingHit.choiceForCancel(), callback) },
            ).also { it.show() }
    }

    /** WebView teardown/rebuild: dismiss any open warning dialog and send back-to-safety once. */
    fun destroy() {
        val dialog = activeDialog
        val callback = pendingCallback
        showing = false
        activeDialog = null
        pendingCallback = null
        dialog?.dismiss()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            callback?.backToSafety(false)
        }
    }

    private fun label(choice: BrowserSafeBrowsingHit.Choice): String =
        activity.getString(
            when (choice) {
                BrowserSafeBrowsingHit.Choice.GO_BACK -> R.string.browser_safe_browsing_go_back
                BrowserSafeBrowsingHit.Choice.VISIT_ANYWAY -> R.string.browser_safe_browsing_visit_anyway
            },
        )

    private fun title(
        url: String?,
        threatType: Int,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val flagged =
            activity.getString(
                when (BrowserSafeBrowsingHit.threatFor(threatType)) {
                    BrowserSafeBrowsingHit.Threat.MALWARE -> R.string.browser_safe_browsing_malware
                    BrowserSafeBrowsingHit.Threat.PHISHING -> R.string.browser_safe_browsing_phishing
                    BrowserSafeBrowsingHit.Threat.UNWANTED_SOFTWARE -> R.string.browser_safe_browsing_unwanted
                    BrowserSafeBrowsingHit.Threat.BILLING -> R.string.browser_safe_browsing_billing
                    BrowserSafeBrowsingHit.Threat.UNKNOWN -> R.string.browser_safe_browsing_unknown
                },
            )
        return activity.getString(R.string.browser_safe_browsing_title, site, flagged)
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    /** True when this warning may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Answer the hit once and free the next warning. */
    @RequiresApi(Build.VERSION_CODES.O_MR1)
    private fun answer(
        choice: BrowserSafeBrowsingHit.Choice,
        callback: SafeBrowsingResponse,
    ) {
        if (!showing) return
        showing = false
        activeDialog = null
        pendingCallback = null
        if (BrowserSafeBrowsingHit.shouldProceed(activityGone(), choice)) {
            callback.proceed(false)
        } else {
            callback.backToSafety(false)
        }
    }
}
