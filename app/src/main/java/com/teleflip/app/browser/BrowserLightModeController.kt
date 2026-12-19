package com.teleflip.app.browser

import android.content.Context
import android.view.KeyEvent
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption

/**
 * Browser light mode (phase107 JS-off light mode), owned outside
 * [BrowserActivity] so the Activity stays under the LargeClass
 * threshold — the same split as [BrowserZoomController] for zoom.
 *
 * Light mode = browsing with JavaScript OFF: no scripts to
 * download, parse, or run on a Go-class phone. Key `7` and the LSK
 * menu call [toggle]; [restoreJs] applies the persisted value once
 * per WebView.
 *
 * The `onModeReset` callback fires whenever light mode toggles:
 * reader mode and link-jump/native-focus modes are reset back to
 * scroll mode before the page reloads under the new JS setting.
 */
class BrowserLightModeController(
    private val webView: WebView,
    private val context: Context,
    private val announce: (String) -> Unit,
    private val forceJavaScript: Boolean = false,
    private val onModeReset: () -> Unit = {},
) {
    init {
        // The persisted value applies once per WebView, at
        // construction in setupWebView() — replacing the old
        // hardcoded javaScriptEnabled = true.
        restoreJs()
    }

    fun restoreJs() {
        webView.settings.javaScriptEnabled = forceJavaScript || BrowserStorage.isJavaScriptEnabled(context)
    }

    fun isLightMode(): Boolean = !forceJavaScript && !BrowserStorage.isJavaScriptEnabled(context)

    /**
     * Handles `*` link-mode toggle when light mode is active by toggling
     * native WebView link focus and announcing the resulting mode.
     * Returns true when handled in light mode, false otherwise.
     */
    fun handleLightModeLinkToggle(controller: DpadWebViewController): Boolean {
        if (!isLightMode()) return false
        val after = controller.toggleNativeFocusMode()
        if (after != BrowserMode.NATIVE_FOCUS) {
            (webView as? BrowserWebView)?.let(BrowserLightModeInputRouting::blurNativeTextInput)
        }
        announce(
            context.getString(
                if (after == BrowserMode.NATIVE_FOCUS) R.string.browser_link_mode else R.string.browser_scroll_mode,
            ),
        )
        return true
    }

    /**
     * Runs page-finished link indexing: skips [BrowserFocusIndexer] while
     * light mode is active (JS off) or while in [BrowserMode.SCROLL] (lazy
     * indexing on `*`), otherwise installs and collects links in
     * [BrowserMode.LINK_JUMP].
     * The collect is asynchronous, so its count answers to the same
     * generation as the link-mode collect (see [BrowserLinkCollect]):
     * [beginCollect] starts that generation and [shouldApplyCount] is asked,
     * with the generation and whether light mode has since come on, before a
     * count may land — a page superseded meanwhile, a mode toggle, or a
     * finishing browser drops it instead of overwriting the current page's
     * count, highlight, and softkeys.
     */
    fun onPageFinished(
        controller: DpadWebViewController,
        onReady: () -> Unit,
        beginCollect: () -> Int,
        shouldApplyCount: (Int, Boolean) -> Boolean,
        shouldStartObserver: () -> Boolean = { webView.settings.javaScriptEnabled && !isLightMode() },
    ) {
        (webView as? BrowserWebView)?.clearNativeTextInput()
        if (isLightMode() || controller.mode != BrowserMode.LINK_JUMP) {
            controller.onPageLoaded(0)
            onReady()
        } else {
            val token = beginCollect()
            BrowserFocusIndexer.install(webView)
            BrowserFocusIndexer.collect(webView) { count ->
                if (!shouldApplyCount(token, isLightMode())) return@collect
                controller.onPageLoaded(count)
                if (count > 0 && controller.mode == BrowserMode.LINK_JUMP && controller.currentIndex >= 0) {
                    if (shouldStartObserver()) startBrowserDomObserver(webView)
                    BrowserFocusIndexer.highlight(webView, controller.currentIndex)
                }
                onReady()
            }
        }
    }

    /**
     * Activates the currently focused link: in [BrowserMode.NATIVE_FOCUS],
     * dispatches DPAD_CENTER down and up directly to [webView] (avoiding
     * key-event recursion through the Activity/softkey bar); otherwise
     * delegates to [clickJsLink].
     */
    fun activateLink(
        mode: BrowserMode,
        clickJsLink: () -> Unit,
    ) {
        if (mode == BrowserMode.NATIVE_FOCUS) {
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        } else {
            clickJsLink()
        }
    }

    /**
     * Whether reader mode may be ENTERED: it needs JS, so entering
     * is refused while light mode is on — and the refusal is
     * announced here. Leaving reader mode is always allowed.
     */
    fun readerModeAllowed(readerModeOn: Boolean): Boolean {
        if (!readerModeOn && isLightMode()) {
            announce(context.getString(R.string.browser_needs_javascript))
            return false
        }
        return true
    }

    fun toggle() {
        if (forceJavaScript) {
            announce(context.getString(R.string.browser_mini_app_requires_javascript))
            return
        }
        onModeReset()
        apply(enabled = isLightMode())
    }

    /** The light-mode entry for the LSK menu, dynamic label carrying the state. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (forceJavaScript) return
        options.add(
            MenuOption(options.size + 1, if (isLightMode()) "💡 Light mode: on" else "💡 Light mode: off") {
                toggle()
            },
        )
    }

    /**
     * Apply a JS flip: set it, persist it, reload, announce. The
     * setting only takes effect on the next load, so the reload is
     * part of the toggle — it resets scroll to the top of the page.
     */
    private fun apply(enabled: Boolean) {
        webView.settings.javaScriptEnabled = enabled
        BrowserStorage.setJavaScriptEnabled(context, enabled)
        webView.reload()
        announce(
            context.getString(
                if (enabled) R.string.browser_light_mode_off else R.string.browser_light_mode_on,
            ),
        )
    }
}
