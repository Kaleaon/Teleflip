// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Page script dialogs (alert, confirm, prompt), kept
 * pure so the wording rules are unit-testable without
 * a WebView.
 *
 * No script-dialog handler was installed, so the
 * platform's touch-oriented dialog answered every
 * page: it does not name the site plainly enough to
 * tell a real page question from a page pretending
 * to be the phone, and its prompt field is not the
 * keypad text entry Joe types with everywhere else.
 * Now each dialog names the site first, the message
 * is trimmed and capped so a page cannot bury the
 * question (or the answer buttons) under a wall of
 * text, and a blank message still reads as a
 * question from that site rather than an empty box.
 *
 * The leave-page question (beforeunload) is here
 * too: no handler was installed, so a page with
 * unsaved work got the platform's touch dialog —
 * or no clear question at all — instead of a keypad
 * choice that names the site and defaults to
 * staying. Browsers replace a page's own wording
 * with a generic warning; when that generic text
 * arrives it is dropped, so the title does not say
 * the same warning twice.
 *
 * A dialog can also arrive while the browser is
 * finishing, and an answer can land after Joe has
 * left the browser altogether. Neither step was
 * guarded: the question was shown on a finishing
 * browser, and a late yes, prompt answer, or
 * leave-page go-ahead still reached the page from
 * a browser that no longer existed. Now a gone
 * browser is never asked, and its dialog gets the
 * safe answer unasked — an alert is acknowledged,
 * the only answer it has, while confirm, prompt,
 * and leave-page all cancel, so no yes, no typed
 * text, and no departure is handed over late.
 * Private-mode and mini-app sessions follow the
 * same rule.
 */
object BrowserJsDialog {
    /** Longest page message shown; the rest is cut. */
    const val MAX_MESSAGE_LENGTH = 500

    /** Longest pre-filled prompt answer kept. */
    const val MAX_DEFAULT_LENGTH = 500

    /**
     * The page's message as shown: trimmed, capped at
     * [MAX_MESSAGE_LENGTH] with an ellipsis when cut,
     * and empty when the page sent nothing usable (the
     * caller then shows its own plain wording).
     */
    fun messageText(message: String?): String {
        val trimmed = message?.trim().orEmpty()
        if (trimmed.length <= MAX_MESSAGE_LENGTH) return trimmed
        return trimmed.take(MAX_MESSAGE_LENGTH).trimEnd() + "…"
    }

    /**
     * The prompt's starting text: the page's default,
     * capped so a huge default cannot wedge the small
     * keypad field, empty when the page sent none.
     */
    fun defaultText(defaultValue: String?): String = defaultValue.orEmpty().take(MAX_DEFAULT_LENGTH)

    /**
     * The page's leave-page wording as shown: like
     * [messageText], but empty when the page sent
     * nothing or only the platform's generic warning
     * (the caller then shows its own plain wording,
     * which already carries that warning).
     */
    fun leavePageText(message: String?): String {
        val text = messageText(message)
        return if (text.lowercase() in GENERIC_LEAVE_WARNINGS) "" else text
    }

    private val GENERIC_LEAVE_WARNINGS =
        setOf(
            "changes you made may not be saved.",
            "changes you made may not be saved",
            "are you sure you want to leave this page?",
            "are you sure you want to leave?",
        )

    /**
     * The site named in the dialog title: the page
     * address without its scheme, cut at the first
     * path separator, so the title reads as the site
     * asking — never as TeleFlip or the phone asking.
     * An unusable address falls back to naming no
     * site at all.
     */
    fun siteLabel(url: String?): String {
        val trimmed = url?.trim().orEmpty()
        val withoutScheme = trimmed.substringAfter("://", trimmed)
        val host = withoutScheme.substringBefore('/').substringBefore('?').trim()
        return host.ifEmpty { "This site" }
    }

    /** Which script dialog a page asked for. */
    enum class Kind {
        ALERT,
        CONFIRM,
        PROMPT,
        BEFORE_UNLOAD,
    }

    /** What Joe can choose when a page asks. */
    enum class Choice {
        CANCEL,
        CONFIRM,
    }

    /**
     * Backing out of a dialog: an alert is only
     * acknowledged, the one answer it has, while
     * confirm answers no, prompt gives no answer,
     * and leave-page stays.
     */
    fun choiceForCancel(kind: Kind): Choice = if (kind == Kind.ALERT) Choice.CONFIRM else Choice.CANCEL

    /** Only an explicit confirm says yes, sends the text, or leaves. */
    fun confirms(choice: Choice): Boolean = choice == Choice.CONFIRM

    /**
     * Whether the dialog may be shown at all: only
     * while the browser is still there to ask it.
     * A dialog that arrives as the browser is
     * finishing or after it is destroyed gets its
     * safe answer unasked instead of being shown
     * on a dead screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the page may be confirmed: an alert
     * always is, since acknowledging it is its only
     * answer and the page's script is blocked until
     * it lands. Every other dialog confirms only
     * on an explicit confirm while the browser Joe
     * answered in is still there; an answer that
     * lands after he left cancels, whatever it
     * said, so no yes, prompt text, or leave-page
     * go-ahead leaves a browser that is gone.
     */
    fun shouldConfirm(
        activityGone: Boolean,
        kind: Kind,
        choice: Choice,
    ): Boolean = kind == Kind.ALERT || (!activityGone && confirms(choice))
}
