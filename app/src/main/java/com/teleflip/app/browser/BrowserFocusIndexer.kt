package com.teleflip.app.browser

import android.webkit.ValueCallback
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * The injected JavaScript focus indexer and the Kotlin wrappers around it.
 *
 * The indexer collects the page's visible actionable and form elements
 * (`a, button, input, textarea, select, [contenteditable="true"], [contenteditable=""], [role=button], [tabindex]`)
 * into `window.__teleflip`, draws a high-contrast outline around the current
 * one, inspects form metadata, writes submitted form values with bubbling
 * events, and clicks actionable elements on demand. It is the deterministic
 * D-pad navigation layer: native WebView spatial focus is unreliable on
 * real-world pages, so link-jump mode steps through this list instead.
 *
 * Kept in its own object so no JavaScript lives inside the Activity.
 */
object BrowserFocusIndexer {
    /** Debounce window for DOM MutationObserver re-indexing (ms; >= 150 ms for Android Go). */
    internal const val MUTATION_DEBOUNCE_MS = 200

    /** JS interface name for debounced MutationObserver re-index notifications. */
    internal const val DOM_BRIDGE_NAME = "__teleflipDomBridge"

    /** Idempotent injected `<style>` element ID for the dual-color focus ring. */
    internal const val FOCUS_STYLE_ID = "teleflip-focus-ring"

    /** Idempotent injected `<style>` element ID for semantic reader mode typography. */
    internal const val READER_STYLE_ID = "teleflip-reader-style"

    /** Marker attribute applied to the currently focused link-jump element. */
    internal const val FOCUS_ATTR = "data-teleflip-focus"

    /** Maximum length for accessible names and form labels returned across the JS bridge. */
    internal const val MAX_LABEL_LENGTH = 256

    /** Maximum length for each `<select>` option label returned across the JS bridge. */
    internal const val MAX_OPTION_LABEL_LENGTH = 128

    /** Maximum number of enabled `<select>` options serialized in `inspect(i)`. */
    internal const val MAX_SELECT_OPTIONS = 200

    /** Maximum character length for editable text values serialized in `inspect(i)`. */
    internal const val MAX_TEXT_VALUE_LENGTH = 4_096

    /** CSS selector matching native interactive controls and ARIA interactive widgets. */
    internal const val INTERACTIVE_SELECTOR =
        "a[href], button, input, textarea, select, " +
            "[contenteditable=\"true\"], [contenteditable=\"\"], " +
            "[role=\"button\"], [role=\"tab\"], [role=\"checkbox\"], [role=\"radio\"], " +
            "[role=\"switch\"], [role=\"menuitem\"], [role=\"option\"], [role=\"link\"], " +
            "[role=\"combobox\"], [role=\"slider\"], [tabindex]"

