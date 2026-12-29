// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption

/**
 * Single-pass streaming JSONL decoder for [CachedMessage].
 *
 * Scans each line directly into a mutable [CachedMessageBuilder] via the shared
 * [JsonStreamReader] without allocating a `JsonValue.JsonObject` AST, intermediate
 * `LinkedHashMap<String, Any?>`, or boxed primitives. Nested `reactions` and
 * `pollOptions` arrays are streamed directly into typed lists, and secondary
 * metadata is allocated lazily on the first non-default secondary key and
 * normalized back to `null` when all secondary fields are default.
 */
internal object ChatCacheMessageStreamDecoder {
    private val fieldDispatch: Map<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean> =
        HashMap<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean>(128).also { map ->
            registerCoreMessageFieldsGroup1(map)
            registerCoreMessageFieldsGroup2(map)
            registerSecondaryMessageFieldsGroup1(map)
            registerSecondaryMessageFieldsGroup2(map)
        }

    fun decodeMessage(line: String): CachedMessage? {
        val reader = JsonStreamReader(line)
        val builder = CachedMessageBuilder()
        if (!reader.readObject(builder, fieldDispatch)) return null
        if (!builder.hasId || builder.invalidStatus || builder.invalidMediaType) return null
        return builder.build()
    }
}

private class CachedMessageBuilder {
    var hasId: Boolean = false
    var id: Long = 0L
    var chatId: Long = 0L
    var senderName: String = ""
    var senderUserId: Long = 0L
    var text: String = ""
    var time: String = ""
    var isOutbound: Boolean = false
    var status: MessageStatus = MessageStatus.SENT
    var invalidStatus: Boolean = false
    var mediaType: MediaType = MediaType.NONE
    var invalidMediaType: Boolean = false
    var mediaCaption: String = ""
    var mediaFileId: Int = 0
    var durationSeconds: Int = 0
    var stickerEmoji: String = ""
    var isPremiumSticker: Boolean = false
    var replyToMessageId: Long = 0L
    var replyToPreview: String = ""
    var isEdited: Boolean = false
    var isPinned: Boolean = false
    var reactions: List<MessageReactionSummary> = emptyList()
    var canGetAddedReactions: Boolean = false
    var forwardedFrom: String = ""
    var messageThreadId: Long = 0L
    var selfDestructSeconds: Int = 0
    var transcript: String = ""
    var starCount: Long = 0L
    var isPaidMediaLocked: Boolean = false
    var mediaMimeType: String = ""
    var stickerFormat: String = ""
    var hasBotButtons: Boolean = false
    var mediaFilePath: String? = null
    var effectId: Long = 0L
    var effectEmoji: String = ""
    var effectIsPremium: Boolean = false
    var hasSpoiler: Boolean = false
    var isViewOnce: Boolean = false
    var isExpiredMedia: Boolean = false
    var dateSeconds: Int = 0

    var secondary: MessageSecondaryMetadataBuilder? = null

    fun sec(): MessageSecondaryMetadataBuilder = secondary ?: MessageSecondaryMetadataBuilder().also { secondary = it }

    fun build(): CachedMessage =
        CachedMessage(
            id = id,
            chatId = chatId,
            senderName = senderName,
            text = text,
            time = time,
            isOutbound = isOutbound,
            status = status,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
            mediaFileId = mediaFileId,
            durationSeconds = durationSeconds,
            stickerEmoji = stickerEmoji,
            isPremiumSticker = isPremiumSticker,
            replyToMessageId = replyToMessageId,
            replyToPreview = replyToPreview,
            isEdited = isEdited,
            isPinned = isPinned,
            reactions = reactions,
            forwardedFrom = forwardedFrom,
            messageThreadId = messageThreadId,
            selfDestructSeconds = selfDestructSeconds,
            transcript = transcript,
            starCount = starCount,
            isPaidMediaLocked = isPaidMediaLocked,
            mediaMimeType = mediaMimeType,
            stickerFormat = stickerFormat,
            hasBotButtons = hasBotButtons,
            mediaFilePath = mediaFilePath,
            effectId = effectId,
            effectEmoji = effectEmoji,
            effectIsPremium = effectIsPremium,
            canGetAddedReactions = canGetAddedReactions,
            hasSpoiler = hasSpoiler,
            senderUserId = senderUserId,
            isViewOnce = isViewOnce,
            isExpiredMedia = isExpiredMedia,
            dateSeconds = dateSeconds,
            secondaryMetadata = secondary?.buildOrNull(),
        )
}

