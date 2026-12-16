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
        for (type in listOf("email", "url")) {
            val action =
                BrowserFormParser.classify(
                    BrowserFormElement(BrowserElementKind.TEXT, type, "", ""),
                ) as BrowserFormAction.OpenTextDialog
            assertTrue("Expected preferLowercase for $type", action.config.preferLowercase)
            assertFalse("Expected single-line for $type", action.config.multiline)
        }

        for (type in listOf("text", "search", "password", "number", "tel")) {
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
            "window.__teleflip.selectOption(4, 2)",
            BrowserFormParser.buildSelectOptionScript(4, 2),
        )
    }
}
