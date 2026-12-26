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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.TreeMap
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
    private val extractMediaFileInfo: (TdApi.MessageContent?) -> Pair<Int, String?>,
    private val requestFileDownload: (Int, Int) -> Unit,
    private val downloadFileSuspending: suspend (Int) -> String?,
    private val activeChatCacheStore: () -> ChatCacheStore,
    private val scheduleChatListFlush: () -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val applyMessageRetention: (Map<Long, List<MessageModel>>, Long, List<MessageModel>) -> Map<Long, List<MessageModel>> =
        { current, chatId, updated -> current + (chatId to updated) },
) {
    suspend fun fetchAllCloudMessages(
        chatId: Long,
        onProgress: ((loadedCount: Int) -> Unit)? = null,
    ): List<TdApi.Message> {
        val allMessages = mutableListOf<TdApi.Message>()
        var fromMessageId = 0L
        val client = tdClient() ?: return emptyList()

        while (true) {
            val batch =
                suspendCancellableCoroutine<Array<TdApi.Message>?> { cont ->
                    client.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, 100, false)) { result ->
                        if (result is TdApi.Messages) {
                            cont.resume(result.messages)
                        } else {
                            cont.resume(null)
                        }
                    }
                }

            if (batch.isNullOrEmpty()) {
                break
            }

            allMessages.addAll(batch)
            onProgress?.invoke(allMessages.size)

            val oldest = batch.last()
            if (oldest.id == fromMessageId || batch.size < 100) {
                break
            }
            fromMessageId = oldest.id
        }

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
            val retainedById = TreeMap<Long, MessageModel>()
            var queuedMediaCount = 0

            val totalLoaded =
                forEachCloudMessageBatch(chatId) { batch, loadedSoFar ->
                    for (msg in batch) {
                        retainImportedMessage(retainedById, msg, retentionLimit)
                        if (autoDownloadMedia) {
                            val mediaInfo = extractMediaFileInfo(msg.content)
                            if (mediaInfo.first != 0 && mediaInfo.second.isNullOrBlank()) {
                                requestFileDownload(mediaInfo.first, 1)
                                queuedMediaCount++
                            }
                        }
                    }
                    onProgress?.invoke(loadedSoFar, queuedMediaCount)
                }

            currentCoroutineContext().ensureActive()

            messages.update { current ->
                val existing = current[chatId].orEmpty()
                val merged =
                    (existing + retainedById.values).distinctBy { it.id }.map { item ->
                        val resolvedPath = downloadedFilePaths[item.mediaFileId] ?: item.mediaFilePath
                        if (resolvedPath == item.mediaFilePath) item else item.copy(mediaFilePath = resolvedPath)
                    }.sortedBy { it.id }
                applyMessageRetention(current, chatId, merged)
            }

            Pair(totalLoaded, queuedMediaCount)
        }

    private fun retainImportedMessage(
        retainedById: TreeMap<Long, MessageModel>,
        msg: TdApi.Message,
        retentionLimit: Int,
    ) {
        if (replacedMessageIds.containsKey(msg.chatId to msg.id) || retainedById.containsKey(msg.id)) {
            return
        }
        if (retainedById.size < retentionLimit || msg.id > retainedById.firstKey()) {
            retainedById[msg.id] = toMessageModel(msg).copy(senderName = getSenderDisplayName(msg))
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
