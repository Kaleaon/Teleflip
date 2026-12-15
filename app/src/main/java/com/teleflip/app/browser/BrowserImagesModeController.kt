package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser images on/off (Via-browser parity), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserDesktopModeController].
 *
 * Images off is a data saver for the flip: pages load text and
 * layout without fetching image payloads. The choice persists
 * in [BrowserStorage] (default on) and is applied once per
 * WebView at construction; toggling reloads so the current
 * page re-renders under the new setting.
 *
 * Mini-app sessions never get the toggle: a mini app expects
 * its images, so the menu entry is hidden and the persisted
 * value is not applied ([allowImagesToggle] false).
 */
class BrowserImagesModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowImagesToggle: Boolean = true,
) {
    init {
        apply(isImagesEnabled())
    }

    fun isImagesEnabled(): Boolean = !allowImagesToggle || BrowserStorage.isImagesEnabled(context)

    fun toggle() {
        if (!allowImagesToggle) return
        val enabled = !isImagesEnabled()
        BrowserStorage.setImagesEnabled(context, enabled)
        apply(enabled)
        webView.reload()
        announce(if (enabled) "Images on" else "Images off")
    }

    /** The images entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowImagesToggle) return
        options.add(
            MenuOption(options.size + 1, if (isImagesEnabled()) "🖼 Images: on" else "🖼 Images: off") {
                toggle()
            },
        )
    }

    private fun apply(enabled: Boolean) {
        webView.settings.loadsImagesAutomatically = BrowserImagesMode.loadsImagesAutomaticallyFor(enabled)
        webView.settings.blockNetworkImage = BrowserImagesMode.blockNetworkImageFor(enabled)
    }
}
