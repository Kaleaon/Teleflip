// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.webkit.GeolocationPermissions
import android.webkit.WebView
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Page location requests, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * Construction turns the Geolocation API on for this
 * session's [WebView] — off by default, which is why a
 * maps page could never find Joe — and every request
 * then lands in [onShowPrompt]. The phone-level
 * permission (already declared for Telegram location
 * sharing) is only a gate, never the answer: missing,
 * the page is refused at once with a plain-language
 * status; present, a keypad dialog names the site and
 * asks. "Don't share" is first and focused, Back/RSK
 * also refuses, and a yes shares this once only — the
 * answer is never retained for the origin, so the next
 * request asks again. Mini-app sessions get the same
 * prompt: a mini app is someone else's page, and its
 * location ask needs Joe's yes like any site's.
 *
 * One prompt at a time: a second request while the
 * dialog is up is refused rather than stacking dialogs
 * or swapping the site named in the question. A
 * request that arrives while the browser is finishing
 * or destroyed is refused without asking, and an
 * answer that lands after Joe has left the browser
 * refuses instead of sharing (see
 * [BrowserGeolocation]).
 */
class BrowserGeolocationController(
    webView: WebView,
    private val activity: Activity,
    private val announce: (String) -> Unit,
) {
    private var dialog: OptionsMenuDialog? = null
    private var pending: PendingRequest? = null

    init {
        webView.settings.setGeolocationEnabled(true)
    }

    /** A page asked for Joe's location. */
    fun onShowPrompt(
        origin: String,
        callback: GeolocationPermissions.Callback,
    ) {
        if (!BrowserGeolocation.shouldAsk(activityGone())) {
            callback.invoke(origin, false, false)
            return
        }
        if (pending != null) {
            callback.invoke(origin, false, false)
            return
        }
        when (BrowserGeolocation.decide(hasLocationPermission())) {
            BrowserGeolocation.Action.DENY_NO_PERMISSION -> {
                callback.invoke(origin, false, false)
                StatusMessageDispatcher.showStatus(
                    activity,
                    activity.getString(R.string.browser_geolocation_no_permission),
                    isError = true,
                )
            }
            BrowserGeolocation.Action.ASK -> ask(origin, callback)
        }
    }

    /** The page withdrew its request: close the dialog, share nothing. */
    fun onHidePrompt() {
        dialog?.dismiss()
        dialog = null
        answer(BrowserGeolocation.Choice.DENY, announceResult = false)
    }

    /** WebView teardown/rebuild: dismiss any open prompt and deny the pending request silently. */
    fun destroy() {
        val activeDialog = dialog
        dialog = null
        answer(BrowserGeolocation.Choice.DENY, announceResult = false)
        activeDialog?.dismiss()
    }

    private fun ask(
        origin: String,
        callback: GeolocationPermissions.Callback,
    ) {
        pending = PendingRequest(origin, callback)
        val label = BrowserGeolocation.originLabel(origin)
        val options =
            listOf(
                MenuOption(1, activity.getString(R.string.browser_geolocation_deny)) { answer(BrowserGeolocation.Choice.DENY) },
                MenuOption(2, activity.getString(R.string.browser_geolocation_allow_once)) { answer(BrowserGeolocation.Choice.ALLOW) },
            )
        dialog =
            OptionsMenuDialog(
                activity,
                activity.getString(R.string.browser_geolocation_prompt, label),
                options,
                onCancel = { answer(BrowserGeolocation.Choice.DENY) },
            ).also { it.show() }
    }

    private fun answer(
        choice: BrowserGeolocation.Choice,
        announceResult: Boolean = true,
    ) {
        val request = pending ?: return
        pending = null
        dialog = null
        val allow = BrowserGeolocation.shouldShare(activityGone(), choice)
        request.callback.invoke(request.origin, allow, false)
        if (!announceResult) return
        val label = BrowserGeolocation.originLabel(request.origin)
        announce(
            if (allow) {
                activity.getString(R.string.browser_geolocation_shared, label)
            } else {
                activity.getString(R.string.browser_geolocation_not_shared, label)
            },
        )
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private class PendingRequest(
        val origin: String,
        val callback: GeolocationPermissions.Callback,
    )
}
