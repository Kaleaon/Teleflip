// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import com.teleflip.app.browser.BrowserUrlPolicy.UrlAction
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserUrlPolicyTest {
    @Test
    fun testHttpAndHttpsLoadInWebView() {
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("http://example.com"))
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("https://example.com/path?q=1"))
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("HTTPS://EXAMPLE.COM"))
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("https://t.me.evil.com/linkpoint_releases"))
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("https://evil-telegram.me/someuser"))
    }

    @Test
    fun testTelegramDeepLinksOpenInTeleFlip() {
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://t.me/linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("http://t.me/linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://telegram.me/someuser"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://www.t.me/someuser"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://www.telegram.me/someuser"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("HTTPS://T.ME/linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://t.me/proxy?server=10.0.0.1&port=1080"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("https://t.me/socks?server=10.0.0.1&port=1080"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://resolve?domain=linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("TG://RESOLVE?domain=linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://proxy?server=10.0.0.1&port=1080&secret=abc"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://socks?server=10.0.0.1&port=1080"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://boost?domain=linkpoint_releases"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://addlist?slug=workTeam26"))
        assertEquals(UrlAction.OPEN_IN_TELEFLIP, BrowserUrlPolicy.actionFor("tg://login?token=abc123"))
    }

    @Test
    fun testAboutBlankLoadsInWebView() {
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("about:blank"))
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("ABOUT:BLANK"))
    }

    @Test
    fun testPhoneMailGeoMarketAndUnrecognizedTelegramSchemesOpenExternally() {
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("tel:+13095551234"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("TEL:+13095551234"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("mailto:joe@example.com"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("sms:+13095551234"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("smsto:+13095551234"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("tg://join?invite=abc123"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("tg://msg?text=hello"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("geo:37.7749,-122.4194?q=coffee"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("GEO:0,0"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("market://details?id=com.example"))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("MARKET://search?q=maps"))
    }

    @Test
    fun testIntentSchemeUsesIntentUriAction() {
        assertEquals(
            UrlAction.OPEN_INTENT_URI,
            BrowserUrlPolicy.actionFor("intent://scan/#Intent;scheme=zxing;end"),
        )
        assertEquals(
            UrlAction.OPEN_INTENT_URI,
            BrowserUrlPolicy.actionFor("INTENT://maps.example/#Intent;scheme=https;end"),
        )
    }

    @Test
    fun testDangerousSchemesAreBlocked() {
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("file:///sdcard/secret.txt"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("javascript:alert(1)"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("data:text/html,<h1>hi</h1>"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("content://com.example.provider/secret"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("ftp://example.com/file"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("about:config"))
    }

    @Test
    fun testEmptyAndSchemelessUrlsAreBlocked() {
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor(""))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("   "))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("example.com"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor("t.me/linkpoint_releases"))
        assertEquals(UrlAction.BLOCK, BrowserUrlPolicy.actionFor(":foo"))
    }

    @Test
    fun testLeadingAndTrailingSpacesAreTrimmed() {
        assertEquals(UrlAction.LOAD_IN_WEBVIEW, BrowserUrlPolicy.actionFor("  https://example.com  "))
        assertEquals(UrlAction.OPEN_EXTERNALLY, BrowserUrlPolicy.actionFor("  tel:+13095551234  "))
    }
}