    /** Installs `window.__teleflip` on the current page. Idempotent. */
    internal const val INSTALL_SCRIPT =
        """
        window.__teleflip = (function () {
          var items = [];
          var pinnedTargets = {};
          var nextTargetToken = 1;
          var highlightedEl = null;
          var observer = null;
          var debounceTimer = null;
          var observerPaused = false;
          var actionTypes = { button: 1, submit: 1, reset: 1, image: 1, checkbox: 1, radio: 1, file: 1, hidden: 1 };
          function pinTarget(el) {
            var token = 't' + (nextTargetToken++);
            pinnedTargets[token] = el;
            return token;
          }
          function clearTarget(token) {
            if (token != null && Object.prototype.hasOwnProperty.call(pinnedTargets, token)) {
              delete pinnedTargets[token];
              return true;
            }
            return false;
          }
          function resolveTarget(target) {
            var el = typeof target === 'string' ? pinnedTargets[target] : items[target];
            if (!el || el.isConnected === false) return null;
            return el;
          }
          function ensureFocusStyle() {
            if (!document || typeof document.getElementById !== 'function' || typeof document.createElement !== 'function') return;
            if (document.getElementById('$FOCUS_STYLE_ID')) return;
            var parent = document.head || document.documentElement;
            if (!parent || typeof parent.appendChild !== 'function') return;
            var style = document.createElement('style');
            style.id = '$FOCUS_STYLE_ID';
            style.textContent = '$FOCUS_RING_CSS';
            parent.appendChild(style);
          }
          function clearHighlight() {
            if (highlightedEl) {
              if (typeof highlightedEl.removeAttribute === 'function') {
                highlightedEl.removeAttribute('$FOCUS_ATTR');
              }
              highlightedEl = null;
            }
          }
          function isTextEntry(el) {
            var tag = (el.tagName || '').toLowerCase();
            if (tag === 'textarea' || isEditable(el)) return true;
            if (tag === 'input') {
              var type = ((el.getAttribute && el.getAttribute('type')) || el.type || 'text').toLowerCase();
              return !actionTypes[type];
            }
            return false;
          }
          function focusElement(el) {
            if (isTextEntry(el) || typeof el.focus !== 'function') return;
            try { el.focus({ preventScroll: true }); } catch (e) { try { el.focus(); } catch (e2) {} }
          }
          function isEditable(el) {
            return Boolean(el.isContentEditable) ||
              el.getAttribute('contenteditable') === 'true' ||
              el.getAttribute('contenteditable') === '';
          }
          function isDisabled(el) {
            if (el.disabled || el.getAttribute('aria-disabled') === 'true') return true;
            try { if (el.matches && el.matches(':disabled')) return true; } catch (e) {}
            return false;
          }
          function collectItems() {
            return Array.prototype.filter.call(
              document.querySelectorAll('$INTERACTIVE_SELECTOR'),
              function (el) {
                if (el.hidden || isDisabled(el)) return false;
                if (el.getAttribute && el.getAttribute('aria-hidden') === 'true') return false;
                if (el.closest && el.closest('[aria-hidden="true"]')) return false;
                var tabIdx = el.getAttribute && el.getAttribute('tabindex');
                if (tabIdx !== null && tabIdx !== undefined && tabIdx !== '') {
                  var parsedTab = parseInt(tabIdx, 10);
                  if (!isNaN(parsedTab) && parsedTab < 0) return false;
                }
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'input' && ((el.getAttribute('type') || el.type || 'text').toLowerCase() === 'hidden')) {
                  return false;
                }
                var r = el.getBoundingClientRect();
                if (!(r.width > 0 && r.height > 0)) return false;
                var s = getComputedStyle(el);
                return s.visibility !== 'hidden' && s.display !== 'none';
              });
          }
          function cancelPendingReindex() {
            if (debounceTimer) {
              clearTimeout(debounceTimer);
              debounceTimer = null;
            }
          }
          function collect() {
            cancelPendingReindex();
            clearHighlight();
            pinnedTargets = {};
            items = collectItems();
            return items.length;
          }
          function reindexState() {
            cancelPendingReindex();
            var prev = highlightedEl;
            items = collectItems();
            var preservedIndex = prev ? items.indexOf(prev) : -1;
            if (preservedIndex === -1 && prev) {
              clearHighlight();
            }
            return { count: items.length, preservedIndex: preservedIndex };
          }
          function reindex() {
            return JSON.stringify(reindexState());
          }
          function isInteractiveElement(node) {
            if (!node) return false;
            if (node.nodeType != null && node.nodeType !== 1) return false;
            if (node.nodeType == null && !node.tagName) return false;
            if (typeof node.matches === 'function') {
              try { if (node.matches('$INTERACTIVE_SELECTOR')) return true; } catch (e) {}
            }
            return false;
          }
          function nodeContainsInteractive(node) {
            if (isInteractiveElement(node)) return true;
            if (!node || (node.nodeType != null && node.nodeType !== 1)) return false;
            if (typeof node.querySelector === 'function') {
              try { if (node.querySelector('$INTERACTIVE_SELECTOR')) return true; } catch (e) {}
            }
            return false;
          }
          function hasInteractiveNodes(nodes) {
            if (!nodes || !nodes.length) return false;
            for (var i = 0; i < nodes.length; i++) {
              if (nodeContainsInteractive(nodes[i])) return true;
            }
            return false;
          }
          function hasRelevantMutation(records) {
            if (!records) return true;
            for (var i = 0; i < records.length; i++) {
              var rec = records[i];
              if (!rec) continue;
              if (rec.type === 'attributes') {
                var attr = rec.attributeName;
                if (attr === 'hidden' || attr === 'aria-hidden') return true;
                var target = rec.target;
                if (!target) continue;
                if (items.indexOf(target) !== -1 || isInteractiveElement(target)) return true;
                if (attr === 'disabled' && (target.tagName || '').toLowerCase() === 'fieldset') return true;
              } else if (rec.type === 'childList') {
                if (hasInteractiveNodes(rec.addedNodes) || hasInteractiveNodes(rec.removedNodes)) return true;
              }
            }
            return false;
          }
          function scheduleReindex() {
            if (observerPaused) return;
            cancelPendingReindex();
            debounceTimer = setTimeout(function () {
              debounceTimer = null;
              if (observerPaused) return;
              var state = reindexState();
              if (window.$DOM_BRIDGE_NAME && typeof window.$DOM_BRIDGE_NAME.onDomChanged === 'function') {
                window.$DOM_BRIDGE_NAME.onDomChanged(state.count, state.preservedIndex);
              }
            }, $MUTATION_DEBOUNCE_MS);
          }
          function startObserver() {
            observerPaused = false;
            if (typeof MutationObserver !== 'function' || !document.body) return false;
            if (observer) observer.disconnect();
            observer = new MutationObserver(function (records) {
              if (hasRelevantMutation(records)) scheduleReindex();
            });
            observer.observe(document.body, {
              childList: true,
              subtree: true,
              attributes: true,
              attributeFilter: ['hidden', 'disabled', 'aria-disabled', 'aria-hidden', 'role', 'tabindex', 'href']
            });
            return true;
          }
          function pauseObserver(preserveToken) {
            observerPaused = true;
            cancelPendingReindex();
            if (observer) { observer.disconnect(); observer = null; }
            clearHighlight();
            if (preserveToken != null && Object.prototype.hasOwnProperty.call(pinnedTargets, preserveToken)) {
              var preserved = pinnedTargets[preserveToken];
              pinnedTargets = {};
              pinnedTargets[preserveToken] = preserved;
            } else {
              pinnedTargets = {};
            }
            items = [];
          }
          function resumeObserver() {
            return startObserver();
          }
          $FORM_INSPECT_SCRIPT
          $FOCUS_SEMANTICS_SCRIPT
          function fireEvents(el, types) {
            for (var t = 0; t < types.length; t++) {
              var ev;
              if (typeof Event === 'function') {
                ev = new Event(types[t], { bubbles: true, cancelable: true });
              } else {
                ev = document.createEvent('Event');
                ev.initEvent(types[t], true, true);
              }
              el.dispatchEvent(ev);
            }
          }
          function setValue(target, val) {
            var el = resolveTarget(target);
            if (!el) return false;
            var tag = (el.tagName || '').toLowerCase();
            if (tag === 'input') {
              var inputProto = window.HTMLInputElement && window.HTMLInputElement.prototype;
              var inputDesc = inputProto && Object.getOwnPropertyDescriptor(inputProto, 'value');
              if (inputDesc && inputDesc.set) {
                inputDesc.set.call(el, val);
              } else {
                el.value = val;
              }
              fireEvents(el, ['input', 'change']);
              return true;
            }
            if (tag === 'textarea') {
              var areaProto = window.HTMLTextAreaElement && window.HTMLTextAreaElement.prototype;
              var areaDesc = areaProto && Object.getOwnPropertyDescriptor(areaProto, 'value');
              if (areaDesc && areaDesc.set) {
                areaDesc.set.call(el, val);
              } else {
                el.value = val;
              }
              fireEvents(el, ['input', 'change']);
              return true;
            }
            if (isEditable(el)) {
              el.textContent = val;
              fireEvents(el, ['input', 'change']);
              return true;
            }
            return false;
          }
          function selectOption(target, optIndex) {
            var el = resolveTarget(target);
            if (!el || (el.tagName || '').toLowerCase() !== 'select') return false;
            if (optIndex < 0 || optIndex >= el.options.length) return false;
            if (el.options[optIndex].disabled) return false;
            el.selectedIndex = optIndex;
            fireEvents(el, ['input', 'change']);
            return true;
          }
          function setSelectedOptions(target, indices) {
            var el = resolveTarget(target);
            if (!el || (el.tagName || '').toLowerCase() !== 'select') return false;
            var wanted = {};
            if (Array.isArray(indices)) {
              for (var k = 0; k < indices.length; k++) {
                wanted[indices[k]] = true;
              }
            }
            for (var j = 0; j < el.options.length; j++) {
              var opt = el.options[j];
              if (!opt.disabled) {
                opt.selected = Boolean(wanted[j]);
              }
            }
            fireEvents(el, ['input', 'change']);
            return true;
          }
          function highlight(i, shouldScroll) {
            var el = items[i];
            if (el && el === highlightedEl && shouldScroll === false) {
              return describe(i);
            }
            clearHighlight();
            if (!el) return null;
            ensureFocusStyle();
            if (typeof el.setAttribute === 'function') {
              el.setAttribute('$FOCUS_ATTR', '1');
            }
            focusElement(el);
            if (shouldScroll !== false) {
              el.scrollIntoView({ block: 'center' });
            }
            highlightedEl = el;
            return describe(i);
          }
          function centerOf(el) {
            var r = el.getBoundingClientRect();
            return {
              x: ((Math.round(r.left) + Math.round(r.right)) / 2) | 0,
              y: ((Math.round(r.top) + Math.round(r.bottom)) / 2) | 0
            };
          }
          function stepSpatial(currentIndex, direction) {
            if (!items.length || currentIndex < 0 || currentIndex >= items.length) return -1;
            var vertical = direction === 'UP' || direction === 'DOWN';
            if (!vertical && direction !== 'LEFT' && direction !== 'RIGHT') return -1;
            var cur = centerOf(items[currentIndex]);
            var bestIndex = -1;
            var bestScore = Infinity;
            for (var i = 0; i < items.length; i++) {
              if (i === currentIndex) continue;
              var c = centerOf(items[i]);
              var dx = c.x - cur.x;
              var dy = c.y - cur.y;
              var inDir =
                direction === 'UP' ? dy < 0 :
                direction === 'DOWN' ? dy > 0 :
                direction === 'LEFT' ? dx < 0 : dx > 0;
              if (!inDir) continue;
              var primary = vertical ? Math.abs(dy) : Math.abs(dx);
              var perpendicular = vertical ? Math.abs(dx) : Math.abs(dy);
              var score = primary + perpendicular;
              if (score < bestScore) {
                bestScore = score;
                bestIndex = i;
              }
            }
            if (bestIndex === -1) return currentIndex;
            highlight(bestIndex);
            return bestIndex;
          }
          function rects() {
            return JSON.stringify(items.map(function (el) {
              var r = el.getBoundingClientRect();
              return [Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom)];
            }));
          }
          ensureFocusStyle();
          return {
            collect: collect,
            reindex: reindex,
            highlight: highlight,
            describe: describe,
            stepSpatial: stepSpatial,
            rects: rects,
            inspect: inspect,
            setValue: setValue,
            selectOption: selectOption,
            setSelectedOptions: setSelectedOptions,
            clearTarget: clearTarget,
            startObserver: startObserver,
            pauseObserver: pauseObserver,
            resumeObserver: resumeObserver,
            count: function () { return items.length; },
            click: function (i) { var el = items[i]; if (el) { el.click(); return true; } return false; }
          };
        })();
        """

