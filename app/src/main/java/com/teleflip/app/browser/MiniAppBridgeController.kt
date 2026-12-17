// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.graphics.Color
import android.util.TypedValue
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.PromptAction
import com.teleflip.app.ui.PromptDialog
import com.teleflip.app.ui.PromptSpec
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Owns the Telegram Mini App `TelegramWebviewProxy` JS bridge and its native
 * UI bindings (`MainButton` softkey/menu, `BackButton` routing, popups, theme,
 * and viewport events).
 *
 * Lives outside [BrowserActivity] so the Activity stays under Detekt's
 * LargeClass and TooManyFunctions thresholds.
 */
class MiniAppBridgeController(
    private val activity: Activity,
    private val webView: WebView,
    private val miniAppSession: Boolean,
    private val onSoftkeysChanged: () -> Unit,
    private val onClose: () -> Unit = { activity.finish() },
    private val onOpenLink: (String) -> Unit = { url -> openExternally(activity, url) },
    private val urlProvider: () -> String? = { webView.url },
    private val onUnsupportedEvent: (String) -> Unit = {
        StatusMessageDispatcher.showStatus(
            activity,
            activity.getString(R.string.browser_mini_app_action_unsupported),
            isError = true,
        )
    },
) {
    var isReady: Boolean = false
        private set

    var isExpanded: Boolean = true
        private set

    var mainButtonState: MiniAppMainButtonState = MiniAppMainButtonState()
        private set

    var backButtonVisible: Boolean = false
        private set

    private val proxy =
        object {
            @JavascriptInterface
            fun postEvent(
                eventType: String?,
                eventData: String?,
            ) {
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    handlePostEventOnUiThread(eventType, eventData)
                }
            }
        }

    init {
        if (miniAppSession) {
            webView.addJavascriptInterface(proxy, MiniAppBridge.JS_INTERFACE_NAME)
        }
    }

    /** Removes the JS interface on teardown. */
    fun detach() {
        if (miniAppSession) {
            webView.removeJavascriptInterface(MiniAppBridge.JS_INTERFACE_NAME)
        }
    }

    /**
     * Handles a bridge call on the UI thread after verifying that the session
     * is a Mini App and the current page origin is HTTPS.
     */
    internal fun handlePostEventOnUiThread(
        eventType: String?,
        eventData: String?,
    ): Boolean {
        if (!miniAppSession) return false
        if (!MiniAppBridge.isTrustedOrigin(urlProvider())) return false
        when (val event = MiniAppBridge.parseEvent(eventType, eventData)) {
            MiniAppEvent.Ready -> isReady = true
            MiniAppEvent.Close -> onClose()
            MiniAppEvent.Expand -> {
                isExpanded = true
                dispatchViewportChanged()
            }
            is MiniAppEvent.SetupMainButton -> {
                mainButtonState = event.state
                onSoftkeysChanged()
            }
            is MiniAppEvent.SetupBackButton -> {
                backButtonVisible = event.isVisible
                onSoftkeysChanged()
            }
            is MiniAppEvent.OpenLink -> handleOpenLink(event.url)
            is MiniAppEvent.OpenPopup -> showPopup(event.params)
            MiniAppEvent.RequestTheme -> dispatchThemeChanged()
            MiniAppEvent.RequestViewport -> dispatchViewportChanged()
            is MiniAppEvent.Unsupported -> {
                if (event.eventType == MiniAppBridge.EVENT_DATA_SEND) {
                    onUnsupportedEvent(event.eventType)
                }
                return false
            }
        }
        return true
    }

    /** Returns the Center softkey label and action when MainButton is visible. */
    fun mainButtonSoftkey(): Pair<String, (() -> Unit)?>? {
        if (!miniAppSession) return null
        val label = MiniAppBridge.mainButtonSoftkeyLabel(mainButtonState) ?: return null
        val action: (() -> Unit)? =
            if (MiniAppBridge.canTriggerMainButton(mainButtonState)) {
                { triggerMainButton() }
            } else {
                null
            }
        return label to action
    }

    /** Adds a MainButton action row to the browser LSK menu when active. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!miniAppSession || !MiniAppBridge.canTriggerMainButton(mainButtonState)) return
        val label = MiniAppBridge.mainButtonSoftkeyLabel(mainButtonState) ?: return
        options.add(
            MenuOption(options.size + 1, "▶ $label") {
                triggerMainButton()
            },
        )
    }

    /** Dispatches `main_button_pressed` when MainButton is active. */
    fun triggerMainButton(): Boolean {
        if (!miniAppSession || !MiniAppBridge.canTriggerMainButton(mainButtonState)) return false
        dispatchEvent(MiniAppBridge.NATIVE_MAIN_BUTTON_PRESSED)
        return true
    }

    /**
     * Routes hardware Back to `back_button_pressed` when the Mini App has
     * enabled its BackButton. Returns true if consumed.
     */
    fun handleBack(): Boolean {
        if (!miniAppSession || !backButtonVisible) return false
        dispatchEvent(MiniAppBridge.NATIVE_BACK_BUTTON_PRESSED)
        return true
    }

    /** Dispatches a native event back to `Telegram.WebView.receiveEvent`. */
    internal fun dispatchEvent(
        eventType: String,
        payloadJson: String = "{}",
    ) {
        if (!miniAppSession) return
        webView.evaluateJavascript(MiniAppBridge.buildReceiveEventScript(eventType, payloadJson), null)
    }

    private fun handleOpenLink(url: String) {
        if (url.isEmpty()) return
        if (BrowserUrlPolicy.actionFor(url) == BrowserUrlPolicy.UrlAction.BLOCK) return
        onOpenLink(url)
    }

    private fun showPopup(params: MiniAppPopupParams) {
        val buttons = params.buttons
        val positiveBtn = buttons.getOrNull(0)
        val neutralBtn = if (buttons.size == 3) buttons[1] else null
        val negativeBtn =
            when (buttons.size) {
                2 -> buttons[1]
                3 -> buttons[2]
                else -> null
            }
        val spec =
            PromptSpec(
                title = params.title.ifEmpty { activity.getString(R.string.browser_title_default) },
                message = params.message,
                positive = positiveBtn?.let { btn -> PromptAction(btn.text) { dispatchPopupClosed(btn.id) } },
                neutral = neutralBtn?.let { btn -> PromptAction(btn.text) { dispatchPopupClosed(btn.id) } },
                negative = negativeBtn?.let { btn -> PromptAction(btn.text) { dispatchPopupClosed(btn.id) } },
                destructive = positiveBtn?.type == "destructive",
                onCancel = { dispatchPopupClosed(null) },
            )
        PromptDialog(activity, spec).show()
    }

    private fun dispatchPopupClosed(buttonId: String?) {
        dispatchEvent(MiniAppBridge.NATIVE_POPUP_CLOSED, MiniAppBridge.buildPopupClosedPayload(buttonId))
    }

    private fun dispatchThemeChanged() {
        val payload =
            MiniAppBridge.buildThemePayload(
                bgColor = resolveHexColor(R.attr.tfBackground, Color.BLACK),
                textColor = resolveHexColor(R.attr.tfSoftkeyText, Color.WHITE),
                hintColor = resolveHexColor(R.attr.tfSoftkeyDivider, Color.GRAY),
                linkColor = resolveHexColor(R.attr.tfSoftkeyCenter, Color.CYAN),
                buttonColor = resolveHexColor(R.attr.tfSoftkeyCenter, Color.BLUE),
                buttonTextColor = resolveHexColor(R.attr.tfBackground, Color.WHITE),
            )
        dispatchEvent(MiniAppBridge.NATIVE_THEME_CHANGED, payload)
    }

    private fun dispatchViewportChanged() {
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        val heightDp = (webView.height / density).toInt()
        dispatchEvent(
            MiniAppBridge.NATIVE_VIEWPORT_CHANGED,
            MiniAppBridge.buildViewportPayload(heightPx = heightDp, isExpanded = isExpanded),
        )
    }

    private fun resolveHexColor(
        attrRes: Int,
        fallback: Int,
    ): String {
        val typedValue = TypedValue()
        val color =
            if (activity.theme.resolveAttribute(attrRes, typedValue, true)) {
                typedValue.data
            } else {
                fallback
            }
        return String.format("#%06X", RGB_MASK and color)
    }

    private companion object {
        const val RGB_MASK = 0xFFFFFF
    }
}
