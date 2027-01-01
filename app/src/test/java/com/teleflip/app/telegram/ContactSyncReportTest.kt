// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Slice 1020: an ImportContacts server error must not file an ERROR
 * bug report when it is an ordinary server answer (FLOOD_WAIT and
 * friends). The callback treated every non-ImportedContacts object
 * as an "unexpected object" ERROR, so a rate-limited phonebook sync
 * queued a bug report even though TdlibErrorPolicy already classifies
 * that answer as expected. The source guard pins the TdApi.Error
 * branch to the policy: expected answers log a warning, only
 * unexpected ones report.
 */
class ContactSyncReportTest {
    @Test
    fun importContactsServerErrorIsClassifiedBeforeReporting() {
        val source =
            listOf(
                File("src/main/java/com/teleflip/app/telegram/ContactManagementFlow.kt"),
                File("app/src/main/java/com/teleflip/app/telegram/ContactManagementFlow.kt"),
                File("../app/src/main/java/com/teleflip/app/telegram/ContactManagementFlow.kt"),
            ).first { it.exists() }.readText()
        assertTrue(
            "ImportContacts TdApi.Error answers should be classified via TdlibErrorPolicy",
            source.contains("TdlibErrorPolicy.classify(obj.code, obj.message)"),
        )
        assertTrue(
            "Expected ImportContacts errors should log a warning instead of filing a report",
            source.contains("AdbReporter.reportWarning(") &&
                source.contains("\"ImportContacts failed [Code:"),
        )
    }
}
