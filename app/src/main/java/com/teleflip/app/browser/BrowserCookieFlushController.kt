// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.CookieManager

/**
 * Writing cookies to persistent storage
 * before process death can lose them, owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers. The decision lives
 * in [BrowserCookieFlush]; this only asks
 * the platform. The flush itself is
 * asynchronous, so neither trigger blocks
 * the keypad.
 */
class BrowserCookieFlushController(
    private val privateModeUsed: () -> Boolean,
) {
    /** The browser is pausing: put the cookies on disk now. */
    fun onPause() = flushIfAllowed()

    /** A page finished loading: its cookies may as well survive a kill. */
    fun onPageFinished() = flushIfAllowed()

    private fun flushIfAllowed() {
        val cookieManager = CookieManager.getInstance()
        if (BrowserCookieFlush.shouldFlush(privateModeUsed(), cookieManager.acceptCookie())) {
            cookieManager.flush()
        }
    }
}
