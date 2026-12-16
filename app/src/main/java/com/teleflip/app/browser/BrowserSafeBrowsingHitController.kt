// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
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
 * is his business, not a data point.
 */
class BrowserSafeBrowsingHitController(
    private val context: Context,
) {
    private var showing = false

    /** A page was flagged by Safe Browsing (API 27+ only). */
    @RequiresApi(Build.VERSION_CODES.O_MR1)
    fun onSafeBrowsingHit(
        url: String?,
        threatType: Int,
        callback: SafeBrowsingResponse,
    ) {
        if (!claim()) {
            callback.backToSafety(false)
            return
        }
        val options =
            listOf(
                MenuOption(1, context.getString(R.string.browser_safe_browsing_go_back)) {
                    answer { callback.backToSafety(false) }
                },
                MenuOption(2, context.getString(R.string.browser_safe_browsing_visit_anyway)) {
                    answer { callback.proceed(false) }
                },
            )
        OptionsMenuDialog(
            context,
            title(url, threatType),
            options,
            onCancel = { answer { callback.backToSafety(false) } },
        ).show()
    }

    private fun title(
        url: String?,
        threatType: Int,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val flagged =
            context.getString(
                when (BrowserSafeBrowsingHit.threatFor(threatType)) {
                    BrowserSafeBrowsingHit.Threat.MALWARE -> R.string.browser_safe_browsing_malware
                    BrowserSafeBrowsingHit.Threat.PHISHING -> R.string.browser_safe_browsing_phishing
                    BrowserSafeBrowsingHit.Threat.UNWANTED_SOFTWARE -> R.string.browser_safe_browsing_unwanted
                    BrowserSafeBrowsingHit.Threat.BILLING -> R.string.browser_safe_browsing_billing
                    BrowserSafeBrowsingHit.Threat.UNKNOWN -> R.string.browser_safe_browsing_unknown
                },
            )
        return context.getString(R.string.browser_safe_browsing_title, site, flagged)
    }

    /** True when this warning may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Answer the hit once and free the next warning. */
    private fun answer(respond: () -> Unit) {
        if (!showing) return
        showing = false
        respond()
    }
}
