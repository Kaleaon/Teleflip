package com.teleflip.app.browser

/**
 * Viewport-relative rectangle of one actionable element on a browser page,
 * as reported by `window.__teleflip.rects()`.
 *
 * Plain data with no Android dependency, so the spatial stepping in
 * [DpadWebViewController.stepSpatial] stays unit-testable on the JVM.
 * Coordinates are viewport-relative: a link below the fold keeps a large
 * positive top, so it still sorts correctly as "further down".
 */
data class LinkRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    /** Horizontal centre of the rect. */
    val centerX: Int get() = (left + right) / 2

    /** Vertical centre of the rect. */
    val centerY: Int get() = (top + bottom) / 2
}
