// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.model.MiniAppPolicy
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToInt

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

/** Native callback event and JSON payload sent back via `Telegram.WebView.receiveEvent`. */
data class MiniAppNativeCallback(
    val eventType: String,
    val payloadJson: String = "{}",
)

/** Parsed events sent from a Telegram Mini App via `TelegramWebviewProxy.postEvent`. */
sealed class MiniAppEvent {
    object Ready : MiniAppEvent()

    object Close : MiniAppEvent()

    object Expand : MiniAppEvent()

    data class SetupMainButton(
        val state: MiniAppMainButtonState,
    ) : MiniAppEvent()

    data class SetupSecondaryButton(
        val state: MiniAppMainButtonState,
    ) : MiniAppEvent()

    data class SetupBackButton(
        val isVisible: Boolean,
    ) : MiniAppEvent()

    data class SetupSettingsButton(
        val isVisible: Boolean,
    ) : MiniAppEvent()

    data class OpenLink(
        val url: String,
    ) : MiniAppEvent()

    data class OpenPopup(
        val params: MiniAppPopupParams,
    ) : MiniAppEvent()

    data class DataSend(
        val data: String,
    ) : MiniAppEvent()

    data class OpenTgLink(
        val url: String,
    ) : MiniAppEvent()

    data class OpenInvoice(
        val slug: String,
    ) : MiniAppEvent()

    data class SetupClosingBehavior(
        val needConfirmation: Boolean,
    ) : MiniAppEvent()

    data class TriggerHapticFeedback(
        val type: String,
        val style: String,
    ) : MiniAppEvent()

    data class Invalid(
        val eventType: String,
        val reason: String,
    ) : MiniAppEvent()

    object RequestTheme : MiniAppEvent()

    object RequestViewport : MiniAppEvent()