    /**
     * Reader mode: clones and sanitizes semantic HTML elements from the page's
     * largest text-bearing container into a `<main>` landmark styled with
     * relative typography (`rem`/`em`) so WebView font scaling stays intact.
     * Preserves headings, lists, tables, images with `alt`, and safe links while
     * stripping scripts, styles, forms, inline styles, event handlers, and
     * unsafe URLs. Toggle off by reloading the page.
     */
    internal const val READER_SCRIPT = READER_MODE_SCRIPT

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

    /** Outlines link [index], syncs DOM focus, and optionally returns accessible metadata. Pass -1 to clear. */
    fun highlight(
        webView: WebView,
        index: Int,
        scrollIntoView: Boolean = true,
        onResult: ((BrowserFocusMetadata?) -> Unit)? = null,
    ) {
        val script =
            if (scrollIntoView) {
                "window.__teleflip.highlight($index)"
            } else {
                "window.__teleflip.highlight($index, false)"
            }
        if (onResult == null) {
            webView.evaluateJavascript(script, null)
        } else {
            webView.evaluateJavascript(
                script,
                ValueCallback { raw -> onResult(BrowserLinkAnnouncer.parseMetadata(raw, index)) },
            )
        }
    }

    /**
     * Steps spatially in [direction] from [currentIndex] inside WebView JS,
     * highlighting and scrolling the winning element into view in the same call.
     * Delivers `-1` if `window.__teleflip` is missing, `items` is empty,
     * [currentIndex] is out of range, or the result is not an integer.
     */
    fun stepSpatial(
        webView: WebView,
        currentIndex: Int,
        direction: SpatialDirection,
        onIndex: (Int) -> Unit,
    ) {
        val script =
            "window.__teleflip && window.__teleflip.stepSpatial " +
                "? window.__teleflip.stepSpatial($currentIndex, '${direction.name}') : -1"
        webView.evaluateJavascript(
            script,
            ValueCallback { result -> onIndex(result?.trim()?.toIntOrNull() ?: -1) },
        )
    }

