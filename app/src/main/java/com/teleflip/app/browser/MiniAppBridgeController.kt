// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.graphics.Color
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.teleflip.app.R
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.PromptAction
import com.teleflip.app.ui.PromptDialog
import com.teleflip.app.ui.PromptSpec
import com.teleflip.app.ui.StatusMessageDispatcher

/** Pairs structured Mini App launch metadata with its `:browser` -> main-process IPC client. */
data class MiniAppIpcSession(
    val launch: MiniAppPolicy.LaunchSession,
    val ipc: MiniAppBridgeIpc,
)

/**
 * Owns the Telegram Mini App `TelegramWebviewProxy` JS bridge and its native
 * UI bindings (`MainButton` softkey/menu, `BackButton` routing, popups, theme,
 * viewport, closing behavior, haptic feedback, and bound IPC to the main
 * process for TDLib WebApp calls and invoice checkout).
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
    private val ipcSession: MiniAppIpcSession? = null,
) {
    var isReady: Boolean = false
        private set

    var isExpanded: Boolean = true
        private set

    var mainButtonState: MiniAppMainButtonState = MiniAppMainButtonState()
        private set

    var secondaryButtonState: MiniAppMainButtonState = MiniAppMainButtonState()
        private set

    var backButtonVisible: Boolean = false
        private set

    var settingsButtonVisible: Boolean = false
        private set

    var closingConfirmationNeeded: Boolean = false
        private set

    private var closeWebAppSent: Boolean = false
    private var activeDialog: PromptDialog? = null

    private var lastDispatchedViewportHeightDp: Int = 0

    private val layoutChangeListener =
        View.OnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            handleWebViewLayoutChanged(bottom - top)
        }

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
            webView.addOnLayoutChangeListener(layoutChangeListener)
            ipcSession?.ipc?.bind()
        }
    }

    /**
     * Removes the JS interface and layout listener on teardown, dispatches
     * `TdApi.CloseWebApp` once when the activity is closing, and unbinds the
     * main-process service.
     */
    fun detach(closingActivity: Boolean = false) {
        dismissActiveDialog()
        if (!miniAppSession) return
        if (closingActivity) {
            sendCloseWebAppOnce()
        }
        ipcSession?.ipc?.unbind()
        webView.removeOnLayoutChangeListener(layoutChangeListener)
        webView.removeJavascriptInterface(MiniAppBridge.JS_INTERFACE_NAME)
    }

    /**
     * Handles a user-initiated close (Back/RSK or menu Close), prompting for
     * confirmation when `web_app_setup_closing_behavior` requested it.
     */
    fun requestUserClose() {
        if (!miniAppSession || !closingConfirmationNeeded) {
            sendCloseWebAppOnce()
            onClose()
            return
        }
        val spec =
            PromptSpec(
                title = "Close Mini App?",
                message = "Changes you made may not be saved.",
                positive =
                    PromptAction("Close") {
                        sendCloseWebAppOnce()
                        onClose()
                    },
                negative = PromptAction("Cancel") {},
                destructive = true,
            )
        showTrackedDialog(spec)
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
        val event = MiniAppBridge.parseEvent(eventType, eventData)
        return dispatchUiEvent(event) ?: dispatchActionEvent(event)
    }

    private fun dispatchUiEvent(event: MiniAppEvent): Boolean? =
        when (event) {
            MiniAppEvent.Ready -> {
                isReady = true
                true
            }
            MiniAppEvent.Close -> {
                sendCloseWebAppOnce()
                onClose()
                true
            }
            MiniAppEvent.Expand -> {
                isExpanded = true
                dispatchViewportChanged()
                true
            }
            is MiniAppEvent.SetupMainButton -> {
                mainButtonState = event.state
                onSoftkeysChanged()
                true
            }
            is MiniAppEvent.SetupSecondaryButton -> {
                secondaryButtonState = event.state
                onSoftkeysChanged()
                true
            }
            is MiniAppEvent.SetupBackButton -> {
                backButtonVisible = event.isVisible
                onSoftkeysChanged()
                true
            }
            is MiniAppEvent.SetupSettingsButton -> {
                settingsButtonVisible = event.isVisible
                true
            }
            is MiniAppEvent.SetupClosingBehavior -> {
                closingConfirmationNeeded = event.needConfirmation
                true
            }
            MiniAppEvent.RequestTheme -> {
                dispatchThemeChanged()
                true
            }
            MiniAppEvent.RequestViewport -> {
                dispatchViewportChanged()
                true
            }
            else -> null
        }

    private fun dispatchActionEvent(event: MiniAppEvent): Boolean =
        when (event) {
            is MiniAppEvent.TriggerHapticFeedback -> {
                triggerHaptic(event)
                true
            }
            is MiniAppEvent.OpenLink -> {
                handleOpenLink(event.url)
                true
            }
            is MiniAppEvent.OpenTgLink -> {
                handleOpenTgLink(event.url)
                true
            }
            is MiniAppEvent.OpenInvoice -> {
                handleOpenInvoice(event.slug)
                true
            }
            is MiniAppEvent.DataSend -> handleDataSend(event.data)
            is MiniAppEvent.OpenPopup -> showPopup(event.params)
            is MiniAppEvent.Invalid -> false
            is MiniAppEvent.Unsupported -> {
                handleUnsupportedEvent(event)
                false
            }
            else -> false
        }

    private fun handleDataSend(data: String): Boolean {
        val binding = ipcSession
        if (binding == null || binding.launch.botUserId == 0L) {
            onUnsupportedEvent(MiniAppBridge.EVENT_DATA_SEND)
            return false
        }
        binding.ipc.sendWebAppData(
            botUserId = binding.launch.botUserId,
            buttonText = binding.launch.buttonText,
            data = data,
        ) { ok, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (ok) {
                    sendCloseWebAppOnce()
                    onClose()
                } else {
                    StatusMessageDispatcher.showStatus(
                        activity,
                        error ?: "Could not send data to bot",
                        isError = true,
                    )
                }
            }
        }
        return true
    }

    private fun handleOpenTgLink(url: String) {
        val binding = ipcSession
        if (binding != null) {
            binding.ipc.openTelegramLink(url)
        } else {
            onOpenLink(url)
        }
    }

    private fun handleOpenInvoice(slug: String) {
        val binding = ipcSession
        if (binding == null) {
            dispatchInvoiceClosed(slug, MiniAppBridge.INVOICE_STATUS_FAILED)
            return
        }
        binding.ipc.openInvoice(slug) { closedSlug, status ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                dispatchInvoiceClosed(closedSlug, status)
            }
        }
    }

    private fun dispatchInvoiceClosed(
        slug: String,
        status: String,
    ) {
        dispatchEvent(
            MiniAppBridge.NATIVE_INVOICE_CLOSED,
            MiniAppBridge.buildInvoiceClosedPayload(slug, status),
        )
    }

    private fun sendCloseWebAppOnce() {
        if (closeWebAppSent) return
        val binding = ipcSession ?: return
        val launchId = binding.launch.launchId
        if (launchId == 0L) return
        closeWebAppSent = true
        binding.ipc.closeWebApp(launchId)
    }

    private fun triggerHaptic(event: MiniAppEvent.TriggerHapticFeedback) {
        val constant =
            when (event.type) {
                "selection_change" -> HapticFeedbackConstants.CLOCK_TICK
                "impact" ->
                    when (event.style) {
                        "heavy", "rigid" -> HapticFeedbackConstants.LONG_PRESS
                        else -> HapticFeedbackConstants.KEYBOARD_TAP
                    }
                else -> HapticFeedbackConstants.KEYBOARD_TAP
            }
        webView.performHapticFeedback(constant)
    }

    private fun handleUnsupportedEvent(event: MiniAppEvent.Unsupported) {
        if (event.eventType.isEmpty() || isPassiveMiniAppHint(event.eventType)) return
        unsupportedCancelCallbackFor(event.eventType, event.rawData)?.let { callback ->
            dispatchEvent(callback.eventType, callback.payloadJson)
        }
        onUnsupportedEvent(event.eventType)
    }

    /**
     * Returns the Center softkey label and action for MainButton, or falls back
     * to SecondaryButton when MainButton is hidden.
     */
    fun mainButtonSoftkey(): Pair<String, (() -> Unit)?>? {
        if (!miniAppSession) return null
        return softkeyForButton(mainButtonState, ::triggerMainButton)
            ?: softkeyForButton(secondaryButtonState, ::triggerSecondaryButton)
    }

    private fun softkeyForButton(
        state: MiniAppMainButtonState,
        onTrigger: () -> Boolean,
    ): Pair<String, (() -> Unit)?>? {
        val label = MiniAppBridge.mainButtonSoftkeyLabel(state) ?: return null
        val action: (() -> Unit)? =
            if (MiniAppBridge.canTriggerMainButton(state)) {
                { onTrigger() }
            } else {
                null
            }
        return label to action
    }

    /** Adds active MainButton, SecondaryButton, and SettingsButton rows to the browser LSK menu. */
    fun addMenuEntry(options: MutableList<MenuOption>) {
        if (!miniAppSession) return
        addButtonMenuEntry(options, mainButtonState, ::triggerMainButton)
        addButtonMenuEntry(options, secondaryButtonState, ::triggerSecondaryButton)
        if (settingsButtonVisible) {
            val label = activity.getString(R.string.browser_mini_app_settings)
            options.add(
                MenuOption(options.size + 1, "⚙ $label") {
                    triggerSettingsButton()
                },
            )
        }
    }

    private fun addButtonMenuEntry(
        options: MutableList<MenuOption>,
        state: MiniAppMainButtonState,
        onTrigger: () -> Boolean,
    ) {
        if (!MiniAppBridge.canTriggerMainButton(state)) return
        val label = MiniAppBridge.mainButtonSoftkeyLabel(state) ?: return
        options.add(
            MenuOption(options.size + 1, "▶ $label") {
                onTrigger()
            },
        )
    }

    /** Dispatches `main_button_pressed` when MainButton is active. */
    fun triggerMainButton(): Boolean {
        if (!miniAppSession || !MiniAppBridge.canTriggerMainButton(mainButtonState)) return false
        dispatchEvent(MiniAppBridge.NATIVE_MAIN_BUTTON_PRESSED)
        return true
    }

    /** Dispatches `secondary_button_pressed` when SecondaryButton is active. */
    fun triggerSecondaryButton(): Boolean {
        if (!miniAppSession || !MiniAppBridge.canTriggerMainButton(secondaryButtonState)) return false
        dispatchEvent(MiniAppBridge.NATIVE_SECONDARY_BUTTON_PRESSED)
        return true
    }

    /** Dispatches `settings_button_pressed` when SettingsButton is visible. */
    fun triggerSettingsButton(): Boolean {
        if (!miniAppSession || !settingsButtonVisible) return false
        dispatchEvent(MiniAppBridge.NATIVE_SETTINGS_BUTTON_PRESSED)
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
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        when (BrowserUrlPolicy.actionFor(trimmed)) {
            BrowserUrlPolicy.UrlAction.BLOCK -> return
            BrowserUrlPolicy.UrlAction.OPEN_INTENT_URI ->
                BrowserIntentUriHandler.handleIntentUri(activity, trimmed) { fallbackUrl ->
                    webView.loadUrl(fallbackUrl)
                }
            BrowserUrlPolicy.UrlAction.LOAD_IN_WEBVIEW,
            BrowserUrlPolicy.UrlAction.OPEN_IN_TELEFLIP,
            BrowserUrlPolicy.UrlAction.OPEN_EXTERNALLY,
            -> onOpenLink(trimmed)
        }
    }

    private fun showPopup(params: MiniAppPopupParams): Boolean {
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
        return showTrackedDialog(spec)
    }

    private fun showTrackedDialog(spec: PromptSpec): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false
        if (activeDialog?.isShowing == true) return false
        val dialog = PromptDialog(activity, spec)
        activeDialog = dialog
        dialog.setOnDismissListener {
            if (activeDialog == dialog) {
                activeDialog = null
            }
        }
        dialog.setOnCancelListener {
            if (activeDialog == dialog) {
                activeDialog = null
            }
        }
        dialog.show()
        return true
    }

    private fun dismissActiveDialog() {
        val dialog = activeDialog
        activeDialog = null
        if (dialog?.isShowing == true) {
            dialog.dismiss()
        }
    }

    private fun dispatchPopupClosed(buttonId: String?) {
        dispatchEvent(MiniAppBridge.NATIVE_POPUP_CLOSED, MiniAppBridge.buildPopupClosedPayload(buttonId))
    }

    private fun dispatchThemeChanged() {
        val payload =
            MiniAppBridge.buildThemePayload(
                bgColor = resolveHexColor(R.attr.tfBackground, Color.BLACK),
                textColor = resolveHexColor(R.attr.tfSoftkeyText, Color.WHITE),
                hintColor = resolveHexColor(R.attr.tfTextSecondary, Color.GRAY),
                linkColor = resolveHexColor(R.attr.tfSoftkeyCenter, Color.CYAN),
                buttonColor = resolveHexColor(R.attr.tfSoftkeyCenter, Color.BLUE),
                buttonTextColor = resolveHexColor(R.attr.tfBadgeText, Color.WHITE),
            )
        dispatchEvent(MiniAppBridge.NATIVE_THEME_CHANGED, payload)
    }

    private fun handleWebViewLayoutChanged(heightPx: Int) {
        if (!miniAppSession || activity.isFinishing || activity.isDestroyed) return
        if (!MiniAppBridge.isTrustedOrigin(urlProvider())) return
        val heightDp = pxToDp(heightPx)
        if (heightDp <= 0 || heightDp == lastDispatchedViewportHeightDp) return
        dispatchViewportChanged(heightDp)
    }

    private fun dispatchViewportChanged(explicitHeightDp: Int? = null) {
        val heightDp = explicitHeightDp ?: pxToDp(webView.height)
        if (heightDp > 0) {
            lastDispatchedViewportHeightDp = heightDp
        }
        dispatchEvent(
            MiniAppBridge.NATIVE_VIEWPORT_CHANGED,
            MiniAppBridge.buildViewportPayload(
                heightPx = heightDp,
                isExpanded = isExpanded,
                isStateStable = heightDp > 0,
            ),
        )
    }

    private fun pxToDp(heightPx: Int): Int {
        val density = activity.resources.displayMetrics.density.coerceAtLeast(1f)
        return (heightPx / density).toInt()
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
