package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ExportStage {
    STARTING,
    FETCHING_CLOUD_HISTORY,
    DOWNLOADING_MEDIA,
    GENERATING_FILES,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class ChatExportOptions(
    val includeText: Boolean = true,
    val includePhotos: Boolean = true,
    val includeGifs: Boolean = true,
    val includeVideos: Boolean = true,
    val includeVoice: Boolean = true,
    val includeDocuments: Boolean = true,
    val targetStorageType: StorageLocationType = StorageLocationType.INTERNAL,
)

data class ChatExportProgress(
    val stage: ExportStage,
    val messagesProcessed: Int = 0,
    val totalMessages: Int = 0,
    val mediaDownloaded: Int = 0,
    val totalMedia: Int = 0,
    val statusText: String = "",
    val exportDir: File? = null,
)

object ChatExportManager {
    fun sanitizeFilename(name: String): String {
        val sanitized = name.replace(Regex("[\\\\/:*?\"<>|]+"), "_").trim().trim('_')
        return if (sanitized.isBlank()) "Chat" else sanitized.take(50)
    }

    suspend fun exportChatStreaming(
        context: Context,
        chatId: Long,
        chatTitle: String,
        options: ChatExportOptions,
        batchProducer: suspend (onBatch: suspend (List<MessageModel>) -> Unit) -> Unit,
        fileDownloader: (suspend (fileId: Int) -> String?)? = null,
        onProgress: ((ChatExportProgress) -> Unit)? = null,
    ): Result<File> =
        runStreamingExport(
            StreamingExportRequest(
                context = context,
                chatId = chatId,
                chatTitle = chatTitle,
                options = options,
                batchesAreNewestFirst = true,
                batchProducer = batchProducer,
                fileDownloader = fileDownloader,
                onProgress = onProgress,
            ),
        )

    suspend fun exportChat(
        context: Context,
        chatId: Long,
        chatTitle: String,
        messages: List<MessageModel>,
        options: ChatExportOptions,
        fileDownloader: (suspend (fileId: Int) -> String?)? = null,
        onProgress: ((ChatExportProgress) -> Unit)? = null,
    ): Result<File> =
        withContext(Dispatchers.IO) {
            var exportDir: File? = null
            try {
                if (!isActive) throw CancellationException("Export cancelled by user")

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.STARTING,
                        totalMessages = messages.size,
                        statusText = "Initializing export for \"$chatTitle\"...",
                    ),
                )

                val exportBaseDir = StorageManager.getExportDirectory(context, options.targetStorageType)
                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val cleanTitle = sanitizeFilename(chatTitle)
                val createdExportDir = File(exportBaseDir, "${cleanTitle}_$timeStamp")
                if (!createdExportDir.exists() && !createdExportDir.mkdirs()) {
                    return@withContext Result.failure(
                        IllegalStateException("Could not create export directory: ${createdExportDir.absolutePath}"),
                    )
                }
                exportDir = createdExportDir

                val mediaFolders = createExportMediaFolders(createdExportDir, options)
                val mediaTasks =
                    messages.mapNotNull { msg ->
                        targetFolderForMedia(msg.mediaType, mediaFolders)?.let { targetDir ->
                            MediaCopyTask(msg, targetDir)
                        }
                    }

                val totalMediaCount = mediaTasks.size

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.DOWNLOADING_MEDIA,
                        messagesProcessed = messages.size,
                        totalMessages = messages.size,
                        mediaDownloaded = 0,
                        totalMedia = totalMediaCount,
                        statusText = "Exporting media files (0/$totalMediaCount)...",
                        exportDir = createdExportDir,
                    ),
                )

                val copiedPaths =
                    copyMediaBatchConcurrently(
                        tasks = mediaTasks,
                        fileDownloader = fileDownloader,
                    ) { completedCount ->
                        onProgress?.invoke(
                            ChatExportProgress(
                                stage = ExportStage.DOWNLOADING_MEDIA,
                                messagesProcessed = messages.size,
                                totalMessages = messages.size,
                                mediaDownloaded = completedCount,
                                totalMedia = totalMediaCount,
                                statusText = "Exporting media: $completedCount/$totalMediaCount",
                                exportDir = createdExportDir,
                            ),
                        )
                    }

                val exportedRelativePaths = HashMap<Long, String>(mediaTasks.size)
                mediaTasks.forEachIndexed { index, task ->
                    copiedPaths[index]?.let { relativePath ->
                        exportedRelativePaths[task.message.id] = relativePath
                    }
                }
                val mediaDownloadedCount = mediaTasks.size

                if (!isActive) throw CancellationException("Export cancelled by user")

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.GENERATING_FILES,
                        messagesProcessed = 0,
                        totalMessages = messages.size,
                        mediaDownloaded = mediaDownloadedCount,
                        totalMedia = totalMediaCount,
                        statusText = "Generating HTML, TXT, and JSON chat logs...",
                        exportDir = createdExportDir,
                    ),
                )

                if (options.includeText) {
                    val checkActive = {
                        if (!isActive) throw CancellationException("Export cancelled by user")
                    }
                    val stagedMessages = stagedMessageSequence(messages, exportedRelativePaths)
                    writeStreamedHtmlFile(
                        exportDir = createdExportDir,
                        chatTitle = chatTitle,
                        totalMessages = messages.size,
                        messages = stagedMessages,
                        checkActive = checkActive,
                    )
                    writeStreamedTxtFile(
                        exportDir = createdExportDir,
                        chatTitle = chatTitle,
                        totalMessages = messages.size,
                        messages = stagedMessages,
                        checkActive = checkActive,
                    )
                    writeStreamedJsonFile(
                        exportDir = createdExportDir,
                        chatId = chatId,
                        chatTitle = chatTitle,
                        totalMessages = messages.size,
                        messages = stagedMessages,
                    ) { flushedCount ->
                        checkActive()
                        onProgress?.invoke(
                            ChatExportProgress(
                                stage = ExportStage.GENERATING_FILES,
                                messagesProcessed = flushedCount,
                                totalMessages = messages.size,
                                mediaDownloaded = mediaDownloadedCount,
                                totalMedia = totalMediaCount,
                                statusText = "Writing JSON chat log: $flushedCount/${messages.size}",
                                exportDir = createdExportDir,
                            ),
                        )
                    }
                }

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.COMPLETED,
                        messagesProcessed = messages.size,
                        totalMessages = messages.size,
                        mediaDownloaded = mediaDownloadedCount,
                        totalMedia = totalMediaCount,
                        statusText = "Export completed successfully to ${createdExportDir.name}!",
                        exportDir = createdExportDir,
                    ),
                )

                Result.success(createdExportDir)
            } catch (e: CancellationException) {
                exportDir?.deleteRecursively()
                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.CANCELLED,
                        statusText = "Export cancelled.",
                    ),
                )
                Result.failure(e)
            } catch (t: Throwable) {
                exportDir?.deleteRecursively()
                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.FAILED,
                        statusText = "Export failed: ${t.message}",
                    ),
                )
                Result.failure(t)
            }
        }

    private fun stagedMessageSequence(
        messages: List<MessageModel>,
        mediaPaths: Map<Long, String>,
    ): Sequence<StagedChatMessage> =
        messages.asSequence().map { msg ->
            StagedChatMessage(
                id = msg.id,
                chatId = msg.chatId,
                senderName = msg.senderName,
                isOutbound = msg.isOutbound,
                time = msg.time,
                text = msg.text,
                mediaType = msg.mediaType,
                localRelativePath = mediaPaths[msg.id],
            )
        }
}
