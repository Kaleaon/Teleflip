// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.app.Dialog
import android.webkit.JsPromptResult
import android.webkit.JsResult
import com.teleflip.app.R
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Page script dialogs, owned outside [BrowserActivity]
 * behind [BrowserModeControllers].
 *
 * Alert and confirm go to the keypad options dialog
 * naming the site; confirm's "No" is first and
 * focused, and Back/RSK answers no, so a page cannot
 * get a yes from a stray keypress. Prompt goes to
 * the keypad text dialog Joe types with everywhere
 * else, pre-filled with the page's default; backing
 * out cancels, which the page sees as no answer.
 * The leave-page question puts "Stay on this page"
 * first and focused, and Back/RSK stays, so unsaved
 * work is never lost to a stray keypress; only
 * choosing "Leave page" lets the navigation go.
 * Mini-app sessions get the same dialogs: a mini app
 * is someone else's page, and its questions name it
 * the same way.
 *
 * One dialog at a time: a second script dialog while
 * one is up is answered with its safe answer at once
 * rather than stacking dialogs or swapping the site
 * named in the question. Every result is answered
 * exactly once — the page's script is blocked until
 * it is. A dialog that arrives while the browser is
 * finishing or destroyed gets that same safe answer
 * without asking, and an answer that lands after
 * Joe has left the browser cancels instead of
 * confirming — except an alert, whose only answer
 * is the acknowledgement (see [BrowserJsDialog]).
 */
class BrowserJsDialogController(
    private val activity: Activity,
) {
    private var showing = false
    private var activeDialog: Dialog? = null
    private var pendingResult: JsResult? = null

    /** A page called alert(). */
    fun onJsAlert(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!BrowserJsDialog.shouldAsk(activityGone()) || !claim()) {
            result.confirm()
            return true
        }
        val kind = BrowserJsDialog.Kind.ALERT
        val title = title(url, message)
        val options =
            listOf(
                MenuOption(1, activity.getString(R.string.browser_js_dialog_ok)) {
                    answer(kind, BrowserJsDialog.Choice.CONFIRM, result)
                },
            )
        pendingResult = result
        activeDialog =
            OptionsMenuDialog(
                activity,
                title,
                options,
                onCancel = { answer(kind, BrowserJsDialog.choiceForCancel(kind), result) },
            ).also { it.show() }
        return true
    }

    /** A page called confirm(). */
    fun onJsConfirm(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!BrowserJsDialog.shouldAsk(activityGone()) || !claim()) {
            result.cancel()
            return true
        }
        val kind = BrowserJsDialog.Kind.CONFIRM
        val options =
            listOf(
                MenuOption(1, activity.getString(R.string.browser_js_dialog_no)) {
                    answer(kind, BrowserJsDialog.Choice.CANCEL, result)
                },
                MenuOption(2, activity.getString(R.string.browser_js_dialog_yes)) {
                    answer(kind, BrowserJsDialog.Choice.CONFIRM, result)
                },
            )
        pendingResult = result
        activeDialog =
            OptionsMenuDialog(
                activity,
                title(url, message),
                options,
                onCancel = { answer(kind, BrowserJsDialog.choiceForCancel(kind), result) },
            ).also { it.show() }
        return true
    }

    /** A page called prompt(). */
    fun onJsPrompt(
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult,
    ): Boolean {
        if (!BrowserJsDialog.shouldAsk(activityGone()) || !claim()) {
            result.cancel()
            return true
        }
        val kind = BrowserJsDialog.Kind.PROMPT
        pendingResult = result
        activeDialog =
            KeypadTextDialog(
                activity,
                title(url, message),
                initial = BrowserJsDialog.defaultText(defaultValue),
                submitLabel = activity.getString(R.string.browser_js_dialog_ok),
                onCancel = { answer(kind, BrowserJsDialog.choiceForCancel(kind), result) },
            ) { text -> answer(kind, BrowserJsDialog.Choice.CONFIRM, result, text) }.also { it.show() }
        return true
    }

    /** A page asked to confirm leaving (beforeunload). */
    fun onJsBeforeUnload(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!BrowserJsDialog.shouldAsk(activityGone()) || !claim()) {
            result.cancel()
            return true
        }
        val kind = BrowserJsDialog.Kind.BEFORE_UNLOAD
        val options =
            listOf(
                MenuOption(1, activity.getString(R.string.browser_js_leave_stay)) {
                    answer(kind, BrowserJsDialog.Choice.CANCEL, result)
                },
                MenuOption(2, activity.getString(R.string.browser_js_leave_go)) {
                    answer(kind, BrowserJsDialog.Choice.CONFIRM, result)
                },
            )
        pendingResult = result
        activeDialog =
            OptionsMenuDialog(
                activity,
                leaveTitle(url, message),
                options,
                onCancel = { answer(kind, BrowserJsDialog.choiceForCancel(kind), result) },
            ).also { it.show() }
        return true
    }

    /** WebView teardown/rebuild: dismiss any open script dialog and cancel its pending result once. */
    fun destroy() {
        val dialog = activeDialog
        val result = pendingResult
        showing = false
        activeDialog = null
        pendingResult = null
        dialog?.dismiss()
        result?.cancel()
    }

    private fun leaveTitle(
        url: String?,
        message: String?,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val text = BrowserJsDialog.leavePageText(message)
        return if (text.isEmpty()) {
            activity.getString(R.string.browser_js_leave_title, site)
        } else {
            activity.getString(R.string.browser_js_leave_title_message, site, text)
        }
    }

    private fun title(
        url: String?,
        message: String?,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val text = BrowserJsDialog.messageText(message)
        return if (text.isEmpty()) {
            activity.getString(R.string.browser_js_dialog_title_blank, site)
        } else {
            activity.getString(R.string.browser_js_dialog_title, site, text)
        }
    }

    /** Whether the browser Joe would answer in is finishing or destroyed. */
    private fun activityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    /** True when this dialog may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /**
     * Answer the page once and free the next dialog.
     * The page is confirmed only as [BrowserJsDialog]
     * allows for this kind while the browser is still
     * there; every other answer cancels.
     */
    private fun answer(
        kind: BrowserJsDialog.Kind,
        choice: BrowserJsDialog.Choice,
        result: JsResult,
    ) {
        if (!showing) return
        showing = false
        activeDialog = null
        pendingResult = null
        if (BrowserJsDialog.shouldConfirm(activityGone(), kind, choice)) {
            result.confirm()
        } else {
            result.cancel()
        }
    }

    /** Answer a prompt once; the typed text goes only on a live confirm. */
    private fun answer(
        kind: BrowserJsDialog.Kind,
        choice: BrowserJsDialog.Choice,
        result: JsPromptResult,
        text: String = "",
    ) {
        if (!showing) return
        showing = false
        activeDialog = null
        pendingResult = null
        if (BrowserJsDialog.shouldConfirm(activityGone(), kind, choice)) {
            result.confirm(text)
        } else {
            result.cancel()
        }
    }
}
