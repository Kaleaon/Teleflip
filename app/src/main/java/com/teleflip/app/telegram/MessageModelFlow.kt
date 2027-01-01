package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.model.PollCountryCodesLabel
import com.teleflip.app.model.PollDescriptionLabel
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.PollOptionOrderPolicy
import com.teleflip.app.model.PollVoteRestrictionLabel
import com.teleflip.app.model.TimestampedMediaLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Message-model mapping and patching: TdApi.Message ->
 * MessageModel (toMessageModel + poll/forward/status helpers),
 * live content/edited-flag patches, sent-message reconciliation,
 * and message-effect resolution/choices. Extracted verbatim from
 * TelegramManager (CODE-01 slice 123); TelegramManager keeps
 * delegating stubs with the original signatures. The bounded
 * lastReadOutboxIds/replacedMessageIds/pollMessageIds fields stay
 * in the manager (cache-bounds tests reflect on them) and arrive
 * by reference, as do the shared message/chat flows and effect
 * caches; extractMediaFileInfo/extractLinkPreview stay in the
 * manager as seams.
 */
@Suppress("LongParameterList")
class MessageModelFlow(
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val findChatById: (Long) -> ChatModel?,
    private val availableMessageEffectIds: MutableStateFlow<List<Long>>,
    private val messageExtractFlow: MessageExtractFlow,
    private val extractMediaFileInfo: (TdApi.MessageContent?) -> Pair<Int, String?>,
    private val extractLinkPreview: (TdApi.MessageContent?) -> LinkPreviewSummary?,
    private val fileReferenceIndex: FileReferenceIndex,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val messageEffectCache: BoundedCache<Long, Pair<String, Boolean>>,
    private val messageEffectPending: MutableSet<Long>,
    private val lastReadOutboxIds: BoundedCache<Long, Long>,
    private val replacedMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val pollMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val getSenderDisplayName: (TdApi.Message) -> String,
    private val formatTime: (Long) -> String,
    private val extractPaidMediaItems: (TdApi.MessageContent?) -> List<PaidMediaItem> = { emptyList() },
    private val pollTargetsByPollId: MutableMap<Long, MutableSet<Pair<Long, Long>>> = HashMap(),
) {
    private fun resolveUpdatedPaidMediaItems(
        newItems: List<PaidMediaItem>,
        oldItems: List<PaidMediaItem>,
    ): List<PaidMediaItem> =
        newItems.map { item ->
            val resolvedPath =
                item.filePath
                    ?: downloadedFilePaths[item.fileId]
                    ?: oldItems.find { it.fileId == item.fileId }?.filePath
            if (resolvedPath == item.filePath) item else item.copy(filePath = resolvedPath)
        }

    fun handleMessageContentUpdated(
        chatId: Long,
        messageId: Long,
        newContent: TdApi.MessageContent?,
    ) {
        if (newContent == null) return
        val newText = messageExtractFlow.extractMessageText(newContent)
        val newCaption = messageExtractFlow.extractMediaCaption(newContent)
        val newMediaType = messageExtractFlow.extractMediaType(newContent)
        val newPaidMediaItems = extractPaidMediaItems(newContent)
        val newPaidMediaCount = messageExtractFlow.extractPaidMediaCount(newContent)
        val newMediaInfo =
            if (newContent is TdApi.MessagePaidMedia) {
                newPaidMediaItems.firstOrNull()?.let { Pair(it.fileId, it.filePath) } ?: Pair(0, null)
            } else {
                extractMediaFileInfo(newContent)
            }
        val newLinkPreview = extractLinkPreview(newContent)
        val starCount = messageExtractFlow.extractStarCount(newContent)
        val isLocked = messageExtractFlow.extractIsPaidMediaLocked(newContent)
        val newTranscript = messageExtractFlow.extractVoiceTranscript(newContent)
        val isExpired = messageExtractFlow.isExpiredMediaContent(newContent)
        val newFormatting = messageExtractFlow.extractFormatting(newContent)
        val hasTimestampEntity = TimestampedMediaLabel.hasMediaTimestampEntity(newContent, newFormatting)
        val captionTimestampOwnMedia =
            TimestampedMediaLabel.captionTimestampRefersToOwnMedia(newContent, newFormatting)
        val updatedStory = newContent as? TdApi.MessageStory
        fileReferenceIndex.indexMessageFileIds(
            chatId = chatId,
            mediaFileId = newMediaInfo.first,
            linkPreviewPhotoFileId = newLinkPreview?.photoFileId ?: 0,
            paidMediaFileIds = newPaidMediaItems.map { it.fileId },
        )
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            current + (
                chatId to
                    list.map { old ->
                        if (old.id != messageId) {
                            old
                        } else {
                            val resolvedPaidItems = resolveUpdatedPaidMediaItems(newPaidMediaItems, old.paidMediaItems)
                            val updatedCore =
                                old.copy(
                                    text = newText.ifBlank { old.text },
                                    mediaCaption = if (isExpired) "" else newCaption,
                                    formatting = newFormatting,
                                    mediaType = newMediaType,
                                    mediaFileId = if (isExpired) 0 else newMediaInfo.first,
                                    mediaFilePath = resolveUpdatedMediaFilePath(old, isExpired, newMediaInfo),
                                    mediaMimeType = messageExtractFlow.extractMediaMimeType(newContent),
                                    starCount = starCount,
                                    isPaidMediaLocked = isLocked,
                                    paidMediaCount = newPaidMediaCount,
                                    paidMediaItems = resolvedPaidItems,
                                    isExpiredMedia = isExpired || old.isExpiredMedia,
                                    transcript = newTranscript.ifBlank { old.transcript },
                                    linkPreview = newLinkPreview,
                                    // Live-location, invoice payment, and view-once expiration updates arrive as
                                    // content updates; they are not user text edits.
                                    isEdited = if (messageExtractFlow.isNonEditContentUpdate(newContent)) old.isEdited else true,
                                )
                            val withStory =
                                if (updatedStory != null) {
                                    updatedCore.withSecondaryMetadata {
                                        it.copy(
                                            storySenderChatId = updatedStory.storyPosterChatId,
                                            storyId = updatedStory.storyId,
                                        )
                                    }
                                } else {
                                    updatedCore
                                }
                            // Content updates carry no hasTimestampedMedia
                            // discriminator: an edit that removes the
                            // timestamp entity clears the label, and a
                            // caption timestamp on this message's own
                            // media sets it. A text timestamp keeps the
                            // stored discriminator (own vs replied-to).
                            val withTimestampGate =
                                withStory.withSecondaryMetadata {
                                    it.copy(
                                        hasTimestampedMedia =
                                            gatedTimestampedMedia(
                                                old.hasTimestampedMedia,
                                                hasTimestampEntity,
                                                captionTimestampOwnMedia,
                                            ),
                                    )
                                }
                            val updatedModel = messageExtractFlow.applyLocationFields(withTimestampGate, newContent)
                            val withInvoice = messageExtractFlow.applyInvoiceFields(updatedModel, newContent)
                            messageExtractFlow.applyChecklistFields(withInvoice, newContent)
                        }
                    }
            )
        }
        fileReferenceIndex.compactIfNeeded(messages.value)
    }

    private fun resolveUpdatedMediaFilePath(
        old: MessageModel,
        isExpired: Boolean,
        newMediaInfo: Pair<Int, String?>,
    ): String? {
        if (isExpired) return null
        return newMediaInfo.second
            ?: downloadedFilePaths[newMediaInfo.first]
            ?: old.mediaFilePath.takeIf { old.mediaFileId == newMediaInfo.first }
    }

    fun handleMessageContentOpened(
        chatId: Long,
        messageId: Long,
    ) {
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            if (list.none { isUnreadOutboundViewOnce(it, messageId) }) {
                current
            } else {
                current + (
                    chatId to
                        list.map { old ->
                            if (isUnreadOutboundViewOnce(old, messageId)) {
                                old.copy(status = MessageStatus.READ)
                            } else {
                                old
                            }
                        }
                )
            }
        }
    }

    /**
     * Live ephemeral-content change (UpdateMessageEphemeralContent):
     * the private content replaces what the row shows, without
     * marking the message edited, and its canBeSaved /
     * hasTimestampedMedia / reply markup override the regular
     * ones, matching toMessageModel. A null ephemeral content
     * means it was removed; the regular content is not carried
     * by the update, so only the "only visible to you" flag
     * clears here and the regular content returns on reload.
     */
    fun handleMessageEphemeralContentUpdated(
        chatId: Long,
        messageId: Long,
        ephemeralContent: TdApi.EphemeralMessageContent?,
    ) {
        val wasEdited = messages.value[chatId]?.firstOrNull { it.id == messageId }?.isEdited
        if (ephemeralContent?.content != null) {
            handleMessageContentUpdated(chatId, messageId, ephemeralContent.content)
        }
        val hasButtons =
            ephemeralContent?.replyMarkup is TdApi.ReplyMarkupInlineKeyboard ||
                ephemeralContent?.replyMarkup is TdApi.ReplyMarkupShowKeyboard
        // Same entity gate as toMessageModel: the ephemeral
        // discriminator alone does not mean a timestamp entity
        // is present in the ephemeral content.
        val ephemeralTimestampedMedia =
            ephemeralContent?.let {
                it.hasTimestampedMedia &&
                    TimestampedMediaLabel.hasMediaTimestampEntity(
                        it.content,
                        messageExtractFlow.extractFormatting(it.content),
                    )
            }
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            if (list.none {
                    it.id == messageId &&
                        ephemeralFlagsDiffer(it, ephemeralContent, hasButtons, wasEdited, ephemeralTimestampedMedia)
                }
            ) {
                current
            } else {
                current + (
                    chatId to
                        list.map { old ->
                            if (old.id == messageId) {
                                applyEphemeralFlags(old, ephemeralContent, hasButtons, wasEdited, ephemeralTimestampedMedia)
                            } else {
                                old
                            }
                        }
                )
            }
        }
    }

    /**
     * Live fact-check change (UpdateMessageFactCheck): a note
     * added, changed, or removed after the row rendered reaches
     * the row without a reload, matching toMessageModel's
     * extraction. A null fact check clears the note.
     */
    fun handleMessageFactCheckUpdated(
        chatId: Long,
        messageId: Long,
        factCheck: TdApi.FactCheck?,
    ) {
        val factCheckText = factCheck?.text?.text.orEmpty()
        val factCheckCountryCode = factCheck?.countryCode.orEmpty()
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            val changed =
                list.any {
                    it.id == messageId &&
                        (it.factCheckText != factCheckText || it.factCheckCountryCode != factCheckCountryCode)
                }
            if (!changed) {
                current
            } else {
                current + (
                    chatId to
                        list.map { old ->
                            if (old.id == messageId) {
                                old.withSecondaryMetadata {
                                    it.copy(
                                        factCheckText = factCheckText,
                                        factCheckCountryCode = factCheckCountryCode,
                                    )
                                }
                            } else {
                                old
                            }
                        }
                )
            }
        }
    }

    /**
     * Live mention-read change (UpdateMessageMentionRead): the
     * server says this message's @-mention of the user was read
     * (here or on another device), so the row's "@ mention" flag
     * clears without a reload. Display-only; this reacts to a
     * read that already happened and never marks anything read.
     */
    fun handleMessageMentionRead(
        chatId: Long,
        messageId: Long,
    ) {
        patchMessageRow(messages, chatId, messageId, { it.containsUnreadMention }) {
            it.withSecondaryMetadata { meta -> meta.copy(containsUnreadMention = false) }
        }
    }

    /**
     * Live unread-poll-votes change
     * (UpdateMessageContainsUnreadPollVotes): votes on the
     * user's own poll arrived, or were read elsewhere, so the
     * row's "new poll votes" flag follows without a reload.
     * Display-only; never marks anything read.
     */
    fun handleMessageContainsUnreadPollVotesUpdated(
        chatId: Long,
        messageId: Long,
        containsUnreadPollVotes: Boolean,
    ) {
        patchMessageRow(
            messages,
            chatId,
            messageId,
            { it.containsUnreadPollVotes != containsUnreadPollVotes },
        ) {
            it.withSecondaryMetadata { meta -> meta.copy(containsUnreadPollVotes = containsUnreadPollVotes) }
        }
    }

    /**
     * Live unread-reactions change
     * (UpdateMessageUnreadReactions): reactions on the user's
     * message arrived, or were read elsewhere, so the row's
     * new-reaction count follows without a reload.
     * Display-only; never marks anything read.
     */
    fun handleMessageUnreadReactionsUpdated(
        chatId: Long,
        messageId: Long,
        unreadReactionCount: Int,
    ) {
        patchMessageRow(
            messages,
            chatId,
            messageId,
            { it.unreadReactionCount != unreadReactionCount },
        ) {
            it.withSecondaryMetadata { meta -> meta.copy(unreadReactionCount = unreadReactionCount) }
        }
    }

    /**
     * Live suggested-post change
     * (UpdateMessageSuggestedPostInfo): the post was approved,
     * declined, or repriced, so the row's suggested-post state
     * and price follow without a reload. Display-only.
     */
    fun handleMessageSuggestedPostInfoUpdated(
        chatId: Long,
        messageId: Long,
        info: TdApi.SuggestedPostInfo?,
    ) {
        val state = suggestedPostStateName(info)
        val starCount =
            (info?.price as? TdApi.SuggestedPostPriceStar)?.starCount ?: 0L
        val gramCentCount =
            (info?.price as? TdApi.SuggestedPostPriceGram)?.gramCentCount ?: 0L
        patchMessageRow(
            messages,
            chatId,
            messageId,
            {
                it.suggestedPostState != state ||
                    it.suggestedPostStarCount != starCount ||
                    it.suggestedPostGramCentCount != gramCentCount
            },
        ) {
            it.withSecondaryMetadata { meta ->
                meta.copy(
                    suggestedPostState = state,
                    suggestedPostStarCount = starCount,
                    suggestedPostGramCentCount = gramCentCount,
                )
            }
        }
    }

    private fun isUnreadOutboundViewOnce(
        message: MessageModel,
        messageId: Long,
    ): Boolean {
        val isOutboundViewOnce = message.isOutbound && message.isViewOnce
        return message.id == messageId && isOutboundViewOnce && message.status == MessageStatus.SENT
    }

    fun handleMessageEditedFlag(
        chatId: Long,
        messageId: Long,
        editDate: Int,
    ) {
        if (editDate <= 0) return
        val currentMap = messages.value.toMutableMap()
        val list = (currentMap[chatId] ?: return).toMutableList()
        val idx = list.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isEdited = true)
            currentMap[chatId] = list
            messages.value = currentMap
        }
    }

    private fun messageStatus(msg: TdApi.Message): MessageStatus =
        when {
            !msg.isOutgoing -> MessageStatus.READ
            msg.sendingState is TdApi.MessageSendingStatePending -> MessageStatus.SENDING
            msg.sendingState is TdApi.MessageSendingStateFailed -> MessageStatus.FAILED
            msg.id <= (lastReadOutboxIds[msg.chatId] ?: 0L) -> MessageStatus.READ
            else -> MessageStatus.SENT
        }

    fun reconcileSentMessage(
        oldMessageId: Long,
        message: TdApi.Message,
    ) {
        if (message.schedulingState != null) return
        if (oldMessageId != message.id) replacedMessageIds[message.chatId to oldMessageId] = message.id
        val model = toMessageModel(message)
        messages.update { current ->
            val messages = current[message.chatId].orEmpty()
            val index = messages.indexOfFirst { it.id == oldMessageId || it.id == message.id }
            val updated = messages.filterNot { it.id == oldMessageId || it.id == message.id }.toMutableList()
            val resolved = model.copy(mediaFilePath = downloadedFilePaths[model.mediaFileId] ?: model.mediaFilePath)
            updated.add(if (index < 0) updated.size else index.coerceAtMost(updated.size), resolved)
            current + (message.chatId to updated)
        }
    }

    fun pollOptions(poll: TdApi.Poll): List<PollOption> =
        PollOptionOrderPolicy
            .orderedIndices(poll.options.size, poll.optionOrder)
            .map { index ->
                val option = poll.options[index]
                PollOption(
                    text = option.text.text,
                    voterCount = option.voterCount,
                    votePercentage = option.votePercentage,
                    isChosen = option.isChosen,
                    id = option.id.orEmpty(),
                    authorUserId = (option.author as? TdApi.MessageSenderUser)?.userId ?: 0L,
                    additionDate = option.additionDate,
                    recentVoterCount = option.recentVoterIds?.size ?: 0,
                    isBeingChosen = option.isBeingChosen,
                    mediaKind = pollMediaKind(option.media),
                    originalIndex = index,
                )
            }

    private fun extractForwardedFrom(forwardInfo: TdApi.MessageForwardInfo?): String {
        val origin = forwardInfo?.origin ?: return ""
        return when (origin) {
            is TdApi.MessageOriginUser -> {
                val user = userCache[origin.senderUserId]
                if (user != null) {
                    "${user.firstName} ${user.lastName.orEmpty()}".trim().ifBlank { "User" }
                } else {
                    if (origin.senderUserId > 0L) tdClient()?.send(TdApi.GetUser(origin.senderUserId), resultHandler)
                    "User"
                }
            }
            is TdApi.MessageOriginHiddenUser -> origin.senderName.ifBlank { "Hidden User" }
            is TdApi.MessageOriginChat -> {
                findChatById(origin.senderChatId)?.title
                    ?: origin.authorSignature.ifBlank { "Chat" }
            }
            is TdApi.MessageOriginChannel -> {
                findChatById(origin.chatId)?.title
                    ?: origin.authorSignature.ifBlank { "Channel" }
            }
            else -> ""
        }
    }

    private fun extractViaBotUsername(viaBotUserId: Long): String {
        if (viaBotUserId == 0L) return ""
        val user = userCache[viaBotUserId]
        if (user == null) {
            tdClient()?.send(TdApi.GetUser(viaBotUserId), resultHandler)
            return ""
        }
        return user.usernames?.editableUsername?.takeIf { it.isNotBlank() }
            ?: user.usernames?.activeUsernames?.firstOrNull { it.isNotBlank() }
            ?: user.firstName.orEmpty()
    }

    fun toMessageModel(msg: TdApi.Message): MessageModel {
        // Ephemeral content (visible only to the signed-in
        // user) replaces the regular content for display.
        val content = msg.ephemeralContent?.content ?: msg.content
        (content as? TdApi.MessagePoll)?.poll?.let { poll ->
            recordPollTarget(pollMessageIds, pollTargetsByPollId, msg.chatId, msg.id, poll.id)
        }
        val mediaType = messageExtractFlow.extractMediaType(content)
        val paidMediaItems = extractPaidMediaItems(content)
        val paidMediaCount = messageExtractFlow.extractPaidMediaCount(content)
        val mediaInfo = messageMediaInfo(content, paidMediaItems)
        val stickerInfo = messageExtractFlow.extractStickerInfo(content)
        val pollData = extractPollData(content)
        val (mappedReactions, canGetAdded) = ReactionMapper.fromInteractionInfo(msg.interactionInfo)
        // Resolve the forward origin before secondary metadata so the
        // primary attribution lookup happens ahead of paid-reactor
        // sender lookups (ChatMapLookupFlowsTest pins this order).
        val forwardedFrom = extractForwardedFrom(msg.forwardInfo)
        val formatting = messageExtractFlow.extractFormatting(content)
        val secondaryMetadata = buildSecondaryMetadata(msg, content, pollData, formatting)
        val model =
            MessageModel(
                id = msg.id,
                chatId = msg.chatId,
                senderName = getSenderDisplayName(msg),
                text = messageExtractFlow.extractMessageTextForMessage(msg),
                time = formatTime(msg.date.toLong() * 1000),
                dateSeconds = msg.date,
                isOutbound = msg.isOutgoing,
                status = messageStatus(msg),
                mediaType = mediaType,
                formatting = formatting,
                hasBotButtons =
                    (msg.ephemeralContent?.replyMarkup ?: msg.replyMarkup).let {
                        it is TdApi.ReplyMarkupInlineKeyboard ||
                            it is TdApi.ReplyMarkupShowKeyboard
                    },
                mediaCaption = messageExtractFlow.extractMediaCaption(content),
                mediaFilePath = mediaInfo.second,
                mediaFileId = mediaInfo.first,
                mediaMimeType = messageExtractFlow.extractMediaMimeType(content),
                stickerFormat = stickerFormatName(content),
                stickerEmoji = stickerInfo.first,
                isPremiumSticker = stickerInfo.second,
                stickerSetId = stickerInfo.third,
                starCount = messageExtractFlow.extractStarCount(content),
                isPaidMediaLocked = messageExtractFlow.extractIsPaidMediaLocked(content),
                paidMediaCount = paidMediaCount,
                paidMediaItems = paidMediaItems,
                hasSpoiler = messageExtractFlow.extractHasSpoiler(content),
                transcript = messageExtractFlow.extractVoiceTranscript(content),
                durationSeconds = extractDurationSeconds(content, paidMediaItems),
                messageThreadId = extractMessageTopicId(msg.topicId),
                replyToMessageId = (msg.replyTo as? TdApi.MessageReplyToMessage)?.messageId ?: 0L,
                replyToPreview = replyToPreview(msg),
                forwardedFrom = forwardedFrom,
                linkPreview = extractLinkPreview(content),
                selfDestructSeconds = (msg.selfDestructType as? TdApi.MessageSelfDestructTypeTimer)?.selfDestructTime ?: 0,
                isViewOnce = msg.selfDestructType is TdApi.MessageSelfDestructTypeImmediately,
                isExpiredMedia = messageExtractFlow.isExpiredMediaContent(content),
                isEdited = msg.editDate > 0,
                isPinned = msg.isPinned,
                reactions = mappedReactions,
                canGetAddedReactions = canGetAdded,
                effectId = msg.effectId,
                effectEmoji = messageEffectCache[msg.effectId]?.first ?: "",
                effectIsPremium = messageEffectCache[msg.effectId]?.second ?: false,
                viewCount = msg.interactionInfo?.viewCount ?: 0,
                forwardCount = msg.interactionInfo?.forwardCount ?: 0,
                replyCount = msg.interactionInfo?.replyInfo?.replyCount ?: 0,
                authorSignature = msg.authorSignature.orEmpty(),
                senderTag = msg.senderTag.orEmpty(),
                senderUserId = (msg.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L,
                isChannelPost = msg.isChannelPost,
                secondaryMetadata = secondaryMetadata,
            )
        if (msg.effectId != 0L && !messageEffectCache.containsKey(msg.effectId)) {
            resolveMessageEffect(msg.effectId)
        }

        fileReferenceIndex.indexMessage(msg.chatId, model)
        val withInvoice = messageExtractFlow.applyInvoiceFields(model, content)
        return messageExtractFlow.applyChecklistFields(withInvoice, content)
    }

    private fun extractMessageTopicId(topic: TdApi.MessageTopic?): Long =
        when (topic) {
            is TdApi.MessageTopicForum -> topic.forumTopicId.toLong()
            is TdApi.MessageTopicDirectMessages -> topic.directMessagesChatTopicId
            else -> 0L
        }

    private fun buildSecondaryMetadata(
        msg: TdApi.Message,
        content: TdApi.MessageContent?,
        pollData: PollData,
        formatting: List<MessageFormatting>,
    ): MessageSecondaryMetadata? =
        buildMessageSecondaryMetadata(
            msg = msg,
            content = content,
            pollData = pollData,
            messageExtractFlow = messageExtractFlow,
            formatting = formatting,
            viaBotUsername = extractViaBotUsername(msg.viaBotUserId),
            paidReactors =
                ReactionMapper.fromPaidReactors(msg.interactionInfo) { sender ->
                    resolveCachedSenderName(sender)
                },
        )

    private fun resolveCachedSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                if (user != null) {
                    "${user.firstName} ${user.lastName.orEmpty()}".trim()
                } else {
                    ""
                }
            }
            is TdApi.MessageSenderChat -> findChatById(sender.chatId)?.title.orEmpty()
            else -> ""
        }

    private fun messageMediaInfo(
        content: TdApi.MessageContent?,
        paidMediaItems: List<PaidMediaItem>,
    ): Pair<Int, String?> =
        if (content is TdApi.MessagePaidMedia) {
            paidMediaItems.firstOrNull()?.let { Pair(it.fileId, it.filePath) } ?: Pair(0, null)
        } else {
            extractMediaFileInfo(content)
        }

    private fun replyToPreview(msg: TdApi.Message): String =
        (msg.replyTo as? TdApi.MessageReplyToMessage)?.let { reply ->
            reply.quote?.text?.text ?: messageExtractFlow.extractMessageText(reply.content)
        }.orEmpty()

    /**
     * Resolve a message effect's emoji/Premium flag (B13) and patch
     * any already-rendered messages carrying it. Failure leaves the
     * sparkles-only label; the pending guard is released so a later
     * load can retry.
     */
    private fun resolveMessageEffect(effectId: Long) {
        if (!messageEffectPending.add(effectId)) return
        val client = tdClient()
        if (client == null) {
            messageEffectPending.remove(effectId)
            return
        }
        client.send(TdApi.GetMessageEffect(effectId)) { result ->
            messageEffectPending.remove(effectId)
            val effect = result as? TdApi.MessageEffect ?: return@send
            val resolved = (effect.emoji ?: "") to effect.isPremium
            messageEffectCache[effectId] = resolved
            patchMessageEffect(messages, effectId, resolved.first, resolved.second)
        }
    }

    /**
     * Resolve the currently available text-sendable effects (B13
     * slice 2) to picker entries, order preserved. Cached lookups
     * answer at once; misses go through GetMessageEffect and an
     * unresolved effect still lists (sparkles label) rather than
     * vanishing. [onResult] may run on a TDLib thread.
     */
    fun messageEffectChoices(onResult: (List<MessageEffectPickerPolicy.Entry>) -> Unit) {
        val ids = availableMessageEffectIds.value
        if (ids.isEmpty()) {
            onResult(emptyList())
            return
        }
        val resolved = java.util.concurrent.ConcurrentHashMap<Long, Pair<String, Boolean>>()
        val remaining = java.util.concurrent.atomic.AtomicInteger(ids.size)

        fun finishOne(
            id: Long,
            value: Pair<String, Boolean>,
        ) {
            resolved[id] = value
            if (remaining.decrementAndGet() == 0) {
                onResult(
                    ids.map { effectId ->
                        val pair = resolved[effectId] ?: ("" to false)
                        MessageEffectPickerPolicy.Entry(
                            effectId,
                            pair.first,
                            pair.second,
                        )
                    },
                )
            }
        }
        for (id in ids) {
            val cached = messageEffectCache[id]
            val client = tdClient()
            if (cached != null || client == null) {
                finishOne(id, cached ?: ("" to false))
            } else {
                client.send(TdApi.GetMessageEffect(id)) { result ->
                    val effect = result as? TdApi.MessageEffect
                    val value =
                        if (effect == null) {
                            "" to false
                        } else {
                            ((effect.emoji ?: "") to effect.isPremium).also {
                                messageEffectCache[id] = it
                            }
                        }
                    finishOne(id, value)
                }
            }
        }
    }
}

