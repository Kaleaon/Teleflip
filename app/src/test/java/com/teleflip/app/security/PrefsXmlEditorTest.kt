// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsXmlEditorTest {
    @Test
    fun setStringIntoEmptyMap() {
        assertEquals(
            "<map><string name=\"k\">v</string></map>",
            PrefsXmlEditor.setString("<map/>", "k", "v"),
        )
    }

    @Test
    fun setStringReplacesExistingAndKeepsOthers() {
        val xml =
            "<map><string name=\"k\">old</string>" +
                "<boolean name=\"flag\" value=\"true\" /></map>"
        val out = PrefsXmlEditor.setString(xml, "k", "new")
        assertTrue(out.contains("<string name=\"k\">new</string>"))
        assertFalse(out.contains("old"))
        assertTrue(out.contains("<boolean name=\"flag\" value=\"true\" />"))
    }

    @Test
    fun setStringEscapesValue() {
        val out = PrefsXmlEditor.setString("<map/>", "k", "a<&>\"b")
        assertTrue(out.contains("a&lt;&amp;&gt;&quot;b"))
    }

    @Test
    fun removeDropsBooleanAndStringEntries() {
        val xml =
            "<map><boolean name=\"legacy\" value=\"true\" />" +
                "<string name=\"keep\">x</string></map>"
        val out = PrefsXmlEditor.remove(xml, "legacy")
        assertFalse(out.contains("legacy"))
        assertTrue(out.contains("<string name=\"keep\">x</string>"))
    }

    @Test
    fun removeMissingEntryIsNoOp() {
        val xml = "<map><string name=\"keep\">x</string></map>"
        assertEquals(xml, PrefsXmlEditor.remove(xml, "absent"))
    }

    @Test
    fun setStringOnGarbageStartsFreshMap() {
        assertEquals(
            "<map><string name=\"k\">v</string></map>",
            PrefsXmlEditor.setString("not xml", "k", "v"),
        )
    }
}
