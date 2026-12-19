package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.MediaType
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
    private const val FOLDER_IMAGES = "images"
    private const val FOLDER_GIFS = "gifs"
    private const val FOLDER_VIDEOS = "videos"
    private const val FOLDER_AUDIO = "audio"
    private const val FOLDER_FILES = "files"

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
            try {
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
                val exportDir = File(exportBaseDir, "${cleanTitle}_$timeStamp")
                if (!exportDir.exists() && !exportDir.mkdirs()) {
                    return@withContext Result.failure(IllegalStateException("Could not create export directory: ${exportDir.absolutePath}"))
                }

                // Create selected media subfolders
                val dirImages = if (options.includePhotos) File(exportDir, FOLDER_IMAGES).apply { mkdirs() } else null
                val dirGifs = if (options.includeGifs) File(exportDir, FOLDER_GIFS).apply { mkdirs() } else null
                val dirVideos = if (options.includeVideos) File(exportDir, FOLDER_VIDEOS).apply { mkdirs() } else null
                val dirAudio = if (options.includeVoice) File(exportDir, FOLDER_AUDIO).apply { mkdirs() } else null
                val dirFiles = if (options.includeDocuments) File(exportDir, FOLDER_FILES).apply { mkdirs() } else null

                // Identify media messages matching options
                val mediaMessages =
                    messages.filter { msg ->
                        when (msg.mediaType) {
                            MediaType.PHOTO -> options.includePhotos
                            MediaType.ANIMATION -> options.includeGifs
                            MediaType.VIDEO -> options.includeVideos
                            MediaType.VOICE, MediaType.AUDIO -> options.includeVoice
                            MediaType.DOCUMENT -> options.includeDocuments
                            else -> false
                        }
                    }

                var mediaDownloadedCount = 0
                val totalMediaCount = mediaMessages.size
                val exportedRelativePaths = mutableMapOf<Long, String>()

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.DOWNLOADING_MEDIA,
                        messagesProcessed = messages.size,
                        totalMessages = messages.size,
                        mediaDownloaded = 0,
                        totalMedia = totalMediaCount,
                        statusText = "Exporting media files (0/$totalMediaCount)...",
                        exportDir = exportDir,
                    ),
                )

                for (msg in mediaMessages) {
                    if (!isActive) throw CancellationException("Export cancelled by user")

                    val targetDir =
                        when (msg.mediaType) {
                            MediaType.PHOTO -> dirImages
                            MediaType.ANIMATION -> dirGifs
                            MediaType.VIDEO -> dirVideos
                            MediaType.VOICE, MediaType.AUDIO -> dirAudio
                            MediaType.DOCUMENT -> dirFiles
                            else -> null
                        } ?: continue

                    var localPath = msg.mediaFilePath
                    if ((localPath.isNullOrBlank() || !File(localPath).exists()) && msg.mediaFileId != 0 && fileDownloader != null) {
                        localPath = fileDownloader(msg.mediaFileId)
                    }

                    if (!localPath.isNullOrBlank()) {
                        val srcFile = File(localPath)
                        if (srcFile.exists() && srcFile.isFile) {
                            val ext =
                                srcFile.extension.ifBlank {
                                    when (msg.mediaType) {
                                        MediaType.PHOTO -> "jpg"
                                        MediaType.ANIMATION -> "gif"
                                        MediaType.VIDEO -> "mp4"
                                        MediaType.VOICE, MediaType.AUDIO -> "ogg"
                                        else -> "dat"
                                    }
                                }
                            val destName = "msg_${msg.id}_${sanitizeFilename(srcFile.nameWithoutExtension)}.$ext"
                            val destFile = File(targetDir, destName)
                            try {
                                srcFile.copyTo(destFile, overwrite = true)
                                val relativePath = "${targetDir.name}/$destName"
                                exportedRelativePaths[msg.id] = relativePath
                            } catch (_: Exception) {
                            }
                        }
                    }

                    mediaDownloadedCount++
                    onProgress?.invoke(
                        ChatExportProgress(
                            stage = ExportStage.DOWNLOADING_MEDIA,
                            messagesProcessed = messages.size,
                            totalMessages = messages.size,
                            mediaDownloaded = mediaDownloadedCount,
                            totalMedia = totalMediaCount,
                            statusText = "Exporting media: $mediaDownloadedCount/$totalMediaCount",
                            exportDir = exportDir,
                        ),
                    )
                }

                if (!isActive) throw CancellationException("Export cancelled by user")

                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.GENERATING_FILES,
                        messagesProcessed = 0,
                        totalMessages = messages.size,
                        mediaDownloaded = mediaDownloadedCount,
                        totalMedia = totalMediaCount,
                        statusText = "Generating HTML, TXT, and JSON chat logs...",
                        exportDir = exportDir,
                    ),
                )

                if (options.includeText) {
                    val checkActive = {
                        if (!isActive) throw CancellationException("Export cancelled by user")
                    }
                    val stagedMessages = stagedMessageSequence(messages, exportedRelativePaths)
                    writeStreamedHtmlFile(
                        exportDir = exportDir,
                        chatTitle = chatTitle,
                        totalMessages = messages.size,
                        messages = stagedMessages,
                        checkActive = checkActive,
                    )
                    writeStreamedTxtFile(
                        exportDir = exportDir,
                        chatTitle = chatTitle,
                        totalMessages = messages.size,
                        messages = stagedMessages,
                        checkActive = checkActive,
                    )
                    writeStreamedJsonFile(
                        exportDir = exportDir,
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
                                exportDir = exportDir,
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
                        statusText = "Export completed successfully to ${exportDir.name}!",
                        exportDir = exportDir,
                    ),
                )

                Result.success(exportDir)
            } catch (e: CancellationException) {
                onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.CANCELLED,
                        statusText = "Export cancelled.",
                    ),
                )
                Result.failure(e)
            } catch (t: Throwable) {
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