private fun recordPollTarget(
    pollMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    pollTargetsByPollId: MutableMap<Long, MutableSet<Pair<Long, Long>>>,
    chatId: Long,
    messageId: Long,
    pollId: Long,
) {
    val key = chatId to messageId
    val previousPollId = pollMessageIds[key]
    pollMessageIds[key] = pollId
    synchronized(pollTargetsByPollId) {
        if (previousPollId != null && previousPollId != pollId) {
            val previousTargets = pollTargetsByPollId[previousPollId]
            if (previousTargets != null) {
                previousTargets.remove(key)
                if (previousTargets.isEmpty()) {
                    pollTargetsByPollId.remove(previousPollId)
                }
            }
        }
        pollTargetsByPollId.getOrPut(pollId) { HashSet() }.add(key)
    }
}

private fun patchMessageEffect(
    messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    effectId: Long,
    emoji: String,
    isPremium: Boolean,
) {
    messages.update { current ->
        var updatedMap: MutableMap<Long, List<MessageModel>>? = null
        for ((chatId, chatMessages) in current) {
            val updatedList = patchChatMessagesForEffect(chatMessages, effectId, emoji, isPremium)
            if (updatedList != null) {
                val targetMap = updatedMap ?: current.toMutableMap().also { updatedMap = it }
                targetMap[chatId] = updatedList
            }
        }
        updatedMap ?: current
    }
}

