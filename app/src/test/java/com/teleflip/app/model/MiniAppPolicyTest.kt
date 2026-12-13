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

    @Test
    fun parseAppLinkAcceptsTmeForms() {
        val link = MiniAppPolicy.parseAppLink("https://t.me/gamebot/play")
        assertEquals("gamebot", link?.botUsername)
        assertEquals("play", link?.shortName)
        assertEquals("", link?.startParameter)
        assertEquals("play", MiniAppPolicy.parseAppLink("t.me/gamebot/play")?.shortName)
        assertEquals("play", MiniAppPolicy.parseAppLink("https://telegram.me/gamebot/play/")?.shortName)
    }

    @Test
    fun parseAppLinkKeepsStartParameter() {
        val link = MiniAppPolicy.parseAppLink("https://t.me/gamebot/play?startapp=room-42_x")
        assertEquals("room-42_x", link?.startParameter)
        // A start value outside the charset is dropped, not guessed.
        assertEquals("", MiniAppPolicy.parseAppLink("https://t.me/gamebot/play?startapp=a%20b")?.startParameter)
    }

    @Test
    fun parseAppLinkAcceptsTgResolveForm() {
        val link = MiniAppPolicy.parseAppLink("tg://resolve?domain=gamebot&appname=play&startapp=room1")
        assertEquals("gamebot", link?.botUsername)
        assertEquals("play", link?.shortName)
        assertEquals("room1", link?.startParameter)
        assertNull(MiniAppPolicy.parseAppLink("tg://resolve?domain=gamebot"))
    }

    @Test
    fun parseAppLinkRejectsNonAppLinks() {
        assertNull(MiniAppPolicy.parseAppLink(null))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/gamebot"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/channelname/12345"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/proxy?server=x"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/joinchat/abc"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/giftcode/abc123"))
        assertNull(MiniAppPolicy.parseAppLink("t.me/giftcode/abc123"))
        assertNull(MiniAppPolicy.parseAppLink("https://telegram.me/giftcode/abc123"))
        assertNull(MiniAppPolicy.parseAppLink("https://example.com/gamebot/play"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/gamebot/play/extra"))
        assertNull(MiniAppPolicy.parseAppLink("https://t.me/game-bot/play"))
    }

    @Test
    fun entryConfirmTextNamesTheApp() {
        assertTrue(MiniAppPolicy.entryConfirmText("@gamebot/play").contains("@gamebot/play"))
        assertTrue(MiniAppPolicy.entryConfirmText("  ").contains("Mini App"))
    }
}
