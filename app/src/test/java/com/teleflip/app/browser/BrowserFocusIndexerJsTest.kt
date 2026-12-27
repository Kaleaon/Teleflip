package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure-JVM tests that execute [BrowserFocusIndexer.INSTALL_SCRIPT] and
 * [BrowserFocusIndexer.READER_SCRIPT] directly in Node.js against a lightweight
 * mock DOM to verify:
 * 1. Exact behavioral parity between JS `stepSpatial` and Kotlin [DpadWebViewController.stepSpatial].
 * 2. O(1) `highlightedEl` outline updates (at most 2 DOM mutations per highlight change).
 * 3. `getComputedStyle(el)` short-circuiting for zero-area elements in `collect()`.
 * 4. Semantic DOM sanitization, safe URL filtering, container unwrapping,
 *    relative typography, and plain-text fallback in `READER_SCRIPT`.
 */
class BrowserFocusIndexerJsTest {
    @Test
    fun testJsStepSpatialMatchesKotlinAcrossGridEdgesAlignmentAndTieBreaks() {
        val grid = gridRects()

        // 3x3 grid from center (index 4)
        for (dir in SpatialDirection.values()) {
            val kotlinCtrl =
                DpadWebViewController().apply {
                    onPageLoaded(grid.size)
                    jumpToLink(5)
                }
            val expected = kotlinCtrl.stepSpatial(grid, dir)
            val (actual, scrolled) = jsStepSpatial(grid, 4, dir)
            assertEquals("Grid parity failed for $dir", expected, actual)
            assertEquals("Expected winner to scrollIntoView for $dir", 1, scrolled)
        }

        // Edge stay-put (top-left UP/LEFT, bottom-right DOWN/RIGHT)
        val edgeCases =
            listOf(
                Triple(0, SpatialDirection.UP, 1),
                Triple(0, SpatialDirection.LEFT, 1),
                Triple(8, SpatialDirection.DOWN, 9),
                Triple(8, SpatialDirection.RIGHT, 9),
            )
        for ((startIdx, dir, oneBased) in edgeCases) {
            val kotlinCtrl =
                DpadWebViewController().apply {
                    onPageLoaded(grid.size)
                    jumpToLink(oneBased)
                }
            val expected = kotlinCtrl.stepSpatial(grid, dir)
            val (actual, scrolled) = jsStepSpatial(grid, startIdx, dir)
            assertEquals("Edge stay-put parity failed for $startIdx $dir", expected, actual)
            assertEquals("Stay-put must not call scrollIntoView", 0, scrolled)
        }

        // Alignment preference: aligned far above (score 40) beats near off-axis (score 45)
        val alignedRects =
            listOf(
                LinkRect(40, 40, 60, 60),
                LinkRect(40, 0, 60, 20),
                LinkRect(80, 35, 100, 55),
            )
        val alignedCtrl = DpadWebViewController().apply { onPageLoaded(alignedRects.size) }
        assertEquals(
            alignedCtrl.stepSpatial(alignedRects, SpatialDirection.UP),
            jsStepSpatial(alignedRects, 0, SpatialDirection.UP).first,
        )

        // Lower-index tie-break: both candidates score 60
        val tieRects =
            listOf(
                LinkRect(40, 40, 60, 60),
                LinkRect(20, 0, 40, 20),
                LinkRect(60, 0, 80, 20),
            )
        val tieCtrl = DpadWebViewController().apply { onPageLoaded(tieRects.size) }
        assertEquals(
            tieCtrl.stepSpatial(tieRects, SpatialDirection.UP),
            jsStepSpatial(tieRects, 0, SpatialDirection.UP).first,
        )

        // Negative viewport coordinates (truncating division parity)
        val negativeRects =
            listOf(
                LinkRect(-15, -15, -4, -4),
                LinkRect(-15, -45, -4, -34),
                LinkRect(10, -25, 21, -14),
            )
        val negCtrl = DpadWebViewController().apply { onPageLoaded(negativeRects.size) }
        assertEquals(
            negCtrl.stepSpatial(negativeRects, SpatialDirection.UP),
            jsStepSpatial(negativeRects, 0, SpatialDirection.UP).first,
        )

        // Guard cases: empty items and out-of-range index return -1
        assertEquals(-1, jsStepSpatial(emptyList(), 0, SpatialDirection.DOWN).first)
        assertEquals(-1, jsStepSpatial(grid, -1, SpatialDirection.DOWN).first)
        assertEquals(-1, jsStepSpatial(grid, 99, SpatialDirection.DOWN).first)
    }

