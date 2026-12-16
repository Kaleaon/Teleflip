// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserClientCertTest {
    @Test
    fun `don't use a certificate is first in the menu`() {
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.choices.first())
        assertEquals(BrowserClientCert.Choice.CHOOSE, BrowserClientCert.choices.last())
        assertEquals(2, BrowserClientCert.choices.size)
    }

    @Test
    fun `the focused default does not use a certificate`() {
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.defaultChoice)
        assertFalse(BrowserClientCert.opensChooser(BrowserClientCert.defaultChoice))
    }

    @Test
    fun `backing out of the question does not use a certificate`() {
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.choiceForCancel())
        assertFalse(BrowserClientCert.opensChooser(BrowserClientCert.choiceForCancel()))
    }

    @Test
    fun `only choosing to choose opens the chooser`() {
        assertTrue(BrowserClientCert.opensChooser(BrowserClientCert.Choice.CHOOSE))
        assertFalse(BrowserClientCert.opensChooser(BrowserClientCert.Choice.DONT_USE))
    }

    @Test
    fun `the question is asked only while the browser is there`() {
        assertTrue(BrowserClientCert.shouldAsk(activityGone = false))
        assertFalse(BrowserClientCert.shouldAsk(activityGone = true))
    }

    @Test
    fun `a picked certificate is handed over only while the browser is there`() {
        assertTrue(BrowserClientCert.shouldProceed(activityGone = false, aliasChosen = true))
        assertFalse(BrowserClientCert.shouldProceed(activityGone = true, aliasChosen = true))
    }

    @Test
    fun `picking nothing never hands over a certificate`() {
        assertFalse(BrowserClientCert.shouldProceed(activityGone = false, aliasChosen = false))
        assertFalse(BrowserClientCert.shouldProceed(activityGone = true, aliasChosen = false))
    }

    @Test
    fun `menu positions name their choices in order`() {
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.choiceAt(0))
        assertEquals(BrowserClientCert.Choice.CHOOSE, BrowserClientCert.choiceAt(1))
    }

    @Test
    fun `an out of range menu position falls back to not using one`() {
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.choiceAt(2))
        assertEquals(BrowserClientCert.Choice.DONT_USE, BrowserClientCert.choiceAt(-1))
    }

    @Test
    fun `the asking host is named as given`() {
        assertEquals("example.com", BrowserClientCert.hostLabel("example.com"))
        assertEquals("example.com", BrowserClientCert.hostLabel("  example.com  "))
    }

    @Test
    fun `a missing or blank host names no site`() {
        assertNull(BrowserClientCert.hostLabel(null))
        assertNull(BrowserClientCert.hostLabel(""))
        assertNull(BrowserClientCert.hostLabel("   "))
    }

    @Test
    fun `control characters cannot dress up the host`() {
        assertEquals("example.com", BrowserClientCert.hostLabel("exa\u0000mple\u001B.com"))
        assertNull(BrowserClientCert.hostLabel("\u0000\u001B"))
    }

    @Test
    fun `a long host is capped for a small screen`() {
        val label = BrowserClientCert.hostLabel("a".repeat(200) + ".example.com")
        assertEquals(80, label?.length)
    }
}
