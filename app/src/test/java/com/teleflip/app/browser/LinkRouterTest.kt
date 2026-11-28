package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkRouterTest {
    @Test
    fun testHttpLinkWithWebViewGoesInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("http://example.com", true))
    }

    @Test
    fun testHttpsLinkWithWebViewGoesInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://example.com/some/page", true))
    }

    @Test
    fun testHttpsLinkWithoutWebViewGoesExternal() {
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("https://example.com", false))
    }

    @Test
    fun testHttpLinkWithoutWebViewGoesExternal() {
        assertEquals(LinkDestination.ExternalBrowser, LinkRouter.route("http://example.com", false))
    }

    @Test
    fun testUppercaseSchemeAndHostRouteInApp() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("HTTPS://EXAMPLE.COM/Path", true))
    }

    @Test
    fun testTelegramMeHostsAreInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://t.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://telegram.me/someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("http://www.t.me/joinchat/abc", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://www.telegram.me/someuser", false))
    }

    @Test
    fun testTelegramMeHostIsInternalEvenWithoutWebView() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("https://t.me/someuser", false))
    }

    @Test
    fun testUppercaseTelegramHostIsInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("HTTPS://T.ME/someuser", true))
    }

    @Test
    fun testTgSchemeIsInternal() {
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("tg://resolve?domain=someuser", true))
        assertEquals(LinkDestination.TelegramInternal, LinkRouter.route("tg://join?invite=abc", false))
    }

    @Test
    fun testOtherSchemesAreUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("ftp://example.com/file", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("mailto:someone@example.com", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("tel:+1234567890", true))
    }

    @Test
    fun testEmptyAndGarbageAreUnsupported() {
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("not a url", true))
        assertEquals(LinkDestination.Unsupported, LinkRouter.route("example.com", true))
    }

    @Test
    fun testLookalikeTelegramHostIsNotInternal() {
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://t.me.example.com/x", true))
        assertEquals(LinkDestination.InAppBrowser, LinkRouter.route("https://nottelegram.me/x", true))
    }
}