private fun patchChatMessagesForEffect(
    chatMessages: List<MessageModel>,
    effectId: Long,
    emoji: String,
    isPremium: Boolean,
): List<MessageModel>? {
    var updatedList: MutableList<MessageModel>? = null
    for (index in chatMessages.indices) {
        val message = chatMessages[index]
        if (message.effectId == effectId && message.effectEmoji != emoji) {
            val targetList = updatedList ?: chatMessages.toMutableList().also { updatedList = it }
            targetList[index] =
                message.copy(
                    effectEmoji = emoji,
                    effectIsPremium = isPremium,
                )
        }
    }
    return updatedList
}

/** Stored label flag after a live content update (see caller). */
private fun gatedTimestampedMedia(
    stored: Boolean,
    hasTimestampEntity: Boolean,
    captionTimestampOwnMedia: Boolean,
): Boolean = hasTimestampEntity && (stored || captionTimestampOwnMedia)

private fun ephemeralFlagsDiffer(
    old: MessageModel,
    ephemeralContent: TdApi.EphemeralMessageContent?,
    hasButtons: Boolean,
    wasEdited: Boolean?,
    ephemeralTimestampedMedia: Boolean?,
): Boolean =
    old.isEphemeral != (ephemeralContent != null) ||
        (wasEdited != null && old.isEdited != wasEdited) ||
        (ephemeralContent != null && old.canBeSaved != ephemeralContent.canBeSaved) ||
        (ephemeralTimestampedMedia != null && old.hasTimestampedMedia != ephemeralTimestampedMedia) ||
        (ephemeralContent != null && old.hasBotButtons != hasButtons)

