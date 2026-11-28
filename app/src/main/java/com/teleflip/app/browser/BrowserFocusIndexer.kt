package com.teleflip.app.browser

import android.webkit.ValueCallback
import android.webkit.WebView

/**
 * The injected JavaScript focus indexer and the Kotlin wrappers around it.
 *
 * The indexer collects the page's visible actionable elements
 * (`a, button, input, [role=button], [tabindex]`) into `window.__teleflip`,
 * draws a high-contrast outline around the current one, and clicks it on
 * demand. It is the deterministic D-pad navigation layer: native WebView
 * spatial focus is unreliable on real-world pages, so link-jump mode steps
 * through this list instead.
 *
 * Kept in its own object so no JavaScript lives inside the Activity.
 */
object BrowserFocusIndexer {
    /** Installs `window.__teleflip` on the current page. Idempotent. */
    private const val INSTALL_SCRIPT =
        """
        window.__teleflip = (function () {
          var items = [];
          function collect() {
            items = Array.prototype.filter.call(
              document.querySelectorAll('a, button, input, [role=button], [tabindex]'),
              function (el) {
                var r = el.getBoundingClientRect();
                var s = getComputedStyle(el);
                return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none';
              });
            return items.length;
          }
          function highlight(i) {
            items.forEach(function (el) { el.style.outline = ''; });
            var el = items[i];
            if (!el) return false;
            el.style.outline = '3px solid #ffcc00';
            el.scrollIntoView({ block: 'center' });
            return true;
          }
          return {
            collect: collect,
            highlight: highlight,
            count: function () { return items.length; },
            click: function (i) { var el = items[i]; if (el) { el.click(); return true; } return false; }
          };
        })();
        """

    /**
     * Reader mode (v1): replaces the page body with the text of its largest
     * text-bearing container, in large type. No external Readability.js asset
     * in v1; toggle off by reloading the page. Strips the page's links, so the
     * caller must drop back to scroll mode afterwards.
     */
    private const val READER_SCRIPT =
        """
        (function () {
          var best = null, bestLen = 0;
          var els = document.querySelectorAll('article, main, div, section');
          for (var i = 0; i < els.length; i++) {
            var len = els[i].innerText ? els[i].innerText.length : 0;
            if (len > bestLen) { bestLen = len; best = els[i]; }
          }
          if (!best) return;
          var text = best.innerText || '';
          var safe = text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
          safe = safe.replace(/\n/g, '<br>');
          document.body.innerHTML =
            '<div style="font-size:22px;line-height:1.6;padding:12px;color:#ffffff;background:#000000">' + safe + '</div>';
        })();
        """

    fun install(webView: WebView) {
        webView.evaluateJavascript(INSTALL_SCRIPT, null)
    }

    /** Re-collects the actionable elements; reports how many were found. */
    fun collect(
        webView: WebView,
        onCount: (Int) -> Unit,
    ) {
        webView.evaluateJavascript(
            "window.__teleflip.collect()",
            ValueCallback { result -> onCount(result?.trim()?.toIntOrNull() ?: 0) },
        )
    }

    /** Outlines link [index] and scrolls it into view. Pass -1 to clear. */
    fun highlight(
        webView: WebView,
        index: Int,
    ) {
        webView.evaluateJavascript("window.__teleflip.highlight($index)", null)
    }

    /** Clicks link [index] (follows it, submits it, or focuses its input). */
    fun click(
        webView: WebView,
        index: Int,
    ) {
        webView.evaluateJavascript("window.__teleflip.click($index)", null)
    }

    /** Replaces the page body with its largest text container, in large type. */
    fun enableReaderMode(webView: WebView) {
        webView.evaluateJavascript(READER_SCRIPT, null)
    }
}
