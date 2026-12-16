// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.webkit.HttpAuthHandler
import com.teleflip.app.R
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
 */
class BrowserHttpAuthController(
    private val context: Context,
) {
    private var showing = false

    /** A page asked for a username and password. */
    fun onReceivedHttpAuthRequest(
        handler: HttpAuthHandler,
        host: String?,
        realm: String?,
    ) {
        if (!claim()) {
            handler.cancel()
            return
        }
        KeypadTextDialog(
            context,
            title(
                host,
                realm,
                R.string.browser_http_auth_username_title,
                R.string.browser_http_auth_username_title_realm,
                R.string.browser_http_auth_username_title_no_host,
            ),
            submitLabel = context.getString(R.string.browser_http_auth_next),
            onCancel = { answer { handler.cancel() } },
        ) { username -> askPassword(handler, host, realm, username) }.show()
    }

    private fun askPassword(
        handler: HttpAuthHandler,
        host: String?,
        realm: String?,
        username: String,
    ) {
        KeypadTextDialog(
            context,
            title(
                host,
                realm,
                R.string.browser_http_auth_password_title,
                R.string.browser_http_auth_password_title_realm,
                R.string.browser_http_auth_password_title_no_host,
            ),
            secret = true,
            submitLabel = context.getString(R.string.browser_http_auth_sign_in),
            onCancel = { answer { handler.cancel() } },
        ) { password -> answer { handler.proceed(username, password) } }.show()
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
            site.isEmpty() -> context.getString(noHostRes)
            area.isEmpty() -> context.getString(plainRes, site)
            else -> context.getString(realmRes, site, area)
        }
    }

    /** True when this prompt may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Answer the request once and free the next prompt. */
    private fun answer(respond: () -> Unit) {
        if (!showing) return
        showing = false
        respond()
    }
}
