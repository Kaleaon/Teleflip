// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.Manifest
import android.content.Context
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
 * or swapping the site named in the question.
 */
class BrowserGeolocationController(
    webView: WebView,
    private val context: Context,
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
        if (pending != null) {
            callback.invoke(origin, false, false)
            return
        }
        when (BrowserGeolocation.decide(hasLocationPermission())) {
            BrowserGeolocation.Action.DENY_NO_PERMISSION -> {
                callback.invoke(origin, false, false)
                StatusMessageDispatcher.showStatus(
                    context,
                    context.getString(R.string.browser_geolocation_no_permission),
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
        answer(allow = false, announceResult = false)
    }

    private fun ask(
        origin: String,
        callback: GeolocationPermissions.Callback,
    ) {
        pending = PendingRequest(origin, callback)
        val label = BrowserGeolocation.originLabel(origin)
        val options =
            listOf(
                MenuOption(1, context.getString(R.string.browser_geolocation_deny)) { answer(allow = false) },
                MenuOption(2, context.getString(R.string.browser_geolocation_allow_once)) { answer(allow = true) },
            )
        dialog =
            OptionsMenuDialog(
                context,
                context.getString(R.string.browser_geolocation_prompt, label),
                options,
                onCancel = { answer(allow = false) },
            ).also { it.show() }
    }

    private fun answer(
        allow: Boolean,
        announceResult: Boolean = true,
    ) {
        val request = pending ?: return
        pending = null
        dialog = null
        request.callback.invoke(request.origin, allow, false)
        if (!announceResult) return
        val label = BrowserGeolocation.originLabel(request.origin)
        announce(
            if (allow) {
                context.getString(R.string.browser_geolocation_shared, label)
            } else {
                context.getString(R.string.browser_geolocation_not_shared, label)
            },
        )
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private class PendingRequest(
        val origin: String,
        val callback: GeolocationPermissions.Callback,
    )
}
