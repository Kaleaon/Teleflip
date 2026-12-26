// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.webkit.HttpAuthHandler
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.ui.AutofillPurpose
import com.teleflip.app.ui.KeypadTextDialog

/**
 * HTTP sign-in prompts, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * Two keypad steps naming the site: username
 * first, then the password in the secret field Joe
 * types passwords with everywhere else. Backing
 * out of either step cancels the request, which
 * the page sees as no sign-in. The answer is
 * never stored — it goes to the one request
 * that asked. Mini-app sessions prompt the same
 * way: a mini app is someone else's page, and
 * its sign-in names it the same way.
 *
 * One prompt at a time: a second request while
 * one is up is cancelled at once rather than
 * stacking dialogs or swapping the site named
 * in the question. Every handler is answered
 * exactly once — the load is blocked until it is.
 * A request that arrives while the browser is
 * finishing or destroyed is cancelled without
 * asking, the password step does not follow
 * when Joe left after the username, and a
 * sign-in that lands after he has left the
 * browser cancels instead of sending the
 * credentials (see [BrowserHttpAuth]).
 */
class BrowserHttpAuthController(
    private val activity: Activity,
) {
    private var showing = false
    private var activeDialog: KeypadTextDialog? = null
    private var pendingHandler: HttpAuthHandler? = null

    /** A page asked for a username and password. */
    fun onReceivedHttpAuthRequest(
        handler: HttpAuthHandler,
        host: String?,
        realm: String?,
    ) {
        if (!BrowserHttpAuth.shouldAsk(activityGone())) {
            handler.cancel()
            return
        }
        if (!claim()) {
            handler.cancel()
            return
        }
        pendingHandler = handler
        activeDialog =
            KeypadTextDialog(
                activity,
                title(
                    host,
                    realm,
                    R.string.browser_http_auth_username_title,
                    R.string.browser_http_auth_username_title_realm,
                    R.string.browser_http_auth_username_title_no_host,
                ),
                submitLabel = activity.getString(R.string.browser_http_auth_next),
                initialMode = InputMode.LOWER,
                autofillPurpose = AutofillPurpose.USERNAME,
                onCancel = { answer(BrowserHttpAuth.choiceForCancel(), handler) },
            ) { username -> askPassword(handler, host, realm, username) }.also { it.show() }
    }

    /** WebView teardown/rebuild: dismiss any open sign-in dialog and cancel its pending handler once. */
    fun destroy() {
        val dialog = activeDialog
        val handler = pendingHandler
        showing = false
        activeDialog = null
        pendingHandler = null
        dialog?.dismiss()
        handler?.cancel()
    }

    private fun askPassword(
        handler: HttpAuthHandler,
        host: String?,
        realm: String?,
        username: String,
    ) {
        if (!showing) return
        if (!BrowserHttpAuth.shouldAsk(activityGone())) {
            answer(BrowserHttpAuth.choiceForCancel(), handler)
            return
        }
        activeDialog =
            KeypadTextDialog(
                activity,
                title(
                    host,
                    realm,
                    R.string.browser_http_auth_password_title,
                    R.string.browser_http_auth_password_title_realm,
                    R.string.browser_http_auth_password_title_no_host,
                ),
                secret = true,
                submitLabel = activity.getString(R.string.browser_http_auth_sign_in),
                autofillPurpose = AutofillPurpose.PASSWORD,
                onCancel = { answer(BrowserHttpAuth.choiceForCancel(), handler) },
            ) { password ->
                answer(BrowserHttpAuth.Choice.SIGN_IN, handler, username, password)
            }.also { it.show() }
    }

    private fun title(
        host: String?,
        realm: String?,
        plainRes: Int,
        realmRes: Int,
        noHostRes: Int,
    ): String {
        val site = BrowserHttpAuth.hostLabel(host)
        val area = BrowserHttpAuth.realmText(realm)
        return when {
            site.isEmpty() -> activity.getString(noHostRes)
            area.isEmpty() -> activity.getString(plainRes, site)
            else -> activity.getString(realmRes, site, area)
        }
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    /** True when this prompt may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /**
     * Answer the request once and free the next
     * prompt. The credentials go out only on an
     * explicit sign-in while the browser is still
     * there; every other answer cancels.
     */
    private fun answer(
        choice: BrowserHttpAuth.Choice,
        handler: HttpAuthHandler,
        username: String = "",
        password: String = "",
    ) {
        if (!showing) return
        showing = false
        activeDialog = null
        pendingHandler = null
        if (BrowserHttpAuth.shouldProceed(activityGone(), choice)) {
            handler.proceed(username, password)
        } else {
            handler.cancel()
        }
    }
}