private class MessageSecondaryMetadataBuilder {
    var videoStartTimestampSeconds: Int = 0
    var voiceNoteListened: Boolean = false
    var videoNoteViewed: Boolean = false
    var videoSupportsStreaming: Boolean = false
    var videoHasStickers: Boolean = false
    var latitude: Double = 0.0
    var longitude: Double = 0.0
    var locationAccuracyMeters: Double = 0.0
    var liveHeadingDegrees: Int = 0
    var liveProximityRadiusMeters: Int = 0
    var venueTitle: String = ""
    var venueAddress: String = ""
    var venueType: String = ""
    var forwardSourceChatId: Long = 0L
    var forwardSourceMessageId: Long = 0L
    var forwardOriginUserId: Long = 0L
    var pollQuestion: String = ""
    var pollOptions: List<PollOption> = emptyList()
    var pollIsAnonymous: Boolean = true
    var pollIsClosed: Boolean = false
    var pollTotalVoters: Int = 0
    var pollIsQuiz: Boolean = false
    var pollCorrectOptionIndex: Int = -1
    var pollExplanation: String = ""
    var pollAllowsMultipleAnswers: Boolean = false
    var pollMembersOnly: Boolean = false
    var pollVoteRestriction: String = ""
    var pollCountryCodes: String = ""
    var pollAllowsRevoting: Boolean = false
    var pollCanGetVoters: Boolean = false
    var pollResultsHidden: Boolean = false
    var pollCloseDate: Int = 0
    var pollCanAddOption: Boolean = false
    var pollDescription: String = ""
    var pollMediaKind: String = ""
    var invoiceNeedShippingAddress: Boolean = false

    fun buildOrNull(): MessageSecondaryMetadata? =
        MessageSecondaryMetadata(
            videoStartTimestampSeconds = videoStartTimestampSeconds,
            voiceNoteListened = voiceNoteListened,
            videoNoteViewed = videoNoteViewed,
            videoSupportsStreaming = videoSupportsStreaming,
            videoHasStickers = videoHasStickers,
            latitude = latitude,
            longitude = longitude,
            locationAccuracyMeters = locationAccuracyMeters,
            liveHeadingDegrees = liveHeadingDegrees,
            liveProximityRadiusMeters = liveProximityRadiusMeters,
            venueTitle = venueTitle,
            venueAddress = venueAddress,
            venueType = venueType,
            forwardSourceChatId = forwardSourceChatId,
            forwardSourceMessageId = forwardSourceMessageId,
            forwardOriginUserId = forwardOriginUserId,
            pollQuestion = pollQuestion,
            pollOptions = pollOptions,
            pollIsAnonymous = pollIsAnonymous,
            pollIsClosed = pollIsClosed,
            pollTotalVoters = pollTotalVoters,
            pollIsQuiz = pollIsQuiz,
            pollCorrectOptionIndex = pollCorrectOptionIndex,
            pollExplanation = pollExplanation,
            pollAllowsMultipleAnswers = pollAllowsMultipleAnswers,
            pollMembersOnly = pollMembersOnly,
            pollVoteRestriction = pollVoteRestriction,
            pollCountryCodes = pollCountryCodes,
            pollAllowsRevoting = pollAllowsRevoting,
            pollCanGetVoters = pollCanGetVoters,
            pollResultsHidden = pollResultsHidden,
            pollCloseDate = pollCloseDate,
            pollCanAddOption = pollCanAddOption,
            pollDescription = pollDescription,
            pollMediaKind = pollMediaKind,
            invoiceNeedShippingAddress = invoiceNeedShippingAddress,
        ).orNullIfEmpty()
}

private class ReactionItemBuilder {
    var key: String = ""
    var totalCount: Int = 1
    var isChosen: Boolean = false
    var recentSenderIds: List<Long> = emptyList()

