// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * HTTP sign-in prompts (a page answering 401 and
 * asking for a username and password), kept pure so
 * the wording rules are unit-testable without a
 * WebView.
 *
 * No onReceivedHttpAuthRequest handler was
 * installed, so the platform default cancelled
 * every such request: a password-protected page
 * (a router, a NAS, a members-only site) simply
 * never loaded, with nothing on screen saying
 * why. Now the site is named first, the realm the
 * server sent is trimmed, stripped of control
 * characters, and capped so it cannot bury the
 * question, and a missing host or realm still
 * reads as a plain sign-in ask.
 *
 * Nothing typed here is stored: the answer goes
 * to the one request that asked, and the next
 * visit asks again. Saving website passwords is
 * a bigger decision than this prompt.
 *
 * The request can also arrive while the browser
 * is finishing, Joe can leave between the
 * username and password steps, and a sign-in
 * answer can land after he has left the browser
 * altogether. None of those steps was guarded:
 * the prompt was shown on a finishing browser,
 * the password step followed on a dead screen,
 * and a late answer still sent the credentials
 * to the site. Now a gone browser is never
 * asked at either step, and its request is
 * cancelled, never signed in. Private-mode and
 * mini-app sessions follow the same rule.
 */
object BrowserHttpAuth {
    /** Longest realm shown; the rest is cut. */
    const val MAX_REALM_LENGTH = 80

    /**
     * The site named in the prompt title: the host
     * the request came from, trimmed, or empty when
     * the platform sent none usable (the caller then
     * shows its own plain wording).
     */
    fun hostLabel(host: String?): String = host?.trim().orEmpty()

    /**
     * The server's realm as shown: control
     * characters removed, trimmed, capped at
     * [MAX_REALM_LENGTH] with an ellipsis when cut,
     * and empty when the server sent nothing usable.
     */
    fun realmText(realm: String?): String {
        val cleaned =
            realm
                .orEmpty()
                .filterNot { it.isISOControl() }
                .trim()
        if (cleaned.length <= MAX_REALM_LENGTH) return cleaned
        return cleaned.take(MAX_REALM_LENGTH).trimEnd() + "…"
    }

    /** What Joe can choose when a page asks him to sign in. */
    enum class Choice {
        CANCEL,
        SIGN_IN,
    }

    /** Backing out of either step cancels, never signs in. */
    fun choiceForCancel(): Choice = Choice.CANCEL

    /** Only an explicit sign-in sends the credentials; nothing else does. */
    fun proceeds(choice: Choice): Boolean = choice == Choice.SIGN_IN

    /**
     * Whether a step of the prompt may be shown at
     * all: only while the browser is still there
     * to ask it. A request that arrives as the
     * browser is finishing or after it is
     * destroyed is cancelled unasked, and so is
     * the password step when Joe left after the
     * username — neither is shown on a dead
     * screen.
     */
    fun shouldAsk(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the credentials may still be sent:
     * only on an explicit sign-in while the
     * browser Joe answered in is still there. An
     * answer that lands after he left cancels
     * the request, whatever it said, so the
     * username and password never leave a browser
     * that is gone.
     */
    fun shouldProceed(
        activityGone: Boolean,
        choice: Choice,
    ): Boolean = !activityGone && proceeds(choice)
}