    data class Unsupported(
        val eventType: String,
        val rawData: String? = null,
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
    const val EVENT_SETUP_SECONDARY_BUTTON = "web_app_setup_secondary_button"
    const val EVENT_SETUP_BACK_BUTTON = "web_app_setup_back_button"
    const val EVENT_SETUP_SETTINGS_BUTTON = "web_app_setup_settings_button"
    const val EVENT_OPEN_LINK = "web_app_open_link"
    const val EVENT_OPEN_POPUP = "web_app_open_popup"
    const val EVENT_REQUEST_THEME = "web_app_request_theme"
    const val EVENT_REQUEST_VIEWPORT = "web_app_request_viewport"
    const val EVENT_DATA_SEND = "web_app_data_send"
    const val EVENT_OPEN_TG_LINK = "web_app_open_tg_link"
    const val EVENT_OPEN_INVOICE = "web_app_open_invoice"
    const val EVENT_SETUP_CLOSING_BEHAVIOR = "web_app_setup_closing_behavior"
    const val EVENT_TRIGGER_HAPTIC_FEEDBACK = "web_app_trigger_haptic_feedback"

    const val NATIVE_MAIN_BUTTON_PRESSED = "main_button_pressed"
    const val NATIVE_SECONDARY_BUTTON_PRESSED = "secondary_button_pressed"
    const val NATIVE_BACK_BUTTON_PRESSED = "back_button_pressed"
    const val NATIVE_SETTINGS_BUTTON_PRESSED = "settings_button_pressed"
    const val NATIVE_POPUP_CLOSED = "popup_closed"
    const val NATIVE_THEME_CHANGED = "theme_changed"
    const val NATIVE_VIEWPORT_CHANGED = "viewport_changed"
    const val NATIVE_INVOICE_CLOSED = "invoice_closed"

    const val INVOICE_STATUS_PAID = "paid"
    const val INVOICE_STATUS_CANCELLED = "cancelled"
    const val INVOICE_STATUS_FAILED = "failed"

    const val MAX_WEB_APP_DATA_BYTES = 4096

    /** Minimum normal-text contrast ratio required by WCAG 2.2 SC 1.4.3 (Level AA) / Technique G18. */
    const val WCAG_AA_NORMAL_TEXT_CONTRAST = 4.5

    private const val MAX_POPUP_BUTTONS = 3

    /** Rejects non-HTTPS or malformed origins per [MiniAppPolicy]. */
    fun isTrustedOrigin(url: String?): Boolean = MiniAppPolicy.openableUrl(url) != null

    /** Validates UTF-8 byte length for `web_app_data_send` (1..4096 bytes). */
    fun isValidWebAppData(data: String?): Boolean {
        if (data.isNullOrEmpty()) return false
        return data.toByteArray(Charsets.UTF_8).size <= MAX_WEB_APP_DATA_BYTES
    }

    /** Parses a `TelegramWebviewProxy.postEvent(eventType, eventData)` call. */
    fun parseEvent(
        eventType: String?,
        eventData: String?,
    ): MiniAppEvent {
        val type = eventType?.trim().orEmpty()
        val json = parseJsonObject(eventData)
        return parseUiEvent(type, json) ?: parseActionEvent(type, json) ?: MiniAppEvent.Unsupported(type, eventData)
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
        val safePayload =
            payloadJson
                .trim()
                .ifEmpty { "{}" }
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029")
        return "(function(){" +
            "if(window.Telegram&&window.Telegram.WebView&&typeof window.Telegram.WebView.receiveEvent==='function'){" +
            "window.Telegram.WebView.receiveEvent($quotedType,$safePayload);" +
            "}})();"
    }

    /** Formats `invoice_closed` payload JSON with `slug` and `status`. */
    fun buildInvoiceClosedPayload(
        slug: String,
        status: String,
    ): String =
        JSONObject()
            .put("slug", slug)
            .put("status", status)
            .toString()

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

    /** Formats `theme_changed` payload JSON from resolved hex colors, enforcing WCAG 2.2 AA contrast. */
    fun buildThemePayload(
        bgColor: String,
        textColor: String,
        hintColor: String,
        linkColor: String,
        buttonColor: String,
        buttonTextColor: String,
    ): String {
        val safeTextColor = ensureMinimumContrast(textColor, bgColor)
        val safeHintColor = ensureMinimumContrast(hintColor, bgColor)
        val safeLinkColor = ensureMinimumContrast(linkColor, bgColor)
        val safeButtonTextColor = ensureMinimumContrast(buttonTextColor, buttonColor)
        val params =
            JSONObject()
                .put("bg_color", bgColor)
                .put("secondary_bg_color", bgColor)
                .put("text_color", safeTextColor)
                .put("hint_color", safeHintColor)
                .put("link_color", safeLinkColor)
                .put("button_color", buttonColor)
                .put("button_text_color", safeButtonTextColor)
        return JSONObject().put("theme_params", params).toString()
    }
}

/**
 * Computes the WCAG 2.2 relative-luminance contrast ratio between two `#RRGGBB` hex colors,
 * or returns null if either input is not a valid 6-digit hex color.
 */
fun contrastRatio(
    foregroundHex: String,
    backgroundHex: String,
): Double? {
    val fg = parseRgbHex(foregroundHex) ?: return null
    val bg = parseRgbHex(backgroundHex) ?: return null
    return rgbContrastRatio(fg, bg)
}

/**
 * Ensures [foregroundHex] meets at least [minRatio] contrast against [backgroundHex] per
 * WCAG 2.2 SC 1.4.3 / Technique G18. Passing colors and malformed hex inputs are returned
 * unchanged; failing colors are blended toward `#FFFFFF` or `#000000` (whichever yields
 * higher contrast) until the ratio reaches [minRatio].
 */
fun ensureMinimumContrast(
    foregroundHex: String,
    backgroundHex: String,
    minRatio: Double = MiniAppBridge.WCAG_AA_NORMAL_TEXT_CONTRAST,
): String {
    val fg = parseRgbHex(foregroundHex) ?: return foregroundHex
    val bg = parseRgbHex(backgroundHex) ?: return foregroundHex
    if (rgbContrastRatio(fg, bg) >= minRatio) return foregroundHex

    val whiteContrast = rgbContrastRatio(RGB_WHITE, bg)
    val blackContrast = rgbContrastRatio(RGB_BLACK, bg)
    val target = if (whiteContrast >= blackContrast) RGB_WHITE else RGB_BLACK

    var low = 0.0
    var high = 1.0
    var best = target
    repeat(CONTRAST_BLEND_ITERATIONS) {
        val mid = (low + high) / 2.0
        val candidate = blendRgb(fg, target, mid)
        if (rgbContrastRatio(candidate, bg) >= minRatio) {
            best = candidate
            high = mid
        } else {
            low = mid
        }
    }
    return formatRgbHex(best)
}

private data class RgbColor(
    val r: Int,
    val g: Int,
    val b: Int,
)

private val RGB_BLACK = RgbColor(0, 0, 0)
private val RGB_WHITE = RgbColor(255, 255, 255)
private val HEX_6_COLOR_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")
private const val CONTRAST_BLEND_ITERATIONS = 16
private const val SRGB_LINEAR_THRESHOLD = 0.04045
private const val SRGB_LINEAR_DIVISOR = 12.92
private const val SRGB_GAMMA_OFFSET = 0.055
private const val SRGB_GAMMA_SCALE = 1.055
private const val SRGB_GAMMA_EXPONENT = 2.4
private const val LUMINANCE_RED_WEIGHT = 0.2126
private const val LUMINANCE_GREEN_WEIGHT = 0.7152
private const val LUMINANCE_BLUE_WEIGHT = 0.0722
private const val CONTRAST_LUMINANCE_OFFSET = 0.05

private fun parseRgbHex(raw: String): RgbColor? {
    if (!HEX_6_COLOR_PATTERN.matches(raw)) return null
    val r = raw.substring(1, 3).toInt(16)
    val g = raw.substring(3, 5).toInt(16)
    val b = raw.substring(5, 7).toInt(16)
    return RgbColor(r, g, b)
}

private fun formatRgbHex(color: RgbColor): String = String.format(Locale.US, "#%02X%02X%02X", color.r, color.g, color.b)

private fun linearizeSrgbChannel(channel: Int): Double {
    val srgb = channel / 255.0
    return if (srgb <= SRGB_LINEAR_THRESHOLD) {
        srgb / SRGB_LINEAR_DIVISOR
    } else {
        ((srgb + SRGB_GAMMA_OFFSET) / SRGB_GAMMA_SCALE).pow(SRGB_GAMMA_EXPONENT)
    }
}

private fun relativeLuminance(color: RgbColor): Double =
    LUMINANCE_RED_WEIGHT * linearizeSrgbChannel(color.r) +
        LUMINANCE_GREEN_WEIGHT * linearizeSrgbChannel(color.g) +
        LUMINANCE_BLUE_WEIGHT * linearizeSrgbChannel(color.b)

private fun rgbContrastRatio(
    a: RgbColor,
    b: RgbColor,
): Double {
    val l1 = relativeLuminance(a)
    val l2 = relativeLuminance(b)
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + CONTRAST_LUMINANCE_OFFSET) / (darker + CONTRAST_LUMINANCE_OFFSET)
}