    fun reset() {
        key = ""
        totalCount = 1
        isChosen = false
        recentSenderIds = emptyList()
    }
}

private class PollOptionItemBuilder {
    var text: String = ""
    var voterCount: Int = 0
    var votePercentage: Int = 0
    var isChosen: Boolean = false
    var id: String = ""
    var authorUserId: Long = 0L
    var additionDate: Int = 0
    var recentVoterCount: Int = 0
    var mediaKind: String = ""
    var originalIndex: Int = -1

    fun reset() {
        text = ""
        voterCount = 0
        votePercentage = 0
        isChosen = false
        id = ""
        authorUserId = 0L
        additionDate = 0
        recentVoterCount = 0
        mediaKind = ""
        originalIndex = -1
    }

    fun build(): PollOption =
        PollOption(
            text = text,
            voterCount = voterCount,
            votePercentage = votePercentage,
            isChosen = isChosen,
            id = id,
            authorUserId = authorUserId,
            additionDate = additionDate,
            recentVoterCount = recentVoterCount,
            mediaKind = mediaKind,
            originalIndex = originalIndex,
        )
}

private val reactionItemDispatch: Map<String, (ReactionItemBuilder, JsonStreamReader) -> Boolean> =
    hashMapOf(
        "key" to { b, r -> r.readString("") { b.key = it } },
        "totalCount" to { b, r -> r.readInt(1) { b.totalCount = it } },
        "isChosen" to { b, r -> r.readBoolean(false) { b.isChosen = it } },
        "recentSenderIds" to { b, r -> r.readLongList { b.recentSenderIds = it } },
    )

private val pollOptionItemDispatch: Map<String, (PollOptionItemBuilder, JsonStreamReader) -> Boolean> =
    hashMapOf(
        "text" to { b, r -> r.readString("") { b.text = it } },
        "voterCount" to { b, r -> r.readInt(0) { b.voterCount = it } },
        "votePercentage" to { b, r -> r.readInt(0) { b.votePercentage = it } },
        "isChosen" to { b, r -> r.readBoolean(false) { b.isChosen = it } },
        "id" to { b, r -> r.readString("") { b.id = it } },
        "authorUserId" to { b, r -> r.readLong(0L) { b.authorUserId = it } },
        "additionDate" to { b, r -> r.readInt(0) { b.additionDate = it } },
        "recentVoterCount" to { b, r -> r.readInt(0) { b.recentVoterCount = it } },
        "mediaKind" to { b, r -> r.readString("") { b.mediaKind = it } },
        "originalIndex" to { b, r -> r.readInt(-1) { b.originalIndex = it } },
    )

private fun readReactionsArray(
    reader: JsonStreamReader,
    onValue: (List<MessageReactionSummary>) -> Unit,
): Boolean {
    var list: ArrayList<MessageReactionSummary>? = null
    var itemBuilder: ReactionItemBuilder? = null
    val ok =
        reader.readArray {
            val summary =
                readNextReactionItem(reader) {
                    itemBuilder ?: ReactionItemBuilder().also { itemBuilder = it }
                } ?: return@readArray false
            if (summary !== SKIPPED_REACTION) {
                val out = list ?: ArrayList<MessageReactionSummary>().also { list = it }
                out.add(summary)
            }
            true
        }
    if (!ok) return false
    onValue(list ?: emptyList())
    return true
}

private fun readNextReactionItem(
    reader: JsonStreamReader,
    getBuilder: () -> ReactionItemBuilder,
): MessageReactionSummary? =
    when (reader.peekChar()) {
        '{' -> readReactionObjectItem(reader, getBuilder())
        '"' -> readReactionStringItem(reader)
        else -> if (reader.skipValue()) SKIPPED_REACTION else null
    }

private val SKIPPED_REACTION = MessageReactionSummary(key = "")

private fun readReactionObjectItem(
    reader: JsonStreamReader,
    ib: ReactionItemBuilder,
): MessageReactionSummary? {
    ib.reset()
    if (!reader.readNestedObject(ib, reactionItemDispatch)) return null
    if (ib.key.isBlank()) return SKIPPED_REACTION
    return MessageReactionSummary(
        key = ib.key,
        totalCount = ib.totalCount.coerceAtLeast(1),
        isChosen = ib.isChosen,
        recentSenderIds = ib.recentSenderIds,
    )
}

