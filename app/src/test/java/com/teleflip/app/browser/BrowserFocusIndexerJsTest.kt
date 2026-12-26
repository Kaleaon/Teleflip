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
 * 4. Single `innerText` read and `textContent` scoring in `READER_SCRIPT`.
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
    fun testReaderScriptReadsInnerTextOnceAndScoresByTrimmedTextContent() {
        val script =
            """
            var innerTextReads = 0;
            function makeContainer(tc, it) {
              return {
                textContent: tc,
                get innerText() { innerTextReads++; return it; }
              };
            }
            var containers = [
              makeContainer('    \n\t   ', 'whitespace only'),
              makeContainer('Short blurb', 'Short blurb'),
              makeContainer('  Main article body with <tags> & text\nLine 2  ', 'Main article body with <tags> & text\nLine 2')
            ];
            global.document = {
              querySelectorAll: function () { return containers; },
              body: { innerHTML: '' }
            };
            ${BrowserFocusIndexer.READER_SCRIPT}
            console.log(JSON.stringify({
              innerTextReads: innerTextReads,
              html: document.body.innerHTML
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected innerTextReads === 1, got $out", out.contains("\"innerTextReads\":1"))
        assertTrue(
            "Expected escaped article HTML, got $out",
            out.contains("Main article body with &lt;tags&gt; &amp; text<br>Line 2"),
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
