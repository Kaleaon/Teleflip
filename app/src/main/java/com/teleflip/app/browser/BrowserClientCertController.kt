// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.security.KeyChain
import android.security.KeyChainException
import android.webkit.ClientCertRequest
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Client-certificate requests, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * The question is a keypad choice naming the site:
 * "Don't use a certificate" is first and focused,
 * and Back/RSK does not use one either, so proof
 * of Joe's identity can never be handed over from
 * a stray keypress; only choosing "Choose a
 * certificate" opens the phone's own certificate
 * chooser, and backing out of that — or picking
 * nothing usable — cancels the request. Mini-app
 * sessions ask the same way: a certificate proves
 * who Joe is whoever opened the page.
 *
 * One question at a time: a second request while
 * one is up (or while the chooser is open) is
 * cancelled at once rather than stacking dialogs
 * or swapping the site named in the question.
 * Every request is answered exactly once — the
 * page load waits until it is. A request that
 * arrives while the browser is finishing or
 * destroyed is cancelled without asking, and a
 * chooser answer that lands after Joe has left
 * the browser cancels too: his identity is never
 * handed over from a browser that is gone (see
 * [BrowserClientCert]). Nothing is stored:
 * no alias is remembered for next time, so every
 * ask is Joe's choice again.
 */
class BrowserClientCertController(
    private val activity: Activity,
) {
    private val lock = Any()
    private var showing = false
    private var activeDialog: OptionsMenuDialog? = null
    private var pendingRequest: ClientCertRequest? = null

    /** A site asked for a certificate proving who Joe is. */
    fun onReceivedClientCertRequest(request: ClientCertRequest) {
        if (!BrowserClientCert.shouldAsk(activityGone())) {
            request.cancel()
            return
        }
        if (!claim(request)) {
            request.cancel()
            return
        }
        val options =
            BrowserClientCert.choices.mapIndexed { index, choice ->
                MenuOption(index + 1, label(choice)) {
                    answer(choice, request)
                }
            }
        val dialog =
            OptionsMenuDialog(
                activity,
                title(request),
                options,
                onCancel = { answer(BrowserClientCert.choiceForCancel(), request) },
            )
        synchronized(lock) {
            activeDialog = dialog
        }
        dialog.show()
    }

    /** WebView teardown/rebuild: dismiss any open cert dialog and cancel its pending request once. */
    fun destroy() {
        var dialog: OptionsMenuDialog? = null
        var request: ClientCertRequest? = null
        synchronized(lock) {
            dialog = activeDialog
            request = pendingRequest
            showing = false
            activeDialog = null
            pendingRequest = null
        }
        dialog?.dismiss()
        request?.cancel()
    }

    private fun title(request: ClientCertRequest): String {
        val host = BrowserClientCert.hostLabel(request.host)
        return if (host == null) {
            activity.getString(R.string.browser_client_cert_title_no_host)
        } else {
            activity.getString(R.string.browser_client_cert_title, host)
        }
    }

    private fun label(choice: BrowserClientCert.Choice): String =
        activity.getString(
            when (choice) {
                BrowserClientCert.Choice.DONT_USE -> R.string.browser_client_cert_dont_use
                BrowserClientCert.Choice.CHOOSE -> R.string.browser_client_cert_choose
            },
        )

    /** The dialog's answer: cancel, or open the phone's chooser. */
    private fun answer(
        choice: BrowserClientCert.Choice,
        request: ClientCertRequest,
    ) {
        if (!BrowserClientCert.opensChooser(choice) || !BrowserClientCert.shouldAsk(activityGone())) {
            finish(request) { it.cancel() }
            return
        }
        synchronized(lock) {
            activeDialog = null
        }
        KeyChain.choosePrivateKeyAlias(
            activity,
            { alias -> onAliasChosen(alias, request) },
            request.keyTypes,
            request.principals,
            request.host,
            request.port,
            null,
        )
    }

    /** The chooser returned; gone, no alias, or nothing usable cancels. */
    private fun onAliasChosen(
        alias: String?,
        request: ClientCertRequest,
    ) {
        if (!BrowserClientCert.shouldProceed(activityGone(), alias != null) || alias == null) {
            finish(request) { it.cancel() }
            return
        }
        val key =
            try {
                KeyChain.getPrivateKey(activity, alias)
            } catch (e: KeyChainException) {
                null
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }
        val chain =
            try {
                KeyChain.getCertificateChain(activity, alias)
            } catch (e: KeyChainException) {
                null
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }
        if (key == null || chain.isNullOrEmpty()) {
            finish(request) { it.cancel() }
        } else {
            finish(request) { it.proceed(key, chain) }
        }
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    /** True when this question may show; false when one already is. */
    private fun claim(request: ClientCertRequest): Boolean =
        synchronized(lock) {
            if (showing) {
                false
            } else {
                showing = true
                pendingRequest = request
                true
            }
        }

    /** Answer the request once and free the next question. */
    private fun finish(
        request: ClientCertRequest,
        answer: (ClientCertRequest) -> Unit,
    ) {
        val claimed =
            synchronized(lock) {
                if (showing) {
                    showing = false
                    activeDialog = null
                    pendingRequest = null
                    true
                } else {
                    false
                }
            }
        if (claimed) answer(request)
    }
}
