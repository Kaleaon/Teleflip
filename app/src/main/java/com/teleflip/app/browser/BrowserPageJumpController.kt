// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.webkit.ValueCallback
import android.webkit.WebView

/**
 * The 0 and # page-edge jump keys, owned
 * outside [BrowserActivity] behind
 * [BrowserModeControllers] like the other
 * page-state handlers.
 *
 * When JavaScript is enabled and the page
 * has finished loading, delegates to an
 * injected DOM helper that jumps the active
 * or largest visible nested vertical scroll
 * container to its top or bottom edge first.
 * Otherwise — or when no nested container
 * exists or the outer [WebView] can still
 * scroll toward the requested edge — falls
 * back to [WebView.pageUp] and
 * [WebView.pageDown] with their edge flag,
 * wording the announcement from the real
 * edge state (see [BrowserPageJump]).
 * Mini-app and private-mode sessions get
 * the same keys; nothing is stored or
 * logged.
 */
class BrowserPageJumpController(
    private val webView: WebView,
    private val announce: (String) -> Unit,
) {
    private var domReady: Boolean = false
    private var pageGeneration: Int = 0

    /** Marks the page as having started loading (resets DOM readiness and invalidates in-flight jumps). */
    fun onPageStarted() {
        domReady = false
        pageGeneration++
    }

    /** Marks the page as ready for DOM-aware page jumps when JS is enabled. */
    fun onPageFinished() {
        domReady = webView.settings.javaScriptEnabled
    }

    /** Jump to [edge] and say where it landed; always handled. */
    fun jumpTo(edge: BrowserPageJump.Edge): Boolean {
        if (!webView.settings.javaScriptEnabled || !domReady) {
            fallbackJump(edge)
            return true
        }
        val generation = pageGeneration
        webView.evaluateJavascript(
            buildJumpScript(edge),
            ValueCallback { raw ->
                if (generation != pageGeneration) return@ValueCallback
                handleJumpResult(raw, edge)
            },
        )
        return true
    }

    internal fun handleJumpResult(
        rawResult: String?,
        edge: BrowserPageJump.Edge,
    ) {
        when (rawResult?.trim()?.trim('"')) {
            RESULT_JUMPED -> {
                announce(
                    BrowserPageJump.announcement(
                        edge = edge,
                        canScrollTowardEdge = true,
                        canScrollAwayFromEdge = true,
                    ),
                )
            }
            RESULT_ALREADY_AT_EDGE -> {
                val toward = if (edge == BrowserPageJump.Edge.TOP) -1 else 1
                if (webView.canScrollVertically(toward)) {
                    if (edge == BrowserPageJump.Edge.TOP) webView.pageUp(true) else webView.pageDown(true)
                    announce(
                        BrowserPageJump.announcement(
                            edge = edge,
                            canScrollTowardEdge = true,
                            canScrollAwayFromEdge = true,
                        ),
                    )
                } else {
                    announce(
                        BrowserPageJump.announcement(
                            edge = edge,
                            canScrollTowardEdge = false,
                            canScrollAwayFromEdge = true,
                        ),
                    )
                }
            }
            else -> fallbackJump(edge)
        }
    }

    private fun fallbackJump(edge: BrowserPageJump.Edge) {
        val toward = if (edge == BrowserPageJump.Edge.TOP) -1 else 1
        val canScrollTowardEdge = webView.canScrollVertically(toward)
        val canScrollAwayFromEdge = webView.canScrollVertically(-toward)
        if (canScrollTowardEdge) {
            if (edge == BrowserPageJump.Edge.TOP) webView.pageUp(true) else webView.pageDown(true)
        }
        announce(BrowserPageJump.announcement(edge, canScrollTowardEdge, canScrollAwayFromEdge))
    }

    companion object {
        internal const val RESULT_JUMPED = "jumped"
        internal const val RESULT_ALREADY_AT_EDGE = "already_at_edge"
        internal const val RESULT_FALLBACK = "fallback"

        /**
         * Builds a self-contained JS helper that finds the active or largest
         * visible nested vertical scrollable container and jumps it to its
         * top or bottom edge. Returns `"jumped"` if the container moved,
         * `"already_at_edge"` if it was already at that edge, or `"fallback"`
         * when no nested vertical scroll container is present.
         */
        fun buildJumpScript(edge: BrowserPageJump.Edge): String {
            val toTop = edge == BrowserPageJump.Edge.TOP
            return """
                (function(toTop) {
                  function canScrollVertical(el) {
                    if (!el || el === document.body || el === document.documentElement) return false;
                    var style = window.getComputedStyle(el);
                    var overflow = style.overflowY;
                    if (overflow !== 'auto' && overflow !== 'scroll' && overflow !== 'overlay') return false;
                    return el.scrollHeight > el.clientHeight + 1;
                  }
                  function findFromNode(start) {
                    var node = start;
                    while (node && node !== document.body && node !== document.documentElement) {
                      if (canScrollVertical(node)) return node;
                      node = node.parentElement;
                    }
                    return null;
                  }
                  function findLargest() {
                    var best = null, bestArea = 0;
                    var all = document.querySelectorAll('*');
                    for (var i = 0; i < all.length; i++) {
                      var el = all[i];
                      if (!canScrollVertical(el)) continue;
                      var r = el.getBoundingClientRect();
                      if (r.width <= 0 || r.height <= 0) continue;
                      var area = r.width * r.height;
                      if (area > bestArea) { bestArea = area; best = el; }
                    }
                    return best;
                  }
                  var target = findFromNode(document.activeElement) || findLargest();
                  if (!target) return 'fallback';
                  var maxTop = Math.max(0, target.scrollHeight - target.clientHeight);
                  var beforeTop = target.scrollTop;
                  if (toTop) {
                    if (beforeTop <= 0) return 'already_at_edge';
                    target.scrollTop = 0;
                    return target.scrollTop !== beforeTop ? 'jumped' : 'already_at_edge';
                  }
                  if (beforeTop >= maxTop - 1) return 'already_at_edge';
                  target.scrollTop = maxTop;
                  return target.scrollTop !== beforeTop ? 'jumped' : 'already_at_edge';
                })($toTop);
                """.trimIndent()
        }
    }
}