private fun readReactionStringItem(reader: JsonStreamReader): MessageReactionSummary? {
    val key = reader.parseString() ?: return null
    if (key.isBlank()) return SKIPPED_REACTION
    return MessageReactionSummary(
        key = key,
        totalCount = 1,
        isChosen = false,
        recentSenderIds = emptyList(),
    )
}

private fun readPollOptionsArray(
    reader: JsonStreamReader,
    onValue: (List<PollOption>) -> Unit,
): Boolean {
    var list: ArrayList<PollOption>? = null
    var itemBuilder: PollOptionItemBuilder? = null
    val ok =
        reader.readArray {
            if (reader.peekChar() == '{') {
                val ib = itemBuilder ?: PollOptionItemBuilder().also { itemBuilder = it }
                ib.reset()
                if (!reader.readNestedObject(ib, pollOptionItemDispatch)) return@readArray false
                val out = list ?: ArrayList<PollOption>().also { list = it }
                out.add(ib.build())
                true
            } else {
                reader.skipValue()
            }
        }
    if (!ok) return false
    onValue(list ?: emptyList())
    return true
}

private fun registerCoreMessageFieldsGroup1(map: MutableMap<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean>) {
    map["id"] = { b, r ->
        r.readLong(0L) {
            b.id = it
            b.hasId = true
        }
    }
    map["chatId"] = { b, r -> r.readLong(0L) { b.chatId = it } }
    map["senderName"] = { b, r -> r.readString("") { b.senderName = it } }
    map["senderUserId"] = { b, r -> r.readLong(0L) { b.senderUserId = it } }
    map["text"] = { b, r -> r.readString("") { b.text = it } }
    map["time"] = { b, r -> r.readString("") { b.time = it } }
    map["isOutbound"] = { b, r -> r.readBoolean(false) { b.isOutbound = it } }
    map["status"] = { b, r ->
        r.readString(MessageStatus.SENT.name) { raw ->
            val parsed = parseMessageStatus(raw)
            if (parsed != null) {
                b.status = parsed
            } else {
                b.invalidStatus = true
            }
        }
    }
    map["mediaType"] = { b, r ->
        r.readString(MediaType.NONE.name) { raw ->
            val parsed = parseMediaType(raw)
            if (parsed != null) {
                b.mediaType = parsed
            } else {
                b.invalidMediaType = true
            }
        }
    }
    map["mediaCaption"] = { b, r -> r.readString("") { b.mediaCaption = it } }
    map["mediaFileId"] = { b, r -> r.readInt(0) { b.mediaFileId = it } }
    map["durationSeconds"] = { b, r -> r.readInt(0) { b.durationSeconds = it } }
    map["stickerEmoji"] = { b, r -> r.readString("") { b.stickerEmoji = it } }
    map["isPremiumSticker"] = { b, r -> r.readBoolean(false) { b.isPremiumSticker = it } }
    map["replyToMessageId"] = { b, r -> r.readLong(0L) { b.replyToMessageId = it } }
    map["replyToPreview"] = { b, r -> r.readString("") { b.replyToPreview = it } }
    map["isEdited"] = { b, r -> r.readBoolean(false) { b.isEdited = it } }
    map["isPinned"] = { b, r -> r.readBoolean(false) { b.isPinned = it } }
    map["reactions"] = { b, r -> readReactionsArray(r) { b.reactions = it } }
}