private fun applyEphemeralFlags(
    old: MessageModel,
    ephemeralContent: TdApi.EphemeralMessageContent?,
    hasButtons: Boolean,
    wasEdited: Boolean?,
    ephemeralTimestampedMedia: Boolean?,
): MessageModel =
    old.copy(
        isEdited = wasEdited ?: old.isEdited,
        hasBotButtons = if (ephemeralContent != null) hasButtons else old.hasBotButtons,
    ).withSecondaryMetadata { meta ->
        meta.copy(
            isEphemeral = ephemeralContent != null,
            canBeSaved = ephemeralContent?.canBeSaved ?: old.canBeSaved,
            hasTimestampedMedia = ephemeralTimestampedMedia ?: old.hasTimestampedMedia,
        )
    }

/**
 * Patch one rendered row in place when [changed] says the
 * stored row differs; a no-op (same map instance) otherwise,
 * so live flag updates never churn collectors.
 */
private fun patchMessageRow(
    messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    chatId: Long,
    messageId: Long,
    changed: (MessageModel) -> Boolean,
    patch: (MessageModel) -> MessageModel,
) {
    messages.update { current ->
        val list = current[chatId] ?: return@update current
        if (list.none { it.id == messageId && changed(it) }) {
            current
        } else {
            current + (
                chatId to
                    list.map { old -> if (old.id == messageId) patch(old) else old }
            )
        }
    }
}

