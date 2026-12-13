package com.teleflip.app.model

import kotlin.math.roundToInt

/** Parsed `@username query` prefix extracted from the compose box. */
data class ParsedInlineQuery(
    val username: String,
    val query: String,
)

/** Unified result categories mapped from TDLib `InlineQueryResult` subtypes. */
enum class InlineBotResultType(val badge: String) {
    ARTICLE("ART"),
    PHOTO("IMG"),
    ANIMATION("GIF"),
    VIDEO("VID"),
    DOCUMENT("DOC"),
    AUDIO("AUD"),
    VOICE_NOTE("VOX"),
    STICKER("STK"),
    CONTACT("CON"),
    LOCATION("LOC"),
    VENUE("VEN"),
    GAME("GAM"),
    OTHER("BOT"),
}

/** One normalized inline bot result row displayed in the drawer or GIF picker. */
data class InlineBotResult(
    val id: String,
    val queryId: Long,
    val type: InlineBotResultType,
    val title: String,
    val subtitle: String,
    val animationFileId: Int = 0,
    val animationFilePath: String? = null,
    val animationDuration: Int = 0,
)

/** Optional switch-PM button returned by a bot alongside inline results. */
data class InlineBotSwitchPm(
    val text: String,
    val parameter: String,
)

/** One page of inline bot query results returned by TDLib. */
data class InlineQueryPage(
    val botUsername: String,
    val botUserId: Long,
    val queryId: Long,
    val items: List<InlineBotResult>,
    val nextOffset: String,
    val switchPm: InlineBotSwitchPm? = null,
)

/** Outcome of resolving and querying an inline bot via TDLib. */
sealed class InlineQueryOutcome {
    data class Success(val page: InlineQueryPage) : InlineQueryOutcome()

    /** The username does not resolve to an inline-capable bot; fail quietly. */
    data object NotInlineBot : InlineQueryOutcome()

    /** Explicit TDLib error to surface to the user without substituting placeholders. */
    data class Error(val message: String) : InlineQueryOutcome()
}

/**
 * Pure policy for compose-integrated inline bot queries, switch-inline
 * prefills, target chat filtering, and flip-phone drawer sizing.
 */
object InlineBotPolicy {
    /** Debounce delay >= 400 ms so T9 multi-tap typing does not flood TDLib. */
    const val DEBOUNCE_MS = 450L

    private val USERNAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]{2,31}$")

    /**
     * Parse `@username <query>` from the compose input.
     *
     * Requires a trailing space after `@username` so incomplete usernames
     * while typing never fire TDLib requests.
     */
    fun parseComposePrefix(text: String): ParsedInlineQuery? {
        if (!text.startsWith("@")) return null
        val spaceIndex = text.indexOf(' ')
        if (spaceIndex <= 1) return null
        val username = text.substring(1, spaceIndex)
        val valid = USERNAME_REGEX.matches(username)
        return if (valid) {
            ParsedInlineQuery(
                username = username,
                query = text.substring(spaceIndex + 1),
            )
        } else {
            null
        }
    }

    /** Normalize a bot username for case-insensitive cache keys. */
    fun normalizeUsername(username: String): String = username.trim().removePrefix("@").lowercase()

    /** Format `@bot query` for switch-inline prefill (always includes space after `@bot`). */
    fun formatSwitchInlineDraft(
        botUsername: String,
        query: String,
    ): String {
        val cleanBot = botUsername.trim().removePrefix("@")
        val cleanQuery = query.trimStart()
        return if (cleanQuery.isEmpty()) "@$cleanBot " else "@$cleanBot $cleanQuery"
    }

    /**
     * Match a chat against `TdApi.TargetChatTypes` flags for a switch-inline
     * target chat picker. Secret chats do not support inline bots.
     */
    fun switchInlineTargetMatches(
        allowUserChats: Boolean,
        allowBotChats: Boolean,
        allowGroupChats: Boolean,
        allowChannelChats: Boolean,
        chatType: ChatType,
        isSecretChat: Boolean,
    ): Boolean {
        if (isSecretChat) return false
        return when (chatType) {
            ChatType.DIRECT -> allowUserChats
            ChatType.BOT -> allowBotChats
            ChatType.GROUP -> allowGroupChats
            ChatType.CHANNEL -> allowChannelChats
        }
    }

    /**
     * Cap the inline result list height so it fits 240x320 dp and 320x533 dp
     * flip-phone screens without hiding the compose box.
     */
    fun drawerMaxHeightPx(
        screenHeightPx: Int,
        density: Float,
    ): Int {
        val safeDensity = density.coerceAtLeast(0.75f)
        val minPx = (72f * safeDensity).roundToInt()
        val maxCapPx = (148f * safeDensity).roundToInt()
        val proportionalPx = (screenHeightPx * 0.28f).roundToInt()
        return proportionalPx.coerceIn(minPx, maxCapPx)
    }

    /** Compact duration formatting for audio/video/voice inline subtitles. */
    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val mins = seconds / 60
        val secs = seconds % 60
        return "%d:%02d".format(mins, secs)
    }
}
