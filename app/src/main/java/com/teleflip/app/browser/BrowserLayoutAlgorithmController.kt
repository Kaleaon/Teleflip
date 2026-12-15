package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser page layout (Via-browser parity), owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other mode
 * entries.
 *
 * The persisted choice (default text autosizing,
 * the platform default TeleFlip has always
 * shipped) is applied to this session's [WebView]
 * at construction — before any page loads — and
 * each menu tap cycles to the next layout,
 * persists it, and reloads the page so it is
 * re-laid-out under the new algorithm.
 *
 * A mini-app session ([allowLayoutChoice] false)
 * always keeps the default and never shows the
 * entry, so a mini app keeps the exact behaviour
 * it shipped with whatever the stored choice says.
 */
class BrowserLayoutAlgorithmController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val allowLayoutChoice: Boolean = true,
) {
    init {
        apply(current())
    }

    fun current(): String =
        BrowserLayoutAlgorithm.effective(
            BrowserStorage.getLayoutAlgorithm(context),
            allowLayoutChoice,
        )

    fun cycle() {
        if (!allowLayoutChoice) return
        val layout = BrowserLayoutAlgorithm.next(current())
        BrowserStorage.setLayoutAlgorithm(context, layout)
        apply(layout)
        webView.reload()
        announce(BrowserLayoutAlgorithm.announcement(layout))
    }

    /** The page layout entry for the LSK menu, dynamic label carrying the choice. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!allowLayoutChoice) return
        options.add(MenuOption(options.size + 1, BrowserLayoutAlgorithm.menuLabel(current())) { cycle() })
    }

    // SINGLE_COLUMN is deprecated platform-wide; it is
    // still the only reflow switch WebSettings offers,
    // and WebViews that ignore it simply keep the
    // default layout, so the choice is safe to offer.
    @Suppress("DEPRECATION")
    private fun apply(layout: String) {
        webView.settings.layoutAlgorithm =
            when (BrowserLayoutAlgorithm.sanitize(layout)) {
                "single-column" -> WebSettings.LayoutAlgorithm.SINGLE_COLUMN
                "normal" -> WebSettings.LayoutAlgorithm.NORMAL
                else -> WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            }
    }
}
