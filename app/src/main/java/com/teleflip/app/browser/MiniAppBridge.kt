// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.model.MiniAppPolicy
import org.json.JSONException
import org.json.JSONObject

/** Current state of the Telegram Mini App MainButton. */
data class MiniAppMainButtonState(
    val isVisible: Boolean = false,
    val isActive: Boolean = true,
    val text: String = "",
    val isProgressVisible: Boolean = false,
    val color: String? = null,
    val textColor: String? = null,
)

/** One button inside a Telegram Mini App popup. */
data class MiniAppPopupButton(
    val id: String,
    val type: String,
    val text: String,
)

/** Parsed parameters for `web_app_open_popup`. */
data class MiniAppPopupParams(
    val title: String,
    val message: String,
    val buttons: List<MiniAppPopupButton>,
)

/** Parsed events sent from a Telegram Mini App via `TelegramWebviewProxy.postEvent`. */
sealed class MiniAppEvent {
    object Ready : MiniAppEvent()

    object Close : MiniAppEvent()

    object Expand : MiniAppEvent()

    data class SetupMainButton(
        val state: MiniAppMainButtonState,
    ) : MiniAppEvent()

    data class SetupBackButton(
        val isVisible: Boolean,
    ) : MiniAppEvent()

    data class OpenLink(
        val url: String,
    ) : MiniAppEvent()

    data class OpenPopup(
        val params: MiniAppPopupParams,
    ) : MiniAppEvent()

    object RequestTheme : MiniAppEvent()

    object RequestViewport : MiniAppEvent()

    data class Unsupported(
        val eventType: String,
    ) : MiniAppEvent()
}

/**
 * Pure-Kotlin protocol parser and event builder for the Telegram Mini App
 * `TelegramWebviewProxy` bridge. Holds no Android framework state so it is
 * directly unit-testable on the JVM.
 */
object MiniAppBridge {
    const val JS_INTERFACE_NAME = "TelegramWebviewProxy"

    const val EVENT_READY = "web_app_ready"
    const val EVENT_CLOSE = "web_app_close"
    const val EVENT_EXPAND = "web_app_expand"
    const val EVENT_SETUP_MAIN_BUTTON = "web_app_setup_main_button"
    const val EVENT_SETUP_BACK_BUTTON = "web_app_setup_back_button"
    const val EVENT_OPEN_LINK = "web_app_open_link"
    const val EVENT_OPEN_POPUP = "web_app_open_popup"
    const val EVENT_REQUEST_THEME = "web_app_request_theme"
    const val EVENT_REQUEST_VIEWPORT = "web_app_request_viewport"
    const val EVENT_DATA_SEND = "web_app_data_send"

    const val NATIVE_MAIN_BUTTON_PRESSED = "main_button_pressed"
    const val NATIVE_BACK_BUTTON_PRESSED = "back_button_pressed"
    const val NATIVE_POPUP_CLOSED = "popup_closed"
    const val NATIVE_THEME_CHANGED = "theme_changed"
    const val NATIVE_VIEWPORT_CHANGED = "viewport_changed"

    private const val MAX_POPUP_BUTTONS = 3

    /** Rejects non-HTTPS or malformed origins per [MiniAppPolicy]. */
    fun isTrustedOrigin(url: String?): Boolean = MiniAppPolicy.openableUrl(url) != null

    /** Parses a `TelegramWebviewProxy.postEvent(eventType, eventData)` call. */
    fun parseEvent(
        eventType: String?,
        eventData: String?,
    ): MiniAppEvent {
        val type = eventType?.trim().orEmpty()
        val json = parseJsonObject(eventData)
        return when (type) {
            EVENT_READY -> MiniAppEvent.Ready
            EVENT_CLOSE -> MiniAppEvent.Close
            EVENT_EXPAND -> MiniAppEvent.Expand
            EVENT_SETUP_MAIN_BUTTON -> MiniAppEvent.SetupMainButton(parseMainButton(json))
            EVENT_SETUP_BACK_BUTTON -> MiniAppEvent.SetupBackButton(json?.optBoolean("is_visible", false) == true)
            EVENT_OPEN_LINK -> MiniAppEvent.OpenLink(json?.optString("url", "")?.trim().orEmpty())
            EVENT_OPEN_POPUP -> MiniAppEvent.OpenPopup(parsePopup(json))
            EVENT_REQUEST_THEME -> MiniAppEvent.RequestTheme
            EVENT_REQUEST_VIEWPORT -> MiniAppEvent.RequestViewport
            else -> MiniAppEvent.Unsupported(type)
        }
    }