private fun blendRgb(
    from: RgbColor,
    to: RgbColor,
    fraction: Double,
): RgbColor =
    RgbColor(
        r = (from.r + (to.r - from.r) * fraction).roundToInt().coerceIn(0, 255),
        g = (from.g + (to.g - from.g) * fraction).roundToInt().coerceIn(0, 255),
        b = (from.b + (to.b - from.b) * fraction).roundToInt().coerceIn(0, 255),
    )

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

private fun parseOpenLinkEvent(json: JSONObject?): MiniAppEvent {
    val url = json?.optString("url", "")?.trim().orEmpty()
    val allowed = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)
    return if (allowed && !url.any { it.isWhitespace() }) {
        MiniAppEvent.OpenLink(url)
    } else {
        MiniAppEvent.Invalid(MiniAppBridge.EVENT_OPEN_LINK, "Unsupported link scheme")
    }
}

private fun parseDataSendEvent(json: JSONObject?): MiniAppEvent {
    val data = json?.optString("data", "") ?: ""
    if (data.isEmpty()) {
        return MiniAppEvent.Invalid(MiniAppBridge.EVENT_DATA_SEND, "Empty Web App data")
    }
    if (!MiniAppBridge.isValidWebAppData(data)) {
        return MiniAppEvent.Invalid(MiniAppBridge.EVENT_DATA_SEND, "Web App data exceeds 4096 bytes")
    }
    return MiniAppEvent.DataSend(data)
}

