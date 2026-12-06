package com.teleflip.app.browser

/**
 * Text-zoom ladder for the in-app browser (phase107 zoom keys).
 *
 * Keys `1`/`3` in scroll mode step the page text through a fixed
 * ladder; the value is a [android.webkit.WebSettings.textZoom]
 * percent, so it survives reloads and navigations inside the same
 * WebView. The ladder never wraps: stepping past an end stays put.
 * Text only — images and page layout are untouched.
 */
object BrowserZoomHelper {
    const val DEFAULT_ZOOM = 100
    const val MIN_ZOOM = 100
    const val MAX_ZOOM = 300

    val ZOOM_STEPS = listOf(100, 125, 150, 200, 300)

    /** Next step above [current], or [MAX_ZOOM] when already there. */
    fun stepIn(current: Int): Int = ZOOM_STEPS.firstOrNull { it > current } ?: MAX_ZOOM

    /** Next step below [current], or [MIN_ZOOM] when already there. */
    fun stepOut(current: Int): Int = ZOOM_STEPS.lastOrNull { it < current } ?: MIN_ZOOM

    /**
     * Nearest step at or below [zoom]; [DEFAULT_ZOOM] for anything
     * out of range, so a stale or hand-edited prefs value can never
     * produce a weird zoom.
     */
    fun sanitize(zoom: Int): Int = ZOOM_STEPS.lastOrNull { it <= zoom } ?: DEFAULT_ZOOM
}
