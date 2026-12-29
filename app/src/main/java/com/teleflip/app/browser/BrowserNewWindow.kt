// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * New-window rules, kept pure so the decision is
 * unit-testable without a WebView.
 *
 * TeleFlip has one window: a link or script asking for
 * a new one (target=_blank, window.open) loads in the
 * window Joe is already looking at, and Back returns
 * to the page that opened it — there is no second
 * window to switch to with a keypad. Whether a page's
 * scripts may open windows by themselves stays the
 * pop-up windows choice; this only decides where a
 * window that was allowed to open actually goes.
 *
 * The address a new window asks for first is often
 * about:blank while the opener fills it in, so that
 * (and an empty address) waits for the real address
 * instead of blanking the page Joe is on. Everything
 * else follows the same scheme gate as a tapped link:
 * http/https loads here, tel:/mailto:/sms:/tg: go to
 * the phone's own apps, the rest is refused.
 *
 * A request can also arrive while the browser is
 * finishing, and the address it asks for can land
 * after Joe has left the browser altogether.
 * Neither step was guarded: a capture window was
 * still opened from a finishing browser, and a
 * late address still loaded in, or was handed out
 * of, a browser that no longer existed. Now a gone
 * browser opens nothing, a late address takes no
 * effect whatever it asks for, and a late
 * window.close() goes nowhere either. Private-mode
 * and mini-app sessions follow the same rule.
 */
object BrowserNewWindow {
    /** What the browser does with a new window's address. */
    enum class Action {
        /** Load it in this window; Back returns to the opener. */
        LOAD_IN_PLACE,

        /** Hand Telegram deep links directly to MainActivity. */
        OPEN_IN_TELEFLIP,

        /** Hand it to the OS via ACTION_VIEW. */
        OPEN_EXTERNALLY,

        /** Parse, sanitize, and launch an intent: URI with web fallback. */
        OPEN_INTENT_URI,

        /** Refuse it and say the link type is unsupported. */
        BLOCK,

        /** No real address yet; keep waiting for one. */
        WAIT_FOR_ADDRESS,
    }

    /** The decision for one address a new window asked for. */
    fun actionFor(rawUrl: String?): Action {
        val url = rawUrl?.trim().orEmpty()
        if (url.isEmpty() || url.equals("about:blank", ignoreCase = true)) {
            return Action.WAIT_FOR_ADDRESS
        }
        return when (BrowserUrlPolicy.actionFor(url)) {
            BrowserUrlPolicy.UrlAction.LOAD_IN_WEBVIEW -> Action.LOAD_IN_PLACE
            BrowserUrlPolicy.UrlAction.OPEN_IN_TELEFLIP -> Action.OPEN_IN_TELEFLIP
            BrowserUrlPolicy.UrlAction.OPEN_EXTERNALLY -> Action.OPEN_EXTERNALLY
            BrowserUrlPolicy.UrlAction.OPEN_INTENT_URI -> Action.OPEN_INTENT_URI
            BrowserUrlPolicy.UrlAction.BLOCK -> Action.BLOCK
        }
    }

    /**
     * Whether a new window may be opened at all:
     * only while the browser is still there to open
     * it in. A request that arrives as the browser
     * is finishing or after it is destroyed is
     * refused instead of opening a capture window
     * from a dead screen.
     */
    fun shouldOpen(activityGone: Boolean): Boolean = !activityGone

    /**
     * Whether the address a pending window asked
     * for may take effect: only a real address
     * while the browser it would open in is still
     * there. A waiting address never acts, and an
     * address that lands after Joe left neither
     * loads here nor goes to the phone's apps,
     * whatever it asks for.
     */
    fun shouldApply(
        activityGone: Boolean,
        action: Action,
    ): Boolean = !activityGone && action != Action.WAIT_FOR_ADDRESS

    /**
     * Whether window.close() may go Back to the
     * opener: only while the browser Joe is
     * looking at is still there. A close that
     * lands after he left navigates nothing.
     */
    fun shouldClose(activityGone: Boolean): Boolean = !activityGone
}
