package com.teleflip.app.model

import java.util.Locale

/**
 * Classification for the generic TdApi.Error branch in TelegramManager
 * (bug-report triage Dec 10 2026, 18:39 CST). That branch filed an
 * ERROR bug report for every server error, so expected user-facing
 * 400s — "Need administrator rights in the channel chat" (x3, first
 * on 1.1.5), "Have no write access to the chat" — arrived as bug
 * reports, while the user saw no popup explaining the failure.
 * Expected errors are local-log + user popup only; unexpected errors
 * keep reporting. The batch GetChat path has its own classifier
 * (BatchChatFetchPolicy); this one covers everything else that lands
 * on the shared result handler.
 */
object TdlibErrorPolicy {
    const val DEFAULT_USER_ERROR = "Something went wrong. Please try again."

    enum class Kind {
        EXPECTED_USER,
        EXPECTED_SILENT,
        UNEXPECTED,
    }

    // Permission / stale-target / rate-limit answers the server gives
    // for ordinary user actions. Matched on message text because
    // TDLib surfaces these as plain 400/403/420 errors with no
    // machine-readable sub-code.
    private val expectedPhrases =
        listOf(
            "need administrator rights",
            "have no write access",
            // Dec 13 2026, 1.1.8 on the Schok: x8 in two minutes
            // opening/sending in chats with no access (interleaved
            // with the already-expected write-access and
            // CHANNEL_PRIVATE popups).
            "can't access the chat",
            "channel_private",
            // Dec 20 2026, 1.2.3 on the Schok: forwarding into a
            // channel the account is banned in filed an ERROR
            // report; the failure popup is correct, the report is
            // noise. USER_KICKED is the same family (both already
            // share a formatUserError mapping below).
            "user_banned_in_channel",
            "user_kicked",
            // Dec 26 2026, 1.2.3 login wedge: retries after the
            // 15 s auth timeout each filed an ERROR report for
            // this 400 while TDLib still held the first query.
            // AuthFlow now latches its guard so the retry is
            // never issued; if the answer still arrives (race),
            // it is expected noise, not a bug report.
            "another authorization query has started",
            "chat not found",
            "message not found",
            "user not found",
            "flood_wait",
            "slowmode_wait",
            // Slice 1007 audit: formatUserError below already maps
            // these ordinary server answers to plain guidance, but
            // classify left them UNEXPECTED, so the generic branch
            // filed a bug report for a wrong login code, a too-long
            // message, an expired invite, and the like. Every token
            // here has a userErrorMappings entry; connection and
            // timeout answers stay reportable, as they can still
            // mean a client-side fault.
            "phone_number_invalid",
            "phone_number_banned",
            "phone_number_flood",
            "phone_number_unoccupied",
            "phone_code_expired",
            "phone_code_invalid",
            "phone_code_empty",
            "phone_code_hash_empty",
            "password_hash_invalid",
            "password_recovery_na",
            "password_recovery_expired",
            "email_invalid",
            "email_not_allowed",
            "email_verify_expired",
            "code_invalid",
            "firstname_invalid",
            "lastname_invalid",
            "auth_token_expired",
            "auth_token_invalid",
            "session_password_needed",
            "auth_restart",
            "chat_write_forbidden",
            "chat_admin_required",
            "right_forbidden",
            "not enough rights",
            "chat_restricted",
            "user_privacy_restricted",
            "peer_flood",
            "chat_send_",
            "chat_id_invalid",
            "peer_id_invalid",
            "message_id_invalid",
            "user_id_invalid",
            "username_not_occupied",
            "username_invalid",
            "file_reference_expired",
            "message_too_long",
            "message_not_modified",
            "message_edit_time_expired",
            "invite_hash_expired",
            "invite_hash_invalid",
            "user_already_participant",
            "channels_too_much",
            "story_period_invalid",
            "premium_account_required",
            "stories_too_much",
            "story_not_found",
            "story_id_invalid",
            "chat_forwards_restricted",
            "story_cannot_be_forwarded",
            // Slice 1008: the one mapped user-facing answer the
            // 1007 audit missed — messaging someone who blocked
            // the account is ordinary, popup only, no report.
            // (Connection/init/lock mappings stay reportable.)
            "user_is_blocked",
        )

