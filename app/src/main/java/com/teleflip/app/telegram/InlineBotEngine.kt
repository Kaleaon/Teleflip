package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.InlineAnimationLabel
import com.teleflip.app.model.InlineAudioLabel
import com.teleflip.app.model.InlineBotPolicy
import com.teleflip.app.model.InlineBotResult
import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.InlineBotSwitchPm
import com.teleflip.app.model.InlineContactLabel
import com.teleflip.app.model.InlineDocumentLabel
import com.teleflip.app.model.InlinePhotoLabel
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.InlineQueryPage
import com.teleflip.app.model.InlineStickerLabel
import com.teleflip.app.model.InlineVideoLabel
import com.teleflip.app.model.InlineVoiceNoteLabel
import org.drinkless.tdlib.TdApi
import java.util.Locale

/**
 * Generalized TDLib inline bot query engine.
 *
 * Resolves any public bot username to its user ID (cached in memory alongside
 * `@gif`), verifies inline capability, queries `GetInlineQueryResults` with
 * pagination offset, maps all supported `InlineQueryResult` subtypes into a
 * unified display model, and resolves bot usernames / switch-PM chats.
 */
class InlineBotEngine(
    private val send: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit,
    private val requestFileDownload: (Int, Int) -> Unit,
) {
    private data class CachedInlineBot(val userId: Long, val isInline: Boolean)

    // Heap slice 8: LRU-bound both caches; entries re-resolve from TDLib on demand.
    private val botByUsername = BoundedCache<String, CachedInlineBot>(MAX_CACHED_BOTS)
    private val usernameByBotId = BoundedCache<Long, String>(MAX_CACHED_BOTS)

    fun clearCache() {
        botByUsername.clear()
        usernameByBotId.clear()
    }

    /** Resolve a bot's active `@username` from its TDLib user ID (cached). */
    fun resolveBotUsername(
        botUserId: Long,
        done: (Result<String>) -> Unit,
    ) {
        if (botUserId == 0L) {
            done(Result.failure(IllegalStateException("Could not identify this inline bot")))
            return
        }
        val cached = usernameByBotId[botUserId]
        if (cached != null) {
            done(Result.success(cached))
            return
        }
        send(TdApi.GetUser(botUserId)) { obj ->
            when (obj) {
                is TdApi.User -> {
                    val username = obj.usernames?.activeUsernames?.firstOrNull()?.trim().orEmpty()
                    if (username.isNotEmpty()) {
                        usernameByBotId[botUserId] = username
                        val isInline = (obj.type as? TdApi.UserTypeBot)?.isInline == true
                        if (isInline) {
                            botByUsername[InlineBotPolicy.normalizeUsername(username)] = CachedInlineBot(botUserId, isInline = true)
                        }
                        done(Result.success(username))
                    } else {
                        done(Result.failure(IllegalStateException("This bot does not have a public username")))
                    }
                }
                is TdApi.Error -> done(Result.failure(IllegalStateException(obj.message)))
                else -> done(Result.failure(IllegalStateException("Could not load bot info")))
            }
        }
    }

    /**
     * Resolve [username] and query TDLib for inline results in [chatId].
     *
     * When [verifyInlineFlag] is true (default for compose queries), non-bot
     * or non-inline usernames yield [InlineQueryOutcome.NotInlineBot] quietly.
     */
    fun queryInlineBot(
        username: String,
        chatId: Long,
        query: String,
        offset: String = "",
        verifyInlineFlag: Boolean = true,
        done: (InlineQueryOutcome) -> Unit,
    ) {
        val cleanUsername = username.trim().removePrefix("@")
        val key = InlineBotPolicy.normalizeUsername(cleanUsername)
        if (key.isEmpty()) {
            done(InlineQueryOutcome.NotInlineBot)
            return
        }

        val cached = botByUsername[key]
        if (cached != null) {
            if (verifyInlineFlag && !cached.isInline) {
                done(InlineQueryOutcome.NotInlineBot)
            } else {
                executeInlineQuery(cleanUsername, cached.userId, chatId, query, offset, done)
            }
            return
        }

        resolveAndQuery(cleanUsername, key, chatId, query, offset, verifyInlineFlag, done)
    }

    /** Open the bot's private chat and send `/start <parameter>` for switch-PM flows. */
    fun openSwitchPmChat(
        botUserId: Long,
        parameter: String,
        done: (Result<TdApi.Chat>) -> Unit,
    ) {
        send(TdApi.CreatePrivateChat(botUserId, false)) { obj ->
            when (obj) {
                is TdApi.Chat -> {
                    if (parameter.isNotBlank()) {
                        send(TdApi.SendBotStartMessage(botUserId, obj.id, parameter)) { }
                    }
                    done(Result.success(obj))
                }
                is TdApi.Error -> done(Result.failure(IllegalStateException(obj.message)))
                else -> done(Result.failure(IllegalStateException("Could not open bot chat")))
            }
        }
    }

    private fun resolveAndQuery(
        cleanUsername: String,
        key: String,
        chatId: Long,
        query: String,
        offset: String,
        verifyInlineFlag: Boolean,
        done: (InlineQueryOutcome) -> Unit,
    ) {
        send(TdApi.SearchPublicChat(cleanUsername)) { chatObj ->
            val privateType = (chatObj as? TdApi.Chat)?.type as? TdApi.ChatTypePrivate
            if (privateType == null) {
                done(InlineQueryOutcome.NotInlineBot)
                return@send
            }
            val userId = privateType.userId
            if (!verifyInlineFlag) {
                botByUsername[key] = CachedInlineBot(userId, isInline = true)
                usernameByBotId[userId] = cleanUsername
                executeInlineQuery(cleanUsername, userId, chatId, query, offset, done)
                return@send
            }
            send(TdApi.GetUser(userId)) { userObj ->
                val botType = (userObj as? TdApi.User)?.type as? TdApi.UserTypeBot
                val isInline = botType?.isInline == true
                botByUsername[key] = CachedInlineBot(userId, isInline = isInline)
                if (isInline) {
                    usernameByBotId[userId] = cleanUsername
                    executeInlineQuery(cleanUsername, userId, chatId, query, offset, done)
                } else {
                    done(InlineQueryOutcome.NotInlineBot)
                }
            }
        }
    }

    private fun executeInlineQuery(
        botUsername: String,
        botUserId: Long,
        chatId: Long,
        query: String,
        offset: String,
        done: (InlineQueryOutcome) -> Unit,
    ) {
        send(TdApi.GetInlineQueryResults(botUserId, chatId, null, query, offset)) { obj ->
            when (obj) {
                is TdApi.InlineQueryResults -> {
                    val queryId = obj.inlineQueryId
                    val mapped = obj.results.orEmpty().mapNotNull { mapResult(it, queryId) }
                    val switchPm = extractSwitchPm(obj.button)
                    done(
                        InlineQueryOutcome.Success(
                            InlineQueryPage(
                                botUsername = botUsername,
                                botUserId = botUserId,
                                queryId = queryId,
                                items = mapped,
                                nextOffset = obj.nextOffset.orEmpty(),
                                switchPm = switchPm,
                            ),
                        ),
                    )
                }
                is TdApi.Error -> {
                    done(InlineQueryOutcome.Error(obj.message.orEmpty().ifBlank { "Inline bot query failed" }))
                }
                else -> {
                    done(InlineQueryOutcome.Error("Unexpected response from Telegram"))
                }
            }
        }
    }

    private fun extractSwitchPm(button: TdApi.InlineQueryResultsButton?): InlineBotSwitchPm? {
        val label = button?.text.orEmpty().trim().ifEmpty { "Configure bot" }
        return when (val type = button?.type) {
            is TdApi.InlineQueryResultsButtonTypeStartBot -> InlineBotSwitchPm(text = label, parameter = type.parameter.orEmpty())
            is TdApi.InlineQueryResultsButtonTypeWebApp ->
                type.url.orEmpty().trim().takeIf { it.isNotEmpty() }?.let { InlineBotSwitchPm(text = label, webAppUrl = it) }
            else -> null
        }
    }

    internal fun mapResult(
        result: TdApi.InlineQueryResult?,
        queryId: Long,
    ): InlineBotResult? =
        when (result) {
            is TdApi.InlineQueryResultArticle -> {
                val thumb = thumbnailDetail(result.thumbnail)
                InlineBotResult(
                    id = result.id.orEmpty(),
                    queryId = queryId,
                    type = InlineBotResultType.ARTICLE,
                    title = result.title.orEmpty().ifBlank { "Article" },
                    subtitle =
                        InlineBotPolicy.articleSubtitle(
                            description = result.description.orEmpty(),
                            url = result.url.orEmpty(),
                            hasThumbnail = result.thumbnail != null,
                            thumbnailWidth = thumb.first,
                            thumbnailHeight = thumb.second,
                            thumbnailSizeBytes = thumb.third,
                            thumbnailFormat = thumbnailFormatName(result.thumbnail),
                        ),
                )
            }
            is TdApi.InlineQueryResultPhoto -> mapPhoto(result, queryId)
            is TdApi.InlineQueryResultAnimation -> mapAnimation(result, queryId)
            is TdApi.InlineQueryResultVideo -> mapVideo(result, queryId)
            is TdApi.InlineQueryResultDocument -> mapDocument(result, queryId)
            else -> mapSecondaryResult(result, queryId)
        }

    private fun mapSecondaryResult(
        result: TdApi.InlineQueryResult?,
        queryId: Long,
    ): InlineBotResult? =
        when (result) {
            is TdApi.InlineQueryResultAudio -> mapAudio(result, queryId)
            is TdApi.InlineQueryResultVoiceNote -> mapVoiceNote(result, queryId)
            is TdApi.InlineQueryResultSticker -> mapSticker(result, queryId)
            is TdApi.InlineQueryResultContact -> {
                val thumb = thumbnailDetail(result.thumbnail)
                val contact = result.contact
                val name = listOf(contact?.firstName.orEmpty(), contact?.lastName.orEmpty()).joinToString(" ").trim()
                InlineBotResult(
                    id = result.id.orEmpty(),
                    queryId = queryId,
                    type = InlineBotResultType.CONTACT,
                    title = name.ifBlank { "Contact" },
                    subtitle =
                        InlineContactLabel.subtitle(
                            phoneNumber = contact?.phoneNumber.orEmpty(),
                            hasTelegramAccount = (contact?.userId ?: 0L) != 0L,
                            hasVcard = !contact?.vcard.isNullOrBlank(),
                            hasThumbnail = result.thumbnail != null,
                            thumbnailWidth = thumb.first,
                            thumbnailHeight = thumb.second,
                            thumbnailSizeBytes = thumb.third,
                            thumbnailFormat = thumbnailFormatName(result.thumbnail),
                        ),
                )
            }
            is TdApi.InlineQueryResultLocation -> {
                val thumb = thumbnailDetail(result.thumbnail)
                val loc = result.location
                val coords =
                    if (loc != null) {
                        String.format(Locale.US, "%.4f, %.4f", loc.latitude, loc.longitude)
                    } else {
                        ""
                    }
                InlineBotResult(
                    id = result.id.orEmpty(),
                    queryId = queryId,
                    type = InlineBotResultType.LOCATION,
                    title = result.title.orEmpty().ifBlank { "Location" },
                    subtitle =
                        InlineBotPolicy.locationSubtitle(
                            coordinates = coords,
                            accuracyMeters = loc?.horizontalAccuracy ?: 0.0,
                            hasThumbnail = result.thumbnail != null,
                            thumbnailWidth = thumb.first,
                            thumbnailHeight = thumb.second,
                            thumbnailSizeBytes = thumb.third,
                            thumbnailFormat = thumbnailFormatName(result.thumbnail),
                        ),
                )
            }
            is TdApi.InlineQueryResultVenue -> {
                val thumb = thumbnailDetail(result.thumbnail)
                val venueLoc = result.venue?.location
                val venueCoords = venueLoc?.let { String.format(Locale.US, "%.4f, %.4f", it.latitude, it.longitude) }.orEmpty()
                InlineBotResult(
                    id = result.id.orEmpty(),
                    queryId = queryId,
                    type = InlineBotResultType.VENUE,
                    title = result.venue?.title.orEmpty().ifBlank { "Venue" },
                    subtitle =
                        InlineBotPolicy.venueSubtitle(
                            address = result.venue?.address.orEmpty(),
                            provider = result.venue?.provider.orEmpty(),
                            venueType = result.venue?.type.orEmpty(),
                            hasThumbnail = result.thumbnail != null,
                            thumbnailWidth = thumb.first,
                            thumbnailHeight = thumb.second,
                            thumbnailSizeBytes = thumb.third,
                            thumbnailFormat = thumbnailFormatName(result.thumbnail),
                            coordinates = venueCoords,
                            accuracyMeters = venueLoc?.horizontalAccuracy ?: 0.0,
                            hasVenueId = !result.venue?.id.isNullOrBlank(),
                        ),
                )
            }
            is TdApi.InlineQueryResultGame -> mapGame(result, queryId)
            else -> null
        }

    private fun mapGame(
        result: TdApi.InlineQueryResultGame,
        queryId: Long,
    ): InlineBotResult {
        val game = result.game
        val best = game?.photo?.sizes.orEmpty().filterNotNull().filter { it.width > 0 && it.height > 0 }.maxByOrNull { it.width.toLong() * it.height.toLong() }
        val anim = game?.animation
        val photoMini = game?.photo?.minithumbnail
        val photoPreview = minithumbnailDetail(photoMini)
        val animPreview = previewDetail(anim?.thumbnail, anim?.minithumbnail)
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.GAME,
            title = game?.title.orEmpty().ifBlank { "Game" },
            subtitle =
                InlineBotPolicy.gameSubtitle(
                    title = game?.title.orEmpty(),
                    description = game?.description.orEmpty(),
                    text = game?.text?.text.orEmpty(),
                    shortName = game?.shortName.orEmpty(),
                    hasPhoto = game?.photo != null,
                    hasAnimation = anim != null,
                    photoWidth = best?.width ?: 0,
                    photoHeight = best?.height ?: 0,
                    photoSizeBytes = fileSizeBytes(best?.photo),
                    animationWidth = anim?.width ?: 0,
                    animationHeight = anim?.height ?: 0,
                    animationDurationSeconds = anim?.duration ?: 0,
                    animationSizeBytes = fileSizeBytes(anim?.animation),
                    photoHasStickers = game?.photo?.hasStickers == true,
                    animationHasStickers = anim?.hasStickers == true,
                    animationMimeType = anim?.mimeType.orEmpty(),
                    animationFileName = anim?.fileName.orEmpty(),
                    photoHasPreview = photoMini != null,
                    photoPreviewWidth = photoPreview.first,
                    photoPreviewHeight = photoPreview.second,
                    photoPreviewSizeBytes = photoPreview.third,
                    animationHasPreview = hasAnimationPreview(anim),
                    animationPreviewWidth = animPreview.first,
                    animationPreviewHeight = animPreview.second,
                    animationPreviewSizeBytes = animPreview.third,
                    photoSizesCount = game?.photo?.sizes.orEmpty().filterNotNull().size,
                    photoHasProgressiveSizes = best?.progressiveSizes?.isNotEmpty() == true,
                    animationPreviewFormat = thumbnailFormatName(anim?.thumbnail),
                    photoSizeType = best?.type.orEmpty(),
                    textEntitiesCount = game?.text?.entities.orEmpty().filterNotNull().size,
                    photoProgressiveSizesCount = best?.progressiveSizes?.size ?: 0,
                ),
        )
    }

    private fun fileSizeBytes(file: TdApi.File?): Long = file?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L

    private fun hasAnimationPreview(anim: TdApi.Animation?): Boolean = anim?.minithumbnail != null || anim?.thumbnail != null

    private fun minithumbnailDetail(minithumbnail: TdApi.Minithumbnail?): Triple<Int, Int, Long> =
        Triple(minithumbnail?.width ?: 0, minithumbnail?.height ?: 0, minithumbnail?.data?.size?.toLong() ?: 0L)

    private fun thumbnailDetail(thumbnail: TdApi.Thumbnail?): Triple<Int, Int, Long> =
        Triple(thumbnail?.width ?: 0, thumbnail?.height ?: 0, thumbnail?.file?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L)

    // ThumbnailFormatJpeg -> "jpeg" etc.; InlineThumbnailLabel's
    // whitelist drops any name it does not recognise.
    private fun thumbnailFormatName(thumb: TdApi.Thumbnail?): String = thumb?.format?.javaClass?.simpleName?.drop(15)?.lowercase().orEmpty()

    // Slice 640: minithumbnail-only previews fall back to the
    // inline data byte count. Display only; nothing is fetched.
    private fun previewDetail(
        thumbnail: TdApi.Thumbnail?,
        minithumbnail: TdApi.Minithumbnail?,
    ): Triple<Int, Int, Long> =
        Triple(
            thumbnail?.width ?: minithumbnail?.width ?: 0,
            thumbnail?.height ?: minithumbnail?.height ?: 0,
            thumbnailDetail(thumbnail).third.takeIf { it > 0 } ?: minithumbnailDetail(minithumbnail).third,
        )

    private fun mapVoiceNote(
        result: TdApi.InlineQueryResultVoiceNote,
        queryId: Long,
    ): InlineBotResult {
        val note = result.voiceNote
        val speech = note?.speechRecognitionResult
        val transcript = speech as? TdApi.SpeechRecognitionResultText
        val pending = speech as? TdApi.SpeechRecognitionResultPending
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.VOICE_NOTE,
            title = result.title.orEmpty().ifBlank { "Voice note" },
            subtitle =
                InlineVoiceNoteLabel.subtitle(
                    durationSeconds = note?.duration ?: 0,
                    mimeType = note?.mimeType.orEmpty(),
                    waveformBytes = note?.waveform?.size ?: 0,
                    transcriptState =
                        when {
                            !transcript?.text.isNullOrBlank() -> "complete"
                            !pending?.partialText.isNullOrBlank() -> "partial"
                            pending != null -> "pending"
                            speech is TdApi.SpeechRecognitionResultError -> "failed"
                            else -> ""
                        },
                    sizeBytes = note?.voice?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    isDownloaded = note?.voice?.local?.isDownloadingCompleted == true,
                ),
        )
    }

    private fun mapSticker(
        result: TdApi.InlineQueryResultSticker,
        queryId: Long,
    ): InlineBotResult {
        val sticker = result.sticker
        val thumb = thumbnailDetail(sticker?.thumbnail)
        val regular = sticker?.fullType as? TdApi.StickerFullTypeRegular
        val customEmoji = sticker?.fullType as? TdApi.StickerFullTypeCustomEmoji
        val mask = sticker?.fullType as? TdApi.StickerFullTypeMask
        val premiumFile = regular?.premiumAnimation
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.STICKER,
            title = sticker?.emoji.orEmpty().ifBlank { "Sticker" },
            subtitle =
                InlineStickerLabel.subtitle(
                    width = sticker?.width ?: 0,
                    height = sticker?.height ?: 0,
                    isAnimated = sticker?.format is TdApi.StickerFormatTgs,
                    isVideo = sticker?.format is TdApi.StickerFormatWebm,
                    isCustomEmoji = sticker?.fullType is TdApi.StickerFullTypeCustomEmoji,
                    isMask = sticker?.fullType is TdApi.StickerFullTypeMask,
                    hasThumbnail = sticker?.thumbnail != null,
                    sizeBytes = sticker?.sticker?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    thumbnailWidth = thumb.first,
                    thumbnailHeight = thumb.second,
                    thumbnailSizeBytes = thumb.third,
                    hasPremiumAnimation = premiumFile != null,
                    premiumAnimationSizeBytes =
                        premiumFile?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    needsRepainting = customEmoji?.needsRepainting == true,
                    maskPoint = maskPointName(mask?.maskPosition?.point),
                    hasStickerSet = (sticker?.setId ?: 0L) != 0L,
                    thumbnailFormat = thumbnailFormatName(sticker?.thumbnail),
                    maskXShift = mask?.maskPosition?.xShift ?: 0.0,
                    maskYShift = mask?.maskPosition?.yShift ?: 0.0,
                    maskScale = mask?.maskPosition?.scale ?: 0.0,
                    isDownloaded = sticker?.sticker?.local?.isDownloadingCompleted == true,
                    isDownloading = sticker?.sticker?.local?.isDownloadingActive == true,
                ),
        )
    }

    private fun maskPointName(point: TdApi.MaskPoint?): String =
        when (point) {
            is TdApi.MaskPointForehead -> "forehead"
            is TdApi.MaskPointEyes -> "eyes"
            is TdApi.MaskPointMouth -> "mouth"
            is TdApi.MaskPointChin -> "chin"
            else -> ""
        }

    private fun mapAudio(
        result: TdApi.InlineQueryResultAudio,
        queryId: Long,
    ): InlineBotResult {
        val audio = result.audio
        val cover = previewDetail(audio?.albumCoverThumbnail, audio?.albumCoverMinithumbnail)
        val externalCover =
            audio?.externalAlbumCovers.orEmpty().filterNotNull().maxByOrNull { it.width.toLong() * it.height.toLong() }
        val externalDetail = thumbnailDetail(externalCover)
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.AUDIO,
            title = audio?.title.orEmpty().ifBlank { audio?.fileName.orEmpty().ifBlank { "Audio" } },
            subtitle =
                InlineAudioLabel.subtitle(
                    performer = audio?.performer.orEmpty(),
                    durationSeconds = audio?.duration ?: 0,
                    fileName = if (audio?.title.isNullOrBlank()) "" else audio.fileName.orEmpty(),
                    mimeType = audio?.mimeType.orEmpty(),
                    hasAlbumCover =
                        audio?.albumCoverMinithumbnail != null ||
                            audio?.albumCoverThumbnail != null ||
                            !audio?.externalAlbumCovers.isNullOrEmpty(),
                    sizeBytes = audio?.audio?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    coverWidth = cover.first,
                    coverHeight = cover.second,
                    coverSizeBytes = cover.third,
                    externalCoverCount = audio?.externalAlbumCovers?.size ?: 0,
                    coverFormat = thumbnailFormatName(audio?.albumCoverThumbnail),
                    externalCoverWidth = externalDetail.first,
                    externalCoverHeight = externalDetail.second,
                    externalCoverSizeBytes = externalDetail.third,
                    externalCoverFormat = thumbnailFormatName(externalCover),
                    isDownloaded = audio?.audio?.local?.isDownloadingCompleted == true,
                    isDownloading = audio?.audio?.local?.isDownloadingActive == true,
                ),
        )
    }

    private fun mapPhoto(
        result: TdApi.InlineQueryResultPhoto,
        queryId: Long,
    ): InlineBotResult {
        val largest =
            result.photo?.sizes.orEmpty()
                .filterNotNull()
                .filter { it.width > 0 && it.height > 0 }
                .maxByOrNull { it.width.toLong() * it.height.toLong() }
        val mini = result.photo?.minithumbnail
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.PHOTO,
            title = result.title.orEmpty().ifBlank { "Photo" },
            subtitle =
                InlinePhotoLabel.subtitle(
                    description = result.description.orEmpty(),
                    width = largest?.width ?: 0,
                    height = largest?.height ?: 0,
                    hasStickers = result.photo?.hasStickers == true,
                    hasMinithumbnail = mini != null,
                    sizeBytes = largest?.photo?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    previewWidth = mini?.width ?: 0,
                    previewHeight = mini?.height ?: 0,
                    previewSizeBytes = mini?.data?.size?.toLong() ?: 0L,
                    sizesCount = result.photo?.sizes.orEmpty().filterNotNull().size,
                    hasProgressiveSizes = largest?.progressiveSizes?.isNotEmpty() == true,
                    sizeType = largest?.type.orEmpty(),
                    progressiveSizesCount = largest?.progressiveSizes?.size ?: 0,
                    isDownloaded = largest?.photo?.local?.isDownloadingCompleted == true,
                ),
        )
    }

    private fun mapVideo(
        result: TdApi.InlineQueryResultVideo,
        queryId: Long,
    ): InlineBotResult {
        val thumb = previewDetail(result.video?.thumbnail, result.video?.minithumbnail)
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.VIDEO,
            title = result.title.orEmpty().ifBlank { result.video?.fileName.orEmpty().ifBlank { "Video" } },
            subtitle =
                InlineVideoLabel.subtitle(
                    description = result.description.orEmpty(),
                    durationSeconds = result.video?.duration ?: 0,
                    width = result.video?.width ?: 0,
                    height = result.video?.height ?: 0,
                    hasStickers = result.video?.hasStickers == true,
                    supportsStreaming = result.video?.supportsStreaming == true,
                    hasPreview = result.video?.minithumbnail != null || result.video?.thumbnail != null,
                    fileName = if (result.title.isNullOrBlank()) "" else result.video?.fileName.orEmpty(),
                    mimeType = result.video?.mimeType.orEmpty(),
                    sizeBytes = result.video?.video?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    previewWidth = thumb.first,
                    previewHeight = thumb.second,
                    previewSizeBytes = thumb.third,
                    previewFormat = thumbnailFormatName(result.video?.thumbnail),
                    isDownloaded = result.video?.video?.local?.isDownloadingCompleted == true,
                    isDownloading = result.video?.video?.local?.isDownloadingActive == true,
                ),
        )
    }

    private fun mapDocument(
        result: TdApi.InlineQueryResultDocument,
        queryId: Long,
    ): InlineBotResult {
        val thumb = previewDetail(result.document?.thumbnail, result.document?.minithumbnail)
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.DOCUMENT,
            title = result.title.orEmpty().ifBlank { result.document?.fileName.orEmpty().ifBlank { "Document" } },
            subtitle =
                InlineDocumentLabel.subtitle(
                    description = result.description.orEmpty(),
                    fileName = if (result.title.isNullOrBlank()) "" else result.document?.fileName.orEmpty(),
                    mimeType = result.document?.mimeType.orEmpty(),
                    hasPreview = result.document?.minithumbnail != null || result.document?.thumbnail != null,
                    sizeBytes = result.document?.document?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                    previewWidth = thumb.first,
                    previewHeight = thumb.second,
                    previewSizeBytes = thumb.third,
                    previewFormat = thumbnailFormatName(result.document?.thumbnail),
                    isDownloaded = result.document?.document?.local?.isDownloadingCompleted == true,
                    isDownloading = result.document?.document?.local?.isDownloadingActive == true,
                ),
        )
    }

    private fun mapAnimation(
        result: TdApi.InlineQueryResultAnimation,
        queryId: Long,
    ): InlineBotResult {
        val anim = result.animation
        val file = anim?.animation
        val localPath = file?.local?.takeIf { it.isDownloadingCompleted && !it.path.isNullOrBlank() }?.path
        if (file != null && localPath == null && file.local?.isDownloadingActive != true) requestFileDownload(file.id, 1)
        val thumb = previewDetail(anim?.thumbnail, anim?.minithumbnail)
        val title = result.title.orEmpty().ifBlank { anim?.fileName.orEmpty().ifBlank { "GIF" } }
        val duration = anim?.duration ?: 0
        val subtitle =
            InlineAnimationLabel.subtitle(
                durationSeconds = duration,
                width = anim?.width ?: 0,
                height = anim?.height ?: 0,
                mimeType = anim?.mimeType.orEmpty(),
                hasStickers = anim?.hasStickers == true,
                hasPreview = anim?.minithumbnail != null || anim?.thumbnail != null,
                fileName = if (result.title.isNullOrBlank()) "" else anim?.fileName.orEmpty(),
                sizeBytes = file?.let { if (it.expectedSize > 0) it.expectedSize else it.size } ?: 0L,
                previewWidth = thumb.first,
                previewHeight = thumb.second,
                previewSizeBytes = thumb.third,
                previewFormat = thumbnailFormatName(anim?.thumbnail),
                isDownloaded = file?.local?.isDownloadingCompleted == true,
                isDownloading = file?.local?.isDownloadingActive == true,
            )
        return InlineBotResult(
            id = result.id.orEmpty(),
            queryId = queryId,
            type = InlineBotResultType.ANIMATION,
            title = title,
            subtitle = subtitle,
            animationFileId = file?.id ?: 0,
            animationFilePath = localPath,
            animationDuration = duration,
        )
    }

    companion object {
        const val MAX_CACHED_BOTS = 128
    }
}
