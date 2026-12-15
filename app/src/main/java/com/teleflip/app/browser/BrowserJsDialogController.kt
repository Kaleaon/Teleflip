// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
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
 * one is up is cancelled at once rather than stacking
 * dialogs or swapping the site named in the question.
 * Every result is answered exactly once — the page's
 * script is blocked until it is.
 */
class BrowserJsDialogController(
    private val context: Context,
) {
    private var showing = false

    /** A page called alert(). */
    fun onJsAlert(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!claim()) {
            result.confirm()
            return true
        }
        val title = title(url, message)
        val options =
            listOf(
                MenuOption(1, context.getString(R.string.browser_js_dialog_ok)) { answer { result.confirm() } },
            )
        OptionsMenuDialog(context, title, options, onCancel = { answer { result.confirm() } }).show()
        return true
    }

    /** A page called confirm(). */
    fun onJsConfirm(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!claim()) {
            result.cancel()
            return true
        }
        val options =
            listOf(
                MenuOption(1, context.getString(R.string.browser_js_dialog_no)) { answer { result.cancel() } },
                MenuOption(2, context.getString(R.string.browser_js_dialog_yes)) { answer { result.confirm() } },
            )
        OptionsMenuDialog(context, title(url, message), options, onCancel = { answer { result.cancel() } }).show()
        return true
    }

    /** A page called prompt(). */
    fun onJsPrompt(
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult,
    ): Boolean {
        if (!claim()) {
            result.cancel()
            return true
        }
        KeypadTextDialog(
            context,
            title(url, message),
            initial = BrowserJsDialog.defaultText(defaultValue),
            submitLabel = context.getString(R.string.browser_js_dialog_ok),
            onCancel = { answer { result.cancel() } },
        ) { text -> answer { result.confirm(text) } }.show()
        return true
    }

    /** A page asked to confirm leaving (beforeunload). */
    fun onJsBeforeUnload(
        url: String?,
        message: String?,
        result: JsResult,
    ): Boolean {
        if (!claim()) {
            result.cancel()
            return true
        }
        val options =
            listOf(
                MenuOption(1, context.getString(R.string.browser_js_leave_stay)) { answer { result.cancel() } },
                MenuOption(2, context.getString(R.string.browser_js_leave_go)) { answer { result.confirm() } },
            )
        OptionsMenuDialog(context, leaveTitle(url, message), options, onCancel = { answer { result.cancel() } }).show()
        return true
    }

    private fun leaveTitle(
        url: String?,
        message: String?,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val text = BrowserJsDialog.leavePageText(message)
        return if (text.isEmpty()) {
            context.getString(R.string.browser_js_leave_title, site)
        } else {
            context.getString(R.string.browser_js_leave_title_message, site, text)
        }
    }

    private fun title(
        url: String?,
        message: String?,
    ): String {
        val site = BrowserJsDialog.siteLabel(url)
        val text = BrowserJsDialog.messageText(message)
        return if (text.isEmpty()) {
            context.getString(R.string.browser_js_dialog_title_blank, site)
        } else {
            context.getString(R.string.browser_js_dialog_title, site, text)
        }
    }

    /** True when this dialog may show; false when one already is. */
    private fun claim(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Answer the page once and free the next dialog. */
    private fun answer(respond: () -> Unit) {
        if (!showing) return
        showing = false
        respond()
    }
}
