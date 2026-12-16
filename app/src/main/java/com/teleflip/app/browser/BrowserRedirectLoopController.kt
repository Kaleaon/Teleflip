// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.os.Message
import com.teleflip.app.R

/**
 * Redirect loops, owned outside [BrowserActivity]
 * behind [BrowserModeControllers] like the other
 * page-failure handlers.
 *
 * The platform asks whether to cancel or continue
 * a load that has redirected too many times. The
 * answer here is always cancel, exactly once —
 * continuing would only bounce Joe around the
 * same loop again — and the keypad error page
 * then names the site and offers Center to retry
 * once the site is fixed, instead of the silent
 * blank page the platform default left behind.
 * Cancel is sent before the error page is shown
 * so it can never cancel the error page itself.
 * Mini-app sessions get the same page: a looping
 * mini app is just as stuck as a looping site.
 */
class BrowserRedirectLoopController(
    private val activity: Activity,
    private val showErrorPage: (String, String, String) -> Unit,
) {
    /** The page redirected too many times: stop it and say so. */
    fun onTooManyRedirects(
        url: String?,
        cancelMsg: Message,
        @Suppress("UNUSED_PARAMETER") continueMsg: Message,
    ) {
        cancelMsg.sendToTarget()
        val host = BrowserRedirectLoop.hostLabel(url)
        val detail =
            if (host == null) {
                activity.getString(R.string.browser_redirect_loop_detail_no_host)
            } else {
                activity.getString(R.string.browser_redirect_loop_detail, host)
            }
        showErrorPage(
            BrowserRedirectLoop.retryUrl(url).orEmpty(),
            activity.getString(R.string.browser_redirect_loop_title),
            detail,
        )
    }
}