private fun registerCoreMessageFieldsGroup2(map: MutableMap<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean>) {
    map["canGetAddedReactions"] = { b, r -> r.readBoolean(false) { b.canGetAddedReactions = it } }
    map["forwardedFrom"] = { b, r -> r.readString("") { b.forwardedFrom = it } }
    map["messageThreadId"] = { b, r -> r.readLong(0L) { b.messageThreadId = it } }
    map["selfDestructSeconds"] = { b, r -> r.readInt(0) { b.selfDestructSeconds = it } }
    map["transcript"] = { b, r -> r.readString("") { b.transcript = it } }
    map["starCount"] = { b, r -> r.readLong(0L) { b.starCount = it } }
    map["isPaidMediaLocked"] = { b, r -> r.readBoolean(false) { b.isPaidMediaLocked = it } }
    map["mediaMimeType"] = { b, r -> r.readString("") { b.mediaMimeType = it } }
    map["stickerFormat"] = { b, r -> r.readString("") { b.stickerFormat = it } }
    map["hasBotButtons"] = { b, r -> r.readBoolean(false) { b.hasBotButtons = it } }
    map["mediaFilePath"] = { b, r -> r.readString("") { b.mediaFilePath = it.ifBlank { null } } }
    map["effectId"] = { b, r -> r.readLong(0L) { b.effectId = it } }
    map["effectEmoji"] = { b, r -> r.readString("") { b.effectEmoji = it } }
    map["effectIsPremium"] = { b, r -> r.readBoolean(false) { b.effectIsPremium = it } }
    map["hasSpoiler"] = { b, r -> r.readBoolean(false) { b.hasSpoiler = it } }
    map["isViewOnce"] = { b, r -> r.readBoolean(false) { b.isViewOnce = it } }
    map["isExpiredMedia"] = { b, r -> r.readBoolean(false) { b.isExpiredMedia = it } }
    map["dateSeconds"] = { b, r -> r.readInt(0) { b.dateSeconds = it } }
}

private inline fun secDouble(
    b: CachedMessageBuilder,
    r: JsonStreamReader,
    crossinline assign: (MessageSecondaryMetadataBuilder, Double) -> Unit,
): Boolean = r.readDouble(0.0) { if (it != 0.0 || b.secondary != null) assign(b.sec(), it) }

private inline fun secInt(
    b: CachedMessageBuilder,
    r: JsonStreamReader,
    defaultValue: Int = 0,
    crossinline assign: (MessageSecondaryMetadataBuilder, Int) -> Unit,
): Boolean = r.readInt(defaultValue) { if (it != defaultValue || b.secondary != null) assign(b.sec(), it) }

private inline fun secLong(
    b: CachedMessageBuilder,
    r: JsonStreamReader,
    crossinline assign: (MessageSecondaryMetadataBuilder, Long) -> Unit,
): Boolean = r.readLong(0L) { if (it != 0L || b.secondary != null) assign(b.sec(), it) }

private inline fun secBool(
    b: CachedMessageBuilder,
    r: JsonStreamReader,
    defaultValue: Boolean = false,
    crossinline assign: (MessageSecondaryMetadataBuilder, Boolean) -> Unit,
): Boolean = r.readBoolean(defaultValue) { if (it != defaultValue || b.secondary != null) assign(b.sec(), it) }

private inline fun secString(
    b: CachedMessageBuilder,
    r: JsonStreamReader,
    crossinline assign: (MessageSecondaryMetadataBuilder, String) -> Unit,
): Boolean = r.readString("") { if (it.isNotEmpty() || b.secondary != null) assign(b.sec(), it) }

