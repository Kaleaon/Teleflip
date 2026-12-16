// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPageErrorsTest {
    @Test
    fun `only errors are kept`() {
        assertEquals(
            "boom",
            BrowserPageErrors.entry(BrowserPageErrors.Level.ERROR, "boom", null, 0),
        )
        for (level in BrowserPageErrors.Level.entries - BrowserPageErrors.Level.ERROR) {
            assertNull(BrowserPageErrors.entry(level, "boom", null, 0))
        }
    }

    @Test
    fun `blank errors are dropped`() {
        assertNull(BrowserPageErrors.entry(BrowserPageErrors.Level.ERROR, null, null, 0))
        assertNull(BrowserPageErrors.entry(BrowserPageErrors.Level.ERROR, "", null, 0))
        assertNull(BrowserPageErrors.entry(BrowserPageErrors.Level.ERROR, " \n\t\u0000 ", null, 0))
    }

    @Test
    fun `text is flattened to one clean line`() {
        assertEquals(
            "a b c",
            BrowserPageErrors.entry(
                BrowserPageErrors.Level.ERROR,
                "  a\n\t b\u0007  c  ",
                null,
                0,
            ),
        )
    }

    @Test
    fun `long text is capped`() {
        val entry =
            BrowserPageErrors.entry(
                BrowserPageErrors.Level.ERROR,
                "x".repeat(500),
                null,
                0,
            )
        assertTrue(entry!!.length <= 160)
        assertTrue(entry.endsWith("…"))
    }

    @Test
    fun `clean web source names its host and line`() {
        assertEquals(
            "example.com: boom (line 42)",
            BrowserPageErrors.entry(
                BrowserPageErrors.Level.ERROR,
                "boom",
                "https://example.com/app.js",
                42,
            ),
        )
    }

    @Test
    fun `other sources are omitted, not shown raw`() {
        assertEquals(
            "boom",
            BrowserPageErrors.entry(
                BrowserPageErrors.Level.ERROR,
                "boom",
                "file:///sdcard/secret.js",
                0,
            ),
        )
        assertEquals(
            "boom (line 3)",
            BrowserPageErrors.entry(BrowserPageErrors.Level.ERROR, "boom", "about:blank", 3),
        )
        assertEquals(
            "boom",
            BrowserPageErrors.entry(
                BrowserPageErrors.Level.ERROR,
                "boom",
                "https://localhost/app.js",
                -1,
            ),
        )
    }

    @Test
    fun `consecutive duplicates are dropped`() {
        val once = BrowserPageErrors.append(emptyList(), "boom")
        assertEquals(listOf("boom"), BrowserPageErrors.append(once, "boom"))
        assertEquals(
            listOf("boom", "bang", "boom"),
            BrowserPageErrors.append(BrowserPageErrors.append(once, "bang"), "boom"),
        )
    }

    @Test
    fun `only the last five errors survive`() {
        var errors = emptyList<String>()
        for (index in 1..7) errors = BrowserPageErrors.append(errors, "error $index")
        assertEquals(
            listOf("error 3", "error 4", "error 5", "error 6", "error 7"),
            errors,
        )
    }
}
