// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Slice 1011: proxy failover finding every stored proxy unreachable
 * must not file a bug report. Unreachable proxies are a network
 * condition, not an app fault; the failover status already tells
 * the user, and each benchmark result is already logged. Filing an
 * ERROR report queued another bug report on every failover attempt
 * (auth timeouts re-trigger failover), so the exhausted branch
 * only logs a warning. The source guard pins that branch to
 * reportWarning.
 */
class ProxyFailoverReportTest {
    @Test
    fun failoverExhaustedFilesNoBugReport() {
        val source =
            listOf(
                File("src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
                File("app/src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
                File("../app/src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
            ).first { it.exists() }.readText()
        assertFalse(
            "Proxy failover exhaustion must not file an ERROR bug report",
            source.contains("reportError(tag, \"Proxy failover failed"),
        )
        assertTrue(
            "Proxy failover exhaustion should log a warning instead",
            source.contains("reportWarning(tag, \"Proxy failover failed"),
        )
    }

    @Test
    fun savedProxyApplyFailureFilesNoBugReport() {
        // Slice 1012: applySavedProxy runs on every client creation,
        // so a saved proxy TDLib rejects (bad secret, dead server,
        // parameters not set yet) filed an ERROR bug report on every
        // startup. That is a config/network condition the proxy
        // settings already surface, not an app fault.
        val source =
            listOf(
                File("src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
                File("app/src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
                File("../app/src/main/java/com/teleflip/app/telegram/ProxyFlow.kt"),
            ).first { it.exists() }.readText()
        assertFalse(
            "Saved-proxy apply failure must not file an ERROR bug report",
            source.contains("reportError(tag, \"Failed to apply saved proxy"),
        )
        assertTrue(
            "Saved-proxy apply failure should log a warning instead",
            source.contains("reportWarning(tag, \"Failed to apply saved proxy"),
        )
    }
}