private const val MAX_TG_PATH_LENGTH = 2048
private val INVOICE_SLUG_PATTERN = Regex("^[A-Za-z0-9_-]{1,256}$")

/** Validates a `web_app_open_tg_link` `path_full` and resolves it to `https://t.me/...`. */
fun parseMiniAppTelegramLinkUrl(pathFull: String?): String? {
    val raw = pathFull?.trim().orEmpty()
    if (raw.isEmpty() || raw.length > MAX_TG_PATH_LENGTH) return null
    if (!raw.startsWith("/") || raw.startsWith("//")) return null
    if (raw.any { it.isWhitespace() || it.isISOControl() }) return null
    return "https://t.me$raw"
}

/** Validates a `web_app_open_invoice` slug. */
fun parseMiniAppInvoiceSlug(raw: String?): String? {
    val slug = raw?.trim().orEmpty()
    return slug.takeIf { INVOICE_SLUG_PATTERN.matches(it) }
}

private val PASSIVE_MINI_APP_HINTS =
    setOf(
        "web_app_set_header_color",
        "web_app_set_background_color",
        "web_app_set_bottom_bar_color",
        "web_app_setup_swipe_behavior",
        "web_app_toggle_orientation_lock",
        "iframe_ready",
        "iframe_will_reload",
    )

private val STATIC_UNSUPPORTED_CANCEL_CALLBACKS =
    mapOf(
        "web_app_open_scan_qr_popup" to MiniAppNativeCallback("scan_qr_popup_closed", "{}"),
        "web_app_request_write_access" to MiniAppNativeCallback("write_access_requested", """{"status":"cancelled"}"""),
        "web_app_request_phone" to MiniAppNativeCallback("phone_requested", """{"status":"cancelled"}"""),
        "web_app_biometry_request_access" to MiniAppNativeCallback("biometry_info_received", """{"available":false}"""),
        "web_app_biometry_request_auth" to MiniAppNativeCallback("biometry_auth_requested", """{"status":"failed"}"""),
        "web_app_biometry_update_token" to MiniAppNativeCallback("biometry_token_updated", """{"status":"failed"}"""),
        "web_app_request_emoji_status_access" to MiniAppNativeCallback("emoji_status_access_requested", """{"status":"cancelled"}"""),
        "web_app_set_emoji_status" to MiniAppNativeCallback("emoji_status_failed", """{"error":"UNSUPPORTED"}"""),
        "web_app_request_file_download" to MiniAppNativeCallback("file_download_requested", """{"status":"cancelled"}"""),
        "web_app_send_prepared_message" to MiniAppNativeCallback("prepared_message_failed", """{"error":"UNSUPPORTED"}"""),
    )

/** Returns true for passive styling or lifecycle hints that should stay silent when unsupported. */
fun isPassiveMiniAppHint(eventType: String): Boolean = eventType in PASSIVE_MINI_APP_HINTS

/**
 * Returns the native cancellation or failure callback needed to unblock a pending
 * `telegram-web-app.js` async call for an unsupported Mini App event, or null if none applies.
 */
fun unsupportedCancelCallbackFor(
    eventType: String,
    rawData: String? = null,
): MiniAppNativeCallback? {
    STATIC_UNSUPPORTED_CANCEL_CALLBACKS[eventType]?.let { return it }
    val reqId = parseJsonObject(rawData)?.optString("req_id", "")?.trim().orEmpty()
    return when (eventType) {
        "web_app_read_text_from_clipboard" -> {
            val payload = JSONObject().put("data", JSONObject.NULL)
            if (reqId.isNotEmpty()) payload.put("req_id", reqId)
            MiniAppNativeCallback("clipboard_text_received", payload.toString())
        }
        "web_app_invoke_custom_method" -> {
            val payload = JSONObject().put("error", "UNSUPPORTED")
            if (reqId.isNotEmpty()) payload.put("req_id", reqId)
            MiniAppNativeCallback("custom_method_invoked", payload.toString())
        }
        else -> null
    }
}