    // Background-sweep answers: log-only, no popup either. Dec 20
    // 2026 fresh sign-in: a dozen-plus "Supergroup not found" 400s
    // inside ~3 s from the initial full-info sweep over dead
    // supergroups — demoting those to EXPECTED_USER would trade a
    // report burst for a popup burst, so they stay silent.
    private val silentPhrases =
        listOf(
            "supergroup not found",
            // Dec 10 2026, 1.1.5 on the Schok (issue #155): a
            // query issued in the startup window before
            // setTdlibParameters landed answered 400
            // "Initialization parameters are needed" and filed an
            // ERROR report. The client is still starting; the
            // parameters call is already on its way, so this is
            // log-only, never a report or a popup.
            "initialization parameters are needed",
        )

    // Dec 24 2026, 1.2.3 on the Schok: code-500 "Request aborted"
    // 0.05 s after a deliberate TDLib Close() for a storage switch
    // filed an ERROR report. TDLib only aborts in-flight requests
    // when the client closes, so this exact phrase on 500 is the
    // shutdown answering, not a server fault — log only.
    private val abortedOnClosePhrase = "request aborted"

    private val floodWaitRegex =
        Regex("""(?:FLOOD_WAIT_|retry after\s+)(\d+)""", RegexOption.IGNORE_CASE)

    private val uppercaseTokenRegex =
        Regex("""\b[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+\b""")

    private val allCapsSingleTokenRegex =
        Regex("""^[A-Z0-9_]{4,}$""")

    private val technicalMarkers =
        listOf(
            "tdlib",
            "tdapi",
            "exception",
            "bad request:",
            "internal server error",
            "rpc_call_fail",
            "java.",
            "android.",
            "kotlin.",
            "content://",
            "file://",
            "/data/",
            "/storage/",
        )

