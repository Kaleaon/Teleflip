package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class DeepLinkRouterTest {
    @Test
    fun testTgProxyIsProxy() {
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("tg://proxy?server=10.0.0.1&port=1080&secret=abc"),
        )
    }

    @Test
    fun testTgSocksIsProxy() {
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("tg://socks?server=10.0.0.1&port=1080"),
        )
    }

    @Test
    fun testHttpsProxyPathsAreProxy() {
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("https://t.me/proxy?server=10.0.0.1&port=1080&secret=abc"),
        )
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("https://t.me/socks?server=10.0.0.1&port=1080"),
        )
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("https://telegram.me/proxy?server=10.0.0.1&port=1080"),
        )
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("http://t.me/proxy?server=10.0.0.1&port=1080"),
        )
    }

    @Test
    fun testChannelLinksAreTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/linkpoint_releases"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://telegram.me/someuser"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://www.t.me/someuser"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://www.telegram.me/someuser"),
        )
    }

    @Test
    fun testInviteAndMessageLinksAreTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/joinchat/abc123"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/+abc123"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/someuser/42"),
        )
    }

    @Test
    fun testBareTelegramHostIsTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/"),
        )
    }

    @Test
    fun testSchemelessTelegramLinkIsTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("t.me/linkpoint_releases"),
        )
    }

    @Test
    fun testTgResolveIsTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("tg://resolve?domain=linkpoint_releases"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("TG://RESOLVE?domain=linkpoint_releases"),
        )
    }

    @Test
    fun testTgBoostIsTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("tg://boost?domain=linkpoint_releases"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("tg://boost?channel=123456789"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("TG://BOOST?domain=linkpoint_releases"),
        )
    }

    @Test
    fun testTgAddlistAndHttpsAddlistAreTelegramInternal() {
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("tg://addlist?slug=workTeam26"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("TG://ADDLIST?slug=workTeam26"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("https://t.me/addlist/workTeam26"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("t.me/addlist/workTeam26"),
        )
    }

    @Test
    fun testTgLoginIsQrLogin() {
        assertEquals(
            DeepLinkDestination.QrLogin,
            DeepLinkRouter.classify("tg://login?token=abc123_XYZ"),
        )
        assertEquals(
            DeepLinkDestination.QrLogin,
            DeepLinkRouter.classify("TG://LOGIN?token=abc123"),
        )
        assertEquals(
            DeepLinkDestination.QrLogin,
            DeepLinkRouter.classify("tg://login"),
        )
    }

    @Test
    fun testOtherTgLinksAreOther() {
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("tg://join?invite=abc123"),
        )
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("tg://msg?text=hello"),
        )
    }

    @Test
    fun testNonTelegramHostsAreOther() {
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("https://example.com/foo"),
        )
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("https://t.me.evil.com/linkpoint_releases"),
        )
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("ftp://t.me/someuser"),
        )
        assertEquals(
            DeepLinkDestination.Other,
            DeepLinkRouter.classify("mailto:someone@example.com"),
        )
    }

    @Test
    fun testUppercaseSchemeAndHostClassify() {
        assertEquals(
            DeepLinkDestination.Proxy,
            DeepLinkRouter.classify("TG://PROXY?server=10.0.0.1&port=1080"),
        )
        assertEquals(
            DeepLinkDestination.TelegramInternal,
            DeepLinkRouter.classify("HTTPS://T.ME/linkpoint_releases"),
        )
    }
}
