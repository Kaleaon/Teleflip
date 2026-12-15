package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import com.teleflip.app.ui.MenuOption

/**
 * The browser's persisted mode toggles (desktop mode, images
 * on/off, homepage, save page) behind one holder, so [BrowserActivity] carries a
 * single field, construction, and menu call for both — the
 * Activity sits at detekt's LargeClass threshold, and each
 * new toggle controller otherwise costs it three lines.
 *
 * [allowModes] is false in mini-app sessions: neither toggle
 * is shown or applied there.
 */
class BrowserModeControllers(
    webView: WebView,
    context: Context,
    announce: (String) -> Unit,
    allowModes: Boolean = true,
) {
    private val desktopModeController =
        BrowserDesktopModeController(webView, context, announce, allowDesktopMode = allowModes)
    private val imagesModeController =
        BrowserImagesModeController(webView, context, announce, allowImagesToggle = allowModes)
    private val homepageController =
        BrowserHomepageController(webView, context, announce, allowHomepage = allowModes)
    private val savePageController =
        BrowserSavePageController(webView, context, announce, allowSavePage = allowModes)

    /** All mode entries for the LSK menu, in toggle order. */
    fun addMenuEntries(options: MutableList<MenuOption>) {
        desktopModeController.addMenuEntry(options)
        imagesModeController.addMenuEntry(options)
        homepageController.addMenuEntries(options)
        savePageController.addMenuEntry(options)
    }
}
