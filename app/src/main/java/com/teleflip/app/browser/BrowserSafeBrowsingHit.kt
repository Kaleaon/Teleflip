// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Safe Browsing hits (a page flagged as malware,
 * phishing, unwanted software, or a billing trap),
 * kept pure so the threat wording rules are
 * unit-testable without a WebView.
 *
 * No onSafeBrowsingHit handler was installed, so
 * the platform's touch-oriented warning page
 * answered every hit: on a keypad phone with no
 * touchscreen that page is a dead end — Joe can
 * neither go back nor go on from it with the
 * D-pad. Now the hit is a keypad choice naming
 * the site and what it was flagged as, with
 * going back first.
 *
 * The threat values are the platform's
 * SAFE_BROWSING_THREAT_* constants, copied here
 * so this file stays free of Android types; any
 * value the platform adds later reads as the
 * plain unknown warning rather than crashing
 * or, worse, waving the page through.
 *
 * The hit can also arrive while the browser is
 * finishing, and an answer can land after Joe
 * has left the browser altogether. Neither step
 * was guarded: the warning was shown on a
 * finishing browser, and a "Visit anyway" that
 * landed after the browser was gone still let
 * the flagged page load. Now a gone browser is
 * never asked, and its flagged page is never
 * let through. Nothing is stored or logged;
 * private-mode and mini-app sessions follow the
 * same rule.
 */
object BrowserSafeBrowsingHit {
    /** What the page was flagged as. */
    enum class Threat {
        UNKNOWN,
        MALWARE,
        PHISHING,
        UNWANTED_SOFTWARE,
        BILLING,
    }

    /** The threat a platform threat value names. */
    fun threatFor(threatType: Int): Threat =
        when (threatType) {
            THREAT_MALWARE -> Threat.MALWARE
            THREAT_PHISHING -> Threat.PHISHING
            THREAT_UNWANTED_SOFTWARE -> Threat.UNWANTED_SOFTWARE
            THREAT_BILLING -> Threat.BILLING
            else -> Threat.UNKNOWN
        }

    /** What Joe can choose when a page is flagged. */
    enum class Choice {
        GO_BACK,
        VISIT_ANYWAY,
    }

    /** The choices in menu order: the safe one first and focused. */
    val choices: List<Choice> = listOf(Choice.GO_BACK, Choice.VISIT_ANYWAY)

    /** The choice a stray keypress lands on: go back. */
    val defaultChoice: Choice = Choice.GO_BACK

    /** Back/RSK out of the warning goes back, never visits. */
    fun choiceForCancel(): Choice = Choice.GO_BACK

    /** Only an explicit "Visit anyway" lets the page load; nothing else does. */
    fun proceeds(choice: Choice): Boolean = choice == Choice.VISIT_ANYWAY

    /**
     * Whether the warning may be shown at all:
     * only while the browser is still there to
     * ask it. A hit that arrives as the browser
     * is finishing or after it is destroyed goes
     * back to safety unasked, never shown on a
     * dead screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the flagged page may still load:
     * only on an explicit "Visit anyway" while
     * the browser Joe answered in is still there.
     * An answer that lands after he left goes
     * back to safety, whatever it said.
     */
    fun shouldProceed(
        activityGone: Boolean,
        choice: Choice,
    ): Boolean = !activityGone && proceeds(choice)

    /** The choice at a menu position; anything out of range is the safe default. */
    fun choiceAt(index: Int): Choice = choices.getOrElse(index) { defaultChoice }

    // WebViewClient.SAFE_BROWSING_THREAT_* values.
    private const val THREAT_MALWARE = 1
    private const val THREAT_PHISHING = 2
    private const val THREAT_UNWANTED_SOFTWARE = 3
    private const val THREAT_BILLING = 4
}
