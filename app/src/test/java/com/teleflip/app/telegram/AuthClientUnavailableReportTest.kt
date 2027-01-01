// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Slice 1010: submitting a login step while the TDLib client is
 * unavailable must not file a bug report per tap. All twelve auth
 * entry points funnel into handleClientUnavailable, which called
 * AdbReporter.reportError, so a user retrying phone/code/password
 * entry against a still-starting, init-error, or locked client
 * queued an ERROR report every time. The unavailability root cause
 * is already reported where the client is created
 * (ClientLifecycleFlow), and the user already sees the guidance
 * text, so the submit path only logs a warning. The source guard
 * pins reportError/reportCrash out of AuthFlow.
 */
class AuthClientUnavailableReportTest {
    @Test
    fun authSubmitFilesNoBugReports() {
        val source =
            listOf(
                File("src/main/java/com/teleflip/app/telegram/AuthFlow.kt"),
                File("app/src/main/java/com/teleflip/app/telegram/AuthFlow.kt"),
                File("../app/src/main/java/com/teleflip/app/telegram/AuthFlow.kt"),
            ).first { it.exists() }.readText()
        assertFalse(
            "AuthFlow must not file ERROR bug reports on login submit",
            source.contains("reportError"),
        )
        assertFalse(
            "AuthFlow must not file CRASH bug reports on login submit",
            source.contains("reportCrash"),
        )
    }
}
