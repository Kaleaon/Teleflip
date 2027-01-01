package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure-JVM Node.js tests for [BrowserFocusIndexer.INSTALL_SCRIPT] accessibility
 * behaviors: idempotent dual-ring focus style injection, DOM focus sync with
 * text-entry guards, minimal mock DOM compatibility, and accessible name/role/state
 * extraction in `highlight()` and `describe()`.
 */
class BrowserFocusAccessibilityJsTest {
    private fun runNode(js: String): String {
        val scriptFile = File.createTempFile("teleflip-a11y-js-test-", ".js")
        try {
            scriptFile.writeText(js)
            val process = ProcessBuilder("node", scriptFile.absolutePath).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText().trim()
            val exitCode = process.waitFor()
            assertEquals("Node script failed (exit $exitCode): $output", 0, exitCode)
            return output
        } finally {
            scriptFile.delete()
        }
    }

    @Test
    fun testFocusStyleInjectionIsIdempotentAndUsesDualColorRing() {
        val script =
            """
            global.window = {};
            global.getComputedStyle = function () { return { visibility: 'visible', display: 'block' }; };
            var appended = [];
            var byId = {};
            global.document = {
              head: {
                appendChild: function (node) {
                  appended.push(node);
                  if (node.id) byId[node.id] = node;
                }
              },
              getElementById: function (id) { return byId[id] || null; },
              createElement: function (tag) { return { tagName: tag.toUpperCase(), id: '', textContent: '' }; },
              querySelectorAll: function () { return []; }
            };
            ${BrowserFocusIndexer.INSTALL_SCRIPT}
            ${BrowserFocusIndexer.INSTALL_SCRIPT}
            var style = byId['${BrowserFocusIndexer.FOCUS_STYLE_ID}'];
            console.log(JSON.stringify({
              count: appended.length,
              hasSelector: Boolean(style && style.textContent.indexOf('[data-teleflip-focus="1"]') !== -1),
              hasBlack: Boolean(style && style.textContent.indexOf('#000000') !== -1),
              hasWhite: Boolean(style && style.textContent.indexOf('#ffffff') !== -1)
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected idempotent single style injection, got $out", out.contains("\"count\":1"))
        assertTrue("Expected marker selector, got $out", out.contains("\"hasSelector\":true"))
        assertTrue("Expected #000000 ring, got $out", out.contains("\"hasBlack\":true"))
        assertTrue("Expected #ffffff ring, got $out", out.contains("\"hasWhite\":true"))
    }

    @Test
    fun testHighlightSyncsDomFocusForNonTextControlsWithFallbackAndGuardsTextInputs() {
        val script =
            """
            global.window = {};
            global.getComputedStyle = function () { return { visibility: 'visible', display: 'block' }; };
            function makeFocusEl(spec) {
              var attrs = spec.attrs || {};
              var calls = [];
              return {
                tagName: spec.tagName,
                type: spec.type || '',
                isContentEditable: Boolean(spec.editable),
                hidden: false,
                disabled: false,
                getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; },
                setAttribute: function (k, v) { attrs[k] = String(v); },
                removeAttribute: function (k) { delete attrs[k]; },
                getBoundingClientRect: function () { return { left: 0, top: 0, right: 20, bottom: 20, width: 20, height: 20 }; },
                scrollIntoView: function () {},
                focus: function (opts) {
                  if (spec.throwOnOptions && opts !== undefined) throw new TypeError('unsupported');
                  calls.push(opts === undefined ? 'no-opts' : Boolean(opts.preventScroll));
                },
                get calls() { return calls; }
              };
            }
            var els = [
              makeFocusEl({ tagName: 'BUTTON' }),
              makeFocusEl({ tagName: 'A', throwOnOptions: true }),
              makeFocusEl({ tagName: 'INPUT', type: 'checkbox', attrs: { type: 'checkbox' } }),
              makeFocusEl({ tagName: 'INPUT', type: 'text', attrs: { type: 'text' } }),
              makeFocusEl({ tagName: 'TEXTAREA' }),
              makeFocusEl({ tagName: 'DIV', editable: true, attrs: { contenteditable: 'true' } })
            ];
            global.document = { querySelectorAll: function () { return els; } };
            ${BrowserFocusIndexer.INSTALL_SCRIPT}
            window.__teleflip.collect();
            for (var i = 0; i < els.length; i++) window.__teleflip.highlight(i);
            console.log(JSON.stringify(els.map(function (e) { return e.calls; })));
            """.trimIndent()
        val out = runNode(script)
        assertEquals("[[true],[\"no-opts\"],[true],[],[],[]]", out)
    }

    @Test
    fun testMinimalMockDomWithoutOptionalApisDoesNotThrow() {
        val script =
            """
            global.window = {};
            global.getComputedStyle = function () { return { visibility: 'visible', display: 'block' }; };
            var minimalEl = {
              tagName: 'A',
              textContent: 'Minimal link',
              hidden: false,
              disabled: false,
              getAttribute: function () { return null; },
              getBoundingClientRect: function () { return { left: 0, top: 0, right: 20, bottom: 20, width: 20, height: 20 }; },
              scrollIntoView: function () {}
            };
            global.document = { querySelectorAll: function () { return [minimalEl]; } };
            ${BrowserFocusIndexer.INSTALL_SCRIPT}
            window.__teleflip.collect();
            var meta = window.__teleflip.highlight(0);
            window.__teleflip.highlight(-1);
            console.log(JSON.stringify(meta));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected Minimal link metadata, got $out", out.contains("\"name\":\"Minimal link\""))
        assertTrue("Expected role link, got $out", out.contains("\"role\":\"link\""))
    }

    private fun semanticsHarnessScript(): String =
        """
        global.window = {};
        global.getComputedStyle = function () { return { visibility: 'visible', display: 'block' }; };
        var byId = { 'lbl-1': { textContent: ' Billing ' }, 'lbl-2': { textContent: 'Address' } };
        var forLabels = { 'email-id': { textContent: 'Email address' } };
        function makeMetaEl(spec) {
          var attrs = spec.attrs || {};
          return {
            id: spec.id || '',
            tagName: spec.tagName,
            type: spec.type || '',
            value: spec.value || '',
            checked: Boolean(spec.checked),
            title: spec.title || '',
            placeholder: spec.placeholder || '',
            textContent: spec.textContent || '',
            hidden: false,
            disabled: false,
            getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; },
            setAttribute: function (k, v) { attrs[k] = String(v); },
            removeAttribute: function (k) { delete attrs[k]; },
            querySelector: function (sel) {
              if (sel === 'img[alt]' && spec.imgAlt) {
                return { getAttribute: function (k) { return k === 'alt' ? spec.imgAlt : null; } };
              }
              return null;
            },
            getBoundingClientRect: function () { return { left: 0, top: 0, right: 20, bottom: 20, width: 20, height: 20 }; },
            scrollIntoView: function () {}
          };
        }
        var els = [
          makeMetaEl({ tagName: 'BUTTON', attrs: { 'aria-labelledby': 'lbl-1 lbl-2', 'aria-expanded': 'false' } }),
          makeMetaEl({ tagName: 'DIV', attrs: { role: 'switch', 'aria-label': 'Dark mode', 'aria-checked': 'true' } }),
          makeMetaEl({ id: 'email-id', tagName: 'INPUT', type: 'email', attrs: { type: 'email' } }),
          makeMetaEl({ tagName: 'A', imgAlt: 'Profile photo' }),
          makeMetaEl({ tagName: 'A', textContent: '  Read   more  ', attrs: { 'aria-current': 'page' } }),
          makeMetaEl({ tagName: 'INPUT', type: 'submit', value: 'Send', attrs: { type: 'submit' } }),
          makeMetaEl({ tagName: 'INPUT', type: 'password', value: 'secret123', placeholder: 'Enter password', attrs: { type: 'password' } }),
          makeMetaEl({ tagName: 'INPUT', type: 'checkbox', checked: true, title: 'Agree to terms', attrs: { type: 'checkbox' } }),
          makeMetaEl({ tagName: 'DIV', attrs: { role: 'tab', 'aria-selected': 'true', 'aria-pressed': 'true' }, textContent: 'Overview' })
        ];
        global.document = {
          getElementById: function (id) { return byId[id] || null; },
          querySelector: function (sel) {
            var m = sel.match(/^label\[for="(.+)"\]$/);
            return m ? (forLabels[m[1]] || null) : null;
          },
          querySelectorAll: function () { return els; }
        };
        ${BrowserFocusIndexer.INSTALL_SCRIPT}
        """.trimIndent()

    @Test
    fun testAccessibleNameRoleAndStatesAcrossAllSourcesAndDescribe() {
        val script =
            """
            ${semanticsHarnessScript()}
            window.__teleflip.collect();
            var described = els.map(function (_, i) { return window.__teleflip.describe(i); });
            els[7].checked = false;
            var toggled = window.__teleflip.describe(7);
            console.log(JSON.stringify({ described: described, toggled: toggled }));
            """.trimIndent()
        val out = runNode(script)
        val expectedEntries =
            listOf(
                """{"index":0,"name":"Billing Address","role":"button","states":["collapsed"]}""",
                """{"index":1,"name":"Dark mode","role":"switch","states":["checked"]}""",
                """{"index":2,"name":"Email address","role":"textbox","states":[]}""",
                """{"index":3,"name":"Profile photo","role":"link","states":[]}""",
                """{"index":4,"name":"Read more","role":"link","states":["current"]}""",
                """{"index":5,"name":"Send","role":"button","states":[]}""",
                """{"index":6,"name":"Enter password","role":"textbox","states":[]}""",
                """{"index":7,"name":"Agree to terms","role":"checkbox","states":["checked"]}""",
                """{"index":8,"name":"Overview","role":"tab","states":["selected","pressed"]}""",
                """"toggled":{"index":7,"name":"Agree to terms","role":"checkbox","states":["unchecked"]}""",
            )
        for (expected in expectedEntries) {
            assertTrue("Expected $expected in $out", out.contains(expected))
        }
    }

    @Test
    fun testDescribeReturnsPlainObjectAndCaps100KbAccessibleNameAt256Chars() {
        val script =
            """
            ${semanticsHarnessScript()}
            var huge = '  ' + 'word '.repeat(25000);
            byId['huge-ref'] = { textContent: huge };
            els = [
              makeMetaEl({ tagName: 'A', textContent: huge }),
              makeMetaEl({ tagName: 'BUTTON', attrs: { 'aria-label': huge } }),
              makeMetaEl({ tagName: 'BUTTON', attrs: { 'aria-labelledby': 'huge-ref' } }),
              makeMetaEl({ tagName: 'TEXTAREA', value: huge })
            ];
            window.__teleflip.collect();
            var results = els.map(function (_, i) { return window.__teleflip.describe(i); });
            var allPlain = results.every(function (r) { return typeof r === 'object' && r !== null; });
            var lengths = results.map(function (r) { return r.name.length; });
            var serializedBytes = Buffer.byteLength(JSON.stringify(results[0]), 'utf8');
            console.log(JSON.stringify({ allPlain: allPlain, lengths: lengths, serializedBytes: serializedBytes }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected plain objects, got $out", out.contains("\"allPlain\":true"))
        assertTrue("Expected all names capped at 256, got $out", out.contains("\"lengths\":[256,256,256,256]"))
    }
}
