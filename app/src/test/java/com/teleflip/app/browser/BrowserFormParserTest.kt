package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFormParserTest {
    @Test
    fun parseMetadata_doubleEncodedTextInput() {
        val inner =
            """{"kind":"text","inputType":"text","label":"Search query","value":"hello \"world\"\nline2","selectedIndex":-1,"options":[]}"""
        val rawFromWebView = BrowserFormParser.quoteJsString(inner)

        val element = BrowserFormParser.parseMetadata(rawFromWebView)
        assertEquals(
            BrowserFormElement(
                kind = BrowserElementKind.TEXT,
                inputType = "text",
                label = "Search query",
                value = "hello \"world\"\nline2",
                selectedIndex = -1,
                options = emptyList(),
            ),
            element,
        )
    }

    @Test
    fun parseMetadata_selectWithEnabledAndDisabledOptions() {
        val raw =
            """
            {
              "kind": "select",
              "inputType": "",
              "label": "Color",
              "value": "green",
              "selectedIndex": 1,
              "options": [
                {"index": 0, "label": "Red", "selected": false},
                {"index": 1, "label": "Green", "selected": true},
                {"index": 2, "label": "Unavailable", "selected": false, "disabled": true},
                {"index": 3, "label": "Blue", "selected": false}
              ]
            }
            """.trimIndent()

        val element = BrowserFormParser.parseMetadata(raw)
        assertEquals(BrowserElementKind.SELECT, element?.kind)
        assertEquals("Color", element?.label)
        assertEquals(1, element?.selectedIndex)
        assertEquals(
            listOf(
                BrowserSelectOption(0, "Red", false),
                BrowserSelectOption(1, "Green", true),
                BrowserSelectOption(3, "Blue", false),
            ),
            element?.options,
        )
    }

    @Test
    fun parseMetadata_actionInputTypesNormalizedToAction() {
        for (type in listOf("checkbox", "radio", "submit", "button", "reset", "image", "file", "hidden")) {
            val raw = """{"kind":"text","inputType":"$type","label":"Control","value":""}"""
            val element = BrowserFormParser.parseMetadata(raw)
            assertEquals("Expected $type to be ACTION", BrowserElementKind.ACTION, element?.kind)
            assertEquals(BrowserFormAction.Click, BrowserFormParser.classify(element))
        }
    }

    @Test
    fun parseMetadata_nullBlankOrMalformedReturnsNull() {
        assertNull(BrowserFormParser.parseMetadata(null))
        assertNull(BrowserFormParser.parseMetadata(""))
        assertNull(BrowserFormParser.parseMetadata("   "))
        assertNull(BrowserFormParser.parseMetadata("null"))
        assertNull(BrowserFormParser.parseMetadata("undefined"))
        assertNull(BrowserFormParser.parseMetadata("{not json"))
        assertNull(BrowserFormParser.parseMetadata("\"not an object\""))
    }

    @Test
    fun classify_mapsInputModesCorrectly() {
        val password =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXT, "password", "PIN", "1234"),
            ) as BrowserFormAction.OpenTextDialog
        assertTrue(password.config.secret)
        assertFalse(password.config.numeric)
        assertEquals(KeypadInputType.TEXT, password.config.inputType)
        assertEquals("PIN", password.config.title)
        assertEquals("1234", password.config.initialValue)

        val number =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXT, "number", "", "42"),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(number.config.secret)
        assertTrue(number.config.numeric)
        assertEquals(KeypadInputType.DECIMAL, number.config.inputType)
        assertEquals("Number", number.config.title)

        val tel =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXT, "tel", "Phone", "555"),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(tel.config.secret)
        assertTrue(tel.config.numeric)
        assertEquals(KeypadInputType.PHONE, tel.config.inputType)

        for (type in listOf("text", "email", "url", "search")) {
            val textAction =
                BrowserFormParser.classify(
                    BrowserFormElement(BrowserElementKind.TEXT, type, "", "val"),
                ) as BrowserFormAction.OpenTextDialog
            assertFalse(textAction.config.secret)
            assertFalse(textAction.config.numeric)
            assertEquals(KeypadInputType.TEXT, textAction.config.inputType)
        }

        val textarea =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXTAREA, "", "Comment", "Line 1\nLine 2"),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(textarea.config.secret)
        assertFalse(textarea.config.numeric)
        assertEquals(KeypadInputType.TEXT, textarea.config.inputType)
        assertEquals("Line 1\nLine 2", textarea.config.initialValue)

        val editable =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.CONTENTEDITABLE, "", "Editable note", "Hello"),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(editable.config.secret)
        assertFalse(editable.config.numeric)
        assertEquals(KeypadInputType.TEXT, editable.config.inputType)
        assertEquals("Editable note", editable.config.title)
    }

    @Test
    fun classify_setsPreferLowercaseAndMultilineFlags() {
        for (type in listOf("email", "url", "password")) {
            val action =
                BrowserFormParser.classify(
                    BrowserFormElement(BrowserElementKind.TEXT, type, "", ""),
                ) as BrowserFormAction.OpenTextDialog
            assertTrue("Expected preferLowercase for $type", action.config.preferLowercase)
            assertFalse("Expected single-line for $type", action.config.multiline)
        }

        for (type in listOf("text", "search", "number", "tel")) {
            val action =
                BrowserFormParser.classify(
                    BrowserFormElement(BrowserElementKind.TEXT, type, "", ""),
                ) as BrowserFormAction.OpenTextDialog
            assertFalse("Expected default case for $type", action.config.preferLowercase)
            assertFalse("Expected single-line for $type", action.config.multiline)
        }

        val textarea =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXTAREA, "", "Comment", ""),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(textarea.config.preferLowercase)
        assertTrue(textarea.config.multiline)

        val editable =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.CONTENTEDITABLE, "", "Note", ""),
            ) as BrowserFormAction.OpenTextDialog
        assertFalse(editable.config.preferLowercase)
        assertTrue(editable.config.multiline)
    }

    @Test
    fun classify_selectComputesInitialPageAndFallsBackWhenEmpty() {
        val options =
            (0 until 12).map { i ->
                BrowserSelectOption(index = i, label = "Item ${i + 1}", selected = i == 10)
            }
        val action =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.SELECT, "", "", options = options),
            ) as BrowserFormAction.OpenSelectDialog
        assertEquals("Select option", action.title)
        assertEquals(1, action.initialPage)

        assertEquals("✓ Item 11", BrowserFormParser.formatOptionLabel(options[10]))
        assertEquals("Item 1", BrowserFormParser.formatOptionLabel(options[0]))
        assertEquals("Option 4", BrowserFormParser.formatOptionLabel(BrowserSelectOption(3, "", false)))

        val emptySelect =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.SELECT, "", "Empty", options = emptyList()),
            )
        assertEquals(BrowserFormAction.Click, emptySelect)
    }

    @Test
    fun quoteJsString_escapesQuotesNewlinesScriptTagsAndSeparators() {
        val dangerous = "a\"b\\c\nd\re\tf</script>\u2028\u2029\u0000"
        val quoted = BrowserFormParser.quoteJsString(dangerous)
        assertEquals(
            "\"a\\\"b\\\\c\\nd\\re\\tf\\u003c/script\\u003e\\u2028\\u2029\\u0000\"",
            quoted,
        )
        assertFalse(quoted.contains("</script>"))
        assertFalse(quoted.contains("\n"))
        assertFalse(quoted.contains("\r"))

        // Round-trip through MiniJsonReader via parseMetadata
        val payload = """{"kind":"text","inputType":"text","label":"Test","value":$quoted}"""
        val parsed = BrowserFormParser.parseMetadata(payload)
        assertEquals(dangerous, parsed?.value)
    }

    @Test
    fun scriptBuilders_produceExpectedCalls() {
        assertEquals(
            "window.__teleflip.setValue(3, \"hi\")",
            BrowserFormParser.buildSetValueScript(3, "\"hi\""),
        )
        assertEquals(
            "window.__teleflip.setValue(\"t7\", \"hi\")",
            BrowserFormParser.buildSetValueScript(3, "\"hi\"", "t7"),
        )
        assertEquals(
            "window.__teleflip.selectOption(4, 2)",
            BrowserFormParser.buildSelectOptionScript(4, 2),
        )
        assertEquals(
            "window.__teleflip.selectOption(\"t8\", 2)",
            BrowserFormParser.buildSelectOptionScript(4, 2, "t8"),
        )
        assertEquals(
            "window.__teleflip.setSelectedOptions(5, [0, 2])",
            BrowserFormParser.buildSetSelectedOptionsScript(5, listOf(0, 2)),
        )
        assertEquals(
            "window.__teleflip.setSelectedOptions(\"t9\", [])",
            BrowserFormParser.buildSetSelectedOptionsScript(5, emptyList(), "t9"),
        )
        assertEquals(
            "window.__teleflip && window.__teleflip.clearTarget && window.__teleflip.clearTarget(\"t9\")",
            BrowserFormParser.buildClearTargetScript("t9"),
        )
    }

    @Test
    fun parseMetadata_readsHtml5BoundsMultipleAndTargetToken() {
        val rangeJson =
            """{"kind":"text","inputType":"range","label":"Volume","value":"50","min":"0","max":"100","step":"5","targetToken":"t12"}"""
        val rangeEl = BrowserFormParser.parseMetadata(rangeJson)
        assertEquals("range", rangeEl?.inputType)
        assertEquals("0", rangeEl?.min)
        assertEquals("100", rangeEl?.max)
        assertEquals("5", rangeEl?.step)
        assertEquals("t12", rangeEl?.targetToken)

        val multiSelectJson =
            """
            {
              "kind": "select",
              "inputType": "",
              "label": "Tags",
              "multiple": true,
              "targetToken": "t13",
              "options": [
                {"index": 0, "label": "News", "selected": true},
                {"index": 1, "label": "Tech", "selected": false},
                {"index": 2, "label": "Sports", "selected": true}
              ]
            }
            """.trimIndent()
        val selectEl = BrowserFormParser.parseMetadata(multiSelectJson)
        assertTrue(selectEl?.multiple == true)
        assertEquals("t13", selectEl?.targetToken)
        val action = BrowserFormParser.classify(selectEl) as BrowserFormAction.OpenSelectDialog
        assertTrue(action.multiple)
        assertEquals(listOf(true, false, true), action.options.map { it.selected })
    }

    @Test
    fun classify_configuresHtml5InputTitlesKeypadsAndHints() {
        val cases =
            listOf(
                Triple("date", "Date", "YYYY-MM-DD"),
                Triple("time", "Time", "HH:MM"),
                Triple("datetime-local", "Date & Time", "YYYY-MM-DDTHH:MM"),
                Triple("month", "Month", "YYYY-MM"),
                Triple("week", "Week", "YYYY-Www"),
                Triple("color", "Color", "#RRGGBB"),
            )
        for ((type, expectedTitle, expectedHint) in cases) {
            val action =
                BrowserFormParser.classify(
                    BrowserFormElement(BrowserElementKind.TEXT, type, "", ""),
                ) as BrowserFormAction.OpenTextDialog
            assertEquals("Title mismatch for $type", expectedTitle, action.config.title)
            assertEquals("Hint mismatch for $type", expectedHint, action.config.hint)
            assertEquals("Keypad type mismatch for $type", KeypadInputType.TEXT, action.config.inputType)
            assertEquals("preferLowercase mismatch for $type", type == "color", action.config.preferLowercase)
        }

        val rangeWithStep =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXT, "range", "", "25", min = "10", max = "90", step = "5"),
            ) as BrowserFormAction.OpenTextDialog
        assertEquals("Range", rangeWithStep.config.title)
        assertEquals(KeypadInputType.DECIMAL, rangeWithStep.config.inputType)
        assertTrue(rangeWithStep.config.numeric)
        assertEquals("10–90 (step 5)", rangeWithStep.config.hint)

        val rangeDefault =
            BrowserFormParser.classify(
                BrowserFormElement(BrowserElementKind.TEXT, "range", "Brightness", "50"),
            ) as BrowserFormAction.OpenTextDialog
        assertEquals("Brightness", rangeDefault.config.title)
        assertEquals("0–100", rangeDefault.config.hint)
    }

    @Test
    fun normalizeInputValue_normalizesHtml5InputsAndAllowsEmptyClear() {
        val colorEl = BrowserFormElement(BrowserElementKind.TEXT, "color")
        assertEquals("#ff8800", BrowserFormParser.normalizeInputValue(colorEl, "  FF8800 "))
        assertEquals("#aabbcc", BrowserFormParser.normalizeInputValue(colorEl, "#AABBCC"))
        assertEquals("", BrowserFormParser.normalizeInputValue(colorEl, "   "))

        val dtEl = BrowserFormElement(BrowserElementKind.TEXT, "datetime-local")
        assertEquals("2026-12-18T09:30", BrowserFormParser.normalizeInputValue(dtEl, " 2026-12-18 09:30 "))
        assertEquals("2026-12-18T09:30", BrowserFormParser.normalizeInputValue(dtEl, "2026-12-18t09:30"))

        val weekEl = BrowserFormElement(BrowserElementKind.TEXT, "week")
        assertEquals("2026-W51", BrowserFormParser.normalizeInputValue(weekEl, " 2026-w51 "))

        val dateEl = BrowserFormElement(BrowserElementKind.TEXT, "date")
        assertEquals("2026-12-18", BrowserFormParser.normalizeInputValue(dateEl, " 2026-12-18 "))
        assertEquals("", BrowserFormParser.normalizeInputValue(dateEl, ""))

        val rangeEl = BrowserFormElement(BrowserElementKind.TEXT, "range", min = "10", max = "50")
        assertEquals("10", BrowserFormParser.normalizeInputValue(rangeEl, "2"))
        assertEquals("50", BrowserFormParser.normalizeInputValue(rangeEl, "99"))
        assertEquals("25.5", BrowserFormParser.normalizeInputValue(rangeEl, " 25.5 "))
        assertEquals("", BrowserFormParser.normalizeInputValue(rangeEl, "  "))

        val plainText = BrowserFormElement(BrowserElementKind.TEXT, "text")
        assertEquals("  keep spaces  ", BrowserFormParser.normalizeInputValue(plainText, "  keep spaces  "))
    }

    @Test
    fun parseMetadata_rejectsOversizedPayloadsAbove65536Chars() {
        val oversizedValue = "a".repeat(BrowserFormParser.MAX_METADATA_LENGTH + 1)
        val oversizedPayload = """{"kind":"textarea","inputType":"","label":"Big","value":"$oversizedValue"}"""
        assertNull(BrowserFormParser.parseMetadata(oversizedPayload))

        val huge100kPayload = """{"kind":"textarea","inputType":"","label":"Big","value":"${"x".repeat(100 * 1024)}"}"""
        assertNull(BrowserFormParser.parseMetadata(huge100kPayload))

        val maxEditableValue = "b".repeat(BrowserFocusIndexer.MAX_TEXT_VALUE_LENGTH)
        val boundedPayload = """{"kind":"textarea","inputType":"","label":"Notes","value":"$maxEditableValue"}"""
        val parsed = BrowserFormParser.parseMetadata(boundedPayload)
        assertEquals(BrowserElementKind.TEXTAREA, parsed?.kind)
        assertEquals(BrowserFocusIndexer.MAX_TEXT_VALUE_LENGTH, parsed?.value?.length)
    }

    @Test
    fun parseMetadata_handlesWindowed200OptionSelectPreservingDomIndices() {
        val optionsJson =
            (900 until 1100).joinToString(",") { domIdx ->
                """{"index":$domIdx,"label":"Option $domIdx","selected":${domIdx == 1000}}"""
            }
        val payload =
            """{"kind":"select","inputType":"","label":"Country","value":"opt1000",""" +
                """"selectedIndex":1000,"multiple":false,"targetToken":"t42","options":[$optionsJson]}"""
        assertTrue(payload.length <= BrowserFormParser.MAX_METADATA_LENGTH)

        val element = BrowserFormParser.parseMetadata(payload)
        assertEquals(BrowserElementKind.SELECT, element?.kind)
        assertEquals(200, element?.options?.size)
        assertEquals(900, element?.options?.first()?.index)
        assertEquals(1099, element?.options?.last()?.index)
        assertEquals(1000, element?.options?.first { it.selected }?.index)

        val action = BrowserFormParser.classify(element) as BrowserFormAction.OpenSelectDialog
        assertEquals(100 / 9, action.initialPage)
    }
}