private data class PollData(
    val question: String = "",
    val options: List<PollOption> = emptyList(),
    val isAnonymous: Boolean = true,
    val isClosed: Boolean = false,
    val totalVoters: Int = 0,
    val isQuiz: Boolean = false,
    val correctOptionIndex: Int = -1,
    val explanation: String = "",
    val allowsMultipleAnswers: Boolean = false,
    val membersOnly: Boolean = false,
    val voteRestriction: String = "",
    val countryCodes: String = "",
    val allowsRevoting: Boolean = false,
    val canGetVoters: Boolean = false,
    val resultsHidden: Boolean = false,
    val closeDate: Int = 0,
    val canAddOption: Boolean = false,
    val description: String = "",
    val mediaKind: String = "",
)

// Slice 573: kind-only name for a poll
// option's attached media. Empty when
// there is none; "media" for a future
// PollMedia kind this build predates.
private fun pollMediaKind(media: TdApi.PollMedia?): String =
    when (media) {
        null -> ""
        is TdApi.PollMediaPhoto -> "photo"
        is TdApi.PollMediaVideo -> "video"
        is TdApi.PollMediaAnimation -> "animation"
        is TdApi.PollMediaAudio -> "audio"
        is TdApi.PollMediaDocument -> "document"
        is TdApi.PollMediaLink -> "link"
        is TdApi.PollMediaLocation -> "location"
        is TdApi.PollMediaVenue -> "venue"
        is TdApi.PollMediaSticker -> "sticker"
        else -> "media"
    }

