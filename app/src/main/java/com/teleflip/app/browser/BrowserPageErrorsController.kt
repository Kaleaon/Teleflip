// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.webkit.ConsoleMessage
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog

/**
 * Page errors, owned outside [BrowserActivity]
 * behind [BrowserModeControllers] like the other
 * page-failure handlers.
 *
 * The page's JavaScript errors are kept in
 * memory only (see [BrowserPageErrors] for what
 * is kept) and cleared when a new page starts,
 * so the LSK menu entry exists exactly while
 * the page showing has errors to explain
 * itself. Selecting it lists them in the same
 * keypad dialog as every other menu; the
 * announce callback is accessibility-only and
 * would show Joe nothing. Mini-app sessions
 * get the entry too, like the redirect-loop
 * and safe-browsing handlers rather than the
 * mode toggles: it changes nothing, stores
 * nothing, and a broken mini app is just as
 * blank as a broken site.
 */
class BrowserPageErrorsController(
    private val activity: Activity,
) {
    private var errors: List<String> = emptyList()

    /** A console message arrived; handled, kept only if an error. */
    fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
        val entry =
            BrowserPageErrors.entry(
                levelOf(consoleMessage.messageLevel()),
                consoleMessage.message(),
                consoleMessage.sourceId(),
                consoleMessage.lineNumber(),
            )
        if (entry != null) errors = BrowserPageErrors.append(errors, entry)
        return true
    }

    /** A new page started: the old page's errors no longer apply. */
    fun onPageStarted() {
        clear()
    }

    /** Release retained page error strings (e.g. under memory pressure). */
    fun clear() {
        errors = emptyList()
    }

    /** The page-errors entry, only while this page has errors. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (errors.isEmpty()) return
        val label = activity.getString(R.string.browser_page_errors_menu, errors.size)
        options.add(MenuOption(options.size + 1, label) { showErrors() })
    }

    private fun showErrors() {
        val options =
            errors.mapIndexed { index, error -> MenuOption(index + 1, error) {} } +
                MenuOption(errors.size + 1, "✖ Close") {}
        OptionsMenuDialog(
            activity,
            activity.getString(R.string.browser_page_errors_title),
            options,
        ).show()
    }

    private fun levelOf(level: ConsoleMessage.MessageLevel?): BrowserPageErrors.Level =
        when (level) {
            ConsoleMessage.MessageLevel.ERROR -> BrowserPageErrors.Level.ERROR
            ConsoleMessage.MessageLevel.WARNING -> BrowserPageErrors.Level.WARNING
            ConsoleMessage.MessageLevel.LOG -> BrowserPageErrors.Level.LOG
            ConsoleMessage.MessageLevel.DEBUG -> BrowserPageErrors.Level.DEBUG
            else -> BrowserPageErrors.Level.TIP
        }
}
