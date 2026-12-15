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
 */
object BrowserNewWindow {
    /** What the browser does with a new window's address. */
    enum class Action {
        /** Load it in this window; Back returns to the opener. */
        LOAD_IN_PLACE,

        /** Hand it to the OS via ACTION_VIEW. */
        OPEN_EXTERNALLY,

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
            BrowserUrlPolicy.UrlAction.OPEN_EXTERNALLY -> Action.OPEN_EXTERNALLY
            BrowserUrlPolicy.UrlAction.BLOCK -> Action.BLOCK
        }
    }
}
