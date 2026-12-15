package com.teleflip.app.browser

/**
 * Software-rendering choice for the in-app browser,
 * kept pure so the effective-value, layer-type, and
 * wording rules are unit-testable without a WebView.
 *
 * The value drives the WebView's layer type
 * ([android.view.View.setLayerType]), which nothing
 * in the browser set before: off is
 * [LAYER_TYPE_NONE] (0), the platform default
 * TeleFlip has always shipped — the page is drawn
 * with the phone's graphics hardware, fast but at
 * the mercy of its driver, which on low-end Go
 * hardware can leave pages blank, garbled, or
 * flickering. On is [LAYER_TYPE_SOFTWARE] (1): the
 * page is drawn in software instead, slower to
 * scroll but free of the graphics driver, the
 * standard escape hatch when a page will not draw
 * properly. Off restores [LAYER_TYPE_NONE] exactly
 * rather than forcing a hardware layer, so turning
 * it back off returns the shipped behaviour bit for
 * bit. A mini-app session always keeps it off
 * whatever the stored choice says, so a mini app
 * renders exactly as it shipped.
 */
object BrowserSoftwareRendering {
    /** View.LAYER_TYPE_NONE: shipped default drawing. */
    const val LAYER_TYPE_NONE = 0

    /** View.LAYER_TYPE_SOFTWARE: drawn without the graphics hardware. */
    const val LAYER_TYPE_SOFTWARE = 1

    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowSoftwareRenderingToggle: Boolean,
    ): Boolean = if (allowSoftwareRenderingToggle) storedEnabled else false

    /** The layer type for a choice; off restores the shipped default. */
    fun layerType(enabled: Boolean): Int = if (enabled) LAYER_TYPE_SOFTWARE else LAYER_TYPE_NONE

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🖥 Software rendering: On" else "🖥 Software rendering: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Software rendering on — pages draw without the graphics chip, may scroll slower"
        } else {
            "Software rendering off — pages draw the normal fast way"
        }
}