    /**
     * Fetches the viewport rects of the collected links, in `collect()` order.
     * Delivers an empty list when the page has no indexer or the result
     * cannot be parsed — the caller falls back to DOM-order stepping.
     */
    fun rects(
        webView: WebView,
        onRects: (List<LinkRect>) -> Unit,
    ) {
        webView.evaluateJavascript(
            "window.__teleflip.rects()",
            ValueCallback { result -> onRects(parseRects(result)) },
        )
    }

    /** Clicks link [index] (follows it, submits it, or focuses its input). */
    fun click(
        webView: WebView,
        index: Int,
    ) {
        webView.evaluateJavascript("window.__teleflip.click($index)", null)
    }

    /** Inspects element [index] and returns raw JSON metadata via [onResult]. */
    fun inspect(
        webView: WebView,
        index: Int,
        onResult: (String?) -> Unit,
    ) {
        webView.evaluateJavascript(
            "window.__teleflip && window.__teleflip.inspect ? window.__teleflip.inspect($index) : null",
            ValueCallback { result -> onResult(result) },
        )
    }

    /** Writes [value] to text/textarea/contenteditable element [index] (or pinned [targetToken]) and dispatches input/change events. */
    fun setValue(
        webView: WebView,
        index: Int,
        value: String,
        targetToken: String = "",
    ) {
        val quoted = JSONObject.quote(value) ?: BrowserFormParser.quoteJsString(value)
        webView.evaluateJavascript(BrowserFormParser.buildSetValueScript(index, quoted, targetToken), null)
    }

    /** Selects [optionIndex] on `<select>` element [index] (or pinned [targetToken]) and dispatches input/change events. */
    fun selectOption(
        webView: WebView,
        index: Int,
        optionIndex: Int,
        targetToken: String = "",
    ) {
        webView.evaluateJavascript(BrowserFormParser.buildSelectOptionScript(index, optionIndex, targetToken), null)
    }

    /** Replaces the page body with sanitized semantic reader content in relative typography. */
    fun enableReaderMode(webView: WebView) {
        webView.evaluateJavascript(READER_SCRIPT, null)
    }
}

/** Re-collects actionable elements while preserving highlighted element identity without scrolling. */
fun BrowserFocusIndexer.reindex(
    webView: WebView,
    onResult: (count: Int, preservedIndex: Int) -> Unit,
) {
    webView.evaluateJavascript(
        "window.__teleflip && window.__teleflip.reindex ? window.__teleflip.reindex() : null",
        ValueCallback { result ->
            val (count, preservedIndex) = parseReindexResult(result)
            onResult(count, preservedIndex)
        },
    )
}

/**
 * Steps spatially in [direction] from [currentIndex] inside WebView JS and
 * returns both the winning index and its accessible metadata in a single call.
 */
fun BrowserFocusIndexer.stepSpatialWithMetadata(
    webView: WebView,
    currentIndex: Int,
    direction: SpatialDirection,
    onResult: (Int, BrowserFocusMetadata?) -> Unit,
) {
    val script =
        "(function(){if(!window.__teleflip||!window.__teleflip.stepSpatial)return -1;" +
            "var r=window.__teleflip.stepSpatial($currentIndex, '${direction.name}');" +
            "return r>=0&&window.__teleflip.describe?window.__teleflip.describe(r):r;})()"
    webView.evaluateJavascript(
        script,
        ValueCallback { raw ->
            val (index, metadata) = BrowserLinkAnnouncer.parseStepSpatialResult(raw)
            onResult(index, metadata)
        },
    )
}

/** Looks up accessible name, role, and state metadata for element [index]. */
fun BrowserFocusIndexer.describe(
    webView: WebView,
    index: Int,
    onResult: (BrowserFocusMetadata?) -> Unit,
) {
    val script =
        "window.__teleflip && window.__teleflip.describe ? window.__teleflip.describe($index) : null"
    webView.evaluateJavascript(
        script,
        ValueCallback { raw -> onResult(BrowserLinkAnnouncer.parseMetadata(raw, index)) },
    )
}

private const val FOCUS_RING_CSS =
    "[data-teleflip-focus=\"1\"]{" +
        "outline:3px solid #000000!important;" +
        "outline-offset:2px!important;" +
        "box-shadow:0 0 0 2px #ffffff,0 0 0 5px #000000!important;" +
        "}"

private const val READER_STYLE_CSS =
    "html{font-size:100%!important;}" +
        "html,body{margin:0;padding:0;background:#000000;color:#ffffff;}" +
        "main[data-teleflip-reader=\"1\"]{" +
        "font-size:1.125rem;line-height:1.6;padding:0.75rem;" +
        "color:#ffffff;background:#000000;" +
        "overflow-wrap:break-word;word-wrap:break-word;" +
        "max-width:100%;box-sizing:border-box;" +
        "}" +
        "main[data-teleflip-reader=\"1\"] h1{font-size:1.6em;line-height:1.25;margin:0.75em 0 0.4em;}" +
        "main[data-teleflip-reader=\"1\"] h2{font-size:1.35em;line-height:1.3;margin:0.75em 0 0.4em;}" +
        "main[data-teleflip-reader=\"1\"] h3{font-size:1.15em;line-height:1.35;margin:0.65em 0 0.35em;}" +
        "main[data-teleflip-reader=\"1\"] h4," +
        "main[data-teleflip-reader=\"1\"] h5," +
        "main[data-teleflip-reader=\"1\"] h6{font-size:1.05em;line-height:1.4;margin:0.6em 0 0.3em;}" +
        "main[data-teleflip-reader=\"1\"] p{margin:0.6em 0;}" +
        "main[data-teleflip-reader=\"1\"] a[href]{color:#7cc4ff;text-decoration:underline;}" +
        "main[data-teleflip-reader=\"1\"] ul,main[data-teleflip-reader=\"1\"] ol{padding-left:1.4em;margin:0.5em 0;}" +
        "main[data-teleflip-reader=\"1\"] blockquote{" +
        "margin:0.75em 0;padding-left:0.75em;border-left:0.2em solid #888888;" +
        "}" +
        "main[data-teleflip-reader=\"1\"] pre{overflow-x:auto;max-width:100%;font-size:0.9em;}" +
        "main[data-teleflip-reader=\"1\"] code{font-size:0.9em;}" +
        "main[data-teleflip-reader=\"1\"] img,main[data-teleflip-reader=\"1\"] figure{max-width:100%;height:auto;}" +
        "main[data-teleflip-reader=\"1\"] .teleflip-reader-table{overflow-x:auto;max-width:100%;margin:0.75em 0;}" +
        "main[data-teleflip-reader=\"1\"] table{border-collapse:collapse;max-width:100%;}" +
        "main[data-teleflip-reader=\"1\"] th,main[data-teleflip-reader=\"1\"] td{" +
        "border:1px solid #666666;padding:0.35em 0.5em;text-align:left;" +
        "}"

