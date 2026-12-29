package com.teleflip.app.telegram

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.MediaSaveDestination
import com.teleflip.app.storage.MediaSaveTarget
import com.teleflip.app.storage.MediaStoreSaver
import com.teleflip.app.storage.SdPublicDownloads
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * File-update handling: a TDLib file state change fans out to
 * the download-progress flow, the downloaded-path cache and
 * waiters, and the avatar/media paths cached on chats,
 * messages and custom emoji; completed downloads optionally
 * copy into the public Downloads folder. Extracted verbatim
 * from TelegramManager (CODE-01 slice 117); TelegramManager
 * keeps delegating stubs with the original signatures. All
 * state arrives as shared-state seams and stays owned by the
 * manager; localFilePath and clearPendingDownload arrive as
 * lambda seams.
 */
@Suppress("LongParameterList")
class FileUpdateFlow(
    private val context: Context,
    private val tag: String,
    private val scope: CoroutineScope,
    private val avatarDownloadsInFlight: MutableSet<Int>,
    private val fileUpdateListeners: CopyOnWriteArrayList<(TdApi.File) -> Unit>,
    private val pausedDownloadIds: MutableSet<Int>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val downloadProgressSizes: ConcurrentHashMap<Int, Long>,
    private val lastProgressEmittedAtMs: ConcurrentHashMap<Int, Long>,
    private val lastProgressEmittedPercent: ConcurrentHashMap<Int, Int>,
    private val downloadProgress: MutableStateFlow<Map<Int, DownloadProgress>>,
    private val fileDownloadWaiters: ConcurrentHashMap<Int, CopyOnWriteArrayList<CompletableDeferred<String?>>>,
    private val updateCustomEmojiFilePath: (Int, String?) -> Unit,
    private val fileReferenceIndex: FileReferenceIndex,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val scheduleChatListFlush: () -> Unit,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val localFilePath: (TdApi.File) -> String?,
    private val clearPendingDownload: (Int) -> Unit,
    private val updateWallpaperFilePath: (Int, String?) -> Unit = { _, _ -> },
    private val trimTdMediaCache: () -> Unit = {},
    @OptIn(ExperimentalCoroutinesApi::class)
    private val autoSaveDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val autoSaveExecutor: ((String) -> Unit)? = null,
) {
    // Auto-save bookkeeping (Joe, Dec 24 2026): each file id is
    // attempted once per process, and failure notices coalesce
    // so a full card cannot toast on every completed file.
    private val autoSaveAttemptedFileIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val autoSaveFailureGate = AutoSaveDownloadsPolicy.FailureNoticeGate()
    private val autoSaveQueue = Channel<String>(capacity = AUTO_SAVE_QUEUE_CAPACITY)
    private val autoSaveWorkerStarted = AtomicBoolean(false)

    fun removeDownloadProgress(fileId: Int) {
        lastProgressEmittedAtMs.remove(fileId)
        lastProgressEmittedPercent.remove(fileId)
        downloadProgress.update { it - fileId }
    }

    fun handleFileUpdate(file: TdApi.File) {
        if (localFilePath(file) != null) avatarDownloadsInFlight.remove(file.id)
        fileUpdateListeners.forEach { listener ->
            try {
                listener(file)
            } catch (e: Exception) {
                Log.e(tag, "Error in fileUpdateListener: ${e.message}")
            }
        }

        val path = localFilePath(file)
        if (path != null) {
            com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
            pausedDownloadIds.remove(file.id)
            downloadedFilePaths[file.id] = path
            downloadProgressSizes.remove(file.id)
            removeDownloadProgress(file.id)
            clearPendingDownload(file.id)
            fileDownloadWaiters.remove(file.id)?.forEach { it.complete(path) }
        } else {
            downloadedFilePaths.remove(file.id)
            file.local?.let { local ->
                val paused = file.id in pausedDownloadIds
                if (local.isDownloadingActive || paused) {
                    val size = local.downloadedSize
                    downloadProgressSizes.compute(file.id) { _, old ->
                        if (old == null || size > old) size else old
                    }
                    val total = if (file.expectedSize > 0) file.expectedSize else file.size
                    val percent = DownloadProgressFormatter.percentOf(size, total)
                    val now = System.currentTimeMillis()
                    if (shouldEmitProgress(now, lastProgressEmittedAtMs[file.id], lastProgressEmittedPercent[file.id], percent)) {
                        lastProgressEmittedAtMs[file.id] = now
                        lastProgressEmittedPercent[file.id] = percent
                        downloadProgress.update {
                            it + (file.id to DownloadProgress(file.id, size, total, true, paused))
                        }
                    }
                }
            }
            if (file.local?.isDownloadingActive == true || file.id in pausedDownloadIds) return
            downloadProgressSizes.remove(file.id)
            lastProgressEmittedAtMs.remove(file.id)
            lastProgressEmittedPercent.remove(file.id)
            avatarDownloadsInFlight.remove(file.id)
        }
        updateCustomEmojiFilePath(file.id, path)
        updateWallpaperFilePath(file.id, path)
        updateIndexedChatAvatars(file.id, path)
        updateIndexedMessages(file.id, path)
        if (path != null && !maybeAutoSaveToDownloads(file, path)) trimTdMediaCache()
    }

    /**
     * "Save to Downloads" auto-copy (Joe, Dec 24 2026): only
     * gallery photos/videos attached to a loaded message that pass
     * the effective per-scope or per-chat rule and video size cap
     * qualify — avatars, thumbnails, and non-gallery media never
     * auto-save — and a failure is never silent: a coalesced toast
     * names it, instead of a log line Joe never sees while storage is full.
     */
    private fun maybeAutoSaveToDownloads(
        file: TdApi.File,
        path: String,
    ): Boolean {
        val fileId = file.id
        if (fileReferenceIndex.chatIdsForAvatar(fileId).isNotEmpty()) return false
        val messageChatIds = fileReferenceIndex.chatIdsForMessageFile(fileId)
        if (messageChatIds.isEmpty()) return false
        val config = StorageManager.getAutoSaveGalleryConfig(context)
        if (!config.isAnyEnabled()) return false
        val sourceSize = File(path).length()
        val fileBytes =
            when {
                sourceSize > 0L -> sourceSize
                file.size > 0L -> file.size
                else -> file.expectedSize.coerceAtLeast(0L)
            }
        val currentMessages = messages.value
        val shouldSave =
            messageChatIds.any { chatId ->
                val chat = lookupChat(chatId) ?: return@any false
                val chatMessages = currentMessages[chatId] ?: return@any false
                chatMessages.any { msg ->
                    if (!referencesFile(msg, fileId)) return@any false
                    val mediaKind = AutoSaveDownloadsPolicy.mediaKindFor(msg, fileId)
                    AutoSaveDownloadsPolicy.shouldAutoSave(
                        config = config,
                        chatId = chatId,
                        chatType = chat.chatType,
                        mediaKind = mediaKind,
                        fileBytes = fileBytes,
                        isMessageMedia = true,
                        isAvatar = false,
                    )
                }
            }
        if (!shouldSave) return false
        if (!autoSaveAttemptedFileIds.add(fileId)) return true
        if (autoSaveQueue.trySend(path).isFailure) {
            autoSaveAttemptedFileIds.remove(fileId)
            return false
        }
        ensureAutoSaveWorkerStarted()
        return true
    }

    private fun ensureAutoSaveWorkerStarted() {
        if (!autoSaveWorkerStarted.compareAndSet(false, true)) return
        scope.launch(autoSaveDispatcher) {
            try {
                for (path in autoSaveQueue) {
                    try {
                        autoSaveExecutor?.invoke(path) ?: autoSaveToDownloads(path)
                    } finally {
                        trimTdMediaCache()
                    }
                }
            } finally {
                autoSaveWorkerStarted.set(false)
            }
        }
    }

    private fun lookupChat(chatId: Long): ChatModel? =
        synchronized(pendingChats) { pendingChats[chatId] } ?: synchronized(chatMap) { chatMap[chatId] }

    private fun autoSaveToDownloads(path: String) {
        try {
            val source = File(path)
            if (!source.isFile) return
            val mime = MediaSaveTarget.mimeTypeFor(source.extension, "application/octet-stream")
            when {
                StorageManager.getRequestedStorageType(context) == StorageLocationType.SD_CARD ->
                    SdPublicDownloads.saveFile(context, source, source.name, mime)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    val target = MediaSaveDestination(MediaSaveTarget.COLLECTION_DOWNLOADS, "Download", mime)
                    if (MediaStoreSaver.saveFile(context, source, source.name, target) == null) {
                        throw java.io.IOException("Public Downloads write failed")
                    }
                }
                else -> {
                    val directory = StorageManager.getDownloadDirectory(context)
                    if (!AutoSaveDownloadsPolicy.hasRoomFor(directory.usableSpace, source.length())) {
                        notifyAutoSaveFailure(storageFull = true)
                        return
                    }
                    SdPublicDownloads.saveRaw(directory, source.name, source.length()) { source.inputStream() }
                }
            }
            autoSaveFailureGate.reset()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "Could not save downloaded media: ${e.message}")
            notifyAutoSaveFailure(storageFull = isNoSpaceFailure(e))
        }
    }

    private fun isNoSpaceFailure(error: Exception): Boolean {
        val message = error.message.orEmpty()
        return message.contains("No space", ignoreCase = true) ||
            message.contains("ENOSPC", ignoreCase = true)
    }

    private fun notifyAutoSaveFailure(storageFull: Boolean) {
        if (!autoSaveFailureGate.tryAcquire(System.currentTimeMillis())) return
        val message =
            if (StorageManager.getRequestedStorageType(context) == StorageLocationType.SD_CARD && !storageFull) {
                SdPublicDownloads.GRANT_HELP
            } else {
                AutoSaveDownloadsPolicy.failureMessage(storageFull)
            }
        Log.w(tag, message)
        runCatching {
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun updateIndexedChatAvatars(
        fileId: Int,
        path: String?,
    ) {
        val avatarChatIds = fileReferenceIndex.chatIdsForAvatar(fileId)
        if (avatarChatIds.isEmpty()) return

        val matchedInPending = updatePendingChatAvatars(avatarChatIds, fileId, path)
        var chatUpdated = false
        var staleAvatarChatIds: MutableList<Long>? = null
        synchronized(chatMap) {
            for (chatId in avatarChatIds) {
                val chat = chatMap[chatId]
                if (chat != null && chat.avatarFileId == fileId) {
                    if (chat.avatarPath != path) {
                        chatMap[chatId] = chat.copy(avatarPath = path)
                        chatUpdated = true
                    }
                } else if (chatId !in matchedInPending) {
                    val stale = staleAvatarChatIds ?: mutableListOf<Long>().also { staleAvatarChatIds = it }
                    stale.add(chatId)
                }
            }
        }

        staleAvatarChatIds?.forEach { staleChatId ->
            fileReferenceIndex.pruneChatAvatar(fileId, staleChatId)
        }
        if (chatUpdated) {
            scheduleChatListFlush()
        }
    }

    private fun updatePendingChatAvatars(
        avatarChatIds: Set<Long>,
        fileId: Int,
        path: String?,
    ): Set<Long> {
        val matched = HashSet<Long>()
        synchronized(pendingChats) {
            for (chatId in avatarChatIds) {
                val pending = pendingChats[chatId]
                if (pending != null && pending.avatarFileId == fileId) {
                    matched.add(chatId)
                    if (pending.avatarPath != path) {
                        pendingChats[chatId] = pending.copy(avatarPath = path)
                    }
                }
            }
        }
        return matched
    }

    private fun updateIndexedMessages(
        fileId: Int,
        path: String?,
    ) {
        val messageChatIds = fileReferenceIndex.chatIdsForMessageFile(fileId)
        if (messageChatIds.isEmpty()) return

        var staleMessageChatIds: MutableSet<Long>? = null
        messages.update { current ->
            staleMessageChatIds = null
            var updatedMap: MutableMap<Long, List<MessageModel>>? = null
            for (chatId in messageChatIds) {
                val chatMessages = current[chatId]
                if (chatMessages == null) {
                    if (staleMessageChatIds == null) staleMessageChatIds = mutableSetOf()
                    staleMessageChatIds?.add(chatId)
                    continue
                }
                val (stillReferences, updatedList) = updateMessagesForChat(chatMessages, fileId, path)
                if (!stillReferences) {
                    if (staleMessageChatIds == null) staleMessageChatIds = mutableSetOf()
                    staleMessageChatIds?.add(chatId)
                } else if (updatedList != null) {
                    if (updatedMap == null) {
                        updatedMap = current.toMutableMap()
                    }
                    updatedMap[chatId] = updatedList
                }
            }
            updatedMap ?: current
        }
        staleMessageChatIds?.forEach { staleChatId ->
            fileReferenceIndex.pruneMessageChat(fileId, staleChatId)
        }
    }

    private fun updateMessagesForChat(
        chatMessages: List<MessageModel>,
        fileId: Int,
        path: String?,
    ): Pair<Boolean, List<MessageModel>?> {
        var stillReferences = false
        var updatedList: MutableList<MessageModel>? = null
        for (index in chatMessages.indices) {
            val message = chatMessages[index]
            if (!referencesFile(message, fileId)) continue
            stillReferences = true
            val patched = patchMessageForFile(message, fileId, path) ?: continue
            if (updatedList == null) {
                updatedList = chatMessages.toMutableList()
            }
            updatedList[index] = patched
        }
        return stillReferences to updatedList
    }

    private fun referencesFile(
        message: MessageModel,
        fileId: Int,
    ): Boolean =
        message.mediaFileId == fileId ||
            message.linkPreview?.photoFileId == fileId ||
            message.paidMediaItems.any { it.fileId == fileId }

    private fun patchMessageForFile(
        message: MessageModel,
        fileId: Int,
        path: String?,
    ): MessageModel? {
        val matchesMedia = message.mediaFileId == fileId
        val matchesLinkPreview = message.linkPreview?.photoFileId == fileId
        val needsPaidMediaUpdate = message.paidMediaItems.any { it.fileId == fileId && it.filePath != path }
        val needsUpdate =
            (matchesMedia && message.mediaFilePath != path) ||
                (matchesLinkPreview && message.linkPreview?.photoFilePath != path) ||
                needsPaidMediaUpdate
        if (!needsUpdate) return null

        val updatedPaidItems =
            if (needsPaidMediaUpdate) {
                message.paidMediaItems.map { item ->
                    if (item.fileId == fileId) item.copy(filePath = path) else item
                }
            } else {
                message.paidMediaItems
            }
        return message.copy(
            mediaFilePath = if (matchesMedia) path else message.mediaFilePath,
            linkPreview =
                message.linkPreview?.let { lp ->
                    if (lp.photoFileId == fileId) lp.copy(photoFilePath = path) else lp
                },
            paidMediaItems = updatedPaidItems,
        )
    }

    companion object {
        internal const val AUTO_SAVE_QUEUE_CAPACITY = 64
    }
}