    /** Softkey label for the Mini App MainButton, or null when hidden/blank. */
    fun mainButtonSoftkeyLabel(state: MiniAppMainButtonState): String? {
        if (!state.isVisible) return null
        val label = state.text.trim()
        if (label.isEmpty()) return null
        return if (state.isProgressVisible) "$label…" else label
    }

    /** Whether activating the MainButton should dispatch `main_button_pressed`. */
    fun canTriggerMainButton(state: MiniAppMainButtonState): Boolean {
        return state.isVisible && state.isActive && !state.isProgressVisible && state.text.isNotBlank()
    }

    /**
     * Builds the JavaScript snippet that delivers a native event back to the
     * Mini App via `window.Telegram.WebView.receiveEvent`.
     */
    fun buildReceiveEventScript(
        eventType: String,
        payloadJson: String = "{}",
    ): String {
        val quotedType = JSONObject.quote(eventType)
        val safePayload = payloadJson.trim().ifEmpty { "{}" }
        return "(function(){" +
            "if(window.Telegram&&window.Telegram.WebView&&typeof window.Telegram.WebView.receiveEvent==='function'){" +
            "window.Telegram.WebView.receiveEvent($quotedType,$safePayload);" +
            "}})();"
    }

    /** Formats `popup_closed` payload JSON with optional `button_id`. */
    fun buildPopupClosedPayload(buttonId: String?): String =
        if (buttonId == null) {
            "{}"
        } else {
            JSONObject().put("button_id", buttonId).toString()
        }

    /** Formats `viewport_changed` payload JSON. */
    fun buildViewportPayload(
        heightPx: Int,
        isExpanded: Boolean,
        isStateStable: Boolean = true,
    ): String =
        JSONObject()
            .put("height", heightPx.coerceAtLeast(0))
            .put("is_state_stable", isStateStable)
            .put("is_expanded", isExpanded)
            .toString()

    /** Formats `theme_changed` payload JSON from resolved hex colors. */
    fun buildThemePayload(
        bgColor: String,
        textColor: String,
        hintColor: String,
        linkColor: String,
        buttonColor: String,
        buttonTextColor: String,
    ): String {
        val params =
            JSONObject()
                .put("bg_color", bgColor)
                .put("secondary_bg_color", bgColor)
                .put("text_color", textColor)
                .put("hint_color", hintColor)
                .put("link_color", linkColor)
                .put("button_color", buttonColor)
                .put("button_text_color", buttonTextColor)
        return JSONObject().put("theme_params", params).toString()
    }
}

private fun parseJsonObject(raw: String?): JSONObject? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    return try {
        JSONObject(trimmed)
    } catch (_: JSONException) {
        null
    }
}

private fun parseMainButton(json: JSONObject?): MiniAppMainButtonState {
    if (json == null) return MiniAppMainButtonState()
    return MiniAppMainButtonState(
        isVisible = json.optBoolean("is_visible", false),
        isActive = json.optBoolean("is_active", true),
        text = json.optString("text", "").trim(),
        isProgressVisible = json.optBoolean("is_progress_visible", false),
        color = json.optString("color", "").trim().ifEmpty { null },
        textColor = json.optString("text_color", "").trim().ifEmpty { null },
    )
}

private fun parsePopup(json: JSONObject?): MiniAppPopupParams {
    val title = json?.optString("title", "")?.trim().orEmpty()
    val message = json?.optString("message", "")?.trim().orEmpty()
    val parsedButtons = mutableListOf<MiniAppPopupButton>()
    val array = json?.optJSONArray("buttons")
    if (array != null) {
        val limit = minOf(array.length(), 3)
        for (i in 0 until limit) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            val type = obj.optString("type", "default").trim().lowercase()
            val explicitText = obj.optString("text", "").trim()
            val text = explicitText.ifEmpty { defaultPopupButtonText(type) }
            parsedButtons.add(MiniAppPopupButton(id = id, type = type, text = text))
        }
    }
    if (parsedButtons.isEmpty()) {
        parsedButtons.add(MiniAppPopupButton(id = "", type = "ok", text = "OK"))
    }
    return MiniAppPopupParams(title = title, message = message, buttons = parsedButtons)
}

private fun defaultPopupButtonText(type: String): String =
    when (type) {
        "ok" -> "OK"
        "close" -> "Close"
        "cancel" -> "Cancel"
        else -> "OK"
    }
