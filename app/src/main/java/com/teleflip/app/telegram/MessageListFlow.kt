package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.model.PinnedBannerPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.TdApi

/**
 * Messages-list merge: folds a fetched page into the live
 * message state (dedupe, reply-preview/path resolution,
 * retention anchor), then syncs pinned ids back to the chat
 * model. Extracted verbatim from TelegramManager (CODE-01
 * slice 115); TelegramManager keeps a delegating stub with
 * the original signature. The messages/chats state flows,
 * chat map and caches arrive as shared-state seams (the
 * replaced-message cache stays in the manager, where tests
 * reflect on it); openChatId, toMessageModel,
 * applyLiveMessageRetention and resolveReplyPreviewAsync
 * arrive as lambda seams.
 */
@Suppress("LongParameterList")
class MessageListFlow(
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chats: StateFlow<List<ChatModel>>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val replacedMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val openChatId: () -> Long,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val applyLiveMessageRetention: (
        Map<Long, List<MessageModel>>,
        Long,
        List<MessageModel>,
        LiveMessageRetentionPolicy.TrimAnchor,
    ) -> Map<Long, List<MessageModel>>,
    private val resolveReplyPreviewAsync: (Long, Long) -> Unit,
    private val onMessagesLoaded: (Long, Long) -> Unit = { _, _ -> },
    private val pinnedPreviewCache: PinnedPreviewCache? = null,
) {
    fun handleMessagesList(
        msgs: Array<TdApi.Message>,
        requestedChatId: Long? = null,
        requestedTopicId: Long = 0L,
    ) {
        if (msgs.isEmpty()) {
            if (requestedChatId != null) {
                onMessagesLoaded(requestedChatId, requestedTopicId)
            }
            return
        }
        val chatId = msgs.first().chatId
        val existing = messages.value[chatId].orEmpty()
        val existingMap = existing.associateBy { it.id }
        val chat = chats.value.find { it.id == chatId }
        val pinnedIds = chat?.getEffectivePinnedMessageIds() ?: emptyList()

        val list =
            msgs.reversed()
                .filterNot { it.schedulingState != null || replacedMessageIds.containsKey(it.chatId to it.id) }
                .map { msg ->
                    val model = toMessageModel(msg)
                    val wasPinned = existingMap[msg.id]?.isPinned == true || pinnedIds.contains(msg.id) || msg.isPinned
                    if (wasPinned) model.copy(isPinned = true) else model
                }

        val fetchedOldestId = list.minOfOrNull { it.id }
        val fetchedNewestId = list.maxOfOrNull { it.id }
        val unresolvedReplyIds = mutableSetOf<Long>()
        messages.update { current ->
            val currentExisting = current[chatId].orEmpty()
            val existingOldestId = currentExisting.firstOrNull()?.id
            val existingNewestId = currentExisting.lastOrNull()?.id
            val rawMerged = (currentExisting + list).distinctBy { it.id }.sortedBy { it.id }
            val byId = rawMerged.associateBy { it.id }
            val merged =
                rawMerged.map { item ->
                    val resolvedPath = downloadedFilePaths[item.mediaFileId] ?: item.mediaFilePath
                    val resolvedPaidItems = resolvePaidMediaItems(item.paidMediaItems)
                    val resolvedPreview =
                        if (item.replyToMessageId != 0L && item.replyToPreview.isBlank()) {
                            val target = byId[item.replyToMessageId]
                            if (target != null) {
                                val snippet = target.text.ifBlank { target.mediaCaption }.replace('\n', ' ').trim().take(40)
                                "${target.senderName}: $snippet"
                            } else {
                                unresolvedReplyIds.add(item.replyToMessageId)
                                item.replyToPreview
                            }
                        } else {
                            item.replyToPreview
                        }
                    copyIfResolved(item, resolvedPath, resolvedPreview, resolvedPaidItems)
                }
            val anchor =
                LiveMessageRetentionPolicy.anchorForMergedPage(
                    existingOldestId = existingOldestId,
                    fetchedOldestId = fetchedOldestId,
                    existingNewestId = existingNewestId,
                    fetchedNewestId = fetchedNewestId,
                    isActiveChat = chatId == openChatId(),
                )
            // Positional: named arguments are prohibited for the
            // function-type seam (order: current, chatId,
            // updatedMessages, anchor).
            applyLiveMessageRetention(current, chatId, merged, anchor)
        }

        syncPinnedMessagesToChat(chatId, chat)
        onMessagesLoaded(chatId, requestedTopicId)

        unresolvedReplyIds.forEach { replyId ->
            resolveReplyPreviewAsync(chatId, replyId)
        }
    }

    private fun resolvePaidMediaItems(items: List<PaidMediaItem>): List<PaidMediaItem> =
        if (items.any { paid ->
                val cached = downloadedFilePaths[paid.fileId]
                cached != null && cached != paid.filePath
            }
        ) {
            items.map { paid ->
                val cached = downloadedFilePaths[paid.fileId]
                if (cached != null && cached != paid.filePath) paid.copy(filePath = cached) else paid
            }
        } else {
            items
        }

    /**
     * Perf round 2: only copy when something actually resolved —
     * the history merge maps over the chat's whole retained
     * history per page, and copying every model each time is
     * pure allocation churn on the 48 MiB heap.
     */
    private fun copyIfResolved(
        item: MessageModel,
        resolvedPath: String?,
        resolvedPreview: String,
        resolvedPaidItems: List<PaidMediaItem>,
    ): MessageModel =
        if (resolvedPath == item.mediaFilePath &&
            resolvedPreview == item.replyToPreview &&
            resolvedPaidItems == item.paidMediaItems
        ) {
            item
        } else {
            item.copy(
                mediaFilePath = resolvedPath,
                replyToPreview = resolvedPreview,
                paidMediaItems = resolvedPaidItems,
            )
        }

    private fun syncPinnedMessagesToChat(
        chatId: Long,
        chat: ChatModel?,
    ) {
        val loadedMessages = messages.value[chatId].orEmpty()
        val pinnedIdsSet = chat?.getEffectivePinnedMessageIds()?.toSet().orEmpty()
        val pinnedLoaded = loadedMessages.filter { it.isPinned || it.id in pinnedIdsSet }
        if (pinnedLoaded.isNotEmpty()) {
            pinnedPreviewCache?.putAll(
                chatId,
                pinnedLoaded.map { PinnedBannerPolicy.previewFromMessage(it) },
            )
        }
        if (chat == null) return
        val allPinnedMsgIds = loadedMessages.filter { it.isPinned }.map { it.id }
        if (allPinnedMsgIds.isNotEmpty()) {
            val updatedPinnedIds = (chat.getEffectivePinnedMessageIds() + allPinnedMsgIds).distinct()
            if (updatedPinnedIds != chat.pinnedMessageIds) {
                mutateChat(chatId) { existingChat ->
                    val mergedPinnedIds = (existingChat.getEffectivePinnedMessageIds() + allPinnedMsgIds).distinct()
                    if (mergedPinnedIds != existingChat.pinnedMessageIds) {
                        existingChat.copy(
                            pinnedMessageIds = mergedPinnedIds,
                            pinnedMessageId = mergedPinnedIds.lastOrNull() ?: existingChat.pinnedMessageId,
                        )
                    } else {
                        existingChat
                    }
                }
            }
        }
    }
}
