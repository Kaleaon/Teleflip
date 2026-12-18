// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.os.Message
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Form resubmission, owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * The question is a keypad choice naming the site:
 * "Don't send again" is first and focused, and
 * Back/RSK does not send again either, so a form
 * can never be repeated from a stray keypress;
 * only choosing "Send again" resends it. Mini-app
 * sessions ask the same way: a mini app's form is
 * still a form, and resending it repeats whatever
 * it did whoever opened the page.
 *
 * One question at a time: a second request while
 * one is up is answered "don't send again" at once
 * rather than stacking dialogs or swapping the
 * site named in the question. Every request is
 * answered exactly once — the page load waits
 * until it is. A request that arrives while the
 * browser is finishing or destroyed is answered
 * "don't send again" without asking, and an
 * answer that lands after Joe has left the
 * browser does not resend either: a form is never
 * repeated from a browser that is gone (see
 * [BrowserFormResubmission]).
 */
class BrowserFormResubmissionController(
    private val activity: Activity,
) {
    private var showing = false
    private var activeDialog: OptionsMenuDialog? = null
    private var pendingDontResend: Message? = null

    /** Reloading or going back would send a form to [url] again. */
    fun onFormResubmission(
        url: String?,
        dontResend: Message,
        resend: Message,
    ) {
        if (!BrowserFormResubmission.shouldAsk(activityGone())) {
            dontResend.sendToTarget()
            return
        }
        if (!claim()) {
            dontResend.sendToTarget()
            return
        }
        pendingDontResend = dontResend
        val options =
            BrowserFormResubmission.choices.mapIndexed { index, choice ->
                MenuOption(index + 1, label(choice)) {
                    answer(choice, dontResend, resend)
                }
            }
        activeDialog =
            OptionsMenuDialog(
                activity,
                activity.getString(R.string.browser_form_resubmission_title, BrowserJsDialog.siteLabel(url)),
                options,
                onCancel = { answer(BrowserFormResubmission.choiceForCancel(), dontResend, resend) },
            ).also { it.show() }
    }

    /** WebView teardown/rebuild: dismiss any open prompt and resolve don't-resend once. */
    fun destroy() {
        val dialog = activeDialog
        val dontResend = pendingDontResend
        showing = false
        activeDialog = null
        pendingDontResend = null
        dialog?.dismiss()
        dontResend?.sendToTarget()
    }

    private fun label(choice: BrowserFormResubmission.Choice): String =
        activity.getString(
            when (choice) {
                BrowserFormResubmission.Choice.DONT_SEND_AGAIN -> R.string.browser_form_resubmission_dont_send
                BrowserFormResubmission.Choice.SEND_AGAIN -> R.string.browser_form_resubmission_send_again
            },
        )

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    /** True when this question may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Answer the request once and free the next question. */
    private fun answer(
        choice: BrowserFormResubmission.Choice,
        dontResend: Message,
        resend: Message,
    ) {
        if (!showing) return
        showing = false
        activeDialog = null
        pendingDontResend = null
        if (BrowserFormResubmission.shouldResend(activityGone(), choice)) {
            resend.sendToTarget()
        } else {
            dontResend.sendToTarget()
        }
    }
}
