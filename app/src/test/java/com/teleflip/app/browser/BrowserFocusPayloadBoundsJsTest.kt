package com.teleflip.app.browser

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM Node.js tests verifying payload bounds and plain-object returns
 * in [BrowserFocusIndexer.INSTALL_SCRIPT] for oversized text values, 100 KB
 * labels, 2,000-option single `<select>` windowing, and oversized `<select multiple>`.
 */
class BrowserFocusPayloadBoundsJsTest {
    @Test
    fun testInspectBoundsTextValuesAndLabelsAndReturnsPlainObject() {
        val script =
            """
            ${formControlHarnessHeader()}
            var okVal = 'a'.repeat(${BrowserFocusIndexer.MAX_TEXT_VALUE_LENGTH});
            var bigVal = 'b'.repeat(${BrowserFocusIndexer.MAX_TEXT_VALUE_LENGTH} + 1);
            var huge100k = 'x'.repeat(100 * 1024);
            var okArea = makeControl({ tagName: 'TEXTAREA', value: okVal, attrs: { 'aria-label': huge100k } });
            var bigArea = makeControl({ tagName: 'TEXTAREA', value: bigVal, attrs: { 'aria-label': 'Notes' } });
            var bigInput = makeControl({ tagName: 'INPUT', type: 'text', value: huge100k, attrs: { type: 'text', 'aria-label': 'Query' } });
            var bigEditable = makeControl({ tagName: 'DIV', attrs: { contenteditable: 'true', 'aria-label': 'Doc' } });
            bigEditable.isContentEditable = true;
            bigEditable.innerText = huge100k;
            mockEls = [okArea, bigArea, bigInput, bigEditable];
            window.__teleflip.collect();
            var m0 = window.__teleflip.inspect(0);
            var m1 = window.__teleflip.inspect(1);
            var m2 = window.__teleflip.inspect(2);
            var m3 = window.__teleflip.inspect(3);
            console.log(JSON.stringify({
              isPlainObject: typeof m0 === 'object' && m0 !== null,
              okKind: m0.kind,
              okValueLen: m0.value.length,
              okLabelLen: m0.label.length,
              bigAreaKind: m1.kind,
              bigAreaValueLen: m1.value.length,
              bigInputKind: m2.kind,
              bigInputValueLen: m2.value.length,
              bigEditKind: m3.kind,
              bigEditValueLen: m3.value.length,
              bigAreaSerializedBytes: Buffer.byteLength(JSON.stringify(m1), 'utf8')
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected plain object, got $out", out.contains("\"isPlainObject\":true"))
        assertTrue("Expected okKind=textarea, got $out", out.contains("\"okKind\":\"textarea\""))
        assertTrue("Expected okValueLen=4096, got $out", out.contains("\"okValueLen\":4096"))
        assertTrue("Expected okLabelLen=256, got $out", out.contains("\"okLabelLen\":256"))
        assertTrue("Expected bigAreaKind=action, got $out", out.contains("\"bigAreaKind\":\"action\""))
        assertTrue("Expected bigAreaValueLen=0, got $out", out.contains("\"bigAreaValueLen\":0"))
        assertTrue("Expected bigInputKind=action, got $out", out.contains("\"bigInputKind\":\"action\""))
        assertTrue("Expected bigInputValueLen=0, got $out", out.contains("\"bigInputValueLen\":0"))
        assertTrue("Expected bigEditKind=action, got $out", out.contains("\"bigEditKind\":\"action\""))
        assertTrue("Expected bigEditValueLen=0, got $out", out.contains("\"bigEditValueLen\":0"))
    }

    @Test
    fun testInspectWindows2000OptionSelectAndFallsBackForOversizedMultiple() {
        val script =
            """
            ${formControlHarnessHeader()}
            function makeBigSelect(selectedIdx, isMultiple) {
              var opts = [];
              for (var i = 0; i < 2000; i++) {
                opts.push({
                  textContent: 'Option ' + i + ' ' + 'z'.repeat(160),
                  selected: i === selectedIdx,
                  disabled: false
                });
              }
              return makeControl({
                tagName: 'SELECT',
                multiple: isMultiple,
                selectedIndex: selectedIdx,
                attrs: { 'aria-label': 'Countries' },
                options: opts
              });
            }
            var startSel = makeBigSelect(0, false);
            var midSel = makeBigSelect(1000, false);
            var endSel = makeBigSelect(1999, false);
            var multiSel = makeBigSelect(5, true);
            mockEls = [startSel, midSel, endSel, multiSel];
            window.__teleflip.collect();
            var mStart = window.__teleflip.inspect(0);
            var mMid = window.__teleflip.inspect(1);
            var mEnd = window.__teleflip.inspect(2);
            var mMulti = window.__teleflip.inspect(3);
            var midSelected = mMid.options.filter(function (o) { return o.selected; });
            var maxLabelLen = mMid.options.reduce(function (acc, o) { return Math.max(acc, o.label.length); }, 0);
            console.log(JSON.stringify({
              startCount: mStart.options.length,
              startFirst: mStart.options[0].index,
              startLast: mStart.options[mStart.options.length - 1].index,
              midCount: mMid.options.length,
              midFirst: mMid.options[0].index,
              midLast: mMid.options[mMid.options.length - 1].index,
              midSelectedIdx: midSelected.length === 1 ? midSelected[0].index : -1,
              endCount: mEnd.options.length,
              endFirst: mEnd.options[0].index,
              endLast: mEnd.options[mEnd.options.length - 1].index,
              maxLabelLen: maxLabelLen,
              multiKind: mMulti.kind,
              multiOptionCount: mMulti.options.length,
              midSerializedBytes: Buffer.byteLength(JSON.stringify(mMid), 'utf8')
            }));
            """.trimIndent()
        val out = runNode(script)
        assertTrue("Expected startCount=200, got $out", out.contains("\"startCount\":200"))
        assertTrue("Expected startFirst=0, got $out", out.contains("\"startFirst\":0"))
        assertTrue("Expected startLast=199, got $out", out.contains("\"startLast\":199"))
        assertTrue("Expected midCount=200, got $out", out.contains("\"midCount\":200"))
        assertTrue("Expected midFirst=900, got $out", out.contains("\"midFirst\":900"))
        assertTrue("Expected midLast=1099, got $out", out.contains("\"midLast\":1099"))
        assertTrue("Expected midSelectedIdx=1000, got $out", out.contains("\"midSelectedIdx\":1000"))
        assertTrue("Expected endCount=200, got $out", out.contains("\"endCount\":200"))
        assertTrue("Expected endFirst=1800, got $out", out.contains("\"endFirst\":1800"))
        assertTrue("Expected endLast=1999, got $out", out.contains("\"endLast\":1999"))
        assertTrue("Expected maxLabelLen=128, got $out", out.contains("\"maxLabelLen\":128"))
        assertTrue("Expected multiKind=action, got $out", out.contains("\"multiKind\":\"action\""))
        assertTrue("Expected multiOptionCount=0, got $out", out.contains("\"multiOptionCount\":0"))
    }
}
