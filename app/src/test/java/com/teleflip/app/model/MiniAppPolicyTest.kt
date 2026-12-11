// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppPolicyTest {
    @Test
    fun openableUrlAcceptsHttpsWithHost() {
        val url = "https://app.example.com/play#tgWebAppData=abc"
        assertEquals(url, MiniAppPolicy.openableUrl(url))
        assertEquals(url, MiniAppPolicy.openableUrl("  $url  "))
    }

    @Test
    fun openableUrlRejectsNonHttpsBlankAndSpaced() {
        assertNull(MiniAppPolicy.openableUrl(null))
        assertNull(MiniAppPolicy.openableUrl(""))
        assertNull(MiniAppPolicy.openableUrl("http://app.example.com/"))
        assertNull(MiniAppPolicy.openableUrl("tg://resolve?domain=bot"))
        assertNull(MiniAppPolicy.openableUrl("https://app.example.com/a b"))
        assertNull(MiniAppPolicy.openableUrl("https:///no-host"))
    }

    @Test
    fun hostOfStripsPortPathAndUserinfo() {
        assertEquals("app.example.com", MiniAppPolicy.hostOf("https://App.Example.com:8443/x?y=1"))
        assertEquals("app.example.com", MiniAppPolicy.hostOf("https://user@app.example.com/"))
        assertNull(MiniAppPolicy.hostOf("https://localhost/"))
        assertNull(MiniAppPolicy.hostOf("not a url"))
    }

    @Test
    fun buttonLabelMarksMiniApp() {
        assertEquals("🌐 Play (Mini App)", MiniAppPolicy.buttonLabel(" Play "))
        assertEquals("🌐 Mini App (Mini App)", MiniAppPolicy.buttonLabel("  "))
    }

    @Test
    fun confirmTextShowsHostNeverSignedUrl() {
        val text = MiniAppPolicy.confirmText("Play", "https://app.example.com/x#tgWebAppData=secret")
        assertTrue(text.contains("app.example.com"))
        assertTrue(!text.contains("secret"))
        assertTrue(MiniAppPolicy.confirmText("", "junk").contains("an unknown site"))
    }

    @Test
    fun failureLabelKeepsDetailWhenPresent() {
        assertEquals("Could not open this Mini App", MiniAppPolicy.failureLabel(null))
        assertEquals("Could not open this Mini App: BOT_INVALID", MiniAppPolicy.failureLabel(" BOT_INVALID "))
    }
}
