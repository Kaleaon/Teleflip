// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.view.KeyEvent
import android.webkit.ValueCallback
import android.webkit.WebView
import kotlin.math.abs

/**
 * DOM-aware scroll controller for D-pad navigation and number keys `2`/`8`.
 *
 * When JavaScript is enabled and the page has loaded, delegates scrolling to
 * an injected DOM helper that scrolls the active nested scrollable container
 * (`overflow-y: auto|scroll` or `overflow-x: auto|scroll`) first before
 * falling back to `webView.scrollBy`. On `KEYCODE_DPAD_UP`, focuses the
 * address bar only when `miniAppSession` is false and both the inner container
 * and outer `WebView` are at `scrollTop <= 0`.
 *
 * Lives outside [BrowserActivity] to keep the Activity under Detekt limits.
 */
class BrowserScrollController(
    private val webView: WebView,
    private val miniAppSession: Boolean,
    private val onFocusAddressBar: () -> Unit,
) {
    private var domReady: Boolean = false

    /** Marks the page as having started loading (resets DOM readiness). */
    fun onPageStarted() {
        domReady = false
    }

    /** Marks the page as ready for DOM-aware scrolling when JS is enabled. */
    fun onPageFinished() {
        domReady = webView.settings.javaScriptEnabled
    }

    /** Resets DOM readiness when light mode toggles. */
    fun onModeReset() {
        domReady = false
    }

    /** Handles D-pad directional keys in scroll mode. */
    fun handleDpadScroll(
        keyCode: Int,
        focusAddressBarAtTop: Boolean = true,
    ) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> scroll(dx = 0, dy = -verticalStep(), focusAddressBarAtTop = focusAddressBarAtTop)
            KeyEvent.KEYCODE_DPAD_DOWN -> scroll(dx = 0, dy = verticalStep(), focusAddressBarAtTop = false)
            KeyEvent.KEYCODE_DPAD_LEFT -> scroll(dx = -horizontalStep(), dy = 0, focusAddressBarAtTop = false)
            KeyEvent.KEYCODE_DPAD_RIGHT -> scroll(dx = horizontalStep(), dy = 0, focusAddressBarAtTop = false)
        }
    }

    /** Handles number keys `2` (page up) and `8` (page down) in scroll mode. */
    fun scrollPage(up: Boolean) {
        val step = verticalStep()
        scroll(dx = 0, dy = if (up) -step else step, focusAddressBarAtTop = false)
    }

    private fun verticalStep(): Int = webView.height.coerceAtLeast(1)

    private fun horizontalStep(): Int = webView.width.coerceAtLeast(1)

    private fun toCssPixels(physicalPx: Int): Int {
        if (physicalPx == 0) return 0
        val density = webView.resources.displayMetrics.density.coerceAtLeast(1f)
        val magnitude = (abs(physicalPx) / density).toInt().coerceAtLeast(1)
        return if (physicalPx < 0) -magnitude else magnitude
    }

    private fun scroll(
        dx: Int,
        dy: Int,
        focusAddressBarAtTop: Boolean,
    ) {
        if (!webView.settings.javaScriptEnabled || !domReady) {
            fallbackScroll(dx, dy, focusAddressBarAtTop)
            return
        }
        val cssDx = toCssPixels(dx)
        val cssDy = toCssPixels(dy)
        webView.evaluateJavascript(
            buildScrollScript(cssDx, cssDy),
            ValueCallback { raw ->
                handleScrollResult(raw, dx, dy, focusAddressBarAtTop)
            },
        )
    }

    internal fun handleScrollResult(
        rawResult: String?,
        dx: Int,
        dy: Int,
        focusAddressBarAtTop: Boolean,
    ) {
        val status = rawResult?.trim()?.trim('"')
        if (status == RESULT_SCROLLED) return
        fallbackScroll(dx, dy, focusAddressBarAtTop)
    }

    private fun fallbackScroll(
        dx: Int,
        dy: Int,
        focusAddressBarAtTop: Boolean,
    ) {
        if (dy < 0 && webView.scrollY <= 0) {
            if (focusAddressBarAtTop && !miniAppSession) {
                onFocusAddressBar()
            }
            return
        }
        webView.scrollBy(dx, dy)
    }

    companion object {
        internal const val RESULT_SCROLLED = "scrolled"
        internal const val RESULT_AT_TOP = "at_top"
        internal const val RESULT_FALLBACK = "fallback"

        /**
         * Builds a self-contained JS helper that finds the active or largest
         * visible nested scrollable container and scrolls it by `(dx, dy)`.
         * Returns `"scrolled"` if an inner container moved, `"at_top"` if
         * scrolling up while at `scrollTop <= 0`, or `"fallback"` otherwise.
         */
        fun buildScrollScript(
            dx: Int,
            dy: Int,
        ): String =
            """
            (function(dx, dy) {
              function canScrollAxis(el, vertical) {
                if (!el || el === document.body || el === document.documentElement) return false;
                var style = window.getComputedStyle(el);
                var overflow = vertical ? style.overflowY : style.overflowX;
                if (overflow !== 'auto' && overflow !== 'scroll' && overflow !== 'overlay') return false;
                return vertical ? (el.scrollHeight > el.clientHeight + 1) : (el.scrollWidth > el.clientWidth + 1);
              }
              function canMove(el, dx, dy) {
                if (dy < 0) return el.scrollTop > 0;
                if (dy > 0) return el.scrollTop + el.clientHeight < el.scrollHeight - 1;
                if (dx < 0) return el.scrollLeft > 0;
                if (dx > 0) return el.scrollLeft + el.clientWidth < el.scrollWidth - 1;
                return false;
              }
              function findFromNode(start, vertical) {
                var node = start;
                while (node && node !== document.body && node !== document.documentElement) {
                  if (canScrollAxis(node, vertical)) return node;
                  node = node.parentElement;
                }
                return null;
              }
              function findLargest(vertical) {
                var best = null, bestArea = 0;
                var all = document.querySelectorAll('*');
                for (var i = 0; i < all.length; i++) {
                  var el = all[i];
                  if (!canScrollAxis(el, vertical)) continue;
                  var r = el.getBoundingClientRect();
                  if (r.width <= 0 || r.height <= 0) continue;
                  var area = r.width * r.height;
                  if (area > bestArea) { bestArea = area; best = el; }
                }
                return best;
              }
              var vertical = dy !== 0;
              var target = findFromNode(document.activeElement, vertical) || findLargest(vertical);
              if (target && canMove(target, dx, dy)) {
                var beforeTop = target.scrollTop;
                var beforeLeft = target.scrollLeft;
                target.scrollTop = beforeTop + dy;
                target.scrollLeft = beforeLeft + dx;
                if (target.scrollTop !== beforeTop || target.scrollLeft !== beforeLeft) {
                  return 'scrolled';
                }
              }
              if (dy < 0 && (window.scrollY || document.documentElement.scrollTop || 0) <= 0) {
                return 'at_top';
              }
              return 'fallback';
            })($dx, $dy);
            """.trimIndent()
    }
}
