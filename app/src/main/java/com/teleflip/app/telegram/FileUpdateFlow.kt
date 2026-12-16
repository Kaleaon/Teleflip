package com.teleflip.app.telegram

import android.content.Context
import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.StickerItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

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
    private val customEmojiCache: BoundedCache<String, StickerItem>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val scheduleChatListFlush: () -> Unit,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val localFilePath: (TdApi.File) -> String?,
    private val clearPendingDownload: (Int) -> Unit,
) {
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
            com.teleflip.app.storage.FallbackMediaResolver.clearNegativeCache()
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
        }
        customEmojiCache.replaceAll { _, item -> if (item.fileId == file.id) item.copy(filePath = path) else item }
        synchronized(pendingChats) {
            pendingChats.replaceAll { _, chat -> if (chat.avatarFileId == file.id) chat.copy(avatarPath = path) else chat }
        }
        var chatUpdated = false
        synchronized(chatMap) {
            for ((id, chat) in chatMap) {
                if (chat.avatarFileId == file.id && chat.avatarPath != path) {
                    chatMap[id] = chat.copy(avatarPath = path)
                    chatUpdated = true
                }
            }
        }
        if (chatUpdated) {
            scheduleChatListFlush()
        }
        updateMessagesForFile(file.id, path)
        if (path != null && com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(context)) {
            scope.launch(Dispatchers.IO) {
                try {
                    val source = File(path)
                    val destination = File(com.teleflip.app.storage.StorageManager.getDownloadDirectory(context), source.name)
                    if (!destination.exists()) source.copyTo(destination)
                } catch (e: Exception) {
                    Log.w(tag, "Could not save downloaded media: ${e.message}")
                }
            }
        }
    }

    private fun matchesFileUpdate(
        m: MessageModel,
        fileId: Int,
        path: String?,
    ): Boolean =
        (m.mediaFileId == fileId && m.mediaFilePath != path) ||
            (m.linkPreview?.photoFileId == fileId && m.linkPreview.photoFilePath != path) ||
            m.paidMediaItems.any { it.fileId == fileId && it.filePath != path }

    private fun patchMessageForFile(
        m: MessageModel,
        fileId: Int,
        path: String?,
    ): MessageModel {
        val updatedPaidItems =
            if (m.paidMediaItems.any { it.fileId == fileId && it.filePath != path }) {
                m.paidMediaItems.map { item ->
                    if (item.fileId == fileId) item.copy(filePath = path) else item
                }
            } else {
                m.paidMediaItems
            }
        return m.copy(
            mediaFilePath = if (m.mediaFileId == fileId) path else m.mediaFilePath,
            linkPreview =
                m.linkPreview?.let { lp ->
                    if (lp.photoFileId == fileId) lp.copy(photoFilePath = path) else lp
                },
            paidMediaItems = updatedPaidItems,
        )
    }

    private fun updateMessagesForFile(
        fileId: Int,
        path: String?,
    ) {
        messages.update { current ->
            val hasMatch = current.values.any { list -> list.any { matchesFileUpdate(it, fileId, path) } }
            if (!hasMatch) {
                current
            } else {
                current.mapValues { (_, messages) ->
                    if (messages.none { matchesFileUpdate(it, fileId, path) }) {
                        messages
                    } else {
                        messages.map { m ->
                            if (matchesFileUpdate(m, fileId, path)) patchMessageForFile(m, fileId, path) else m
                        }
                    }
                }
            }
        }
    }
}