private const val READER_SANITIZER_SCRIPT =
    """
          var ALLOWED_TAGS = {
            main: 1, article: 1, section: 1,
            h1: 1, h2: 1, h3: 1, h4: 1, h5: 1, h6: 1,
            p: 1, ul: 1, ol: 1, li: 1,
            blockquote: 1, pre: 1, code: 1, strong: 1, em: 1,
            a: 1, img: 1,
            table: 1, thead: 1, tbody: 1, tr: 1, th: 1, td: 1, caption: 1,
            figure: 1, figcaption: 1, br: 1
          };
          var DROP_TAGS = {
            script: 1, style: 1, iframe: 1, object: 1, embed: 1,
            noscript: 1, form: 1, nav: 1, aside: 1, svg: 1
          };
          var BLOCK_TAGS = {
            article: 1, section: 1,
            h1: 1, h2: 1, h3: 1, h4: 1, h5: 1, h6: 1,
            p: 1, ul: 1, ol: 1, blockquote: 1, pre: 1,
            table: 1, figure: 1
          };
          function cleanSafeUrl(raw, allowMailto) {
            if (!raw) return null;
            var cleaned = String(raw).replace(/[\u0000-\u001f\u007f]+/g, '').trim();
            if (!cleaned) return null;
            if (/^https?:/i.test(cleaned)) return cleaned;
            if (allowMailto && /^mailto:/i.test(cleaned)) return cleaned;
            if (/^(\/|#|\?)/.test(cleaned)) return cleaned;
            return !/^[a-z][a-z0-9+.-]*:/i.test(cleaned) ? cleaned : null;
          }
          function copySafeAttrs(src, dst, tag) {
            if (typeof src.getAttribute !== 'function') return;
            var lang = src.getAttribute('lang');
            if (lang) dst.setAttribute('lang', lang);
            var dir = src.getAttribute('dir');
            if (dir) dst.setAttribute('dir', dir);
            if (tag === 'a') {
              var href = cleanSafeUrl(src.getAttribute('href'), true);
              if (href) dst.setAttribute('href', href);
            } else if (tag === 'img') {
              var imgSrc = cleanSafeUrl(src.getAttribute('src'), false);
              if (imgSrc) dst.setAttribute('src', imgSrc);
              var alt = src.getAttribute('alt');
              if (alt !== null && alt !== undefined) dst.setAttribute('alt', alt);
            } else if (tag === 'th' || tag === 'td') {
              var colspan = src.getAttribute('colspan');
              if (colspan) dst.setAttribute('colspan', colspan);
              var rowspan = src.getAttribute('rowspan');
              if (rowspan) dst.setAttribute('rowspan', rowspan);
              if (tag === 'th') {
                var scope = src.getAttribute('scope');
                if (scope) dst.setAttribute('scope', scope);
              }
            }
          }
          function sanitizeInto(node, parent, state) {
            if (!node) return;
            if (node.nodeType === 3) {
              var val = node.nodeValue != null ? node.nodeValue : (node.textContent || '');
              if (val) {
                parent.appendChild(document.createTextNode(val));
                if (val.trim()) state.hasContent = true;
              }
              return;
            }
            if (node.nodeType !== 1) return;
            var tag = (node.tagName || '').toLowerCase();
            if (!tag || DROP_TAGS[tag]) return;
            var kids = node.childNodes || [];
            if (tag === 'main' || !ALLOWED_TAGS[tag]) {
              for (var i = 0; i < kids.length; i++) {
                sanitizeInto(kids[i], parent, state);
              }
              return;
            }
            if (BLOCK_TAGS[tag]) state.hasBlock = true;
            if (tag === 'img') state.hasContent = true;
            var clone = document.createElement(tag);
            copySafeAttrs(node, clone, tag);
            if (tag !== 'img' && tag !== 'br') {
              for (var j = 0; j < kids.length; j++) {
                sanitizeInto(kids[j], clone, state);
              }
            }
            if (tag === 'table') {
              var wrap = document.createElement('div');
              wrap.setAttribute('class', 'teleflip-reader-table');
              wrap.appendChild(clone);
              parent.appendChild(wrap);
            } else {
              parent.appendChild(clone);
            }
          }
    """

