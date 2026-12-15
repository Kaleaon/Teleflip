// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * What to do when the WebView's renderer process dies, kept pure so
 * the restore and loop-guard rules are unit-testable without a
 * WebView.
 *
 * Nothing handled `onRenderProcessGone` before, and the platform
 * default for an unhandled renderer death is to crash the whole
 * app — on a low-memory flip phone the system killing the renderer
 * to reclaim memory is routine, so an ordinary heavy page could
 * take TeleFlip down with it. Handling it is not a preference:
 * there is no menu entry and no stored choice, recovery is always
 * on, mini-app sessions included.
 *
 * The dead WebView instance can never be used again, so the
 * activity destroys it, builds a fresh one, and then follows this
 * decision: reload the page that was showing, once. If the
 * renderer dies again on the same address before that reload
 * finishes, the page itself is the problem and reloading it in a
 * loop would crash forever, so the second death lands on the
 * keypad error page instead — Center still retries by hand, as
 * many times as Joe chooses. A page that finishes loading clears
 * the failure count, so a later, unrelated death gets its own
 * automatic reload.
 *
 * Only http/https addresses are ever restored. The error page's
 * address wins over the WebView's (the error page loads under the
 * failed address, and retrying that address is the point), and
 * the session's start address covers a death before the first
 * page commits, when the WebView has no address of its own yet.
 * With nothing restorable, the session falls back to its start
 * page.
 */
object BrowserRenderProcessRecovery {
    /** Automatic reloads allowed per address before the error page. */
    const val MAX_AUTO_RELOADS = 1

    /** What the activity does with the fresh WebView. */
    enum class Action {
        /** Reload [Decision.url] automatically. */
        RELOAD,

        /** Show the error page for [Decision.url]; Center retries. */
        SHOW_ERROR,

        /** Nothing restorable: show the session's start page. */
        START_PAGE,
    }

    /**
     * The recovery for one renderer death: the [action], the
     * address it applies to (null only for [Action.START_PAGE]),
     * and the consecutive-failure count the activity carries
     * forward until a page finishes loading.
     */
    data class Decision(
        val action: Action,
        val url: String?,
        val failureCount: Int,
    )

    fun decide(
        currentUrl: String?,
        errorUrl: String?,
        fallbackUrl: String?,
        lastFailedUrl: String?,
        consecutiveFailures: Int,
    ): Decision {
        val restoreUrl =
            listOf(errorUrl, currentUrl, fallbackUrl)
                .firstOrNull { it != null && isRestorable(it) }
        if (restoreUrl == null) {
            return Decision(Action.START_PAGE, null, 0)
        }
        val failures = if (restoreUrl == lastFailedUrl) consecutiveFailures + 1 else 1
        val action = if (failures > MAX_AUTO_RELOADS) Action.SHOW_ERROR else Action.RELOAD
        return Decision(action, restoreUrl, failures)
    }

    /** Only real web addresses come back; blank and internal pages do not. */
    private fun isRestorable(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }
}
