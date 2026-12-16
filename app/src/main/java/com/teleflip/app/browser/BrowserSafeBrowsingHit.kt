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

    // WebViewClient.SAFE_BROWSING_THREAT_* values.
    private const val THREAT_MALWARE = 1
    private const val THREAT_PHISHING = 2
    private const val THREAT_UNWANTED_SOFTWARE = 3
    private const val THREAT_BILLING = 4
}