private const val READER_MODE_SCRIPT =
    """
    (function () {
      if (!document || !document.body) return;
      var best = null, bestLen = 0;
      var els = document.querySelectorAll('article, main, div, section');
      for (var i = 0; i < els.length; i++) {
        var tc = els[i].textContent;
        if (!tc) continue;
        var trimmed = tc.trim();
        if (!trimmed) continue;
        var len = trimmed.length;
        if (len > bestLen) { bestLen = len; best = els[i]; }
      }
      if (!best) return;
      function ensureReaderStyle() {
        if (typeof document.createElement !== 'function') return;
        if (typeof document.getElementById === 'function' && document.getElementById('${BrowserFocusIndexer.READER_STYLE_ID}')) return;
        var parent = document.head || document.documentElement || document.body;
        if (!parent || typeof parent.appendChild !== 'function') return;
        var style = document.createElement('style');
        style.id = '${BrowserFocusIndexer.READER_STYLE_ID}';
        style.textContent = '$READER_STYLE_CSS';
        parent.appendChild(style);
      }
      $READER_SANITIZER_SCRIPT
      var main = document.createElement('main');
      main.setAttribute('data-teleflip-reader', '1');
      copySafeAttrs(best, main, 'main');
      var state = { hasBlock: false, hasContent: false };
      if (best.nodeType === 1 && best.childNodes && best.childNodes.length) {
        sanitizeInto(best, main, state);
      }
      if (!state.hasContent) {
        var fallback = (best.innerText || best.textContent || '').trim();
        if (!fallback) return;
        var lines = fallback.split(/\r?\n+/);
        for (var f = 0; f < lines.length; f++) {
          var line = lines[f].trim();
          if (!line) continue;
          var fp = document.createElement('p');
          fp.appendChild(document.createTextNode(line));
          main.appendChild(fp);
        }
      } else if (!state.hasBlock && main.childNodes && main.childNodes.length) {
        var wrapP = document.createElement('p');
        var moved = [];
        for (var m = 0; m < main.childNodes.length; m++) {
          moved.push(main.childNodes[m]);
        }
        if (typeof main.removeChild === 'function') {
          for (var r = 0; r < moved.length; r++) main.removeChild(moved[r]);
        } else {
          main.innerHTML = '';
        }
        for (var a = 0; a < moved.length; a++) wrapP.appendChild(moved[a]);
        main.appendChild(wrapP);
      }
      document.body.innerHTML = '';
      ensureReaderStyle();
      document.body.appendChild(main);
    })();
    """

private const val FORM_INSPECT_SCRIPT =
    """
          var MAX_LABEL_LEN = ${BrowserFocusIndexer.MAX_LABEL_LENGTH};
          var MAX_OPTION_LABEL_LEN = ${BrowserFocusIndexer.MAX_OPTION_LABEL_LENGTH};
          var MAX_SELECT_OPTIONS = ${BrowserFocusIndexer.MAX_SELECT_OPTIONS};
          var MAX_VALUE_LEN = ${BrowserFocusIndexer.MAX_TEXT_VALUE_LENGTH};
          function truncateText(raw, maxLen) {
            if (raw == null) return '';
            var s = String(raw);
            var rawCap = maxLen * 4;
            if (s.length > rawCap) s = s.slice(0, rawCap);
            s = s.replace(/\s+/g, ' ').trim();
            return s.length > maxLen ? s.slice(0, maxLen) : s;
          }
          function cleanLabelText(lbl) {
            if (typeof lbl.cloneNode !== 'function') return truncateText(lbl.textContent, MAX_LABEL_LEN);
            var clone = lbl.cloneNode(true);
            var controls = clone.querySelectorAll ? clone.querySelectorAll('input, textarea, select, button') : [];
            for (var c = 0; c < controls.length; c++) controls[c].remove();
            return truncateText(clone.textContent, MAX_LABEL_LEN);
          }
          function associatedLabelText(el) {
            if (el.labels && el.labels.length > 0) {
              var lt = cleanLabelText(el.labels[0]);
              if (lt) return lt;
            }
            if (el.id && typeof document.querySelector === 'function') {
              var lbl = document.querySelector('label[for="' + el.id.replace(/"/g, '\\"') + '"]');
              if (lbl) {
                var txt = cleanLabelText(lbl);
                if (txt) return txt;
              }
            }
            var parentLabel = el.closest && el.closest('label');
            if (parentLabel) {
              var pt = cleanLabelText(parentLabel);
              if (pt) return pt;
            }
            return '';
          }
          function labelFor(el) {
            var aria = el.getAttribute && el.getAttribute('aria-label');
            var ariaText = truncateText(aria, MAX_LABEL_LEN);
            if (ariaText) return ariaText;
            var assoc = associatedLabelText(el);
            if (assoc) return truncateText(assoc, MAX_LABEL_LEN);
            return truncateText(el.placeholder || el.name || el.title || '', MAX_LABEL_LEN);
          }
          function inspect(i) {
            var el = items[i];
            if (!el) return null;
            var tag = (el.tagName || '').toLowerCase();
            var type = tag === 'input' ? ((el.getAttribute('type') || el.type || 'text').toLowerCase()) : '';
            var kind = 'action';
            var value = '';
            var options = [];
            var selectedIndex = -1;
            var multiple = false;
            var min = '';
            var max = '';
            var step = '';
            if (tag === 'textarea') {
              var rawAreaVal = el.value || '';
              if (rawAreaVal.length <= MAX_VALUE_LEN) {
                kind = 'textarea';
                value = rawAreaVal;
              }
            } else if (tag === 'select') {
              kind = 'select';
              selectedIndex = el.selectedIndex;
              multiple = Boolean(el.multiple);
              var rawSelectVal = el.value || '';
              value = rawSelectVal.length > MAX_LABEL_LEN ? rawSelectVal.slice(0, MAX_LABEL_LEN) : rawSelectVal;
              var elOptions = el.options || [];
              var enabledIndices = [];
              var selectedEnabledPos = -1;
              for (var j = 0; j < elOptions.length; j++) {
                var opt = elOptions[j];
                if (!opt.disabled) {
                  if (multiple && enabledIndices.length >= MAX_SELECT_OPTIONS) {
                    kind = 'action';
                    value = '';
                    selectedIndex = -1;
                    multiple = false;
                    enabledIndices = [];
                    break;
                  }
                  var isSelected = opt.selected != null ? Boolean(opt.selected) : j === el.selectedIndex;
                  if (isSelected && selectedEnabledPos === -1) {
                    selectedEnabledPos = enabledIndices.length;
                  }
                  enabledIndices.push(j);
                }
              }
              if (kind === 'select') {
                var totalEnabled = enabledIndices.length;
                var winStart = 0;
                var winEnd = totalEnabled;
                if (totalEnabled > MAX_SELECT_OPTIONS) {
                  var center = selectedEnabledPos >= 0 ? selectedEnabledPos : 0;
                  winStart = center - (MAX_SELECT_OPTIONS >> 1);
                  if (winStart < 0) winStart = 0;
                  winEnd = winStart + MAX_SELECT_OPTIONS;
                  if (winEnd > totalEnabled) {
                    winEnd = totalEnabled;
                    winStart = winEnd - MAX_SELECT_OPTIONS;
                  }
                }
                for (var w = winStart; w < winEnd; w++) {
                  var domIdx = enabledIndices[w];
                  var wOpt = elOptions[domIdx];
                  var wSelected = wOpt.selected != null ? Boolean(wOpt.selected) : domIdx === el.selectedIndex;
                  options.push({
                    index: domIdx,
                    label: truncateText(wOpt.textContent || wOpt.label || wOpt.value || '', MAX_OPTION_LABEL_LEN),
                    selected: wSelected
                  });
                }
              }
            } else if (tag === 'input') {
              if (!actionTypes[type]) {
                var rawInputVal = el.value || '';
                if (rawInputVal.length <= MAX_VALUE_LEN) {
                  kind = 'text';
                  value = rawInputVal;
                  min = truncateText((el.getAttribute && el.getAttribute('min')) || '', MAX_OPTION_LABEL_LEN);
                  max = truncateText((el.getAttribute && el.getAttribute('max')) || '', MAX_OPTION_LABEL_LEN);
                  step = truncateText((el.getAttribute && el.getAttribute('step')) || '', MAX_OPTION_LABEL_LEN);
                }
              }
            } else if (isEditable(el)) {
              var rawEditVal = el.innerText || el.textContent || '';
              if (rawEditVal.length <= MAX_VALUE_LEN) {
                kind = 'contenteditable';
                value = rawEditVal;
              }
            }
            var targetToken = pinTarget(el);
            return {
              kind: kind,
              inputType: type,
              label: labelFor(el),
              value: value,
              selectedIndex: selectedIndex,
              multiple: multiple,
              min: min,
              max: max,
              step: step,
              targetToken: targetToken,
              options: options
            };
          }
    """