    private val userErrorMappings: List<Pair<List<String>, String>> =
        listOf(
            // Auth errors
            listOf("PHONE_NUMBER_INVALID") to
                "Phone number is not valid. Check the country code and try again.",
            listOf("PHONE_NUMBER_BANNED") to
                "This phone number is banned from Telegram.",
            listOf("PHONE_NUMBER_FLOOD") to
                "Too many login attempts for this number. Wait and try again later.",
            listOf("PHONE_NUMBER_UNOCCUPIED") to
                "This phone number is not registered on Telegram.",
            listOf("PHONE_CODE_EXPIRED") to
                "Verification code has expired. Request a new code and try again.",
            listOf("PHONE_CODE_INVALID") to
                "Verification code is not valid. Check the code and try again.",
            listOf("PHONE_CODE_EMPTY") to
                "Enter the verification code and try again.",
            listOf("PHONE_CODE_HASH_EMPTY") to
                "Verification session expired. Request a new code.",
            listOf("PASSWORD_HASH_INVALID") to
                "Incorrect 2-step verification password. Try again.",
            listOf("PASSWORD_RECOVERY_NA") to
                "Password recovery is not available for this account.",
            listOf("PASSWORD_RECOVERY_EXPIRED") to
                "Recovery code has expired. Request a new code.",
            listOf("EMAIL_INVALID", "EMAIL_NOT_ALLOWED") to
                "Email address is not valid. Check it and try again.",
            listOf("EMAIL_VERIFY_EXPIRED") to
                "Email verification code has expired. Request a new code.",
            listOf("CODE_INVALID") to
                "Verification code is not valid. Check the code and try again.",
            listOf("FIRSTNAME_INVALID") to
                "First name is not valid. Enter a valid name and try again.",
            listOf("LASTNAME_INVALID") to
                "Last name is not valid. Enter a valid name and try again.",
            listOf("AUTH_TOKEN_EXPIRED", "AUTH_TOKEN_INVALID") to
                "QR login code expired. Try again.",
            listOf("SESSION_PASSWORD_NEEDED") to
                "2-step verification password is required.",
            listOf("AUTH_RESTART") to
                "Login session timed out. Please try again.",
            listOf("ANOTHER AUTHORIZATION QUERY HAS STARTED") to
                "Another login request is already in progress. Please wait for it to finish.",
            // Rate limits (slow mode; flood wait handled separately with duration)
            listOf("SLOWMODE_WAIT") to
                "Slow mode is active in this chat. Wait before sending again.",
            // Permission & access errors
            listOf("CHAT_WRITE_FORBIDDEN", "HAVE NO WRITE ACCESS") to
                "You do not have permission to post in this chat.",
            listOf("CHAT_ADMIN_REQUIRED", "NEED ADMINISTRATOR RIGHTS", "RIGHT_FORBIDDEN", "NOT ENOUGH RIGHTS") to
                "You need administrator permission for this action.",
            listOf("CHANNEL_PRIVATE", "CAN'T ACCESS THE CHAT", "CHAT_RESTRICTED") to
                "This chat is private or you no longer have access.",
            listOf("USER_BANNED_IN_CHANNEL", "USER_KICKED") to
                "You are not allowed to perform this action in this chat.",
            listOf("USER_PRIVACY_RESTRICTED") to
                "This user's privacy settings do not allow that.",
            listOf("PEER_FLOOD") to
                "You cannot message this person right now due to Telegram limits.",
            listOf("USER_IS_BLOCKED") to
                "You cannot message this user because you are blocked.",
            listOf(
                "CHAT_SEND_MEDIA_FORBIDDEN",
                "CHAT_SEND_PHOTOS_FORBIDDEN",
                "CHAT_SEND_VIDEOS_FORBIDDEN",
                "CHAT_SEND_STICKERS_FORBIDDEN",
                "CHAT_SEND_GIFS_FORBIDDEN",
                "CHAT_SEND_POLLS_FORBIDDEN",
            ) to "Sending this type of media is not allowed in this chat.",
            // Missing target / validation errors
            listOf("CHAT NOT FOUND", "SUPERGROUP NOT FOUND", "CHAT_ID_INVALID", "PEER_ID_INVALID") to
                "Chat not found.",
            listOf("MESSAGE NOT FOUND", "MESSAGE_ID_INVALID") to
                "Message was deleted or could not be found.",
            listOf("USER NOT FOUND", "USER_ID_INVALID", "USERNAME_NOT_OCCUPIED") to
                "User not found.",
            listOf("USERNAME_INVALID") to
                "Username is not valid.",
            listOf("FILE_REFERENCE_EXPIRED") to
                "This media is no longer available. Reopen the chat and try again.",
            listOf("MESSAGE_TOO_LONG") to
                "Message is too long. Shorten it and try again.",
            listOf("MESSAGE_NOT_MODIFIED") to
                "No changes were made.",
            listOf("MESSAGE_EDIT_TIME_EXPIRED") to
                "This message can no longer be edited.",
            listOf("INVITE_HASH_EXPIRED") to
                "This invite link has expired.",
            listOf("INVITE_HASH_INVALID") to
                "This invite link is not valid.",
            listOf("USER_ALREADY_PARTICIPANT") to
                "Already a member of this chat.",
            listOf("CHANNELS_TOO_MUCH") to
                "You have joined the maximum number of groups and channels.",
            // Story publishing and forwarding errors
            listOf("STORY_PERIOD_INVALID") to
                "Custom story expiration requires Telegram Premium.",
            listOf("PREMIUM_ACCOUNT_REQUIRED") to
                "This feature requires Telegram Premium.",
            listOf("STORIES_TOO_MUCH") to
                "Too many active stories right now.",
            listOf("STORY_NOT_FOUND", "STORY_ID_INVALID") to
                "Story has expired or is no longer available.",
            listOf("CHAT_FORWARDS_RESTRICTED", "STORY_CANNOT_BE_FORWARDED") to
                "This story cannot be forwarded.",
            // Connection & initialization errors
            listOf("TDLIB IS NOT INITIALIZED", "TDLIB IS NOT CONNECTED", "NOT INITIALIZED", "CLIENT IS CLOSED") to
                "Connecting to Telegram. Try again in a moment.",
            listOf("LOCK FILE", "ALREADY IN USE") to
                "Telegram is reconnecting. Please wait a moment.",
            listOf("TIMEOUT", "TIMED OUT", "NETWORK", "CONNECTION", "NO INTERNET", "UNREACHABLE", "FAILED TO CONNECT") to
                "Connection problem. Check your signal and try again.",
        )