private fun extractPollData(content: TdApi.MessageContent?): PollData {
    if (content !is TdApi.MessagePoll) return PollData()
    val poll = content.poll ?: return PollData()
    val questionText = poll.question?.text ?: ""
    // Slice 579: extraction must apply optionOrder
    // too. Slice 578 ordered only the UpdatePoll
    // fold (pollOptions above), so a shuffled poll
    // first rendered -- and voted -- in raw order
    // until an update arrived.
    val optionsList =
        poll.options?.let { opts ->
            PollOptionOrderPolicy
                .orderedIndices(opts.size, poll.optionOrder)
                .map { index ->
                    val opt = opts[index]
                    PollOption(
                        text = opt.text?.text ?: "",
                        voterCount = opt.voterCount,
                        votePercentage = opt.votePercentage,
                        isChosen = opt.isChosen,
                        id = opt.id.orEmpty(),
                        authorUserId = (opt.author as? TdApi.MessageSenderUser)?.userId ?: 0L,
                        additionDate = opt.additionDate,
                        recentVoterCount = opt.recentVoterIds?.size ?: 0,
                        isBeingChosen = opt.isBeingChosen,
                        mediaKind = pollMediaKind(opt.media),
                        originalIndex = index,
                    )
                }
        } ?: emptyList()

    var isQuizMode = false
    var correctIndex = -1
    var explanationText = ""

    when (val pollType = poll.type) {
        is TdApi.PollTypeQuiz -> {
            isQuizMode = true
            correctIndex = pollType.correctOptionIds?.firstOrNull() ?: -1
            explanationText = pollType.explanation?.text ?: ""
        }
        else -> {}
    }

    return PollData(
        question = questionText,
        options = optionsList,
        isAnonymous = poll.isAnonymous,
        isClosed = poll.isClosed,
        totalVoters = poll.totalVoterCount,
        isQuiz = isQuizMode,
        correctOptionIndex = correctIndex,
        explanation = explanationText,
        allowsMultipleAnswers = poll.allowsMultipleAnswers,
        membersOnly = poll.membersOnly,
        voteRestriction =
            PollVoteRestrictionLabel.encode(poll.voteRestrictionReason),
        countryCodes = PollCountryCodesLabel.encode(poll.countryCodes),
        allowsRevoting = poll.allowsRevoting,
        canGetVoters = poll.canGetVoters,
        resultsHidden = !poll.canSeeResults,
        closeDate = poll.closeDate,
        canAddOption = content.canAddOption,
        // Slice 580: MessagePoll.description
        // was dropped, so a poll's explanatory
        // text never showed. UpdatePoll carries
        // no MessagePoll, so this rides through
        // poll updates like canAddOption.
        description = PollDescriptionLabel.normalize(content.description?.text),
        // Slice 581: MessagePoll.media (the
        // poll's own attachment) was dropped;
        // kind only, rides through UpdatePoll
        // like description. Never fetched.
        mediaKind = pollMediaKind(content.media),
    )
}

