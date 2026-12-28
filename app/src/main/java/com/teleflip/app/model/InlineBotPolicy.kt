package com.teleflip.app.model

import com.teleflip.app.R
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
    val subtitle: UiText,
    val animationFileId: Int = 0,
    val animationFilePath: String? = null,
    val animationDuration: Int = 0,
)

/** Optional switch-PM button returned by a bot alongside inline results. */
data class InlineBotSwitchPm(
    val text: String,
    val parameter: String = "",
    // Non-blank when the button is a Web App (Mini App) instead
    // of a switch-PM start: opening it must not start the bot.
    val webAppUrl: String = "",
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

    /**
     * Inline game result subtitle (slices 598, 621, 631-633, 641). The game's
     * [text], [shortName] and photo/animation presence were
     * dropped at mapping, so the drawer row showed only the
     * description — never the identifier or that artwork came
     * with it, unlike message rows since slice 597; the
     * artwork's dimensions, duration, and sizes were likewise
     * dropped; slice 641: the game text's [textEntitiesCount]
     * was likewise dropped, so formatted game text (links,
     * mentions, styling) read as plain text before sending.
     * Defaults keep old rows identical; [text]
     * repeating the title or description and a [shortName]
     * repeating the title are not shown twice, and a
     * non-positive count or blank text adds nothing. Display
     * only; nothing is opened or fetched.
     */
    @Suppress("LongParameterList")
    fun gameSubtitle(
        title: String,
        description: String,
        text: String = "",
        shortName: String = "",
        hasPhoto: Boolean = false,
        hasAnimation: Boolean = false,
        photoWidth: Int = 0,
        photoHeight: Int = 0,
        photoSizeBytes: Long = 0L,
        animationWidth: Int = 0,
        animationHeight: Int = 0,
        animationDurationSeconds: Int = 0,
        animationSizeBytes: Long = 0L,
        photoHasStickers: Boolean = false,
        animationHasStickers: Boolean = false,
        animationMimeType: String = "",
        animationFileName: String = "",
        photoHasPreview: Boolean = false,
        photoPreviewWidth: Int = 0,
        photoPreviewHeight: Int = 0,
        photoPreviewSizeBytes: Long = 0L,
        animationHasPreview: Boolean = false,
        animationPreviewWidth: Int = 0,
        animationPreviewHeight: Int = 0,
        animationPreviewSizeBytes: Long = 0L,
        photoSizesCount: Int = 0,
        photoHasProgressiveSizes: Boolean = false,
        animationPreviewFormat: String = "",
        photoSizeType: String = "",
        textEntitiesCount: Int = 0,
        photoProgressiveSizesCount: Int = 0,
        photoIsDownloaded: Boolean = false,
        photoIsDownloading: Boolean = false,
        animationIsDownloaded: Boolean = false,
        animationIsDownloading: Boolean = false,
        animationPreviewIsDownloaded: Boolean = false,
        animationPreviewIsDownloading: Boolean = false,
        photoDownloadedBytes: Long = 0L,
        animationDownloadedBytes: Long = 0L,
        animationPreviewDownloadedBytes: Long = 0L,
    ): UiText {
        val name = title.trim().ifEmpty { "Game" }
        val about = description.trim()
        val body = text.trim().takeUnless { it == name || it == about }.orEmpty()
        val parts = mutableListOf<UiText>()
        if (about.isNotEmpty()) parts += UiText.of(about)
        if (body.isNotEmpty()) parts += UiText.of(body)
        if (textEntitiesCount > 0 && text.isNotBlank()) {
            parts += UiText.of(if (textEntitiesCount == 1) "1 text entity" else "$textEntitiesCount text entities")
        }
        val short = shortName.trim()
        if (short.isNotEmpty() && !short.equals(name, ignoreCase = true)) parts += UiText.of(short)
        val photo =
            InlineGameArtworkLabel.photoLabel(
                hasPhoto,
                photoWidth,
                photoHeight,
                photoSizeBytes,
                photoHasStickers,
                photoHasPreview,
                photoPreviewWidth,
                photoPreviewHeight,
                photoPreviewSizeBytes,
                photoSizesCount,
                photoHasProgressiveSizes,
                photoSizeType,
                photoProgressiveSizesCount,
                photoIsDownloaded,
                photoIsDownloading,
                photoDownloadedBytes,
            )
        val animation =
            InlineGameArtworkLabel.animationLabel(
                hasAnimation,
                animationWidth,
                animationHeight,
                animationDurationSeconds,
                animationSizeBytes,
                animationHasStickers,
                animationMimeType,
                animationFileName,
                animationHasPreview,
                animationPreviewWidth,
                animationPreviewHeight,
                animationPreviewSizeBytes,
                animationPreviewFormat,
                animationIsDownloaded,
                animationIsDownloading,
                animationPreviewIsDownloaded,
                animationPreviewIsDownloading,
                animationDownloadedBytes,
                animationPreviewDownloadedBytes,
            )
        if (photo == UiText.resource(R.string.label_inline_with_photo) &&
            animation == UiText.resource(R.string.label_inline_with_animation)
        ) {
            parts += UiText.of("with photo and animation")
        } else {
            photo?.let { parts += it }
            animation?.let { parts += it }
        }
        return if (parts.isEmpty()) UiText.of("") else UiText.joined(parts, UiText.of(" • "))
    }

    /**
     * Inline article result subtitle (slice 599). The article [url]
     * was shown only when the description was blank and thumbnail
     * presence was dropped at mapping, so a described article hid
     * where it leads before sending. Defaults keep old rows
     * identical; a [url] repeating the description is not shown
     * twice. Display only; nothing is opened or fetched.
     */
    @Suppress("LongParameterList")
    fun articleSubtitle(
        description: String,
        url: String = "",
        hasThumbnail: Boolean = false,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        thumbnailSizeBytes: Long = 0L,
        thumbnailFormat: String = "",
        thumbnailIsDownloaded: Boolean = false,
        thumbnailIsDownloading: Boolean = false,
        thumbnailDownloadedBytes: Long = 0L,
    ): UiText {
        val about = description.trim()
        val link = url.trim().takeUnless { it == about }.orEmpty()
        val parts = mutableListOf<UiText>()
        if (about.isNotEmpty()) parts += UiText.of(about)
        if (link.isNotEmpty()) parts += UiText.of(link)
        InlineThumbnailLabel.label(
            hasThumbnail,
            thumbnailWidth,
            thumbnailHeight,
            thumbnailSizeBytes,
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return if (parts.isEmpty()) UiText.of("") else UiText.joined(parts, UiText.of(" • "))
    }

    /**
     * Inline venue result subtitle (slices 600, 613, 643). The venue
     * [provider], [venueType] and thumbnail presence were dropped
     * at mapping, so the drawer row showed only the address —
     * never where the place listing came from or what kind of
     * place it is before sending; the venue's own [coordinates]
     * and [accuracyMeters] were likewise dropped, unlike inline
     * location rows since slice 601, so a venue pin's position
     * and precision were invisible before sending. The raw
     * provider id is never shown; [hasVenueId] (slice 643) is
     * presence-only, so a venue backed by a provider listing
     * reads as a listed place unlike a bare named pin, without
     * storing or showing the raw id. Defaults keep old rows
     * identical; a [provider], [venueType], or [coordinates]
     * repeating an earlier part is not shown twice, and unknown
     * or non-finite accuracy adds nothing. Display only; nothing
     * is opened or fetched.
     */
    @Suppress("LongParameterList")
    fun venueSubtitle(
        address: String,
        provider: String = "",
        venueType: String = "",
        hasThumbnail: Boolean = false,
        coordinates: String = "",
        accuracyMeters: Double = 0.0,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        thumbnailSizeBytes: Long = 0L,
        thumbnailFormat: String = "",
        hasVenueId: Boolean = false,
        thumbnailIsDownloaded: Boolean = false,
        thumbnailIsDownloading: Boolean = false,
        thumbnailDownloadedBytes: Long = 0L,
    ): UiText {
        val rawParts = mutableListOf<String>()
        val parts = mutableListOf<UiText>()
        val where = address.trim()
        if (where.isNotEmpty()) {
            rawParts += where
            parts += UiText.of(where)
        }
        val coords = coordinates.trim()
        if (coords.isNotEmpty() && rawParts.none { it.equals(coords, ignoreCase = true) }) {
            rawParts += coords
            parts += UiText.of(coords)
        }
        LocationAccuracyLabel.suffix(accuracyMeters)?.let { parts += it }
        for (extra in listOf(provider.trim(), venueType.trim())) {
            if (extra.isNotEmpty() && rawParts.none { it.equals(extra, ignoreCase = true) }) {
                rawParts += extra
                parts += UiText.of(extra)
            }
        }
        if (hasVenueId) parts += UiText.of("listed place")
        InlineThumbnailLabel.label(
            hasThumbnail,
            thumbnailWidth,
            thumbnailHeight,
            thumbnailSizeBytes,
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return if (parts.isEmpty()) UiText.of("") else UiText.joined(parts, UiText.of(" • "))
    }

    /**
     * Inline location result subtitle (slices 601, 662). The
     * location [accuracyMeters] and thumbnail presence were
     * dropped at mapping, so a vague pin read exactly like a
     * precise fix in the drawer row before sending, unlike
     * message rows since slice 583. Slice 662: the thumbnail
     * file's downloaded/downloading state was also dropped,
     * unlike article rows since slice 661. Defaults keep old
     * rows identical; unknown, non-positive, or non-finite
     * accuracy adds nothing. Display only; nothing is opened
     * or fetched.
     */
    @Suppress("LongParameterList")
    fun locationSubtitle(
        coordinates: String,
        accuracyMeters: Double = 0.0,
        hasThumbnail: Boolean = false,
        thumbnailWidth: Int = 0,
        thumbnailHeight: Int = 0,
        thumbnailSizeBytes: Long = 0L,
        thumbnailFormat: String = "",
        thumbnailIsDownloaded: Boolean = false,
        thumbnailIsDownloading: Boolean = false,
        thumbnailDownloadedBytes: Long = 0L,
    ): UiText {
        val parts = mutableListOf<UiText>()
        val coords = coordinates.trim()
        if (coords.isNotEmpty()) parts += UiText.of(coords)
        LocationAccuracyLabel.suffix(accuracyMeters)?.let { parts += it }
        InlineThumbnailLabel.label(
            hasThumbnail,
            thumbnailWidth,
            thumbnailHeight,
            thumbnailSizeBytes,
            format = thumbnailFormat,
            isDownloaded = thumbnailIsDownloaded,
            isDownloading = thumbnailIsDownloading,
            downloadedBytes = thumbnailDownloadedBytes,
        )?.let { parts += it }
        return if (parts.isEmpty()) UiText.of("") else UiText.joined(parts, UiText.of(" • "))
    }

    /** Compact duration formatting for audio/video/voice inline subtitles. */
    fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return ""
        val mins = seconds / 60
        val secs = seconds % 60
        return "%d:%02d".format(mins, secs)
    }
}
