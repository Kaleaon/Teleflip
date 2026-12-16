// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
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
 * until it is.
 */
class BrowserFormResubmissionController(
    private val context: Context,
) {
    private var showing = false

    /** Reloading or going back would send a form to [url] again. */
    fun onFormResubmission(
        url: String?,
        dontResend: Message,
        resend: Message,
    ) {
        if (!claim()) {
            dontResend.sendToTarget()
            return
        }
        val options =
            BrowserFormResubmission.choices.mapIndexed { index, choice ->
                MenuOption(index + 1, label(choice)) {
                    answer(choice, dontResend, resend)
                }
            }
        OptionsMenuDialog(
            context,
            context.getString(R.string.browser_form_resubmission_title, BrowserJsDialog.siteLabel(url)),
            options,
            onCancel = { answer(BrowserFormResubmission.choiceForCancel(), dontResend, resend) },
        ).show()
    }

    private fun label(choice: BrowserFormResubmission.Choice): String =
        context.getString(
            when (choice) {
                BrowserFormResubmission.Choice.DONT_SEND_AGAIN -> R.string.browser_form_resubmission_dont_send
                BrowserFormResubmission.Choice.SEND_AGAIN -> R.string.browser_form_resubmission_send_again
            },
        )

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
        if (BrowserFormResubmission.resends(choice)) {
            resend.sendToTarget()
        } else {
            dontResend.sendToTarget()
        }
    }
}