private fun registerSecondaryMessageFieldsGroup1(map: MutableMap<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean>) {
    map["latitude"] = { b, r -> secDouble(b, r) { s, v -> s.latitude = v } }
    map["longitude"] = { b, r -> secDouble(b, r) { s, v -> s.longitude = v } }
    map["locationAccuracyMeters"] = { b, r -> secDouble(b, r) { s, v -> s.locationAccuracyMeters = v } }
    map["liveHeadingDegrees"] = { b, r -> secInt(b, r) { s, v -> s.liveHeadingDegrees = v } }
    map["liveProximityRadiusMeters"] = { b, r -> secInt(b, r) { s, v -> s.liveProximityRadiusMeters = v } }
    map["venueTitle"] = { b, r -> secString(b, r) { s, v -> s.venueTitle = v } }
    map["venueAddress"] = { b, r -> secString(b, r) { s, v -> s.venueAddress = v } }
    map["venueType"] = { b, r -> secString(b, r) { s, v -> s.venueType = v } }
    map["videoStartTimestampSeconds"] = { b, r -> secInt(b, r) { s, v -> s.videoStartTimestampSeconds = v } }
    map["voiceNoteListened"] = { b, r -> secBool(b, r) { s, v -> s.voiceNoteListened = v } }
    map["videoNoteViewed"] = { b, r -> secBool(b, r) { s, v -> s.videoNoteViewed = v } }
    map["videoSupportsStreaming"] = { b, r -> secBool(b, r) { s, v -> s.videoSupportsStreaming = v } }
    map["videoHasStickers"] = { b, r -> secBool(b, r) { s, v -> s.videoHasStickers = v } }
    map["invoiceNeedShippingAddress"] = { b, r -> secBool(b, r) { s, v -> s.invoiceNeedShippingAddress = v } }
    map["forwardSourceChatId"] = { b, r -> secLong(b, r) { s, v -> s.forwardSourceChatId = v } }
    map["forwardSourceMessageId"] = { b, r -> secLong(b, r) { s, v -> s.forwardSourceMessageId = v } }
    map["forwardOriginUserId"] = { b, r -> secLong(b, r) { s, v -> s.forwardOriginUserId = v } }
}

private fun registerSecondaryMessageFieldsGroup2(map: MutableMap<String, (CachedMessageBuilder, JsonStreamReader) -> Boolean>) {
    map["pollQuestion"] = { b, r -> secString(b, r) { s, v -> s.pollQuestion = v } }
    map["pollOptions"] = { b, r ->
        readPollOptionsArray(r) { if (it.isNotEmpty() || b.secondary != null) b.sec().pollOptions = it }
    }
    map["pollIsAnonymous"] = { b, r -> secBool(b, r, true) { s, v -> s.pollIsAnonymous = v } }
    map["pollIsClosed"] = { b, r -> secBool(b, r) { s, v -> s.pollIsClosed = v } }
    map["pollTotalVoters"] = { b, r -> secInt(b, r) { s, v -> s.pollTotalVoters = v } }
    map["pollIsQuiz"] = { b, r -> secBool(b, r) { s, v -> s.pollIsQuiz = v } }
    map["pollCorrectOptionIndex"] = { b, r -> secInt(b, r, -1) { s, v -> s.pollCorrectOptionIndex = v } }
    map["pollExplanation"] = { b, r -> secString(b, r) { s, v -> s.pollExplanation = v } }
    map["pollAllowsMultipleAnswers"] = { b, r -> secBool(b, r) { s, v -> s.pollAllowsMultipleAnswers = v } }
    map["pollMembersOnly"] = { b, r -> secBool(b, r) { s, v -> s.pollMembersOnly = v } }
    map["pollVoteRestriction"] = { b, r -> secString(b, r) { s, v -> s.pollVoteRestriction = v } }
    map["pollCountryCodes"] = { b, r -> secString(b, r) { s, v -> s.pollCountryCodes = v } }
    map["pollAllowsRevoting"] = { b, r -> secBool(b, r) { s, v -> s.pollAllowsRevoting = v } }
    map["pollCanGetVoters"] = { b, r -> secBool(b, r) { s, v -> s.pollCanGetVoters = v } }
    map["pollResultsHidden"] = { b, r -> secBool(b, r) { s, v -> s.pollResultsHidden = v } }
    map["pollCloseDate"] = { b, r -> secInt(b, r) { s, v -> s.pollCloseDate = v } }
    map["pollCanAddOption"] = { b, r -> secBool(b, r) { s, v -> s.pollCanAddOption = v } }
    map["pollDescription"] = { b, r -> secString(b, r) { s, v -> s.pollDescription = v } }
    map["pollMediaKind"] = { b, r -> secString(b, r) { s, v -> s.pollMediaKind = v } }
}

private val messageStatusByName: Map<String, MessageStatus> =
    MessageStatus.values().associateBy { it.name }

private val mediaTypeByName: Map<String, MediaType> =
    MediaType.values().associateBy { it.name }

private fun parseMessageStatus(name: String): MessageStatus? = messageStatusByName[name]

private fun parseMediaType(name: String): MediaType? = mediaTypeByName[name]