private fun suggestedPostStateName(info: TdApi.SuggestedPostInfo?): String =
    when (info?.state) {
        is TdApi.SuggestedPostStatePending -> "pending"
        is TdApi.SuggestedPostStateApproved -> "approved"
        is TdApi.SuggestedPostStateDeclined -> "declined"
        else -> ""
    }

private fun stickerFormatName(content: TdApi.MessageContent?): String =
    when ((content as? TdApi.MessageSticker)?.sticker?.format) {
        is TdApi.StickerFormatTgs -> "tgs"
        is TdApi.StickerFormatWebm -> "webm"
        else -> "webp"
    }

private fun extractDurationSeconds(
    content: TdApi.MessageContent?,
    paidMediaItems: List<PaidMediaItem>,
): Int =
    when (content) {
        is TdApi.MessageVoiceNote -> content.voiceNote?.duration ?: 0
        is TdApi.MessageAudio -> content.audio?.duration ?: 0
        is TdApi.MessageVideo -> content.video?.duration ?: 0
        is TdApi.MessageVideoNote -> content.videoNote?.duration ?: 0
        is TdApi.MessageAnimation -> content.animation?.duration ?: 0
        is TdApi.MessagePaidMedia -> paidMediaItems.firstOrNull()?.durationSeconds ?: 0
        else -> 0
    }

private fun buildMessageSecondaryMetadata(
    msg: TdApi.Message,
    content: TdApi.MessageContent?,
    pollData: PollData,
    messageExtractFlow: MessageExtractFlow,
    formatting: List<MessageFormatting>,
    viaBotUsername: String,
    paidReactors: List<com.teleflip.app.model.PaidReactorSummary>,
): MessageSecondaryMetadata? {
    val liveLocation = content as? TdApi.MessageLiveLocation
    val venue = (content as? TdApi.MessageVenue)?.venue
    val videoContent = content as? TdApi.MessageVideo
    val storyContent = content as? TdApi.MessageStory
    val base =
        MessageSecondaryMetadata(
            videoStartTimestampSeconds = videoContent?.startTimestamp ?: 0,
            voiceNoteListened = (content as? TdApi.MessageVoiceNote)?.isListened == true,
            videoNoteViewed = (content as? TdApi.MessageVideoNote)?.isViewed == true,
            videoSupportsStreaming = videoContent?.video?.supportsStreaming == true,
            videoHasStickers = videoContent?.video?.hasStickers == true,
            latitude = messageExtractFlow.extractLatitude(content),
            longitude = messageExtractFlow.extractLongitude(content),
            locationAccuracyMeters = messageExtractFlow.extractLocationAccuracy(content),
            livePeriodSeconds = liveLocation?.location?.livePeriod ?: 0,
            liveExpiresInSeconds = liveLocation?.expiresIn ?: 0,
            liveHeadingDegrees = liveLocation?.location?.heading ?: 0,
            liveProximityRadiusMeters = liveLocation?.location?.proximityAlertRadius ?: 0,
            venueTitle = venue?.title ?: "",
            venueAddress = venue?.address ?: "",
            venueType = venue?.type ?: "",
            pollQuestion = pollData.question,
            pollOptions = pollData.options,
            pollIsAnonymous = pollData.isAnonymous,
            pollIsClosed = pollData.isClosed,
            pollTotalVoters = pollData.totalVoters,
            pollIsQuiz = pollData.isQuiz,
            pollCorrectOptionIndex = pollData.correctOptionIndex,
            pollExplanation = pollData.explanation,
            pollAllowsMultipleAnswers = pollData.allowsMultipleAnswers,
            pollMembersOnly = pollData.membersOnly,
            pollVoteRestriction = pollData.voteRestriction,
            pollCountryCodes = pollData.countryCodes,
            pollAllowsRevoting = pollData.allowsRevoting,
            pollCanGetVoters = pollData.canGetVoters,
            pollResultsHidden = pollData.resultsHidden,
            pollCloseDate = pollData.closeDate,
            pollCanAddOption = pollData.canAddOption,
            pollDescription = pollData.description,
            pollMediaKind = pollData.mediaKind,
            storySenderChatId = storyContent?.storyPosterChatId ?: 0L,
            storyId = storyContent?.storyId ?: 0,
        )
    return withMessageAttributionMetadata(
        base,
        msg,
        viaBotUsername,
        paidReactors,
        TimestampedMediaLabel.hasMediaTimestampEntity(content, formatting),
    ).orNullIfEmpty()
}

