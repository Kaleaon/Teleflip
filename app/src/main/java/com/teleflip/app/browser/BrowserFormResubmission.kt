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
 *
 * The request can also arrive while the browser is
 * finishing, and an answer can land after Joe has
 * left the browser altogether. Neither step was
 * guarded: the question was shown on a finishing
 * browser, and a "Send again" that landed after
 * the browser was gone still resent the form. Now
 * a gone browser is never asked, and its form is
 * never resent. Nothing is stored or logged;
 * private-mode and mini-app sessions follow the
 * same rule.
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

    /**
     * Whether the question may be shown at all:
     * only while the browser is still there to
     * ask it. A request that arrives as the
     * browser is finishing or after it is
     * destroyed is answered "don't send again"
     * unasked, never shown on a dead screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the form may still be sent again:
     * only on an explicit "Send again" while the
     * browser Joe answered in is still there. An
     * answer that lands after he left does not
     * resend, whatever it said.
     */
    fun shouldResend(
        activityGone: Boolean,
        choice: Choice,
    ): Boolean = !activityGone && resends(choice)

    /** The choice at a menu position; anything out of range is the safe default. */
    fun choiceAt(index: Int): Choice = choices.getOrElse(index) { defaultChoice }
}
