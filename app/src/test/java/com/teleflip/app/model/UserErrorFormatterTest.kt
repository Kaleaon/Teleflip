package com.teleflip.app.model

import android.content.ActivityNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class UserErrorFormatterTest {
    @Test
    fun formatExceptionMapsCommonFileStoragePermissionAndDialerErrors() {
        val security =
            UserErrorFormatter.formatException(
                SecurityException("Permission Denial: reading content://media/external/file/42"),
                "Could not open file.",
            )
        assertTrue(security.contains("Permission", ignoreCase = true))
        assertFalse(security.contains("content://"))

        val notFound =
            UserErrorFormatter.formatException(
                FileNotFoundException("/storage/emulated/0/Download/secret.jpg (No such file or directory)"),
                "Could not open file.",
            )
        assertTrue(notFound.contains("not be found", ignoreCase = true))
        assertFalse(notFound.contains("/storage/"))

        val io =
            UserErrorFormatter.formatException(
                IOException("ENOSPC: write failed at /data/user/0/com.teleflip.app/cache/tmp"),
                "Could not save file.",
            )
        assertTrue(io.contains("storage", ignoreCase = true))
        assertFalse(io.contains("/data/"))
        assertFalse(io.contains("ENOSPC"))

        val oom =
            UserErrorFormatter.formatException(
                OutOfMemoryError("Failed to allocate a 64000000 byte allocation"),
                "Could not load photo.",
            )
        assertTrue(oom.contains("memory", ignoreCase = true))
        assertFalse(oom.contains("64000000"))

        val dialer =
            UserErrorFormatter.formatException(
                ActivityNotFoundException("No Activity found to handle Intent { act=android.intent.action.DIAL }"),
                "Could not open phone dialer.",
            )
        assertTrue(dialer.contains("No compatible app", ignoreCase = true))
        assertFalse(dialer.contains("android.intent.action.DIAL"))
    }

    @Test
    fun formatExceptionUsesFallbackForUnknownExceptionsWithoutLeakingDetails() {
        val result =
            UserErrorFormatter.formatException(
                IllegalStateException("NullPointerException at /data/local/tmp/foo.kt:99"),
                "Could not prepare album.",
            )
        assertEquals("Could not prepare album.", result)
        assertFalse(result.contains("NullPointerException"))
        assertFalse(result.contains("/data/"))
    }

    @Test
    fun formatCallbackErrorTranslatesTdlibCodesAndMasksUnknownTokens() {
        assertEquals(
            "You do not have permission to post in this chat.",
            UserErrorFormatter.formatCallbackError("CHAT_WRITE_FORBIDDEN", "Could not send message."),
        )
        assertEquals(
            "Could not load group info.",
            UserErrorFormatter.formatCallbackError("UNKNOWN_PROTOCOL_TOKEN", "Could not load group info."),
        )
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            UserErrorFormatter.formatCallbackError(
                RuntimeException("TDLib is not initialized"),
                "Unable to load archive settings.",
            ),
        )
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            UserErrorFormatter.formatCallbackError("TDLib is not connected", "Could not update contact."),
        )
        assertEquals(
            "Could not update contact.",
            UserErrorFormatter.formatCallbackError(null as String?, "Could not update contact."),
        )
    }

    @Test
    fun sanitizeErrorAlertCatchesResidualTechnicalMarkersAndPreservesPlainCopy() {
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            UserErrorFormatter.sanitizeErrorAlert("Error updating contact: TDLib is not initialized"),
        )
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            UserErrorFormatter.sanitizeErrorAlert("TDLib is not connected"),
        )
        assertEquals(
            "You do not have permission to post in this chat.",
            UserErrorFormatter.sanitizeErrorAlert("Error: CHAT_WRITE_FORBIDDEN"),
        )
        assertEquals(
            UserErrorFormatter.DEFAULT_FALLBACK,
            UserErrorFormatter.sanitizeErrorAlert("TdApi.Error(400, UNKNOWN_SERVER_TOKEN)"),
        )
        assertEquals(
            "Failed to update timeout",
            UserErrorFormatter.sanitizeErrorAlert("Failed to update timeout"),
        )
        assertEquals(
            "Invalid login link. Expected a tg://login?token=... link.",
            UserErrorFormatter.sanitizeErrorAlert("Invalid login link. Expected a tg://login?token=... link."),
        )
    }
}