private fun withMessageAttributionMetadata(
    base: MessageSecondaryMetadata,
    msg: TdApi.Message,
    viaBotUsername: String,
    paidReactors: List<com.teleflip.app.model.PaidReactorSummary>,
    hasTimestampEntity: Boolean,
): MessageSecondaryMetadata {
    val ephemeral = msg.ephemeralContent
    val restriction = msg.restrictionInfo
    val suggestedPrice = msg.suggestedPostInfo?.price
    val forwardNav = extractForwardNavIds(msg.forwardInfo)
    return base.copy(
        forwardSourceChatId = forwardNav.sourceChatId,
        forwardSourceMessageId = forwardNav.sourceMessageId,
        forwardOriginUserId = forwardNav.originUserId,
        paidMessageStarCount = msg.paidMessageStarCount,
        senderBoostCount = msg.senderBoostCount,
        factCheckText = msg.factCheck?.text?.text.orEmpty(),
        factCheckCountryCode = msg.factCheck?.countryCode.orEmpty(),
        viaBotUsername = viaBotUsername,
        containsUnreadMention = msg.containsUnreadMention,
        containsUnreadPollVotes = msg.containsUnreadPollVotes,
        restrictionReason = restriction?.restrictionReason.orEmpty(),
        hasSensitiveContent = restriction?.hasSensitiveContent ?: false,
        importedSenderName = msg.importInfo?.senderName.orEmpty(),
        importedDateSeconds = msg.importInfo?.date ?: 0,
        // Stored flag is label-worthy only: TDLib's
        // hasTimestampedMedia is the own-vs-replied-to
        // discriminator, not proof a timestamp entity exists,
        // so it is gated on an actual entity in the content.
        hasTimestampedMedia =
            (ephemeral?.hasTimestampedMedia ?: msg.hasTimestampedMedia) && hasTimestampEntity,
        unreadReactionCount = msg.unreadReactions?.size ?: 0,
        autoDeleteInSeconds = msg.autoDeleteIn,
        senderBusinessBotUserId = msg.senderBusinessBotUserId,
        isFromOffline = msg.isFromOffline,
        canBeSaved = ephemeral?.canBeSaved ?: msg.canBeSaved,
        mediaAlbumId = msg.mediaAlbumId,
        hasGuestBotCaller = msg.guestBotCallerId != null,
        isPaidStarSuggestedPost = msg.isPaidStarSuggestedPost,
        isPaidGramSuggestedPost = msg.isPaidGramSuggestedPost,
        suggestedPostState = suggestedPostStateName(msg.suggestedPostInfo),
        suggestedPostStarCount = (suggestedPrice as? TdApi.SuggestedPostPriceStar)?.starCount ?: 0L,
        suggestedPostGramCentCount = (suggestedPrice as? TdApi.SuggestedPostPriceGram)?.gramCentCount ?: 0L,
        summaryLanguageCode = msg.summaryLanguageCode.orEmpty(),
        selfDestructInSeconds = msg.selfDestructIn,
        isEphemeral = ephemeral != null,
        paidReactors = paidReactors,
    )
}

private data class ForwardNavIds(
    val sourceChatId: Long = 0L,
    val sourceMessageId: Long = 0L,
    val originUserId: Long = 0L,
)

private fun extractForwardNavIds(forwardInfo: TdApi.MessageForwardInfo?): ForwardNavIds {
    if (forwardInfo == null) return ForwardNavIds()
    val originUserId = (forwardInfo.origin as? TdApi.MessageOriginUser)?.senderUserId ?: 0L
    val (sourceChatId, sourceMessageId) = extractForwardChatAndMessageIds(forwardInfo.source, forwardInfo.origin)
    return ForwardNavIds(
        sourceChatId = sourceChatId,
        sourceMessageId = sourceMessageId,
        originUserId = originUserId,
    )
}

private fun extractForwardChatAndMessageIds(
    source: TdApi.ForwardSource?,
    origin: TdApi.MessageOrigin?,
): Pair<Long, Long> {
    val exactSource = source?.takeIf { it.chatId != 0L && it.messageId != 0L }
    if (exactSource != null) return exactSource.chatId to exactSource.messageId
    val channel = origin as? TdApi.MessageOriginChannel
    if (channel != null && channel.chatId != 0L && channel.messageId != 0L) {
        return channel.chatId to channel.messageId
    }
    val chatId =
        source?.chatId?.takeIf { it != 0L }
            ?: channel?.chatId?.takeIf { it != 0L }
            ?: (origin as? TdApi.MessageOriginChat)?.senderChatId?.takeIf { it != 0L }
            ?: 0L
    return chatId to 0L
}
