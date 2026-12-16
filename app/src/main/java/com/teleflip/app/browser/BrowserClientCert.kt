// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * A site asking for a client certificate (proof of
 * who Joe is, from a certificate installed on the
 * phone), kept pure so the choice rules are
 * unit-testable without a WebView.
 *
 * No onReceivedClientCertRequest handler was
 * installed, so the platform default answered every
 * such site by cancelling silently: a site that
 * needs a certificate to let Joe in could never
 * get one, and nothing said why. Now it is a
 * keypad choice naming the site, with not using a
 * certificate first — a certificate proves Joe's
 * identity to whoever asks, so it must never be
 * handed over from a stray keypress or from
 * backing out of the question.
 *
 * Both steps are asynchronous: the request can
 * arrive while the browser is finishing, and the
 * phone's certificate chooser answers whenever it
 * answers, which may be after Joe has left the
 * browser altogether. Neither step was guarded:
 * the question was shown on a finishing browser,
 * and a chosen certificate was still handed over
 * after the browser was gone. Now a gone browser
 * is never asked, and its request is cancelled
 * instead of answered with Joe's identity.
 * Nothing is stored or logged; private-mode and
 * mini-app sessions follow the same rule.
 */
object BrowserClientCert {
    /** What Joe can choose when a site asks for a certificate. */
    enum class Choice {
        DONT_USE,
        CHOOSE,
    }

    /** The choices in menu order: the safe one first and focused. */
    val choices: List<Choice> = listOf(Choice.DONT_USE, Choice.CHOOSE)

    /** The choice a stray keypress lands on: do not use a certificate. */
    val defaultChoice: Choice = Choice.DONT_USE

    /** Back/RSK out of the question never hands over a certificate. */
    fun choiceForCancel(): Choice = Choice.DONT_USE

    /** Only an explicit "Choose a certificate" opens the phone's chooser. */
    fun opensChooser(choice: Choice): Boolean = choice == Choice.CHOOSE

    /**
     * Whether the question may be shown at all:
     * only while the browser is still there to
     * ask it. A request that arrives as the
     * browser is finishing or after it is
     * destroyed is cancelled unanswered-by-Joe,
     * never shown on a dead screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether a certificate Joe picked in the
     * phone's chooser may still be handed over:
     * only while the browser he picked it in is
     * still there, and only when he actually
     * picked one. A chooser that answers after
     * he left cancels the request instead.
     */
    fun shouldProceed(
        activityGone: Boolean,
        aliasChosen: Boolean,
    ): Boolean = !activityGone && aliasChosen

    /** The choice at a menu position; anything out of range is the safe default. */
    fun choiceAt(index: Int): Choice = choices.getOrElse(index) { defaultChoice }

    /**
     * The asking host, cleaned for the question's
     * title: trimmed, control characters dropped,
     * capped so a hostile host cannot push the
     * choice off a small screen. Null when nothing
     * usable is left; the caller names "this site".
     */
    fun hostLabel(host: String?): String? {
        val cleaned =
            host
                ?.filter { !it.isISOControl() }
                ?.trim()
                ?.take(MAX_HOST_LENGTH)
                ?.trim()
        return cleaned?.ifEmpty { null }
    }

    private const val MAX_HOST_LENGTH = 80
}
