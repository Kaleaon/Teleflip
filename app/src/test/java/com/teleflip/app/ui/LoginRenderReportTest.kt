// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Slice 1009: rendering the login screen must not file bug reports.
 * AuthState.Error is only produced by the AuthFlow 15-second timeout,
 * which already logs one reportWarning at the source; the render
 * branch also called AdbReporter.reportError, so every re-render
 * (navigate, resume, recreate) queued another ERROR report carrying
 * the user-guidance text. A render is a pure function of state, so
 * the source guard pins reportError/reportCrash out of the flow.
 */
class LoginRenderReportTest {
    @Test
    fun loginRenderFilesNoBugReports() {
        val source =
            listOf(
                File("src/main/java/com/teleflip/app/ui/LoginRenderFlow.kt"),
                File("app/src/main/java/com/teleflip/app/ui/LoginRenderFlow.kt"),
                File("../app/src/main/java/com/teleflip/app/ui/LoginRenderFlow.kt"),
            ).first { it.exists() }.readText()
        assertFalse(
            "LoginRenderFlow must not file ERROR bug reports from render",
            source.contains("reportError"),
        )
        assertFalse(
            "LoginRenderFlow must not file CRASH bug reports from render",
            source.contains("reportCrash"),
        )
    }
}
