// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Form resubmission (reloading or going back to a
 * page that came from a submitted form), kept pure
 * so the choice rules are unit-testable without a
 * WebView.
 *
 * No onFormResubmission handler was installed, so
 * the platform default answered every such page by
 * doing nothing: the reload or Back press silently
 * showed nothing and never asked. Now it is a
 * keypad choice naming the site, with not sending
 * the form again first — sending it again can
 * repeat whatever the form did (a post, an order,
 * a payment), so it must never happen from a stray
 * keypress or from backing out of the question.
 */
object BrowserFormResubmission {
    /** What Joe can choose when a form would be sent again. */
    enum class Choice {
        DONT_SEND_AGAIN,
        SEND_AGAIN,
    }

    /** The choices in menu order: the safe one first and focused. */
    val choices: List<Choice> = listOf(Choice.DONT_SEND_AGAIN, Choice.SEND_AGAIN)

    /** The choice a stray keypress lands on: do not send again. */
    val defaultChoice: Choice = Choice.DONT_SEND_AGAIN

    /** Back/RSK out of the question never resends the form. */
    fun choiceForCancel(): Choice = Choice.DONT_SEND_AGAIN

    /** Only an explicit "Send again" resends; every other answer does not. */
    fun resends(choice: Choice): Boolean = choice == Choice.SEND_AGAIN

    /** The choice at a menu position; anything out of range is the safe default. */
    fun choiceAt(index: Int): Choice = choices.getOrElse(index) { defaultChoice }
}