private fun parseUiEvent(
    type: String,
    json: JSONObject?,
): MiniAppEvent? =
    when (type) {
        MiniAppBridge.EVENT_READY -> MiniAppEvent.Ready
        MiniAppBridge.EVENT_CLOSE -> MiniAppEvent.Close
        MiniAppBridge.EVENT_EXPAND -> MiniAppEvent.Expand
        MiniAppBridge.EVENT_SETUP_MAIN_BUTTON -> MiniAppEvent.SetupMainButton(parseMainButton(json))
        MiniAppBridge.EVENT_SETUP_SECONDARY_BUTTON -> MiniAppEvent.SetupSecondaryButton(parseMainButton(json))
        MiniAppBridge.EVENT_SETUP_BACK_BUTTON -> MiniAppEvent.SetupBackButton(json?.optBoolean("is_visible", false) == true)
        MiniAppBridge.EVENT_SETUP_SETTINGS_BUTTON -> MiniAppEvent.SetupSettingsButton(json?.optBoolean("is_visible", false) == true)
        MiniAppBridge.EVENT_SETUP_CLOSING_BEHAVIOR -> MiniAppEvent.SetupClosingBehavior(json?.optBoolean("need_confirmation", false) == true)
        MiniAppBridge.EVENT_REQUEST_THEME -> MiniAppEvent.RequestTheme
        MiniAppBridge.EVENT_REQUEST_VIEWPORT -> MiniAppEvent.RequestViewport
        else -> null
    }

private fun parseActionEvent(
    type: String,
    json: JSONObject?,
): MiniAppEvent? =
    when (type) {
        MiniAppBridge.EVENT_OPEN_LINK -> parseOpenLinkEvent(json)
        MiniAppBridge.EVENT_OPEN_POPUP -> MiniAppEvent.OpenPopup(parsePopup(json))
        MiniAppBridge.EVENT_DATA_SEND -> parseDataSendEvent(json)
        MiniAppBridge.EVENT_OPEN_TG_LINK -> parseOpenTgLinkEvent(json)
        MiniAppBridge.EVENT_OPEN_INVOICE -> parseOpenInvoiceEvent(json)
        MiniAppBridge.EVENT_TRIGGER_HAPTIC_FEEDBACK -> parseHapticEvent(json)
        else -> null
    }

private fun parseOpenTgLinkEvent(json: JSONObject?): MiniAppEvent {
    val url =
        parseMiniAppTelegramLinkUrl(json?.optString("path_full", ""))
            ?: return MiniAppEvent.Invalid(MiniAppBridge.EVENT_OPEN_TG_LINK, "Invalid Telegram link path")
    return MiniAppEvent.OpenTgLink(url)
}

private fun parseOpenInvoiceEvent(json: JSONObject?): MiniAppEvent {
    val slug =
        parseMiniAppInvoiceSlug(json?.optString("slug", ""))
            ?: return MiniAppEvent.Invalid(MiniAppBridge.EVENT_OPEN_INVOICE, "Invalid invoice slug")
    return MiniAppEvent.OpenInvoice(slug)
}

private fun parseHapticEvent(json: JSONObject?): MiniAppEvent {
    val type = json?.optString("type", "")?.trim()?.lowercase().orEmpty()
    val style =
        when (type) {
            "impact" -> json?.optString("impact_style", "medium")?.trim()?.lowercase().orEmpty()
            "notification" -> json?.optString("notification_type", "success")?.trim()?.lowercase().orEmpty()
            "selection_change" -> "selection_change"
            else -> return MiniAppEvent.Invalid(MiniAppBridge.EVENT_TRIGGER_HAPTIC_FEEDBACK, "Unknown haptic type")
        }
    return MiniAppEvent.TriggerHapticFeedback(type = type, style = style)
}
