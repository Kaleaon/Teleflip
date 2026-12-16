// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * The page's favicon beside its title
 * (WebChromeClient.onReceivedIcon), owned outside
 * [BrowserActivity] behind [BrowserModeControllers].
 *
 * The icon is decorative next to the title text —
 * nothing is announced for it, the title already
 * says where Joe is — and it lives only in the
 * title view's compound drawable: never written
 * to disk, so private-mode and mini-app pages
 * leave no trace of it. The platform bitmap is
 * never recycled here; it belongs to the WebView.
 * See [BrowserFavicon] for the keep/clear rules.
 */
class BrowserFaviconController(
    private val titleView: TextView,
) {
    private var iconHost: String? = null
    private var isShowing = false
    private var ownedBitmap: Bitmap? = null

    /** The page offered its icon: draw it beside the title. */
    fun onReceivedIcon(
        pageUrl: String?,
        icon: Bitmap?,
    ) {
        if (icon == null || icon.isRecycled) return
        val boxPx = titleView.textSize.roundToInt()
        val size = BrowserFavicon.displaySize(icon.width, icon.height, boxPx) ?: return
        val scaled =
            if (size.width == icon.width && size.height == icon.height) {
                icon
            } else {
                Bitmap.createScaledBitmap(icon, size.width, size.height, true)
            }
        val previousOwned = ownedBitmap
        ownedBitmap = if (scaled !== icon) scaled else null
        val drawable = BitmapDrawable(titleView.resources, scaled)
        drawable.setBounds(0, 0, size.width, size.height)
        titleView.compoundDrawablePadding = BrowserFavicon.gapPx(boxPx)
        titleView.setCompoundDrawablesRelative(drawable, null, null, null)
        if (previousOwned != null && previousOwned !== scaled && !previousOwned.isRecycled) {
            previousOwned.recycle()
        }
        iconHost = BrowserFavicon.hostOf(pageUrl)
        isShowing = true
    }

    /**
     * A new page started loading: a different host
     * takes the old site's icon down at once, so it
     * never sits beside another site's title while
     * that page (and its own icon) loads.
     */
    fun onPageStarted(url: String?) {
        if (BrowserFavicon.shouldClear(isShowing, iconHost, url)) clear()
    }

    /** Take the icon down; the title text stays. */
    fun clear() {
        val previousOwned = ownedBitmap
        ownedBitmap = null
        isShowing = false
        iconHost = null
        titleView.setCompoundDrawablesRelative(null, null, null, null)
        if (previousOwned != null && !previousOwned.isRecycled) {
            previousOwned.recycle()
        }
    }
}
