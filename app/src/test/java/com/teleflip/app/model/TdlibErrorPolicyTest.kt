package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TdlibErrorPolicyTest {
    @Test
    fun administratorRightsIsExpectedAndNotReported() {
        val kind = TdlibErrorPolicy.classify(400, "Need administrator rights in the channel chat")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_USER, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
    }

    @Test
    fun noWriteAccessAndStaleTargetsAreExpected() {
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Have no write access to the chat"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Chat not found"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(403, "Message not found"),
        )
        // Dec 13 2026 regression: x8 reports from 1.1.8 in two minutes.
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "Can't access the chat"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "CHANNEL_PRIVATE"),
        )
    }

    @Test
    fun bannedOrKickedInChannelIsExpectedWithPopup() {
        // Dec 20 2026 regression: forwarding into a channel the
        // account is banned in filed an ERROR report on 1.2.3.
        // Popup stays (the send really failed); report goes.
        val kind = TdlibErrorPolicy.classify(400, "USER_BANNED_IN_CHANNEL")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_USER, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
        assertTrue(TdlibErrorPolicy.shouldPopup(kind))
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "USER_KICKED"),
        )
        assertEquals(
            "You are not allowed to perform this action in this chat.",
            TdlibErrorPolicy.formatUserError(400, "USER_BANNED_IN_CHANNEL"),
        )
    }

    @Test
    fun supergroupNotFoundIsSilent() {
        // Dec 20 2026 regression: fresh sign-in full-info sweep
        // burst a dozen-plus of these in ~3 s. Log only — neither
        // a bug report nor a popup burst.
        val kind = TdlibErrorPolicy.classify(400, "Supergroup not found")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_SILENT, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
        assertFalse(TdlibErrorPolicy.shouldPopup(kind))
        // A familiar phrase on a server-fault code is still a fault.
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "Supergroup not found"),
        )
        assertEquals(
            "Chat not found.",
            TdlibErrorPolicy.formatUserError(400, "Supergroup not found"),
        )
    }

    @Test
    fun requestAbortedOnCloseIsSilent() {
        // Dec 24 2026 regression: deliberate storage-switch Close()
        // aborted an in-flight request; code-500 "Request aborted"
        // filed an ERROR report. Log only — no report, no popup.
        val kind = TdlibErrorPolicy.classify(500, "Request aborted")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_SILENT, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
        assertFalse(TdlibErrorPolicy.shouldPopup(kind))
        // The phrase alone does not silence other codes, and other
        // 500s still report.
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, "Request aborted"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "Request failed"),
        )
    }

    @Test
    fun initializationParametersNeededIsSilent() {
        // Dec 10 2026, 1.1.5 on the Schok (issue #155): a query
        // issued in the startup window before setTdlibParameters
        // landed filed an ERROR report. It is the client still
        // starting, not a server fault — log only, no report, no
        // popup. A familiar phrase on a server-fault code still
        // reports.
        val kind =
            TdlibErrorPolicy.classify(
                400,
                "Initialization parameters are needed: call setTdlibParameters first",
            )
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_SILENT, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
        assertFalse(TdlibErrorPolicy.shouldPopup(kind))
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "Initialization parameters are needed"),
        )
    }

    @Test
    fun anotherAuthorizationQueryIsExpectedAndNotReported() {
        // Dec 26 2026 login wedge: each retry after the auth
        // timeout filed an ERROR report for this 400. Expected
        // user-facing answer now; the login screen shows the
        // plain-language form, no bug report.
        val kind = TdlibErrorPolicy.classify(400, "Another authorization query has started")
        assertEquals(TdlibErrorPolicy.Kind.EXPECTED_USER, kind)
        assertFalse(TdlibErrorPolicy.shouldReport(kind))
        assertEquals(
            "Another login request is already in progress. Please wait for it to finish.",
            TdlibErrorPolicy.formatUserError(400, "Another authorization query has started"),
        )
    }

    @Test
    fun rateLimitsAreExpected() {
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(420, "FLOOD_WAIT_30"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.EXPECTED_USER,
            TdlibErrorPolicy.classify(400, "SLOWMODE_WAIT_10"),
        )
    }

    @Test
    fun unexpectedErrorsStillReport() {
        val kind = TdlibErrorPolicy.classify(500, "Internal Server Error")
        assertEquals(TdlibErrorPolicy.Kind.UNEXPECTED, kind)
        assertTrue(TdlibErrorPolicy.shouldReport(kind))
        // A familiar phrase on a server-fault code is still a fault.
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "Chat not found"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, null),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, "Something entirely new"),
        )
    }

    @Test
    fun formatUserErrorTranslatesAuthCodes() {
        assertEquals(
            "Phone number is not valid. Check the country code and try again.",
            TdlibErrorPolicy.formatUserError(400, "PHONE_NUMBER_INVALID"),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "PHONE_CODE_EXPIRED")
                .contains("expired", ignoreCase = true),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "PHONE_CODE_INVALID")
                .contains("not valid", ignoreCase = true),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "PASSWORD_HASH_INVALID")
                .contains("password", ignoreCase = true),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "EMAIL_INVALID")
                .contains("Email", ignoreCase = true),
        )
    }

    @Test
    fun formatUserErrorTranslatesPermissionsAndTargets() {
        assertEquals(
            "You do not have permission to post in this chat.",
            TdlibErrorPolicy.formatUserError(400, "Have no write access to the chat"),
        )
        assertEquals(
            "You need administrator permission for this action.",
            TdlibErrorPolicy.formatUserError(400, "Need administrator rights in the channel chat"),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "CHANNEL_PRIVATE")
                .contains("private", ignoreCase = true),
        )
        assertEquals(
            "Chat not found.",
            TdlibErrorPolicy.formatUserError(400, "CHAT_ID_INVALID"),
        )
        assertEquals(
            "Message was deleted or could not be found.",
            TdlibErrorPolicy.formatUserError(400, "MESSAGE_ID_INVALID"),
        )
    }

    @Test
    fun formatUserErrorTranslatesRateLimitsAndConnection() {
        assertEquals(
            "Too many requests. Try again in 30 seconds.",
            TdlibErrorPolicy.formatUserError(420, "FLOOD_WAIT_30"),
        )
        assertEquals(
            "Too many requests. Try again in 2 minutes.",
            TdlibErrorPolicy.formatUserError(420, "Too Many Requests: retry after 120"),
        )
        assertTrue(
            TdlibErrorPolicy.formatUserError(400, "SLOWMODE_WAIT_10")
                .contains("Slow mode", ignoreCase = true),
        )
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            TdlibErrorPolicy.formatUserError(0, "TDLib is not initialized"),
        )
        assertEquals(
            "Connecting to Telegram. Try again in a moment.",
            TdlibErrorPolicy.formatUserError(0, "TDLib is not connected"),
        )
        assertEquals(
            "Connection problem. Check your signal and try again.",
            TdlibErrorPolicy.formatUserError(0, "NETWORK_TIMEOUT"),
        )
    }

    @Test
    fun mappedUserErrorsAreExpectedAndNotReported() {
        // Slice 1007 audit: formatUserError already maps these
        // ordinary server answers to plain guidance, but classify
        // left them UNEXPECTED, so the generic error branch filed
        // a bug report for a wrong login code, a too-long message,
        // an expired invite, and the like. Popup stays; report goes.
        val messages =
            listOf(
                "PHONE_CODE_INVALID",
                "PASSWORD_HASH_INVALID",
                "SESSION_PASSWORD_NEEDED",
                "USER_PRIVACY_RESTRICTED",
                "PEER_FLOOD",
                "CHAT_SEND_PHOTOS_FORBIDDEN",
                "CHAT_WRITE_FORBIDDEN",
                "MESSAGE_TOO_LONG",
                "MESSAGE_EDIT_TIME_EXPIRED",
                "INVITE_HASH_EXPIRED",
                "USER_ALREADY_PARTICIPANT",
                "CHANNELS_TOO_MUCH",
                "PREMIUM_ACCOUNT_REQUIRED",
                "FILE_REFERENCE_EXPIRED",
                "USERNAME_INVALID",
                // Slice 1008: blocked-by-user was the one mapped
                // answer 1007 missed.
                "USER_IS_BLOCKED",
            )
        for (message in messages) {
            val kind = TdlibErrorPolicy.classify(400, message)
            assertEquals(message, TdlibErrorPolicy.Kind.EXPECTED_USER, kind)
            assertFalse(message, TdlibErrorPolicy.shouldReport(kind))
        }
        // The same phrase on a server-fault code, and an unmapped
        // 400, still report.
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(500, "MESSAGE_TOO_LONG"),
        )
        assertEquals(
            TdlibErrorPolicy.Kind.UNEXPECTED,
            TdlibErrorPolicy.classify(400, "SOME_NEW_CODE"),
        )
    }

    @Test
    fun formatUserErrorMasksUnknownProtocolTokensAndTechnicalStrings() {
        val unknownToken = TdlibErrorPolicy.formatUserError(400, "CUSTOM_TDLIB_ERROR")
        assertEquals(TdlibErrorPolicy.DEFAULT_USER_ERROR, unknownToken)
        assertFalse(unknownToken.contains("CUSTOM_TDLIB_ERROR"))

        val customFallback = TdlibErrorPolicy.formatUserError(400, "SOME_NEW_CODE", "Could not finish action.")
        assertEquals("Could not finish action.", customFallback)

        val technical = TdlibErrorPolicy.formatUserError(0, "java.io.IOException: /data/user/0/secret")
        assertEquals(TdlibErrorPolicy.DEFAULT_USER_ERROR, technical)
        assertFalse(technical.contains("/data/"))

        assertEquals(
            "Telegram is temporarily unavailable. Try again in a moment.",
            TdlibErrorPolicy.formatUserError(500, "Internal Server Error"),
        )
    }

    @Test
    fun formatUserErrorPreservesAlreadyPlainMessages() {
        assertEquals(
            "Basic groups do not have a banned list",
            TdlibErrorPolicy.formatUserError(0, "Basic groups do not have a banned list"),
        )
    }

    @Test
    fun isRawTechnicalMessageDetectsTdlibAndProtocolTokensOnly() {
        assertTrue(TdlibErrorPolicy.isRawTechnicalMessage("TDLib is not initialized"))
        assertTrue(TdlibErrorPolicy.isRawTechnicalMessage("TDLib is not connected"))
        assertTrue(TdlibErrorPolicy.isRawTechnicalMessage("TdApi.Error(-1, failed)"))
        assertTrue(TdlibErrorPolicy.isRawTechnicalMessage("Error: CHAT_WRITE_FORBIDDEN"))
        assertTrue(TdlibErrorPolicy.isRawTechnicalMessage("UNKNOWN_CODE"))
        assertFalse(TdlibErrorPolicy.isRawTechnicalMessage("Failed to update timeout"))
        assertFalse(TdlibErrorPolicy.isRawTechnicalMessage("Please enter a @username or +phone"))
    }
}