    fun classify(
        code: Int,
        message: String?,
    ): Kind {
        val text = message.orEmpty()
        val expectedCode = code == 400 || code == 403 || code == 420
        val silentText = silentPhrases.any { text.contains(it, ignoreCase = true) }
        val expectedText = expectedPhrases.any { text.contains(it, ignoreCase = true) }
        return when {
            code == 500 && text.contains(abortedOnClosePhrase, ignoreCase = true) -> Kind.EXPECTED_SILENT
            expectedCode && silentText -> Kind.EXPECTED_SILENT
            expectedCode && expectedText -> Kind.EXPECTED_USER
            else -> Kind.UNEXPECTED
        }
    }

    /** Only unexpected errors are bug-report material. */
    fun shouldReport(kind: Kind): Boolean = kind == Kind.UNEXPECTED

    /** Only expected user-facing errors earn a popup; silent ones log only. */
    fun shouldPopup(kind: Kind): Boolean = kind == Kind.EXPECTED_USER

    /**
     * Translate TDLib protocol codes and internal strings into concise
     * plain-language guidance for small flip-phone screens.
     *
     * Raw error codes and messages should still be sent to AdbReporter / Log.e
     * separately for diagnostics.
     */
    fun formatUserError(
        code: Int = 0,
        message: String?,
        fallback: String = DEFAULT_USER_ERROR,
    ): String {
        val trimmed = message?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return formatByStatusCode(code) ?: fallback
        }
        formatFloodWait(trimmed)?.let { return it }
        val upper = trimmed.uppercase(Locale.US)
        userErrorMappings.firstOrNull { (keys, _) -> keys.any { upper.contains(it) } }?.let { return it.second }
        formatByStatusCode(code)?.let { return it }
        return if (isRawTechnicalMessage(trimmed)) fallback else trimmed
    }

    private fun formatFloodWait(text: String): String? {
        val match = floodWaitRegex.find(text)
        val isFlood = match != null || text.contains("FLOOD_WAIT", ignoreCase = true)
        if (!isFlood) return null
        val seconds = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        return when {
            seconds <= 0 -> "Too many requests. Please wait a moment and try again."
            seconds == 1 -> "Too many requests. Try again in 1 second."
            seconds < 60 -> "Too many requests. Try again in $seconds seconds."
            else -> {
                val minutes = (seconds + 59) / 60
                val unit = if (minutes == 1) "minute" else "minutes"
                "Too many requests. Try again in $minutes $unit."
            }
        }
    }

    private fun formatByStatusCode(code: Int): String? =
        when {
            code == 401 -> "Your session expired. Please sign in again."
            code == 403 -> "You do not have permission to do that."
            code == 420 -> "Too many requests. Please wait a moment and try again."
            code >= 500 -> "Telegram is temporarily unavailable. Try again in a moment."
            else -> null
        }

    internal fun isRawTechnicalMessage(text: String): Boolean {
        if (uppercaseTokenRegex.containsMatchIn(text)) return true
        if (allCapsSingleTokenRegex.matches(text)) return true
        val lower = text.lowercase(Locale.US)
        return technicalMarkers.any { lower.contains(it) }
    }
}