private const val FOCUS_SEMANTICS_SCRIPT =
    """
          function accessibleName(el) {
            var tag = (el.tagName || '').toLowerCase();
            var type = tag === 'input' ? (((el.getAttribute && el.getAttribute('type')) || el.type || 'text').toLowerCase()) : '';
            var labelledBy = el.getAttribute && el.getAttribute('aria-labelledby');
            if (labelledBy && labelledBy.trim() && typeof document.getElementById === 'function') {
              var ids = labelledBy.trim().split(/\s+/);
              var parts = [];
              var totalLen = 0;
              for (var k = 0; k < ids.length && totalLen < MAX_LABEL_LEN; k++) {
                var ref = document.getElementById(ids[k]);
                if (ref) {
                  var rt = truncateText(ref.textContent, MAX_LABEL_LEN);
                  if (rt) {
                    parts.push(rt);
                    totalLen += rt.length + 1;
                  }
                }
              }
              if (parts.length) return truncateText(parts.join(' '), MAX_LABEL_LEN);
            }
            var aria = el.getAttribute && el.getAttribute('aria-label');
            var ariaText = truncateText(aria, MAX_LABEL_LEN);
            if (ariaText) return ariaText;
            var assoc = associatedLabelText(el);
            if (assoc) return truncateText(assoc, MAX_LABEL_LEN);
            if (tag === 'input' && type === 'image') {
              var imgAlt = truncateText((el.getAttribute && el.getAttribute('alt')) || el.alt || '', MAX_LABEL_LEN);
              if (imgAlt) return imgAlt;
            }
            if (typeof el.querySelector === 'function') {
              var img = el.querySelector('img[alt]');
              if (img) {
                var innerAlt = truncateText((img.getAttribute && img.getAttribute('alt')) || img.alt || '', MAX_LABEL_LEN);
                if (innerAlt) return innerAlt;
              }
            }
            if (tag !== 'input' && tag !== 'select' && tag !== 'textarea') {
              var txt = truncateText(el.textContent, MAX_LABEL_LEN);
              if (txt) return txt;
            }
            if ((tag === 'input' && type !== 'password' && type !== 'hidden') || tag === 'textarea') {
              var val = truncateText(el.value, MAX_LABEL_LEN);
              if (val) return val;
            }
            var title = truncateText((el.getAttribute && el.getAttribute('title')) || el.title || '', MAX_LABEL_LEN);
            if (title) return title;
            return truncateText((el.getAttribute && el.getAttribute('placeholder')) || el.placeholder || '', MAX_LABEL_LEN);
          }
          function computeRole(el) {
            var explicit = ((el.getAttribute && el.getAttribute('role')) || '').trim().toLowerCase();
            if (explicit) return explicit.split(/\s+/)[0];
            var tag = (el.tagName || '').toLowerCase();
            if (tag === 'a') return 'link';
            if (tag === 'button') return 'button';
            if (tag === 'textarea') return 'textbox';
            if (tag === 'select') return el.multiple ? 'listbox' : 'combobox';
            if (tag === 'input') {
              var type = ((el.getAttribute && el.getAttribute('type')) || el.type || 'text').toLowerCase();
              if (type === 'checkbox') return 'checkbox';
              if (type === 'radio') return 'radio';
              if (type === 'button' || type === 'submit' || type === 'reset' || type === 'image' || type === 'file') return 'button';
              if (type === 'range') return 'slider';
              if (type === 'search') return 'searchbox';
              return 'textbox';
            }
            return isEditable(el) ? 'textbox' : '';
          }
          function computeStates(el) {
            var states = [];
            var tag = (el.tagName || '').toLowerCase();
            var type = tag === 'input' ? (((el.getAttribute && el.getAttribute('type')) || el.type || 'text').toLowerCase()) : '';
            var ac = el.getAttribute && el.getAttribute('aria-checked');
            if (ac === 'true') states.push('checked');
            else if (ac === 'false') states.push('unchecked');
            else if (ac === 'mixed') states.push('mixed');
            else if (tag === 'input' && (type === 'checkbox' || type === 'radio')) states.push(el.checked ? 'checked' : 'unchecked');
            var ae = el.getAttribute && el.getAttribute('aria-expanded');
            if (ae === 'true') states.push('expanded');
            else if (ae === 'false') states.push('collapsed');
            var as = el.getAttribute && el.getAttribute('aria-selected');
            if (as === 'true') states.push('selected');
            else if (as === 'false') states.push('not_selected');
            var ap = el.getAttribute && el.getAttribute('aria-pressed');
            if (ap === 'true') states.push('pressed');
            else if (ap === 'false') states.push('not_pressed');
            else if (ap === 'mixed' && states.indexOf('mixed') === -1) states.push('mixed');
            var cur = el.getAttribute && el.getAttribute('aria-current');
            if (cur && cur !== 'false') states.push('current');
            return states;
          }
          function describe(i) {
            var el = items[i];
            if (!el) return null;
            return { index: i, name: accessibleName(el), role: computeRole(el), states: computeStates(el) };
          }
    """

