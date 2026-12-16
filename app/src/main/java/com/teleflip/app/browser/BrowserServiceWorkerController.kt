// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.os.Build
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.lang.ref.WeakReference

/**
 * Routing service-worker requests through
 * the ad-block, owned outside
 * [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers. The decision lives
 * in [BrowserServiceWorker]; this only
 * registers the platform client (API 24+,
 * so every handset TeleFlip runs on) and
 * hands routed requests to the same
 * ad-block answer page requests get — a
 * worker request is never a main frame,
 * and it has no page address to name.
 *
 * Registration is global to the browser
 * process, so the newest session's client
 * replaces the last, and the ad-block is
 * held weakly: a destroyed session must
 * not be kept alive by the platform's
 * client, and once it is gone its worker
 * requests simply load normally until the
 * next session registers its own.
 *
 * A platform that refuses registration —
 * its WebView provider throwing instead of
 * accepting the client — must not take
 * the browser down with it: the refusal
 * is swallowed and worker requests load
 * normally, unrouted, exactly as they did
 * before this routing existed.
 */
class BrowserServiceWorkerController(
    adBlockController: BrowserAdBlockController,
) {
    private val adBlockRef = WeakReference(adBlockController)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                ServiceWorkerController.getInstance().setServiceWorkerClient(
                    object : ServiceWorkerClient() {
                        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                            val url = request.url?.toString()
                            return if (url != null && BrowserServiceWorker.shouldIntercept(url)) {
                                adBlockRef.get()?.adBlockResponse(url, null, false)
                            } else {
                                null
                            }
                        }
                    },
                )
            } catch (ignored: RuntimeException) {
                // Refused: worker requests load normally, unrouted.
            }
        }
    }
}