    @Test
    fun testHighlightMutatesAtMostTwoElementsAndClearsOnMinusOneAndCollect() {
        val script =
            """
            ${jsHarnessHeader(rectsToJson(gridRects()))}
            mockEls[0].style.outline = '1px dashed red';
            window.__teleflip.collect();
            window.__teleflip.highlight(0);
            var afterFirst = mockEls.map(function (e) { return e.attrWrites; });
            window.__teleflip.highlight(4);
            var afterSecond = mockEls.map(function (e) { return e.attrWrites; });
            var mutatedBetween1And2 = 0;
            for (var i = 0; i < mockEls.length; i++) {
              if (afterSecond[i] > afterFirst[i]) mutatedBetween1And2++;
            }
            var oldCleared = mockEls[0].getAttribute('data-teleflip-focus') === null;
            var inlineOutlinePreserved = mockEls[0].style.outline === '1px dashed red';
            var newHighlighted = mockEls[4].getAttribute('data-teleflip-focus') === '1';
            window.__teleflip.highlight(-1);
            var clearedByMinusOne = mockEls[4].getAttribute('data-teleflip-focus') === null;
            window.__teleflip.highlight(2);
            window.__teleflip.collect();
            var clearedByCollect = mockEls[2].getAttribute('data-teleflip-focus') === null;
            console.log(JSON.stringify({
              mutatedBetween1And2: mutatedBetween1And2,
              oldCleared: oldCleared,
              inlineOutlinePreserved: inlineOutlinePreserved,
              newHighlighted: newHighlighted,
              clearedByMinusOne: clearedByMinusOne,
              clearedByCollect: clearedByCollect
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected <= 2 DOM mutations, got $out", out.contains("\"mutatedBetween1And2\":2"))
        assertTrue("Expected oldCleared=true, got $out", out.contains("\"oldCleared\":true"))
        assertTrue("Expected inlineOutlinePreserved=true, got $out", out.contains("\"inlineOutlinePreserved\":true"))
        assertTrue("Expected newHighlighted=true, got $out", out.contains("\"newHighlighted\":true"))
        assertTrue("Expected clearedByMinusOne=true, got $out", out.contains("\"clearedByMinusOne\":true"))
        assertTrue("Expected clearedByCollect=true, got $out", out.contains("\"clearedByCollect\":true"))
    }

    @Test
    fun testCollectShortCircuitsGetComputedStyleForZeroAreaElements() {
        val rects =
            listOf(
                // width 0 -> skip getComputedStyle
                LinkRect(0, 0, 0, 10),
                // height 0 -> skip getComputedStyle
                LinkRect(0, 0, 10, 0),
                // visible -> call getComputedStyle
                LinkRect(0, 0, 20, 20),
            )
        val script =
            """
            ${jsHarnessHeader(rectsToJson(rects))}
            var count = window.__teleflip.collect();
            console.log(count + ',' + computedStyleCalls);
            """.trimIndent()
        assertEquals("1,1", runNode(script))
    }

    @Test
    fun testReaderScriptPreservesSemanticDomAndSafeAttributesInsideMain() {
        val out = runNode(readerSemanticDomTestScript())
        for (snippet in READER_EXPECTED_SEMANTIC_SNIPPETS) {
            assertTrue("Expected '$snippet' in $out", out.contains(snippet))
        }
        assertTrue(
            "Expected inline style and handlers stripped, got $out",
            !out.contains("onclick") && !out.contains("onerror") && !out.contains("font-size:9px") && !out.contains("width:900px"),
        )
        assertTrue("Expected no fixed px font-size, got $out", !Regex("font-size\\s*:\\s*\\d+px").containsMatchIn(out))
    }

    @Test
    fun testReaderScriptStripsUnsafeTagsEventAttributesAndJavascriptUrls() {
        val out = runNode(readerUnsafeStripTestScript())
        assertTrue(
            "Expected single <main> without nested <main>, got $out",
            out.startsWith("<main data-teleflip-reader=\"1\">") && !out.substring(1).contains("<main"),
        )
        for (forbidden in READER_FORBIDDEN_SNIPPETS) {
            assertTrue("Expected '$forbidden' to be stripped, got $out", !out.contains(forbidden))
        }
        assertTrue("Expected link text preserved without unsafe href, got $out", out.contains("<a>BadJS</a> <a>TabJS</a> <a>VBS</a> <a>DataLink</a>"))
        assertTrue("Expected img alt preserved without unsafe src, got $out", out.contains("<img alt=\"SafeAlt\">"))
    }

    @Test
    fun testReaderScriptUnwrapsContainersInOrderAndWrapsTextOnlyFallbackInParagraph() {
        val out = runNode(readerUnwrapAndFallbackTestScript())
        assertTrue(
            "Expected unwrapped div/span text wrapped in <p>, got $out",
            out.contains("\"unwrappedHtml\":\"<main data-teleflip-reader=\\\"1\\\"><p>First part and second part</p></main>\""),
        )
        assertTrue(
            "Expected escaped plain-text fallback paragraphs, got $out",
            out.contains("\"fallbackHtml\":\"<main data-teleflip-reader=\\\"1\\\"><p>Line 1 &lt;tag&gt; &amp; more</p><p>Line 2</p></main>\""),
        )
    }

    @Test
    fun testInspectMetadataSetSelectedOptionsAndPinnedTargetsAcrossDomShift() {
        val script =
            """
            ${formControlHarnessHeader()}
            window.__teleflip.collect();
            var rangeMeta = JSON.parse(window.__teleflip.inspect(0));
            var selectMeta = JSON.parse(window.__teleflip.inspect(1));

            // Mutate DOM order and re-index while dialogs would be open
            mockEls = [insertedEl, rangeEl, multiSelectEl];
            window.__teleflip.reindex();

            var wroteRange = window.__teleflip.setValue(rangeMeta.targetToken, '80');
            var wroteMulti = window.__teleflip.setSelectedOptions(selectMeta.targetToken, [2, 3]);
            var multiAfterFirst = multiSelectEl.options.map(function (o) { return o.selected; });

            var clearedMulti = window.__teleflip.setSelectedOptions(selectMeta.targetToken, []);
            var multiAfterClear = multiSelectEl.options.map(function (o) { return o.selected; });

            rangeEl.isConnected = false;
            var wroteDetached = window.__teleflip.setValue(rangeMeta.targetToken, '10');

            var released = window.__teleflip.clearTarget(selectMeta.targetToken);
            var wroteAfterRelease = window.__teleflip.setSelectedOptions(selectMeta.targetToken, [0]);

            console.log(JSON.stringify({
              rangeMin: rangeMeta.min,
              rangeMax: rangeMeta.max,
              rangeStep: rangeMeta.step,
              tokensDistinct: rangeMeta.targetToken !== selectMeta.targetToken,
              selectMultiple: selectMeta.multiple,
              selectOptions: selectMeta.options,
              wroteRange: wroteRange,
              rangeValue: rangeEl.value,
              insertedValue: insertedEl.value,
              wroteMulti: wroteMulti,
              multiAfterFirst: multiAfterFirst,
              clearedMulti: clearedMulti,
              multiAfterClear: multiAfterClear,
              selectEventCount: multiSelectEl.events.length,
              wroteDetached: wroteDetached,
              rangeValueAfterDetached: rangeEl.value,
              released: released,
              wroteAfterRelease: wroteAfterRelease
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected min=0, got $out", out.contains("\"rangeMin\":\"0\""))
        assertTrue("Expected max=100, got $out", out.contains("\"rangeMax\":\"100\""))
        assertTrue("Expected step=5, got $out", out.contains("\"rangeStep\":\"5\""))
        assertTrue("Expected distinct targetTokens, got $out", out.contains("\"tokensDistinct\":true"))
        assertTrue("Expected selectMultiple=true, got $out", out.contains("\"selectMultiple\":true"))
        assertTrue(
            "Expected both selected options in inspect payload, got $out",
            out.contains("{\"index\":0,\"label\":\"Alpha\",\"selected\":true}") &&
                out.contains("{\"index\":2,\"label\":\"Gamma\",\"selected\":true}"),
        )
        assertTrue("Expected pinned range write to succeed, got $out", out.contains("\"wroteRange\":true"))
        assertTrue("Expected range value updated to 80, got $out", out.contains("\"rangeValue\":\"80\""))
        assertTrue("Expected inserted element untouched, got $out", out.contains("\"insertedValue\":\"untouched\""))
        assertTrue("Expected multi-select write to succeed, got $out", out.contains("\"wroteMulti\":true"))
        assertTrue("Expected [false,false,true,true], got $out", out.contains("\"multiAfterFirst\":[false,false,true,true]"))
        assertTrue("Expected empty multi-select write to succeed, got $out", out.contains("\"clearedMulti\":true"))
        assertTrue("Expected [false,false,false,false], got $out", out.contains("\"multiAfterClear\":[false,false,false,false]"))
        assertTrue("Expected 4 events (2x input+change), got $out", out.contains("\"selectEventCount\":4"))
        assertTrue("Expected detached node write to return false, got $out", out.contains("\"wroteDetached\":false"))
        assertTrue("Expected detached node value unchanged, got $out", out.contains("\"rangeValueAfterDetached\":\"80\""))
        assertTrue("Expected clearTarget to return true, got $out", out.contains("\"released\":true"))
        assertTrue("Expected write after clearTarget to return false, got $out", out.contains("\"wroteAfterRelease\":false"))
    }

    @Test
    fun testCollectExcludesNegativeTabindexAndAriaHiddenNodesAndAncestors() {
        val script =
            """
            global.window = {};
            global.getComputedStyle = function () {
              return { visibility: 'visible', display: 'block' };
            };
            function makeNode(id, attrs, hiddenAncestor) {
              return {
                id: id,
                tagName: 'DIV',
                hidden: false,
                disabled: false,
                getAttribute: function (name) {
                  return Object.prototype.hasOwnProperty.call(attrs, name) ? attrs[name] : null;
                },
                closest: function (sel) {
                  if (sel === '[aria-hidden="true"]' && hiddenAncestor) return { id: 'hidden-parent' };
                  return null;
                },
                getBoundingClientRect: function () {
                  return { left: 0, top: 0, right: 20, bottom: 20, width: 20, height: 20 };
                },
                scrollIntoView: function () {},
                style: { outline: '' }
              };
            }
            var nodes = [
              makeNode('neg-tab', { tabindex: '-1' }, false),
              makeNode('neg-tab-2', { tabindex: '-2' }, false),
              makeNode('zero-tab', { tabindex: '0' }, false),
              makeNode('aria-hidden-self', { 'aria-hidden': 'true' }, false),
              makeNode('aria-hidden-child', {}, true),
              makeNode('normal', {}, false)
            ];
            global.document = {
              querySelectorAll: function () { return nodes; }
            };
            ${BrowserFocusIndexer.INSTALL_SCRIPT}
            var count = window.__teleflip.collect();
            console.log(count);
            """.trimIndent()
        assertEquals("2", runNode(script))
    }

    @Test
    fun testReindexPreservesFocusIdentityOnPrependAndHighlightRespectsShouldScroll() {
        val rects =
            listOf(
                LinkRect(0, 0, 20, 20),
                LinkRect(0, 30, 20, 50),
                LinkRect(0, 60, 20, 80),
            )
        val script =
            """
            ${jsHarnessHeader(rectsToJson(rects))}
            window.__teleflip.collect();
            window.__teleflip.highlight(1);
            var targetEl = mockEls[1];
            var scrollBeforeReindex = targetEl.scrolledIntoView;

            // Prepend two new elements before targetEl
            mockEls.unshift(makeEl([0, 90, 20, 110], 98), makeEl([0, 120, 20, 140], 99));
            var reindexed = JSON.parse(window.__teleflip.reindex());
            var scrollAfterReindex = targetEl.scrolledIntoView;

            // Re-highlight at preserved index with shouldScroll = false
            window.__teleflip.highlight(reindexed.preservedIndex, false);
            var scrollAfterNoScrollHighlight = targetEl.scrolledIntoView;
            var outlineStillApplied = targetEl.getAttribute('data-teleflip-focus') === '1';

            // Remove targetEl from DOM and reindex -> preservedIndex should be -1 and focus attribute cleared
            mockEls.splice(reindexed.preservedIndex, 1);
            var afterRemoval = JSON.parse(window.__teleflip.reindex());
            var outlineClearedOnRemoval = targetEl.getAttribute('data-teleflip-focus') === null;

            console.log(JSON.stringify({
              reindexed: reindexed,
              scrollBeforeReindex: scrollBeforeReindex,
              scrollAfterReindex: scrollAfterReindex,
              scrollAfterNoScrollHighlight: scrollAfterNoScrollHighlight,
              outlineStillApplied: outlineStillApplied,
              afterRemoval: afterRemoval,
              outlineClearedOnRemoval: outlineClearedOnRemoval
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected count=5 and preservedIndex=3, got $out", out.contains("\"reindexed\":{\"count\":5,\"preservedIndex\":3}"))
        assertTrue("Expected scrollBeforeReindex=1, got $out", out.contains("\"scrollBeforeReindex\":1"))
        assertTrue("Expected scrollAfterReindex=1, got $out", out.contains("\"scrollAfterReindex\":1"))
        assertTrue("Expected scrollAfterNoScrollHighlight=1, got $out", out.contains("\"scrollAfterNoScrollHighlight\":1"))
        assertTrue("Expected outlineStillApplied=true, got $out", out.contains("\"outlineStillApplied\":true"))
        assertTrue("Expected afterRemoval preservedIndex=-1, got $out", out.contains("\"afterRemoval\":{\"count\":4,\"preservedIndex\":-1}"))
        assertTrue("Expected outlineClearedOnRemoval=true, got $out", out.contains("\"outlineClearedOnRemoval\":true"))
    }

    @Test
    fun testPauseObserverDisconnectsCancelsTimerClearsHighlightAndEmptiesItems() {
        val script =
            """
            var observeCalls = 0;
            var disconnectCalls = 0;
            var observerCallback = null;
            global.MutationObserver = function (cb) {
              observerCallback = cb;
              return {
                observe: function () { observeCalls++; },
                disconnect: function () { disconnectCalls++; }
              };
            };
            var nextTimerId = 1;
            var timers = {};
            var lastDelay = -1;
            var clearTimeoutCalls = 0;
            global.setTimeout = function (fn, delay) {
              var id = nextTimerId++;
              lastDelay = delay;
              timers[id] = fn;
              return id;
            };
            global.clearTimeout = function (id) {
              clearTimeoutCalls++;
              delete timers[id];
            };
            ${jsHarnessHeader(rectsToJson(gridRects()))}
            global.document.body = {};
            var bridgeCounts = [];
            window.${BrowserFocusIndexer.DOM_BRIDGE_NAME} = {
              onDomChanged: function (c) { bridgeCounts.push(c); }
            };
            var initialCount = window.__teleflip.collect();
            window.__teleflip.highlight(2);
            var highlightedBeforePause = mockEls[2].getAttribute('data-teleflip-focus') === '1';
            window.__teleflip.startObserver();
            observerCallback();
            var pendingBeforePause = Object.keys(timers).length;
            window.__teleflip.pauseObserver();
            var pendingAfterPause = Object.keys(timers).length;
            var countAfterPause = window.__teleflip.count();
            var outlineAfterPause = mockEls[2].getAttribute('data-teleflip-focus') || '';
            // Verify resumeObserver re-attaches and debounced callback notifies bridge
            window.__teleflip.resumeObserver();
            observerCallback();
            Object.keys(timers).forEach(function (id) {
              var fn = timers[id];
              delete timers[id];
              fn();
            });
            console.log(JSON.stringify({
              initialCount: initialCount,
              highlightedBeforePause: highlightedBeforePause,
              lastDelay: lastDelay,
              pendingBeforePause: pendingBeforePause,
              pendingAfterPause: pendingAfterPause,
              disconnectCalls: disconnectCalls,
              clearTimeoutCalls: clearTimeoutCalls,
              countAfterPause: countAfterPause,
              outlineAfterPause: outlineAfterPause,
              observeCalls: observeCalls,
              bridgeCounts: bridgeCounts,
              countAfterResume: window.__teleflip.count()
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected initialCount=9, got $out", out.contains("\"initialCount\":9"))
        assertTrue("Expected highlightedBeforePause=true, got $out", out.contains("\"highlightedBeforePause\":true"))
        val expectedDelay = BrowserFocusIndexer.MUTATION_DEBOUNCE_MS
        assertTrue("Expected lastDelay=$expectedDelay, got $out", out.contains("\"lastDelay\":$expectedDelay"))
        assertTrue("Expected pendingBeforePause=1, got $out", out.contains("\"pendingBeforePause\":1"))
        assertTrue("Expected pendingAfterPause=0, got $out", out.contains("\"pendingAfterPause\":0"))
        assertTrue("Expected disconnectCalls=1, got $out", out.contains("\"disconnectCalls\":1"))
        assertTrue("Expected clearTimeoutCalls=1, got $out", out.contains("\"clearTimeoutCalls\":1"))
        assertTrue("Expected countAfterPause=0, got $out", out.contains("\"countAfterPause\":0"))
        assertTrue("Expected empty outlineAfterPause, got $out", out.contains("\"outlineAfterPause\":\"\""))
        assertTrue("Expected observeCalls=2, got $out", out.contains("\"observeCalls\":2"))
        assertTrue("Expected bridgeCounts=[9], got $out", out.contains("\"bridgeCounts\":[9]"))
        assertTrue("Expected countAfterResume=9, got $out", out.contains("\"countAfterResume\":9"))
    }

    @Test
    fun testObserverFiltersIrrelevantMutationsAndSchedulesRelevantOnes() {
        val script =
            """
            var observerCallback = null;
            global.MutationObserver = function (cb) {
              observerCallback = cb;
              return { observe: function () {}, disconnect: function () {} };
            };
            var timerScheduleCount = 0;
            var nextTimerId = 1;
            global.setTimeout = function () { timerScheduleCount++; return nextTimerId++; };
            global.clearTimeout = function () {};
            ${jsHarnessHeader(rectsToJson(gridRects()))}
            global.document.body = {};
            window.__teleflip.collect();
            window.__teleflip.startObserver();

            var textNode = { nodeType: 3 };
            var plainDiv = {
              nodeType: 1,
              tagName: 'DIV',
              matches: function () { return false; },
              querySelector: function () { return null; }
            };
            var interactiveBtn = {
              nodeType: 1,
              tagName: 'BUTTON',
              matches: function () { return true; },
              querySelector: function () { return null; }
            };
            var containerWithLink = {
              nodeType: 1,
              tagName: 'DIV',
              matches: function () { return false; },
              querySelector: function () { return interactiveBtn; }
            };
            var previouslyIndexed = mockEls[0];
            previouslyIndexed.nodeType = 1;
            previouslyIndexed.matches = function () { return false; };

            function fire(records) {
              var before = timerScheduleCount;
              observerCallback(records);
              return timerScheduleCount > before;
            }

            console.log(JSON.stringify({
              emptyRecords: fire([]),
              textAdded: fire([{ type: 'childList', addedNodes: [textNode], removedNodes: [] }]),
              plainDivAdded: fire([{ type: 'childList', addedNodes: [plainDiv], removedNodes: [] }]),
              plainDivRoleAttr: fire([{ type: 'attributes', attributeName: 'role', target: plainDiv }]),
              plainDivDisabledAttr: fire([{ type: 'attributes', attributeName: 'disabled', target: plainDiv }]),
              plainDivHiddenAttr: fire([{ type: 'attributes', attributeName: 'hidden', target: plainDiv }]),
              plainDivAriaHiddenAttr: fire([{ type: 'attributes', attributeName: 'aria-hidden', target: plainDiv }]),
              interactiveAttr: fire([{ type: 'attributes', attributeName: 'disabled', target: interactiveBtn }]),
              previouslyIndexedAttr: fire([{ type: 'attributes', attributeName: 'role', target: previouslyIndexed }]),
              interactiveAdded: fire([{ type: 'childList', addedNodes: [interactiveBtn], removedNodes: [] }]),
              containerRemoved: fire([{ type: 'childList', addedNodes: [], removedNodes: [containerWithLink] }])
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected emptyRecords=false, got $out", out.contains("\"emptyRecords\":false"))
        assertTrue("Expected textAdded=false, got $out", out.contains("\"textAdded\":false"))
        assertTrue("Expected plainDivAdded=false, got $out", out.contains("\"plainDivAdded\":false"))
        assertTrue("Expected plainDivRoleAttr=false, got $out", out.contains("\"plainDivRoleAttr\":false"))
        assertTrue("Expected plainDivDisabledAttr=false, got $out", out.contains("\"plainDivDisabledAttr\":false"))
        assertTrue("Expected plainDivHiddenAttr=true, got $out", out.contains("\"plainDivHiddenAttr\":true"))
        assertTrue("Expected plainDivAriaHiddenAttr=true, got $out", out.contains("\"plainDivAriaHiddenAttr\":true"))
        assertTrue("Expected interactiveAttr=true, got $out", out.contains("\"interactiveAttr\":true"))
        assertTrue("Expected previouslyIndexedAttr=true, got $out", out.contains("\"previouslyIndexedAttr\":true"))
        assertTrue("Expected interactiveAdded=true, got $out", out.contains("\"interactiveAdded\":true"))
        assertTrue("Expected containerRemoved=true, got $out", out.contains("\"containerRemoved\":true"))
    }

    @Test
    fun testCollectAndReindexCancelPendingDebounceTimerAndHighlightNoOpsWhenUnchanged() {
        val script =
            """
            var observerCallback = null;
            global.MutationObserver = function (cb) {
              observerCallback = cb;
              return { observe: function () {}, disconnect: function () {} };
            };
            var nextTimerId = 1;
            var timers = {};
            var clearTimeoutCalls = 0;
            global.setTimeout = function (fn) {
              var id = nextTimerId++;
              timers[id] = fn;
              return id;
            };
            global.clearTimeout = function (id) {
              clearTimeoutCalls++;
              delete timers[id];
            };
            ${jsHarnessHeader(rectsToJson(gridRects()))}
            global.document.body = {};
            mockEls[1].textContent = 'Save';
            window.__teleflip.collect();
            window.__teleflip.startObserver();

            observerCallback();
            var pendingBeforeReindex = Object.keys(timers).length;
            window.__teleflip.reindex();
            var pendingAfterReindex = Object.keys(timers).length;

            observerCallback();
            var pendingBeforeCollect = Object.keys(timers).length;
            window.__teleflip.collect();
            var pendingAfterCollect = Object.keys(timers).length;

            window.__teleflip.highlight(1);
            var writesBeforeNoOp = mockEls[1].attrWrites;
            var focusBeforeNoOp = mockEls[1].focusCalls.length;
            var scrollBeforeNoOp = mockEls[1].scrolledIntoView;
            var described = JSON.parse(window.__teleflip.highlight(1, false));
            var writesAfterNoOp = mockEls[1].attrWrites;
            var focusAfterNoOp = mockEls[1].focusCalls.length;
            var scrollAfterNoOp = mockEls[1].scrolledIntoView;

            console.log(JSON.stringify({
              pendingBeforeReindex: pendingBeforeReindex,
              pendingAfterReindex: pendingAfterReindex,
              pendingBeforeCollect: pendingBeforeCollect,
              pendingAfterCollect: pendingAfterCollect,
              clearTimeoutCalls: clearTimeoutCalls,
              attrWritesDelta: writesAfterNoOp - writesBeforeNoOp,
              focusCallsDelta: focusAfterNoOp - focusBeforeNoOp,
              scrollDelta: scrollAfterNoOp - scrollBeforeNoOp,
              describedIndex: described.index,
              describedName: described.name
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected pendingBeforeReindex=1, got $out", out.contains("\"pendingBeforeReindex\":1"))
        assertTrue("Expected pendingAfterReindex=0, got $out", out.contains("\"pendingAfterReindex\":0"))
        assertTrue("Expected pendingBeforeCollect=1, got $out", out.contains("\"pendingBeforeCollect\":1"))
        assertTrue("Expected pendingAfterCollect=0, got $out", out.contains("\"pendingAfterCollect\":0"))
        assertTrue("Expected clearTimeoutCalls=2, got $out", out.contains("\"clearTimeoutCalls\":2"))
        assertTrue("Expected attrWritesDelta=0, got $out", out.contains("\"attrWritesDelta\":0"))
        assertTrue("Expected focusCallsDelta=0, got $out", out.contains("\"focusCallsDelta\":0"))
        assertTrue("Expected scrollDelta=0, got $out", out.contains("\"scrollDelta\":0"))
        assertTrue("Expected describedIndex=1, got $out", out.contains("\"describedIndex\":1"))
        assertTrue("Expected describedName=Save, got $out", out.contains("\"describedName\":\"Save\""))
    }

    @Test
    fun testPinnedTargetsClearedOnCollectAndPauseObserverWithOptionalPreservation() {
        val script =
            """
            ${formControlHarnessHeader()}
            window.__teleflip.collect();
            var first = JSON.parse(window.__teleflip.inspect(0));
            window.__teleflip.collect();
            var wroteAfterCollect = window.__teleflip.setValue(first.targetToken, '40');

            var active = JSON.parse(window.__teleflip.inspect(0));
            var stale = JSON.parse(window.__teleflip.inspect(1));
            window.__teleflip.pauseObserver(active.targetToken);
            var wrotePreservedOnDialogPause = window.__teleflip.setValue(active.targetToken, '70');
            var wroteStaleOnDialogPause = window.__teleflip.setSelectedOptions(stale.targetToken, [0]);

            window.__teleflip.pauseObserver();
            var wroteAfterFullPause = window.__teleflip.setValue(active.targetToken, '90');

            console.log(JSON.stringify({
              wroteAfterCollect: wroteAfterCollect,
              wrotePreservedOnDialogPause: wrotePreservedOnDialogPause,
              wroteStaleOnDialogPause: wroteStaleOnDialogPause,
              wroteAfterFullPause: wroteAfterFullPause,
              finalRangeValue: rangeEl.value
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected wroteAfterCollect=false, got $out", out.contains("\"wroteAfterCollect\":false"))
        assertTrue("Expected wrotePreservedOnDialogPause=true, got $out", out.contains("\"wrotePreservedOnDialogPause\":true"))
        assertTrue("Expected wroteStaleOnDialogPause=false, got $out", out.contains("\"wroteStaleOnDialogPause\":false"))
        assertTrue("Expected wroteAfterFullPause=false, got $out", out.contains("\"wroteAfterFullPause\":false"))
        assertTrue("Expected finalRangeValue=70, got $out", out.contains("\"finalRangeValue\":\"70\""))
    }
}

private fun runNode(js: String): String {
    val scriptFile = File.createTempFile("teleflip-js-test-", ".js")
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

private fun jsHarnessHeader(rectsJson: String): String =
    """
    global.window = {};
    var computedStyleCalls = 0;
    global.getComputedStyle = function () {
      computedStyleCalls++;
      return { visibility: 'visible', display: 'block' };
    };
    function makeEl(r, idx) {
      var outlineWrites = 0;
      var outlineVal = '';
      var attrWrites = 0;
      var attrs = {};
      var focusCalls = [];
      return {
        idx: idx,
        tagName: 'A',
        hidden: false,
        disabled: false,
        scrolledIntoView: 0,
        getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; },
        setAttribute: function (k, v) { attrWrites++; attrs[k] = String(v); },
        removeAttribute: function (k) { attrWrites++; delete attrs[k]; },
        focus: function (opts) { focusCalls.push(opts || null); },
        getBoundingClientRect: function () {
          return {
            left: r[0], top: r[1], right: r[2], bottom: r[3],
            width: r[2] - r[0], height: r[3] - r[1]
          };
        },
        scrollIntoView: function () { this.scrolledIntoView++; },
        style: {
          get outline() { return outlineVal; },
          set outline(v) { outlineWrites++; outlineVal = v; }
        },
        get outlineWrites() { return outlineWrites; },
        get attrWrites() { return attrWrites; },
        get focusCalls() { return focusCalls; }
      };
    }
    var mockEls = ($rectsJson).map(makeEl);
    global.document = {
      querySelectorAll: function () { return mockEls; }
    };
    ${BrowserFocusIndexer.INSTALL_SCRIPT}
    """.trimIndent()

private fun rectsToJson(rects: List<LinkRect>): String =
    rects.joinToString(prefix = "[", postfix = "]") {
        "[${it.left},${it.top},${it.right},${it.bottom}]"
    }

private fun jsStepSpatial(
    rects: List<LinkRect>,
    startIndex: Int,
    direction: SpatialDirection,
): Pair<Int, Int> {
    val script =
        """
        ${jsHarnessHeader(rectsToJson(rects))}
        window.__teleflip.collect();
        var next = window.__teleflip.stepSpatial($startIndex, '${direction.name}');
        var scrolled = (next >= 0 && next < mockEls.length) ? mockEls[next].scrolledIntoView : 0;
        console.log(next + ',' + scrolled);
        """.trimIndent()
    val parts = runNode(script).split(",")
    return parts[0].toInt() to parts[1].toInt()
}

private fun gridRects(): List<LinkRect> =
    listOf(
        LinkRect(0, 0, 10, 10),
        LinkRect(20, 0, 30, 10),
        LinkRect(40, 0, 50, 10),
        LinkRect(0, 20, 10, 30),
        LinkRect(20, 20, 30, 30),
        LinkRect(40, 20, 50, 30),
        LinkRect(0, 40, 10, 50),
        LinkRect(20, 40, 30, 50),
        LinkRect(40, 40, 50, 50),
    )

private fun formControlHarnessHeader(): String =
    """
    global.window = {};
    global.getComputedStyle = function () { return { visibility: 'visible', display: 'block' }; };
    global.Event = function (type, opts) { this.type = type; this.bubbles = Boolean(opts && opts.bubbles); };
    function makeControl(spec) {
      var attrs = spec.attrs || {};
      var events = [];
      return {
        tagName: spec.tagName,
        type: spec.type || '',
        value: spec.value || '',
        multiple: Boolean(spec.multiple),
        selectedIndex: spec.selectedIndex != null ? spec.selectedIndex : -1,
        options: spec.options || [],
        hidden: false,
        disabled: false,
        isConnected: true,
        events: events,
        getAttribute: function (k) { return Object.prototype.hasOwnProperty.call(attrs, k) ? attrs[k] : null; },
        getBoundingClientRect: function () { return { left: 0, top: 0, right: 40, bottom: 20, width: 40, height: 20 }; },
        scrollIntoView: function () {},
        dispatchEvent: function (ev) { events.push(ev.type); },
        style: { outline: '' }
      };
    }
    var rangeEl = makeControl({
      tagName: 'INPUT',
      type: 'range',
      value: '25',
      attrs: { type: 'range', min: '0', max: '100', step: '5', 'aria-label': 'Volume' }
    });
    var multiSelectEl = makeControl({
      tagName: 'SELECT',
      multiple: true,
      selectedIndex: 0,
      attrs: { 'aria-label': 'Topics' },
      options: [
        { textContent: 'Alpha', selected: true, disabled: false },
        { textContent: 'Beta', selected: false, disabled: true },
        { textContent: 'Gamma', selected: true, disabled: false },
        { textContent: 'Delta', selected: false, disabled: false }
      ]
    });
    var insertedEl = makeControl({
      tagName: 'INPUT',
      type: 'text',
      value: 'untouched',
      attrs: { type: 'text', 'aria-label': 'Banner' }
    });
    var mockEls = [rangeEl, multiSelectEl];
    global.document = { querySelectorAll: function () { return mockEls; } };
    ${BrowserFocusIndexer.INSTALL_SCRIPT}
    """.trimIndent()

private val READER_EXPECTED_SEMANTIC_SNIPPETS =
    listOf(
        "<main data-teleflip-reader=\\\"1\\\" lang=\\\"en\\\" dir=\\\"ltr\\\">",
        "<article lang=\\\"en\\\" dir=\\\"ltr\\\">",
        "<h1>Headline</h1>",
        "<h2>Subhead</h2>",
        "<strong>bold</strong>",
        "<em>italic</em>",
        "<br>",
        "<a href=\\\"https://example.com/post\\\">HTTPS</a>",
        "<a href=\\\"http://example.com/a\\\">HTTP</a>",
        "<a href=\\\"mailto:hi@example.com\\\">Mail</a>",
        "<a href=\\\"/docs/page#top\\\">Relative</a>",
        "<ul><li>Item 1</li></ul>",
        "<ol><li>Step 1</li></ol>",
        "<blockquote><p>Quote</p></blockquote>",
        "<pre><code>var x = 1;</code></pre>",
        "<figure><img src=\\\"https://example.com/pic.png\\\" alt=\\\"Chart\\\"><figcaption>Caption</figcaption></figure>",
        "<div class=\\\"teleflip-reader-table\\\"><table><caption>Metrics</caption>",
        "<thead><tr><th colspan=\\\"2\\\" scope=\\\"col\\\">Metric</th></tr></thead>",
        "<tbody><tr><td rowspan=\\\"1\\\">Zoom</td><td>200%</td></tr></tbody></table></div>",
        "font-size:1.125rem",
        "h1{font-size:1.6em",
        "line-height:1.6",
        "overflow-wrap:break-word",
        "max-width:100%",
    )

private val READER_FORBIDDEN_SNIPPETS =
    listOf(
        "<script", "alert(", "<style", "display:none", "<iframe", "<object", "<embed",
        "<noscript", "<form", "secret form", "<nav", "Menu", "<aside", "Sidebar ad",
        "<svg", "onmouseover", "font-size:22px", "javascript:", "vbscript:", "data:text/html",
    )

private fun readerSemanticDomTestScript(): String =
    """
    ${readerDomHarnessHeader()}
    var article = el('article', { lang: 'en', dir: 'ltr', style: 'font-size:9px', onclick: 'evil()' }, [
      el('h1', { class: 'title', style: 'color:red' }, [txt('Headline')]),
      el('section', {}, [
        el('h2', {}, [txt('Subhead')]),
        el('p', {}, [
          txt('Read '),
          el('strong', {}, [txt('bold')]),
          txt(' and '),
          el('em', {}, [txt('italic')]),
          el('br', {}, []),
          el('a', { href: 'https://example.com/post', onclick: 'steal()' }, [txt('HTTPS')]),
          txt(' '),
          el('a', { href: 'http://example.com/a' }, [txt('HTTP')]),
          txt(' '),
          el('a', { href: 'mailto:hi@example.com' }, [txt('Mail')]),
          txt(' '),
          el('a', { href: '/docs/page#top' }, [txt('Relative')])
        ]),
        el('ul', {}, [el('li', {}, [txt('Item 1')])]),
        el('ol', {}, [el('li', {}, [txt('Step 1')])]),
        el('blockquote', {}, [el('p', {}, [txt('Quote')])]),
        el('pre', {}, [el('code', {}, [txt('var x = 1;')])]),
        el('figure', {}, [
          el('img', { src: 'https://example.com/pic.png', alt: 'Chart', onerror: 'xss()' }, []),
          el('figcaption', {}, [txt('Caption')])
        ]),
        el('table', { style: 'width:900px' }, [
          el('caption', {}, [txt('Metrics')]),
          el('thead', {}, [
            el('tr', {}, [el('th', { scope: 'col', colspan: '2' }, [txt('Metric')])])
          ]),
          el('tbody', {}, [
            el('tr', {}, [
              el('td', { rowspan: '1' }, [txt('Zoom')]),
              el('td', {}, [txt('200%')])
            ])
          ])
        ])
      ])
    ]);
    setupReaderDoc([el('div', {}, [txt('   ')]), article]);
    ${BrowserFocusIndexer.READER_SCRIPT}
    var styleEl = document.getElementById('${BrowserFocusIndexer.READER_STYLE_ID}');
    console.log(JSON.stringify({
      bodyHtml: serializeChildren(document.body),
      styleCss: styleEl ? styleEl.textContent : ''
    }));
    """.trimIndent()

private fun readerUnsafeStripTestScript(): String =
    """
    ${readerDomHarnessHeader()}
    var container = el('main', {}, [
      el('script', {}, [txt('alert(1)')]),
      el('style', {}, [txt('body{display:none}')]),
      el('iframe', { src: 'https://evil.example' }, [txt('frame')]),
      el('object', {}, [txt('obj')]),
      el('embed', {}, []),
      el('noscript', {}, [txt('nojs')]),
      el('form', {}, [el('p', {}, [txt('secret form')])]),
      el('nav', {}, [el('a', { href: '/menu' }, [txt('Menu')])]),
      el('aside', {}, [el('p', {}, [txt('Sidebar ad')])]),
      el('svg', {}, [txt('icon')]),
      el('p', { style: 'font-size:22px', onmouseover: 'evil()' }, [
        el('a', { href: 'javascript:alert(1)' }, [txt('BadJS')]),
        txt(' '),
        el('a', { href: '  java\tscript:alert(2)' }, [txt('TabJS')]),
        txt(' '),
        el('a', { href: 'vbscript:msgbox(1)' }, [txt('VBS')]),
        txt(' '),
        el('a', { href: 'data:text/html,<script>x</script>' }, [txt('DataLink')]),
        txt(' '),
        el('img', { src: 'javascript:alert(3)', alt: 'SafeAlt' }, [])
      ])
    ]);
    setupReaderDoc([container]);
    ${BrowserFocusIndexer.READER_SCRIPT}
    console.log(serializeChildren(document.body));
    """.trimIndent()

private fun readerUnwrapAndFallbackTestScript(): String =
    """
    ${readerDomHarnessHeader()}
    var divTree = el('div', {}, [
      el('div', {}, [el('span', {}, [txt('First ')]), txt('part')]),
      el('div', {}, [txt(' and '), el('span', {}, [txt('second part')])])
    ]);
    setupReaderDoc([divTree]);
    ${BrowserFocusIndexer.READER_SCRIPT}
    var unwrappedHtml = serializeChildren(document.body);

    var plainOnly = [
      { textContent: '   \n\t  ', innerText: 'ignored' },
      { textContent: 'Short', innerText: 'Short' },
      { textContent: '  Line 1 <tag> & more\nLine 2  ', innerText: 'Line 1 <tag> & more\nLine 2' }
    ];
    setupReaderDoc(plainOnly);
    ${BrowserFocusIndexer.READER_SCRIPT}
    var fallbackHtml = serializeChildren(document.body);

    console.log(JSON.stringify({
      unwrappedHtml: unwrappedHtml,
      fallbackHtml: fallbackHtml
    }));
    """.trimIndent()

private fun readerDomHarnessHeader(): String =
    """
    function escHtml(s) {
      return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }
    function escAttr(s) {
      return escHtml(s).replace(/"/g, '&quot;');
    }
    function txt(value) {
      return { nodeType: 3, nodeValue: value, textContent: value };
    }
    function el(tag, attrs, children) {
      var attrMap = {};
      if (attrs) {
        Object.keys(attrs).forEach(function (k) { attrMap[k] = String(attrs[k]); });
      }
      var kids = (children || []).slice();
      var node = {
        nodeType: 1,
        tagName: String(tag).toUpperCase(),
        childNodes: kids,
        attrs: attrMap,
        get id() { return attrMap.id || ''; },
        set id(v) { attrMap.id = String(v); },
        get textContent() {
          return kids.map(function (c) {
            return c.nodeType === 3 ? c.nodeValue : (c.textContent || '');
          }).join('');
        },
        set textContent(v) {
          kids.length = 0;
          if (v) kids.push(txt(String(v)));
        },
        get innerHTML() { return serializeChildren(node); },
        set innerHTML(v) { if (!v) kids.length = 0; },
        getAttribute: function (k) {
          return Object.prototype.hasOwnProperty.call(attrMap, k) ? attrMap[k] : null;
        },
        setAttribute: function (k, v) { attrMap[k] = String(v); },
        appendChild: function (child) { kids.push(child); return child; },
        removeChild: function (child) {
          var idx = kids.indexOf(child);
          if (idx >= 0) kids.splice(idx, 1);
          return child;
        }
      };
      return node;
    }
    function serializeNode(node) {
      if (node.nodeType === 3) return escHtml(node.nodeValue);
      var tag = node.tagName.toLowerCase();
      var out = '<' + tag;
      Object.keys(node.attrs).forEach(function (k) {
        out += ' ' + k + '="' + escAttr(node.attrs[k]) + '"';
      });
      out += '>';
      if (tag === 'img' || tag === 'br') return out;
      out += serializeChildren(node) + '</' + tag + '>';
      return out;
    }
    function serializeChildren(node) {
      return node.childNodes.map(serializeNode).join('');
    }
    function findById(root, id) {
      if (!root || root.nodeType !== 1) return null;
      if (root.attrs.id === id) return root;
      for (var i = 0; i < root.childNodes.length; i++) {
        var found = findById(root.childNodes[i], id);
        if (found) return found;
      }
      return null;
    }
    function setupReaderDoc(containers) {
      var head = el('head', {}, []);
      var body = el('body', {}, []);
      global.document = {
        head: head,
        body: body,
        documentElement: el('html', {}, [head, body]),
        querySelectorAll: function () { return containers; },
        createElement: function (tag) { return el(tag, {}, []); },
        createTextNode: function (value) { return txt(value); },
        getElementById: function (id) { return findById(head, id) || findById(body, id); }
      };
    }
    """.trimIndent()