/** Updates selected option indices on a `<select multiple>` element and dispatches input/change events. */
internal fun setBrowserSelectedOptions(
    webView: WebView,
    index: Int,
    optionIndices: List<Int>,
    targetToken: String = "",
) {
    webView.evaluateJavascript(BrowserFormParser.buildSetSelectedOptionsScript(index, optionIndices, targetToken), null)
}

/** Releases a pinned DOM element reference stored by `window.__teleflip.inspect`. */
internal fun clearBrowserFormTarget(
    webView: WebView,
    targetToken: String,
) {
    if (targetToken.isBlank()) return
    webView.evaluateJavascript(BrowserFormParser.buildClearTargetScript(targetToken), null)
}

/**
 * Single lifecycle predicate gating the injected DOM `MutationObserver`.
 * Returns true only when JavaScript is enabled, light and reader modes are
 * off, link-jump mode is active, the activity is resumed, and the address
 * bar does not hold focus.
 */
internal fun shouldObserveBrowserDom(
    javaScriptEnabled: Boolean,
    lightModeOn: Boolean,
    readerModeOn: Boolean,
    mode: BrowserMode,
    activityResumed: Boolean,
    addressBarHasFocus: Boolean,
): Boolean {
    val jsEligible = javaScriptEnabled && !lightModeOn && !readerModeOn
    val linkJumpEligible = mode == BrowserMode.LINK_JUMP && activityResumed && !addressBarHasFocus
    return jsEligible && linkJumpEligible
}

/** Starts the debounced DOM MutationObserver on [webView]. */
internal fun startBrowserDomObserver(webView: WebView) {
    webView.evaluateJavascript("window.__teleflip && window.__teleflip.startObserver && window.__teleflip.startObserver()", null)
}

/** Pauses the DOM MutationObserver while the activity is paused or a form dialog is open. */
internal fun pauseBrowserDomObserver(
    webView: WebView,
    preserveTargetToken: String = "",
) {
    val script =
        if (preserveTargetToken.isBlank()) {
            "window.__teleflip && window.__teleflip.pauseObserver && window.__teleflip.pauseObserver()"
        } else {
            val quoted = BrowserFormParser.quoteJsString(preserveTargetToken)
            "window.__teleflip && window.__teleflip.pauseObserver && window.__teleflip.pauseObserver($quoted)"
        }
    webView.evaluateJavascript(script, null)
}

/** Resumes the DOM MutationObserver when the activity resumes. */
internal fun resumeBrowserDomObserver(webView: WebView) {
    webView.evaluateJavascript("window.__teleflip && window.__teleflip.resumeObserver && window.__teleflip.resumeObserver()", null)
}

/**
 * Lightweight JS bridge receiving debounced DOM element counts from the
 * page's `MutationObserver` and forwarding them to the UI thread.
 */
internal class BrowserDomObserverBridge(
    private val webView: WebView,
    private val onDomChangedUi: (Int, Int) -> Unit,
) {
    private val jsBridge =
        object {
            @android.webkit.JavascriptInterface
            fun onDomChanged(
                count: Int,
                preservedIndex: Int,
            ) {
                webView.post { onDomChangedUi(count, preservedIndex) }
            }
        }

    fun attach() {
        webView.addJavascriptInterface(jsBridge, BrowserFocusIndexer.DOM_BRIDGE_NAME)
    }

    fun detach() {
        webView.removeJavascriptInterface(BrowserFocusIndexer.DOM_BRIDGE_NAME)
    }
}

/**
 * Parses the `evaluateJavascript` result of `reindex()`: a JSON object (or
 * JSON-quoted string holding one) with `count` and `preservedIndex` fields.
 */
private fun parseReindexResult(result: String?): Pair<Int, Int> {
    if (result.isNullOrBlank() || result.trim() == "null") return 0 to -1
    return try {
        val obj =
            when (val value = JSONTokener(result).nextValue()) {
                is String -> JSONObject(value)
                is JSONObject -> value
                else -> return 0 to -1
            }
        obj.optInt("count", 0) to obj.optInt("preservedIndex", -1)
    } catch (ignored: JSONException) {
        0 to -1
    }
}

/**
 * Parses the `evaluateJavascript` result of `rects()`: a JSON-quoted
 * string holding an array of `[left, top, right, bottom]` quads.
 * Any failure — null, blank, malformed, or a short quad — yields an
 * empty list, never a throw out of the callback.
 */
private fun parseRects(result: String?): List<LinkRect> {
    if (result.isNullOrBlank()) return emptyList()
    return try {
        val json =
            when (val value = JSONTokener(result).nextValue()) {
                is String -> value
                else -> result.trim()
            }
        val array = JSONArray(json)
        val rects = mutableListOf<LinkRect>()
        for (i in 0 until array.length()) {
            val quad = array.optJSONArray(i) ?: return emptyList()
            if (quad.length() != 4) return emptyList()
            rects.add(
                LinkRect(quad.getInt(0), quad.getInt(1), quad.getInt(2), quad.getInt(3)),
            )
        }
        rects
    } catch (ignored: JSONException) {
        emptyList()
    }
}
