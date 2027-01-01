package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.ChatExportManager
import com.teleflip.app.storage.ChatExportOptions
import com.teleflip.app.storage.ChatExportProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Cloud chat history (fetch all, import into the local message
 * flow, export) plus clear-history / delete-chat with its local
 * state purge, extracted verbatim from TelegramManager
 * (CODE-01 slice 102). TelegramManager keeps delegating stubs;
 * the coroutine scope, context, TDLib client provider, shared
 * message/chat flows and maps, replaced-id and downloaded-path
 * caches, and the query/model/download/cache-store/sort/error
 * hooks arrive as seams so behaviour is unchanged.
 */
@Suppress("LongParameterList")
class HistoryFlow(
    private val scope: CoroutineScope,
    private val context: Context,
    private val tdClient: () -> Client?,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val replacedMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val getSenderDisplayName: (TdApi.Message) -> String,
    private val inspectMediaFile: (TdApi.MessageContent?) -> MediaFileInfoFlow.InspectedMediaFile? = { null },
    private val requestEphemeralDownload: (Int, Int) -> Boolean = { _, _ -> false },
    private val cancelEphemeralDownload: (Int) -> Boolean = { false },
    private val awaitEphemeralDownload: suspend (Int, () -> Boolean) -> Boolean = { _, startDownload -> startDownload() },
    private val downloadFileSuspending: suspend (Int) -> String?,
    private val activeChatCacheStore: () -> ChatCacheStore,
    private val scheduleChatListFlush: () -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val applyMessageRetention: (Map<Long, List<MessageModel>>, Long, List<MessageModel>) -> Map<Long, List<MessageModel>> =
        { current, chatId, updated -> current + (chatId to updated) },
    private val maxConcurrentImportDownloads: Int = MAX_CONCURRENT_IMPORT_DOWNLOADS,
) {
    companion object {
        const val MAX_CONCURRENT_IMPORT_DOWNLOADS: Int = 2
        internal const val DEFAULT_EPHEMERAL_DOWNLOAD_TIMEOUT_MS: Long = 30_000L
    }

    @Deprecated(
        message = "Buffers cloud messages in memory; use forEachCloudMessageBatch() for bounded streaming.",
        replaceWith = ReplaceWith("forEachCloudMessageBatch(chatId) { batch, totalLoaded -> }"),
    )
    suspend fun fetchAllCloudMessages(
        chatId: Long,
        maxMessages: Int = LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT,
        onProgress: ((loadedCount: Int) -> Unit)? = null,
    ): List<TdApi.Message> {
        val limit = maxMessages.coerceAtLeast(0)
        if (limit == 0) return emptyList()
        val allMessages = mutableListOf<TdApi.Message>()
        var fromMessageId = 0L
        val client = tdClient() ?: return emptyList()

        while (currentCoroutineContext().isActive && allMessages.size < limit) {
            currentCoroutineContext().ensureActive()
            val pageSize = minOf(100, limit - allMessages.size)
            val batch =
                suspendCancellableCoroutine<Array<TdApi.Message>?> { cont ->
                    client.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, pageSize, false)) { result ->
                        if (!cont.isActive) return@send
                        if (result is TdApi.Messages) {
                            cont.resume(result.messages)
                        } else {
                            cont.resume(null)
                        }
                    }
                }

            currentCoroutineContext().ensureActive()
            if (batch.isNullOrEmpty()) {
                break
            }

            val remaining = limit - allMessages.size
            if (batch.size <= remaining) {
                allMessages.addAll(batch)
            } else {
                allMessages.addAll(batch.take(remaining))
            }
            onProgress?.invoke(allMessages.size)

            val oldest = batch.last()
            if (oldest.id == fromMessageId || batch.size < pageSize) {
                break
            }
            fromMessageId = oldest.id
        }

        currentCoroutineContext().ensureActive()
        return allMessages
    }

    suspend fun forEachCloudMessageBatch(
        chatId: Long,
        onBatch: suspend (batch: List<TdApi.Message>, totalLoaded: Int) -> Unit,
    ): Int {
        val client = tdClient() ?: return 0
        var fromMessageId = 0L
        var totalLoaded = 0

        while (currentCoroutineContext().isActive) {
            val batch =
                suspendCancellableCoroutine<Array<TdApi.Message>?> { cont ->
                    client.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, 100, false)) { result ->
                        if (!cont.isActive) return@send
                        if (result is TdApi.Messages) {
                            cont.resume(result.messages)
                        } else {
                            cont.resume(null)
                        }
                    }
                }

            if (batch.isNullOrEmpty() || !currentCoroutineContext().isActive) {
                break
            }

            val batchList = batch.toList()
            totalLoaded += batchList.size
            onBatch(batchList, totalLoaded)

            val oldest = batchList.last()
            if (oldest.id == fromMessageId || batchList.size < 100) {
                break
            }
            fromMessageId = oldest.id
        }

        return totalLoaded
    }

    suspend fun importChatHistoryFromCloud(
        chatId: Long,
        autoDownloadMedia: Boolean = true,
        onProgress: ((loadedMessages: Int, queuedMedia: Int) -> Unit)? = null,
    ): Pair<Int, Int> =
        withContext(Dispatchers.Default) {
            val retentionLimit = LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT
            val retainedRawById = TreeMap<Long, TdApi.Message>()

            val totalLoaded =
                forEachCloudMessageBatch(chatId) { batch, loadedSoFar ->
                    currentCoroutineContext().ensureActive()
                    for (msg in batch) {
                        retainImportedMessage(retainedRawById, msg, retentionLimit)
                    }
                    onProgress?.invoke(loadedSoFar, 0)
                }

            currentCoroutineContext().ensureActive()

            val retainedEntries = retainedRawById.values.toList()
            val retainedModels =
                retainedEntries.map { msg ->
                    toMessageModel(msg).copy(senderName = getSenderDisplayName(msg))
                }

            var survivingRetainedIds: Set<Long> = emptySet()
            messages.update { current ->
                val existing = current[chatId].orEmpty()
                val merged =
                    (existing + retainedModels).distinctBy { it.id }.map { item ->
                        val resolvedPath = downloadedFilePaths[item.mediaFileId] ?: item.mediaFilePath
                        if (resolvedPath == item.mediaFilePath) item else item.copy(mediaFilePath = resolvedPath)
                    }.sortedBy { it.id }
                val updatedMap = applyMessageRetention(current, chatId, merged)
                survivingRetainedIds = updatedMap[chatId].orEmpty().map { it.id }.toSet()
                updatedMap
            }

            val queuedMediaCount =
                if (autoDownloadMedia) {
                    val eligibleFileIds = collectEligibleImportFileIds(retainedEntries, survivingRetainedIds)
                    downloadRetainedMediaBounded(eligibleFileIds, totalLoaded, onProgress)
                } else {
                    0
                }

            Pair(totalLoaded, queuedMediaCount)
        }

    private fun collectEligibleImportFileIds(
        retainedEntries: List<TdApi.Message>,
        survivingRetainedIds: Set<Long>,
    ): List<Int> =
        retainedEntries
            .asReversed()
            .mapNotNull { msg ->
                if (msg.id !in survivingRetainedIds) return@mapNotNull null
                val content = msg.ephemeralContent?.content ?: msg.content
                val inspected = inspectMediaFile(content) ?: return@mapNotNull null
                if (inspected.fileId > 0 && inspected.localPath.isNullOrBlank() && inspected.canAutoDownload) {
                    inspected.fileId
                } else {
                    null
                }
            }
            .distinct()

    private suspend fun downloadRetainedMediaBounded(
        fileIds: List<Int>,
        totalLoaded: Int,
        onProgress: ((loadedMessages: Int, queuedMedia: Int) -> Unit)?,
    ): Int {
        if (fileIds.isEmpty()) return 0
        val activeFileIds = ConcurrentHashMap.newKeySet<Int>()
        val queuedCount = AtomicInteger(0)
        val semaphore = Semaphore(maxConcurrentImportDownloads.coerceAtLeast(1))
        try {
            coroutineScope {
                for (fileId in fileIds) {
                    currentCoroutineContext().ensureActive()
                    semaphore.acquire()
                    launch {
                        var started = false
                        var finishedNormally = false
                        try {
                            currentCoroutineContext().ensureActive()
                            finishedNormally =
                                awaitEphemeralDownload(fileId) {
                                    if (!requestEphemeralDownload(fileId, 1)) {
                                        false
                                    } else {
                                        started = true
                                        activeFileIds.add(fileId)
                                        // Serialize increment + callback: concurrent
                                        // downloads otherwise report progress out of
                                        // order and the final event can lag the
                                        // actual queued count.
                                        synchronized(queuedCount) {
                                            val count = queuedCount.incrementAndGet()
                                            onProgress?.invoke(totalLoaded, count)
                                        }
                                        true
                                    }
                                }
                        } finally {
                            if (started && activeFileIds.remove(fileId) && !finishedNormally) {
                                cancelEphemeralDownload(fileId)
                            }
                            semaphore.release()
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            cancelActiveImportDownloads(activeFileIds)
            throw e
        }
        return queuedCount.get()
    }

    private fun cancelActiveImportDownloads(activeFileIds: MutableSet<Int>) {
        for (fileId in activeFileIds.toList()) {
            if (activeFileIds.remove(fileId)) {
                cancelEphemeralDownload(fileId)
            }
        }
    }

    private fun retainImportedMessage(
        retainedById: TreeMap<Long, TdApi.Message>,
        msg: TdApi.Message,
        retentionLimit: Int,
    ) {
        if (replacedMessageIds.containsKey(msg.chatId to msg.id) || retainedById.containsKey(msg.id)) {
            return
        }
        if (retainedById.size < retentionLimit || msg.id > retainedById.firstKey()) {
            retainedById[msg.id] = msg
            if (retainedById.size > retentionLimit) {
                retainedById.remove(retainedById.firstKey())
            }
        }
    }

    suspend fun exportChatHistory(
        chatId: Long,
        chatTitle: String,
        options: ChatExportOptions,
        onProgress: ((ChatExportProgress) -> Unit)? = null,
    ): Result<File> =
        withContext(Dispatchers.Default) {
            onProgress?.invoke(
                ChatExportProgress(
                    stage = com.teleflip.app.storage.ExportStage.FETCHING_CLOUD_HISTORY,
                    statusText = "Syncing complete cloud history for \"$chatTitle\"...",
                ),
            )

            if (tdClient() == null) {
                val cached = messages.value[chatId] ?: emptyList()
                return@withContext ChatExportManager.exportChat(
                    context = context,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    messages = cached,
                    options = options,
                    fileDownloader = { fileId -> downloadFileSuspending(fileId) },
                    onProgress = onProgress,
                )
            }

            var cloudCount = 0
            val streamResult =
                ChatExportManager.exportChatStreaming(
                    context = context,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    options = options,
                    batchProducer = { onBatch ->
                        cloudCount =
                            forEachCloudMessageBatch(chatId) { rawBatch, totalLoaded ->
                                onProgress?.invoke(
                                    ChatExportProgress(
                                        stage = com.teleflip.app.storage.ExportStage.FETCHING_CLOUD_HISTORY,
                                        messagesProcessed = totalLoaded,
                                        totalMessages = totalLoaded,
                                        statusText = "Loaded $totalLoaded cloud messages...",
                                    ),
                                )
                                val mappedBatch =
                                    rawBatch.map { msg ->
                                        toMessageModel(msg).copy(senderName = getSenderDisplayName(msg))
                                    }
                                onBatch(mappedBatch)
                            }
                    },
                    fileDownloader = { fileId -> downloadFileSuspending(fileId) },
                    onProgress = onProgress,
                )

            if (streamResult.isSuccess && cloudCount == 0) {
                val cached = messages.value[chatId].orEmpty()
                if (cached.isNotEmpty()) {
                    streamResult.getOrNull()?.deleteRecursively()
                    return@withContext ChatExportManager.exportChat(
                        context = context,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        messages = cached,
                        options = options,
                        fileDownloader = { fileId -> downloadFileSuspending(fileId) },
                        onProgress = onProgress,
                    )
                }
            }

            streamResult
        }

    fun deleteChatHistory(
        chatId: Long,
        revoke: Boolean = false,
        removeFromChatList: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(
                    TdApi.DeleteChatHistory().apply {
                        this.chatId = chatId
                        this.removeFromChatList = removeFromChatList
                        this.revoke = revoke
                    },
                )
                purgeChatLocalState(chatId, removeFromChatList = removeFromChatList)
                withContext(Dispatchers.Main) { onComplete?.invoke() }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not clear chat history")
            }
        }
    }

    fun deleteChat(
        chatId: Long,
        chatType: ChatType,
        isSecretChat: Boolean = false,
        secretChatId: Int = 0,
        revoke: Boolean = false,
        deleteForAllMembers: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        scope.launch {
            try {
                when {
                    isSecretChat && secretChatId != 0 -> {
                        sendQuery(TdApi.CloseSecretChat(secretChatId))
                        sendQuery(TdApi.DeleteChatHistory(chatId, true, false))
                    }
                    chatType == ChatType.GROUP || chatType == ChatType.CHANNEL -> {
                        if (deleteForAllMembers) {
                            sendQuery(TdApi.DeleteChat(chatId))
                        } else {
                            sendQuery(TdApi.LeaveChat(chatId))
                        }
                    }
                    else -> {
                        sendQuery(TdApi.DeleteChatHistory(chatId, true, revoke))
                    }
                }
                purgeChatLocalState(chatId, removeFromChatList = true)
                withContext(Dispatchers.Main) { onComplete?.invoke() }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not delete chat")
            }
        }
    }

    fun deleteChats(
        chats: List<ChatModel>,
        revoke: Boolean = false,
        onResult: ((succeeded: Int, failed: Int, firstError: String?) -> Unit)? = null,
    ) {
        if (chats.isEmpty()) {
            onResult?.invoke(0, 0, null)
            return
        }
        scope.launch {
            var succeeded = 0
            var failed = 0
            var firstError: String? = null
            for (chat in chats) {
                try {
                    when {
                        chat.isSecretChat && chat.secretChatId != 0 -> {
                            sendQuery(TdApi.CloseSecretChat(chat.secretChatId))
                            sendQuery(TdApi.DeleteChatHistory(chat.id, true, false))
                        }
                        chat.chatType == ChatType.GROUP || chat.chatType == ChatType.CHANNEL -> {
                            sendQuery(TdApi.LeaveChat(chat.id))
                        }
                        else -> {
                            sendQuery(TdApi.DeleteChatHistory(chat.id, true, revoke))
                        }
                    }
                    purgeChatLocalState(chat.id, removeFromChatList = true)
                    succeeded++
                } catch (e: Exception) {
                    failed++
                    val err = e.message ?: "Could not delete ${chat.title}"
                    if (firstError == null) firstError = err
                    reportOperationError(err)
                }
            }
            withContext(Dispatchers.Main) {
                onResult?.invoke(succeeded, failed, firstError)
            }
        }
    }

    private fun purgeChatLocalState(
        chatId: Long,
        removeFromChatList: Boolean,
    ) {
        activeChatCacheStore().deleteChat(chatId)
        if (removeFromChatList) {
            val removedPending = synchronized(pendingChats) { pendingChats.remove(chatId) != null }
            val removedChat = synchronized(chatMap) { chatMap.remove(chatId) != null }
            if (removedPending || removedChat) {
                scheduleChatListFlush()
            }
            messages.update { it - chatId }
        } else {
            messages.update { it + (chatId to emptyList()) }
        }
    }
}
